# SecVault · 基于 SecGear 的机密文件存储系统

一个可运行的 Web 应用原型：Vue 3 前端 + Spring Boot/MyBatis/MySQL 后端 + SecGear 可信执行环境。
文件在 Enclave 内用 AES-256-GCM 加密，密钥由 `cc_enclave_seal_data` 硬件密封，磁盘只保存密文。

---

## 一、四种运行模式

| 模式 | 数据库 | 加解密 | 用途 |
|---|---|---|---|
| **demo**（默认） | H2 内存库 | Java JCE AES-GCM 模拟 | 在没有 TEE 的普通电脑上体验完整网页流程 |
| **mysql-demo** | MySQL 8 | Java JCE AES-GCM 模拟 | 华为云普通 ECS 上跑完整网页 + 真实数据库，无需 TEE 证书 |
| **sgx** | MySQL 8 | 真实 SecGear Enclave（SGX 模拟） | **x86 + openEuler 上真跑 Enclave**，无需真机/证书，课程推荐 |
| **prod** | MySQL 8 | 真实 SecGear Enclave（AES-256） | 部署到 openEuler + iTrustee/SGX 硬件 |

切换方式：修改 `backend/src/main/resources/application.yml` 的 `spring.profiles.active`，
或启动时加参数 `--spring.profiles.active=sgx`。

> **想真正跑起 SecGear 功能？** 看 **`deploy/x86_SGX部署指南.md`**：在一台 x86 openEuler 上用 SGX 模拟模式编译并运行 Enclave，加解密与密钥密封全部在 TEE 内完成，页面显示"SecGear Enclave（SGX 模拟）已启用"。
> **已在华为云买好鲲鹏 ECS？** 看 **`deploy/ECS部署操作手册.md`**（mysql-demo 模式，无需 TEE 证书）。
> 购买参数与安全组配置见 `deploy/华为云ECS购买与初始化指南.md`。

---

## 二、本地演示模式启动（Windows / 任意 JDK 17 机器）

### 1. 启动后端
```bash
cd backend
mvn spring-boot:run
```
默认端口 `8080`。演示账号：`demo` / `123456`（也可自行注册）。

### 2. 启动前端
```bash
cd frontend
npm install
npm run dev
```
浏览器打开 `http://localhost:5173`。

### 3. 功能验证
登录 → 上传任意文件 → 查看文件列表（算法列显示 Demo 标识）→ 下载解密 → 对比 SHA-256 → 查看审计日志。

> 演示模式下密钥与密文都在普通进程内处理，**仅用于功能演示，不具备 TEE 安全性**。

---

## 三、生产模式部署（华为云 openEuler + 鲲鹏 iTrustee）

### 前置条件（重要）
1. 华为云 **鲲鹏 ARM ECS**，镜像选 **openEuler 22.03 LTS SPx**（aarch64）。
2. 向华为业务负责人申请 **iTrustee 开发者证书**：`manifest.txt`、`config_cloud.ini`、`rsa_public_key_cloud.pem`。
   - 没有证书只能跑 SGX 模拟或 demo 模式，无法做 iTrustee 真机签名。
3. ECS 安全组放行 `5173`（或 80/443）、`8080`（仅内网）、`3306`（仅内网）。

### 步骤 1：安装依赖
```bash
# 系统工具
dnf install -y gcc gcc-c++ cmake make git openssl-devel

# Java 17 与 Maven
dnf install -y java-17-openjdk java-17-openjdk-devel maven

# MySQL 8
dnf install -y mysql-server
systemctl enable --now mysqld
mysql_secure_installation
```

### 步骤 2：安装 SecGear SDK
按 openEuler 官方文档安装 secGear 与 iTrustee SDK，并配置环境变量：
```bash
export CC_SDK=/usr/secgear
export iTrusteeSDK=/usr/itrustee
export LOCAL_ROOT_PATH=$CC_SDK
```
验证：`which codegen_arm64`、`which sign_tool.sh` 均应有输出。

### 步骤 3：初始化数据库
```bash
mysql -u root -p < sql/init.sql
```
修改 `application-prod.yml` 中的数据库账号密码（或设置环境变量 `DB_PASSWORD`）。

### 步骤 4：编译并签名 Enclave
```bash
cd enclave
mkdir -p build && cd build
cmake -DCC_GP=ON -DCMAKE_INSTALL_PREFIX=/usr ..
make -j4
make install
```
产物：
- `enclave/<uuid>.sec` —— 签名后的 TEE 镜像，安装到 `/data/`
- `host/secgear_filecli` —— CLI 程序，安装到 `/vendor/bin/`

> `config_cloud.ini` 与 `rsa_public_key_cloud.pem` 需换成华为签发的真实文件。
> 若用 x86 + SGX：改用 `cmake -DCC_SGX=ON ..`（调试可用 `-DCC_SIM=ON`），产物为 `enclave.signed.so`。

### 步骤 5：启动后端
```bash
cd backend
mvn -DskipTests package
java -jar target/securefile-1.0.0.jar --spring.profiles.active=prod \
  --secgear.executable=/vendor/bin/secgear_filecli \
  --app.storage-dir=/data/cipher
```
建议用 systemd 托管（见 `deploy/securefile.service`）。

### 步骤 6：部署前端静态包
```bash
cd frontend && npm run build
# 将 dist/ 内容复制到 nginx 的 html 目录
cp -r dist/* /usr/share/nginx/html/
```
`nginx.conf` 参考 `deploy/nginx.conf`（监听 5173，`/api/` 反代到 127.0.0.1:8080）。
```bash
systemctl enable --now nginx
```

### 步骤 7：验证 TEE 生效
登录后页面右上角应显示 **“SecGear Enclave 已启用”**；上传文件后查看数据库 `file_meta.algorithm` 字段应为 `AES-256-GCM (SecGear Enclave)`。

---

## 四、如何查看加密状态

“加密状态”分三层看：**界面状态 → 数据库元数据 → 磁盘密文**。

### 方法 1：网页界面（最直接）
登录后进入「我的加密文件」：
- 右上角标签：`● SecGear Enclave 已启用`（prod）或 `● 演示模式（本地加密）`（demo）；
- 统计卡片「加密状态」：`全部已加密`；
- 文件列表「加密算法」列：`AES-256-GCM (SecGear Enclave)` 或 `AES-256-GCM (Demo)`。

状态来自登录接口返回的 `enclaveEnabled`，由当前生效的 `EnclaveCrypto` 实现决定（即 `application.yml` 的 profile / `secgear.mode`），不是写死的展示文案。

### 方法 2：状态接口（无需登录）
```bash
curl http://127.0.0.1:8080/api/auth/tee-status
curl http://127.0.0.1:8080/api/audit/tee-status
# 本机若占用 8080，换成实际端口，例如 18080
```
返回示例：`{"code":200,"data":{"enabled":true,"algorithm":"AES-256-GCM"}}`。
`enabled=true` 表示正在使用真实 SecGear Enclave，`false` 表示 demo 模式。

### 方法 3：查数据库元数据（prod / MySQL）
```sql
-- 每个文件的加密状态：algorithm 字段是核心标识
SELECT id, original_name, cipher_name, algorithm, iv, tag, sha256, storage_path
FROM file_meta ORDER BY id DESC;

-- 用户密钥是否已被密封（sealed_key 为密文，不是明文密钥）
SELECT id, username, LEFT(sealed_key, 24) AS sealed_key_prefix, LENGTH(sealed_key) AS key_len
FROM sys_user;

-- 加解密相关操作审计
SELECT created_at, username, operation, detail FROM audit_log
WHERE operation IN ('UPLOAD','DOWNLOAD','DELETE') ORDER BY id DESC LIMIT 20;
```
判断标准：`algorithm = 'AES-256-GCM (SecGear Enclave)'` 且 `sealed_key` 为长十六进制串（非明文），说明密钥已由 Enclave 密封。
> **注意**：demo 模式用的是 H2 **内存库**（`jdbc:h2:mem:securefile`），重启即清空，无法用 mysql 客户端连接；要看真实数据库记录须切到 prod 并初始化 MySQL。

### 方法 4：看磁盘上是否只有密文
```bash
# demo 在 backend/data/cipher/，prod 在 /data/cipher/
ls -l backend/data/cipher/
xxd -l 64 backend/data/cipher/*.bin      # 应为随机字节，看不到原文
strings backend/data/cipher/*.bin | head  # 不应出现明文字样
```
数据库里只保存 IV、GCM tag、SHA-256、算法名和密文文件名，**不保存文件正文和明文密钥**。

> 补充：这里说的是**应用层文件加密**。MySQL 自身的透明数据加密（TDE/keyring）并未配置，也不需要——因为库里本来就没有明文正文。

---

## 五、目录结构

```
securefile/
├── frontend/          Vue 3 + Vite 前端（登录/注册、文件管理、审计日志）
├── backend/           Spring Boot 2.7 + MyBatis 后端
│   └── src/main/java/com/example/securefile/
│       ├── secgear/     EnclaveCrypto 抽象 + demo/prod 两套实现 + CLI 客户端
│       ├── service/     认证、文件加解密、审计
│       ├── controller/  REST 接口
│       └── mapper/      MyBatis 映射
├── enclave/           SecGear 工程（EDL + Enclave C++ + host CLI + 双平台 CMake）
├── sql/               MySQL 初始化脚本
└── deploy/            nginx 配置、systemd 服务、部署步骤
```

## 六、安全设计要点

- **密钥不出 TEE**：数据密钥在 Enclave 内由 `cc_enclave_generate_random` 生成，经 `cc_enclave_seal_data` 密封后才写入数据库 `sys_user.sealed_key`；REE 侧永远拿不到明文密钥。
- **认证加密**：AES-256-GCM 同时保证机密性与完整性，IV 与 tag 存入元数据表，下载时校验 `sha256` 防篡改。
- **最小暴露**：磁盘 `/data/cipher` 只有密文；文件名、大小等元数据可入普通数据库。
- **审计留痕**：上传/下载/删除/登录写入 `audit_log`。
- **注意**：demo 模式没有任何 TEE 保护，正式环境务必切到 prod 并配置真实 iTrustee 证书。
