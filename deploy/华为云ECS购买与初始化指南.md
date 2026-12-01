# 华为云 ECS 购买与初始化指南（SecVault 机密文件存储项目）

> 适用工程：`D:/Courses/机密计算机/securefile/`
> 更新时间：2026-11-18。云上规格、价格、镜像和可用区经常变化，**最终以华为云控制台实际显示为准**。

---

## 0. 先做一个关键决策：你要的是“网页能跑”还是“真实 TEE”

这一点会直接决定买什么机器，请先确认：

| 路线 | 买什么 | 真实性 | 成本参考 | 适合场景 |
|---|---|---|---|---|
| **A. Web 演示（推荐先做）** | 鲲鹏 ECS **kC2** | 应用层 AES-GCM 加密，**无硬件 TEE** | kc2.large.2（2核4G）约 ¥137.98/月起，按小时计费更便宜 | 课程展示、网页联调、报告配图 |
| **B. 真实 iTrustee / SecGear** | 鲲鹏**裸金属服务器 BMS**（宿主机预置 TrustZone） | 真 TEE，可跑我们的 EDL + Enclave | 鲲鹏裸金属约 ¥10,713/月起（如 ks1ne.4xlarge，128核/512G），且**只支持包年包月** | 有预算、有华为商务支持、必须做真机验证 |
| **C. 云上机密计算（换 SDK）** | ECS **kC2（鲲鹏）或 C7t（x86）**，开启 **QingTian Enclave** | 真 TEE，但**不是 SecGear/iTrustee API** | Enclave 特性本身免费，只付 ECS 费用 | 想云上做机密计算，愿意改造代码 |

**重要事实（来自鲲鹏社区官方 FAQ）**：
> 弹性云服务器无法实现 TA 应用开发，需要购买裸金属服务器，因为 TEE 特性目前只有在宿主机支持 TEE 的环境上才可以使用。

也就是说：**普通 ECS 虚拟机里装 openEuler + SecGear SDK，也跑不了 iTrustee TA**。如果课程只要求“方案 + 可演示网页”，走路线 A 即可；报告里如实写清楚“受云环境限制，真机 TEE 需 BMS”，反而是加分项。

另外，华为云有 **QingTian Enclave**：C7t 与 kC2 实例支持，基于 QingTian 卡硬件可信根，提供隔离环境、远程证明、与 KMS 联动，且**不额外收费**。但它是独立 SDK，与 SecGear 的 EDL/codegen/签名流程不同，不能直接用我们现有的 Enclave C++ 代码。

---

## 1. 购买前准备

1. 注册华为账号并完成**实名认证**（个人账号也可买 ECS）。
2. 账户余额充足或绑定支付方式；按需计费需冻结一部分额度。
3. 提前想好区域（Region）：**ECS 购买后不能换区域、不能换可用区**。就近选择即可，例如你人在华南选“华南-广州”，在西南选“西南-贵阳一”。
4. 确认所选区域有**鲲鹏规格**和 **openEuler aarch64 镜像**：不同可用区上线规格不同，以控制台为准。
5. 建议提前创建**密钥对**（ECS 控制台 → 密钥对 → 创建），Linux 用密钥登录更安全。

---

## 2. 路线 A：购买 ECS 的逐项配置（照着点）

入口：华为云控制台 → **弹性云服务器 ECS** → **购买弹性云服务器** → 切到 **“自定义购买”** 页签。

### 基础配置

| 配置项 | 选择 | 说明 |
|---|---|---|
| 计费模式 | **按需计费**（实验）/ 包年包月（长期） | 实验做完及时释放，最省钱 |
| 区域 | 就近，例如“华南-广州”“华东-上海一” | **购买后不可修改** |
| 可用区 | 随机分配 | 单台机器无差别 |

### 实例

| 配置项 | 选择 |
|---|---|
| CPU 架构 | **鲲鹏（ARM）** |
| 实例类型 | **鲲鹏通用计算增强型 kC2** |
| 规格 | **kc2.large.2（2 vCPU / 4 GiB）**，要编译 JDK+MySQL+Enclave 建议 **kc2.xlarge.2（4 vCPU / 8 GiB）** |
| 参考价 | kc2.small.2（1核2G）约 ¥66.79/月；kc2.large.2（2核4G）约 ¥137.98/月（官网参考价，非最终成交价） |

> 规格命名：k=鲲鹏，C=计算型，2=代次，`.large.2`=2核4G，`.xlarge.2`=4核8G。

### 操作系统

| 配置项 | 选择 |
|---|---|
| 镜像类型 | **公共镜像** |
| 操作系统 | **Linux → openEuler → openEuler 22.03 LTS SPx（aarch64）** |
| 备选 | 若公共镜像没有，用云商店镜像：`openEuler-22.03-LTS-SP2 (aarch64)`（软通动力发布，支持华北-北京四、华东-上海一、华南-广州、西南-贵阳一等） |

**务必选 aarch64/ARM64 版本**，x86 镜像无法在鲲鹏机器上安装。

### 存储与网络

| 配置项 | 选择 |
|---|---|
| 系统盘 | 通用型 SSD，**40 GiB 起步，建议 60~80 GiB**（JDK+Maven+MySQL+编译产物会占空间） |
| 数据盘 | 加一块 **40~100 GiB 通用型 SSD**，挂载到 `/data`，存 MySQL 数据和密文 |
| VPC / 子网 | 默认 `vpc-default` / `subnet-default` 即可 |
| 安全组 | 新建或默认，**按下面规则放行端口** |
| 弹性公网 IP | 勾选“现在购买”，**动态 BGP，按流量计费，带宽 5 Mbit/s**（实验够用） |

### 安全组规则（重要）

| 端口 | 来源 | 用途 |
|---|---|---|
| TCP 22 | **仅你的出口 IP**（如 `你的IP/32`） | SSH 登录，绝不要 `0.0.0.0/0` |
| TCP 5173（或 80/443） | `0.0.0.0/0` | 前端网页访问 |
| TCP 8080 | 不对外开放 | 后端只给 nginx 本机反代 |
| TCP 3306 | 不对外开放 | MySQL 仅内网/本机 |

### 高级配置

| 配置项 | 选择 |
|---|---|
| 云服务器名称 | `secvault-demo` |
| 登录方式 | **密钥对（推荐）**，或密码（需 8 位以上含大小写、数字、符号） |
| 云监控 | 开启详细监控 |
| 确认 | 核对配置 → 提交订单 → 等待实例变为“运行中”，记下**公网 IP** |

---

## 2.1 VPC 与子网详解（单台 ECS 怎么选）

- **VPC** 是区域级的逻辑隔离网络，ECS 必须放在某个 VPC 的**子网**里；一个 VPC 可含多个子网，子网属于某个可用区。
- 默认网段示例：VPC `YOUR_SERVER_IP/16`，子网 `YOUR_SERVER_IP/24`，ECS 私网 IP 形如 `YOUR_SERVER_IP`。
- **不同 VPC 默认不通**；同 VPC 内不同子网默认可内网互通（仍受安全组约束）。
- **路由表**：默认 VPC 已配好 `0.0.0.0/0 → 互联网网关`，子网才能访问公网。用默认 VPC + 默认子网时不用自己配。
- **安全组 vs 网络 ACL**：安全组作用于**实例**、有状态；网络 ACL 作用于**子网**、无状态。单台 ECS 只需配安全组，不必动 ACL。
- **EIP** 绑定 ECS 后相当于 1:1 NAT：访客访问 EIP，流量经安全组过滤后到达 ECS 私网 IP。安全组里看到的“源地址”是**访客的公网 IP**。
- **本项目建议**：直接用系统自动创建的 `vpc-default` + `subnet-default`，不要改网段，只需新建一个自定义安全组。

## 2.2 安全组 FAQ

### Q：预设规则“通用 Web 服务器（Sys-WebServer）”可以用吗？

**可以作为起点，但不建议原样使用。** 华为官方预设的“通用 Web 服务器”入方向规则是：

| 协议端口 | 源地址 | 说明 |
|---|---|---|
| TCP 22 | `0.0.0.0/0` | 所有人都能 SSH |
| TCP 3389 | `0.0.0.0/0` | 所有人都能 RDP（Linux 用不到） |
| TCP 80 | `0.0.0.0/0` | HTTP |
| TCP 443 | `0.0.0.0/0` | HTTPS |
| ICMP 全部 | `0.0.0.0/0` | ping |
| 全部协议 | 当前安全组 | 组内实例互通 |

出方向默认全部放行。对我们的项目有三个问题：

1. **22 端口对全网开放**，会被持续爆破扫描，必须改成只放行你的 IP；
2. **3389 用不到**（Linux），删掉；
3. 我们的前端监听 **5173**（或改成 80），预设里没有 5173，需要手动加。

另外，预设规则**没有**开放 8080 和 3306，这是对的，千万别加。

### Q：TCP 22 的“IPv4 源地址”应该填什么？

填 **你自己电脑当前的出口公网 IP**，不是 ECS 的私网 IP，也不是 ECS 的 EIP。

- 查看方式：本地浏览器搜索“我的 IP”，或在本地终端执行 `curl ifconfig.me` / `curl ipinfo.io/ip`。
- 填写格式：`203.0.113.10/32`（`/32` 表示精确到这一台主机）。
- 若 IP 会变（家庭宽带、手机热点），变化后 SSH 会连不上，需回控制台改这条规则；临时调试可放宽到 `203.0.113.0/24`，**绝不要写 `0.0.0.0/0`**。
- 如果你只用控制台的 **VNC 远程登录 / CloudShell**，可以不加 22 入方向规则，这样更安全。

### 本项目最终推荐安全组规则

| 方向 | 协议端口 | 源/目的地址 | 说明 |
|---|---|---|---|
| 入方向 | TCP 22 | `你的出口IP/32` | SSH 管理，仅你自己 |
| 入方向 | TCP 5173 | `0.0.0.0/0` | 前端网页；若 nginx 改监听 80，则改成 TCP 80 |
| 入方向 | ICMP | `0.0.0.0/0` | 可选，方便 ping 测试 |
| 出方向 | 全部 | `0.0.0.0/0` | 保持默认，安装软件包需要 |

**不要放行**：3389、8080、3306、以及任何“全部端口”。

## 2.3 公网访问怎么配（EIP + 安全组 + nginx）

公网访问要同时满足三件事：**有 EIP、安全组放行端口、系统内服务监听正确地址**。少任何一件都访问不通。

### 第一步：申请并绑定 EIP

购买 ECS 时在“网络”页勾选 **现在购买弹性公网 IP**，或事后到 **控制台 → 网络 → 弹性公网 IP → 创建弹性公网 IP → 绑定到 ECS**：

| 参数 | 实验/演示选择 | 说明 |
|---|---|---|
| 区域 | **必须和 ECS 相同** | 不同区域的 EIP 不能绑定 |
| 线路 | **全动态 BGP** | 默认即可，多线路自动选优 |
| 计费方式 | **按流量计费** | 平时没人访问、偶尔演示，最省；长期稳定对外服务再改按带宽 |
| 带宽大小 | **5 Mbit/s** | 这里是按流量模式下的**峰值上限**，不是固定月租 |
| 名称 | `secvault-eip` | 便于识别 |
| 绑定对象 | 目标 ECS | 绑定后 ECS 详情里能看到公网 IP |

计费提醒：按流量**只对出方向流量收费，入方向免费**；EIP 绑定实例后保有费为 0。**解绑不等于释放**，未绑定的 EIP 仍可能产生费用，不用就释放。

### 第二步：安全组放行（再强调一次）

- `TCP 22`：源 `你的出口IP/32` —— 你 SSH 登录用
- `TCP 5173`：源 `0.0.0.0/0` —— 网页访问用（本工程 nginx 监听 5173）
- `ICMP`：源 `0.0.0.0/0` —— 可选，用来 ping 通不通
- 出方向：全部放行 —— 否则 ECS 连 `dnf` 装包都做不到
- 不要把 8080、3306 加到公网入方向

### 第三步：系统内部监听

- nginx 监听 `0.0.0.0:5173`（`deploy/nginx.conf` 已配好），并把 `/api/` 反代到 `127.0.0.1:8080`
- 后端 Spring Boot 在 **prod 配置中绑定 `127.0.0.1`**（`application-prod.yml` 的 `server.address`），这样 8080 只有本机能访问
- 前端是静态包，由 nginx 直接托管，不需要单独起 Vite 服务

### 第四步：验证

```bash
# 在本地电脑上（不是在 ECS 上）
ping <EIP>                      # 需放行 ICMP
ssh root@<EIP>                  # 需放行 22 且源 IP 正确
curl -I http://<EIP>:5173       # 应返回 200，需放行 5173
```

浏览器打开 `http://<EIP>:5173` 登录、上传文件验证完整链路。

### 关于域名和备案

- 只是课程演示，**直接用 `http://EIP:5173` 即可**，不需要域名。
- 若要用域名：到云解析 DNS 添加 A 记录指向 EIP。在中国大陆，用域名提供 Web 服务（尤其 80/443）通常需要完成 **ICP 备案**，建议在华为云控制台提交；用 IP + 非标准端口做实验则不依赖域名解析。

---

## 3. 购买后：初始化 ECS（按顺序执行）

### 3.1 本地 SSH 登录

```bash
# 密码登录（本项目使用方式）
ssh root@<公网IP>
# 首次连接输入 yes 确认主机指纹，随后提示 password 时输入 root 密码
# 注意：Linux 下输入密码屏幕不显示任何字符，输完直接回车
```

> 若购买时选择了密钥对登录，则改用 `ssh -i ~/mykey.pem root@<公网IP>`。忘记密码可在 ECS 控制台「重置密码」并重启实例。

也可先用控制台的 **VNC 远程登录** 或 **CloudShell**（无需本地客户端）。

### 3.2 环境自检

```bash
uname -m                 # 必须输出 aarch64
cat /etc/os-release      # 应为 openEuler 22.03 LTS SPx
nproc                    # CPU 核数
free -h                  # 内存
df -h                    # 磁盘
cat /etc/yum.repos.d/openEuler.repo | grep baseurl   # 华为云源通常已配好
```

### 3.3 安装依赖

```bash
dnf update -y
dnf install -y gcc gcc-c++ cmake make git openssl-devel \
               java-17-openjdk java-17-openjdk-devel \
               maven mysql-server nginx
java -version && mvn -version && cmake --version
```

> 若遇 GPG 校验问题，实验环境可临时加 `--nogpgcheck`，生产环境不建议长期使用。

### 3.4 初始化 MySQL

```bash
systemctl enable --now mysqld
mysql_secure_installation
# 注意：先用 scp 把本地 sql/init.sql 上传到 /opt/secfile/，再执行下一步
# 正确路径是 /opt/secfile/init.sql，不是 /path/to/...（那是占位示例）
mysql -u root -p < /opt/secfile/init.sql
```

建议在 `application-prod.yml` 中单独配置数据库账号密码，并用环境变量 `DB_PASSWORD` 注入，不要把口令写进代码仓库。

### 3.5 部署项目（路线 A 用 demo 模式）

```bash
# 上传工程到本地目录（scp / git clone 均可）
cd /opt/securefile/backend
mvn -DskipTests package
java -jar target/securefile-1.0.0.jar \
  --spring.profiles.active=demo \
  --server.port=8080

# 前端
cd /opt/securefile/frontend
npm install && npm run build
cp -r dist/* /usr/share/nginx/html/
systemctl enable --now nginx
```

`deploy/nginx.conf` 已配置监听 5173 并将 `/api/` 反代到 127.0.0.1:8080。systemd 服务模板见 `deploy/securefile.service`。

### 3.6 验证

```bash
curl http://127.0.0.1:8080/api/auth/tee-status
# 路线 A 预期：{"enabled":false,"algorithm":"AES-256-GCM"}
```

浏览器访问 `http://<公网IP>:5173`，登录 → 上传 → 列表 → 下载，验证加密流程。

### 3.7 做一次快照

控制台 → 云硬盘/ECS → **创建快照**。环境调好先拍“还原点”，改坏了可以回滚。

---

## 4. 路线 B：真实 iTrustee 需要的额外条件

如果课程必须真机 SecGear，需要确认以下几点：

1. **硬件**：鲲鹏 BMS，宿主机预置 TrustZone 套件（TEE OS、启动密钥、iBMC、BIOS、License）。官方环境要求示例：
   - 服务器 TaiShan 200（2280 等），主板鲲鹏 2280/2280Pro/S920S03/2480Pro
   - iBMC 固件 ≥ 3.01.12.49，BIOS ≥ 1.83，TEE OS 固件 ≥ 1.1.0
   - CPU 鲲鹏 920（7260 / 5250 / 5220）
   - 登录 BMC → `Advanced > TEE Config`，看到 `TEE OEMKEY: Install` 且 `Support TEE` 已使能
   - 普通服务器**无法仅靠升级固件**获得 TrustZone
2. **规格确认**：联系华为云工单/商务，确认所购 BMS 规格是否带 TrustZone 特性（官方 FAQ 明确建议咨询工单）。BMS 只支持包年包月。
3. **TA 开发者证书**：
   - 生成 UUID：`cat /proc/sys/kernel/random/uuid`
   - 按 `manifest.txt` 生成 `configs.xml`
   - 生成私钥与 CSR：
     ```bash
     openssl genrsa -out private_key.pem 4096
     openssl req -new -key private_key.pem -out cert_req_01.csr \
       -subj "/C=CN/O=Huawei/OU=Huawei iTrustee Production/CN=<uuid>_<service_name>"
     ```
   - 将 CSR 与 configs.xml（建议 PGP 加密）发给华为鲲鹏业务负责人，获批后拿到 **TA 开发者证书**和**签名后的 config 二进制**
   - 把私钥和签名 config 放到 `config_cloud.ini` 指定路径，即可编译签名 TA
4. 编译我们的 Enclave（`-DCC_GP=ON`），部署后用 `/api/auth/tee-status` 应看到 `enabled:true`。

---

## 5. 路线 C：QingTian Enclave（备选）

- 支持实例：**C7t（x86，第三代至强 + QingTian 架构）** 与 **kC2（鲲鹏）**。
- 特性免费：只付 ECS 资源费。
- 能力：硬件可信根、内存/CPU 隔离、远程证明 Attestation Document、与 KMS 联动、无持久存储/无交互登录/无外网。
- 限制：**API 与 SecGear 不同**，需要把现有 EDL/Enclave C++ 逻辑移植到 QingTian Enclave SDK；适合作为“云上机密计算”拓展，不适合作为 SecGear 课程作业的替代品。

---

## 6. 成本控制与避坑清单

- 实验阶段用**按需计费**，用完立即释放；长期展示再转包年包月。
- EIP 选**按流量计费**，5 Mbit/s 足够网页演示。
- 22 端口只放行自己的 IP；8080、3306 绝不对公网开放。
- 区域/可用区购买后不可改，先确认规格和镜像在该区域有货。
- 系统盘建议 60 GiB 起，避免 Maven/MySQL/编译产物把盘占满。
- 重要数据放数据盘，定期快照；演示完及时清理无用快照和 EIP。
- 官网价格均为“实例规格参考价”，实际以结算页为准；活动折扣以官网活动页为准。

---

## 7. 官方参考文档

- 自定义购买 ECS：https://support.huaweicloud.com/usermanual-ecs/ecs_03_7002.html
- 自定义购买和使用 Linux ECS：https://support.huaweicloud.com/qs-ecs/ecs_01_0103.html
- 鲲鹏规格清单：https://support.huaweicloud.com/intl/zh-cn/productdesc-ecs/ecs_01_0067.html
- 鲲鹏 kC2 实例说明：https://support.huaweicloud.com/intl/zh-cn/productdesc-ecs/en-us_topic_0178844867.html
- 裸金属服务器 BMS：https://www.huaweicloud.com/product/bms.html
- 机密计算 FAQ（ECS 与 BMS 的区别）：https://www.hikunpeng.com/document/detail/zh/kunpengfaq/productfaq/boostkitfaq/boostkit_faq_0007.html
- iTrustee 环境要求：https://www.hikunpeng.com/document/detail/zh/kunpengboostkithistory/2300/history/kunpengtrustzone_20_0017.html
- TA 开发者证书申请：https://www.hikunpeng.com/document/detail/zh/kunpengboostkithistory/240RC2/confidt/kunpengtrustzone_20_0049.html
- QingTian Enclave：https://www.huaweicloud.com/product/ecs/enclave.html
- openEuler 22.03 LTS SP2 (aarch64) 镜像：https://marketplace.huaweicloud.com/contents/6ac63272-bd7f-4c96-8db4-f228058cb5e3
