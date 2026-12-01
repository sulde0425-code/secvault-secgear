# x86 + SecGear SGX 模拟模式部署指南（真跑 Enclave）

本指南帮助你在**一台 x86 架构的 openEuler 服务器**上，把 `securefile` 从"本地 Java 加密"切换为**真正调用 SecGear Enclave**：文件加解密、密钥生成与密封全部在 Enclave 内完成，宿主进程只能看到密文。

> 为什么需要 x86：SecGear 在 x86 上适配 Intel SGX，在 ARM 上适配鲲鹏 iTrustee。鲲鹏 ECS 是虚拟机，无法启用 iTrustee；而 SGX 有**模拟模式（Simulation）**，在普通 x86 机器上无需真实 SGX 硬件、无需华为证书即可运行真实 Enclave 逻辑。这是课程环境下"真跑 SecGear"成本最低的方式。

---

## 0. 与当前鲲鹏 ECS 的关系

有两种选择：

- **方案 1（推荐，独立验证）**：另开一台 x86 openEuler ECS，把整套系统重新部署一遍。原有的鲲鹏 ECS 保持不变，作为对比。
- **方案 2（同一工程双机）**：x86 机器只跑 Enclave CLI，鲲鹏 ECS 的 Java 后端通过内网调用 x86 上的 CLI（需改 `secgear.executable` 指向远程，涉及跨机调用，本课程不建议）。

本指南按**方案 1**编写，最清晰、最不容易出错。

---

## 1. 购买 x86 ECS

控制台 → 弹性云服务器 ECS → 自定义购买：

| 项目   | 选择                                                    |
| ---- | ----------------------------------------------------- |
| 计费模式 | 按需计费（实验用完释放）                                          |
| 架构   | **x86_64**（不要选鲲鹏）                                     |
| 规格   | 通用计算增强型 c7 / s7，`2核4G` 起（如 `c7.large.2`）              |
| 镜像   | 公共镜像 → **openEuler 22.03 LTS（x86_64）**                |
| 系统盘  | 通用型 SSD 60 GiB                                        |
| 安全组  | 入方向放行 22（你的 IP/32）、5173（0.0.0.0/0）；**不要**放行 8080/3306 |
| EIP  | 按流量计费，5 Mbit/s                                        |
| 登录   | 密码登录（沿用你熟悉的方式）                                        |

> SGX 模拟模式**不需要 CPU 支持 SGX**，普通 x86 虚拟机即可。

---

## 2. 安装依赖与 SecGear SDK

SSH 登录后执行：

```bash
# 2.1 配置 openEuler 源（22.03 LTS x86_64）
vi /etc/yum.repos.d/openEuler.repo
# 确保包含：
# [osrepo]
# name=osrepo
# baseurl=http://repo.openeuler.org/openEuler-22.03-LTS/everything/x86_64/
# enabled=1
# gpgcheck=1
# gpgkey=http://repo.openeuler.org/openEuler-22.03-LTS/everything/x86_64/RPM-GPG-KEY-openEuler

# 2.2 安装编译工具 + SecGear（会连带安装 sgxsdk、libsgx-* 等）
dnf install -y cmake ocaml-dune openssl-devel git make gcc gcc-c++ uuidgen
dnf install -y secGear-devel

# 2.3 验证安装
rpm -qa | grep -E 'secGear|ocaml-dune|sgx'
# 应看到 secGear、secGear-devel、sgxsdk、libsgx-urts 等
```

确认关键工具存在：

```bash
which codegen_x86_64        # secGear 代码生成工具
which sign_tool.sh || find / -name sign_tool.sh 2>/dev/null
ls /opt/intel/sgxsdk        # SGX SDK 目录（SGXSDK 变量指向它）
find / -name "CC_SDK*" 2>/dev/null; env | grep -i sdk
```

> **CC_SDK 环境变量**：secGear 安装后由 `/etc/profile.d/` 下的脚本或 SDK 的 `environment` 脚本设置。若 `echo $CC_SDK` 为空，手动执行：
>
> ```bash
> export CC_SDK=/usr          # secGear 头文件通常在 /usr/include/secGear
> echo $CC_SDK
> ```
>
> 本工程 CMake 的 `LOCAL_ROOT_PATH` 就取自 `$CC_SDK`，其下应有 `inc/host_inc/sgx`、`tools/sign_tool/sign_tool.sh` 等。若路径不符，按实际安装目录调整（常见为 `/usr` 或 `/usr/local/secGear`）。

---

## 3. 上传 Enclave 工程并编译

### 3.1 本地打包上传（PowerShell）

```powershell
scp -r "D:\Courses\机密计算机\securefile\enclave" root@<x86的EIP>:/opt/
```

### 3.2 编译（ECS 上）

```bash
cd /opt/enclave
mkdir -p build && cd build

# 关键：同时打开 CC_SGX 与 CC_SIM（模拟模式，无需真实 SGX 硬件）
cmake -DCC_SGX=ON -DCC_SIM=ON \
      -DSGXSDK=/opt/intel/sgxsdk \
      -DCMAKE_BUILD_TYPE=Debug ..
make -j2
```

> **CLI 数据通道（重要）**：`encrypt`/`decrypt` 的明文/密文体通过 **stdin** 传入，
> 命令行只传 `sealedKeyHex`。Linux 单参数上限 128KB，若把整个文件的 Base64
> 当命令行参数会报 `error=7, Argument list too long`（上传失败）。
> Java 侧 `SecGearClient.executeWithInput` 与 host/main.cpp 的 `read_all_stdin()` 已按此实现，
> 不要改回 argv 传参。单文件上限约 192KB（`MAX_LEN` 决定），超出会返回 `ERR_BUF`。

编译成功应产出：

- `host/secgear_filecli` —— REE 侧命令行程序
- `enclave/enclave.signed.so` —— 已签名的安全侧动态库（由 sign_tool 自动生成）

> 若 `cmake` 阶段提示 `CC_SDK` 相关路径找不到，回到第 2 步确认 `$CC_SDK` 及其目录结构。
> 若 `make` 报 `sgx_tcrypto.h: No such file`，确认 `-DSGXSDK` 指向的目录里有 `include/`。

### 3.3 安装 CLI 到系统路径

```bash
cp host/secgear_filecli /usr/local/bin/
chmod +x /usr/local/bin/secgear_filecli

# 验证：直接调用 genkey，应输出一串十六进制密封密钥（非 ERR_ 开头）
/usr/local/bin/secgear_filecli genkey test-salt
```

> 输出形如 `0400...a1b2`（一长串 hex）即表示 Enclave **真实运行成功**——这是 SecGear 生效的直接证据。若输出 `ERR_SEAL` / `ERR_RANDOM`，说明模拟环境初始化有问题，检查 SGX SDK 是否完整。

---

## 4. 部署后端与前端（复用已有流程）

### 4.1 环境

```bash
dnf install -y java-17-openjdk-headless mysql-server nginx
java -version        # 必须 17.x（class 版本 55 需要 Java 11+）
systemctl enable --now mysqld nginx
```

### 4.2 数据库（与鲲鹏 ECS 相同）

```bash
mkdir -p /opt/secfile /data/cipher
# 用 scp 上传 init.sql 到 /opt/secfile/ 后：
mysql -u root -p < /opt/secfile/init.sql
mysql -u root -p -e "CREATE USER IF NOT EXISTS 'secfile'@'localhost' IDENTIFIED BY 'REPLACE_WITH_DB_PASSWORD'; CREATE USER IF NOT EXISTS 'secfile'@'127.0.0.1' IDENTIFIED BY 'REPLACE_WITH_DB_PASSWORD'; ALTER USER 'secfile'@'localhost' IDENTIFIED BY 'REPLACE_WITH_DB_PASSWORD'; ALTER USER 'secfile'@'127.0.0.1' IDENTIFIED BY 'REPLACE_WITH_DB_PASSWORD'; GRANT ALL PRIVILEGES ON securefile.* TO 'secfile'@'localhost'; GRANT ALL PRIVILEGES ON securefile.* TO 'secfile'@'127.0.0.1'; FLUSH PRIVILEGES;"

# 若库是旧版建的（algorithm 为 VARCHAR(32)），需加长字段，否则 sgx 标签 33 字符会报 Data too long
mysql -u root -p -e "ALTER TABLE securefile.file_meta MODIFY COLUMN algorithm VARCHAR(64) NOT NULL DEFAULT 'AES-256-GCM' COMMENT '加密算法';"
```

> root 密码是 `mysql_secure_installation` 里设的那个，别和 `REPLACE_WITH_DB_PASSWORD` 搞混。

### 4.3 上传工程产物与配置

本地 PowerShell（jar 需重新打包以包含 `application-sgx.yml`，见本文末尾"本地重新打包"）：

```powershell
scp "D:\Courses\机密计算机\securefile\backend\target\securefile-1.0.0.jar" root@<x86的EIP>:/opt/secfile/
scp "D:\Courses\机密计算机\securefile\deploy\nginx.conf" root@YOUR_SERVER_IP:/opt/secfile/
scp "D:\Courses\机密计算机\securefile\deploy\securefile-sgx.service" root@YOUR_SERVER_IP:/opt/secfile/
scp -r "D:\Courses\机密计算机\securefile\frontend\dist\." root@YOUR_SERVER_IP:/opt/secfile/dist/
```

### 4.4 启动后端（sgx profile）

```bash
vi /opt/secfile/securefile-sgx.service
# 改 DB_PASSWORD=REPLACE_WITH_DB_PASSWORD，JWT_SECRET 改成至少32位随机串

cp /opt/secfile/securefile-sgx.service /etc/systemd/system/securefile.service
systemctl daemon-reload
systemctl enable --now securefile
journalctl -u securefile -f
# 看到 Started SecureFileApplication 即成功
curl http://127.0.0.1:8080/api/auth/tee-status
# 应返回 {"enabled":true,"mode":"sgx","algorithm":"AES-128-GCM",...}
```

### 4.5 配置 nginx

```bash
cp /opt/secfile/nginx.conf /etc/nginx/nginx.conf
mkdir -p /usr/share/nginx/html
cp -r /opt/secfile/dist/. /usr/share/nginx/html/
nginx -t && systemctl restart nginx
```

---

## 5. 验证 SecGear 真正生效

1. 浏览器打开 `http://<x86的EIP>:5173`。
2. 页面右上角应显示 **"● SecGear Enclave（SGX 模拟）已启用"**，且"机密计算引擎"卡片显示运行模式、算法 `AES-128-GCM`、密钥保护方式 `cc_enclave_seal_data`。
3. 上传一个文件 → 列表"加密算法"列显示 `AES-128-GCM (SecGear SGX Enclave)`。
4. 在 ECS 上验证每次加解密确实调用了 Enclave CLI：

```bash
# CLI 调用会写 syslog（若配置了 rsyslog），也可直接查看密封密钥
mysql -u secfile -pREPLACE_WITH_DB_PASSWORD -e "SELECT id,username,LEFT(sealed_key,32) AS sealed_prefix,LENGTH(sealed_key) AS len FROM securefile.sys_user;"
# sealed_key 是一长串 hex（密封后的密钥），不是明文
ls -l /data/cipher/      # 只有密文 .bin
```

> 判断"真 Enclave"的三条证据：① `tee-status.enabled=true` 且 `mode=sgx`；② CLI `genkey` 能返回正常密封串；③ 数据库 algorithm 为 SecGear SGX 标签。

> **重要：SGX seal 密钥绑定 enclave 度量（MRENCLAVE）**。每次重新编译/重新签名 enclave（改了 C++ 代码），
> 二进制度量就变化，数据库里旧的 `sealed_key` 会解封失败，上传时报 `ERR_UNSEAL`。这是 SGX 的设计，不是 bug。
> 应对方式二选一：
> 1. **清空用户密钥**（推荐，简单）：`mysql -u root -p -e "UPDATE securefile.sys_user SET sealed_key=NULL;"`，
>    下次上传会自动重新 genkey。注意：旧密钥加密过的文件将无法下载，需重新上传。
> 2. **代码自愈**：`FileService.upload` 已内置逻辑——捕获 `ERR_UNSEAL` 后自动重建密钥并重试一次，
>    无需手动清库。**所以每次改 enclave 后，记得重新打包上传 jar**。
>
> 结论：enclave 编译好后尽量不再改动；若必须改，就重传新 jar（或按上面清库），不要再传旧 jar 配新 enclave。

---

## 6. 本地重新打包（改动了 Java/前端代码后必做）

在 Windows 本地：

```powershell
# 后端
cd D:\Courses\机密计算机\securefile\backend
mvn -q -DskipTests package

# 前端
cd D:\Courses\机密计算机\securefile\frontend
npm run build
```

打包前若 jar 被占用，先停掉本地/java 进程。重新 scp 覆盖 ECS 上的 jar 与 dist，再 `systemctl restart securefile`。

---

## 7. SGX 模拟 vs iTrustee 真机（报告里如何表述）

| 维度          | 本方案（SGX 模拟）         | iTrustee 真机       |
| ----------- | ------------------- | ----------------- |
| Enclave 代码  | 同一套（SecGear 统一 API） | 同一套               |
| seal/unseal | SGX 支持 ✓            | iTrustee 暂不支持密封接口 |
| 硬件信任根       | 软件模拟                | 鲲鹏 TrustZone 硬件   |
| 证书          | 不需要                 | 需华为开发者证书          |
| 适用          | 课程验证 SecGear 开发流程   | 生产级硬件 TEE         |

> 报告中应如实说明：本原型在 x86 上用 SGX 模拟模式验证了 SecGear 的 EDL 接口、codegen、签名、seal 与 Enclave 内加解密的完整链路；硬件级可信隔离需在鲲鹏裸金属 + iTrustee 证书环境下进一步验证。

---

## 8. 常见问题

| 现象                            | 处理                                                                                     |
| ----------------------------- | -------------------------------------------------------------------------------------- |
| `CC_SDK` 为空 / 路径找不到           | `export CC_SDK=<secGear安装根>`，确认其下有 `inc/host_inc/sgx` 与 `tools/sign_tool/sign_tool.sh` |
| `codegen_x86_64: not found`   | `dnf install -y secGear-devel` 未成功，重装并 `which codegen_x86_64`                          |
| `sgx_tcrypto.h: No such file` | `-DSGXSDK` 指向错误，改为 `/opt/intel/sgxsdk`（以实际为准）                                          |
| enclave.signed.so 未生成         | 检查 sign_tool.sh 路径与 openssl 是否安装；看 make 的 POST_BUILD 输出                                |
| `genkey` 输出 `ERR_SEAL`        | SGX 模拟运行环境异常，确认 `libsgx-*` 安装完整、以非 root 限制少的账户试跑                                       |
| tee-status 仍 `enabled:false`  | 后端未用 sgx profile 启动，检查 service 的 `--spring.profiles.active=sgx`                        |
| 上传失败 / 502                    | 确认 `/data/cipher` 可写、nginx 反代到 127.0.0.1:8080、DB_PASSWORD 正确                           |

---

## 9. 官方参考

- SecGear 安装：<https://docs.openeuler.openatom.cn/zh/docs/24.03_LTS_SP4/server/secgear/secgear_installation.html>
- SecGear 开发指南：<https://docs.openeuler.openatom.cn/zh/docs/22.03_LTS/docs/secGear/开发secGear应用程序.html>
- SecGear 源码：<https://gitee.com/openeuler/secGear>
