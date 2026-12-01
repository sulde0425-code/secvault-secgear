# 华为云 ECS 部署操作手册（SecVault 网页）

适用：你**已经买好 ECS**，系统为 openEuler 22.03 aarch64，EIP 已绑定，安全组已按前面指南放行 22 / 5173。
目标：把 `securefile` 工程跑在云上，浏览器通过 `http://EIP:5173` 访问。

本手册采用 **`mysql-demo` 模式**：真实 MySQL 8 存元数据 + 文件正文 AES-256-GCM 加密后落盘 `/data/cipher`，但**不依赖 iTrustee 证书**（普通 ECS 无法跑 TEE）。页面右上角会显示“演示模式（本地加密）”，这是正常的。

> 如果你后续拿到华为 iTrustee 证书和带 TrustZone 的裸金属服务器，再切换到 `prod` 模式，见 README。

---

## 第 0 步：本地确认（Windows）

在 PowerShell 里确认这几个文件存在：

```powershell
ls D:\Courses\机密计算机\securefile\backend\target\securefile-1.0.0.jar
ls D:\Courses\机密计算机\securefile\frontend\dist\index.html
ls D:\Courses\机密计算机\securefile\sql\init.sql
ls D:\Courses\机密计算机\securefile\deploy\nginx.conf
ls D:\Courses\机密计算机\securefile\deploy\securefile-mysql-demo.service
```

`securefile-1.0.0.jar` 已重新打包，内含 `application-mysql-demo.yml`。

记下这些信息：

- `<EIP>`：ECS 的公网 IP
- `<root 密码>`：ECS 的 root 登录密码（购买时设置的；忘记可在 ECS 控制台选中实例 →「重置密码」，重置后需重启实例生效）
- 数据库密码和 JWT 密钥（自己设，两者都不要太简单）

---

## 第 1 步：登录 ECS（密码登录）

在本地 PowerShell 执行：

```powershell
ssh root@<EIP>
```

首次连接会提示 `Are you sure you want to continue connecting (yes/no)?`，输入 `yes` 回车；随后提示 `root@<EIP>'s password:` 时输入 ECS 的 root 密码。

> 输入密码时屏幕上**不显示任何字符**（连星号都没有），这是正常的，输完直接回车即可。
> 密码被拒或忘记：到华为云 ECS 控制台选中实例 →「重置密码」，重置后重启实例。
> 也可以先用控制台的 **VNC 远程登录** 进去，确认机器是通的。

登录后检查：

```bash
uname -m                 # 必须 aarch64
cat /etc/os-release      # openEuler 22.03
df -h                    # 看磁盘空间
```

---

## 第 2 步：安装依赖（ECS 上执行）

```bash
dnf install -y java-17-openjdk-headless mysql-server nginx
java -version
systemctl enable --now mysqld nginx
```

> 不需要在服务器上装 Maven 或 Node：jar 和前端 `dist` 都在本地构建好再上传。Java 字节码与 CPU 架构无关，x86 上打的 jar 在鲲鹏 aarch64 上可直接运行。

---

## 第 3 步：上传文件（本地 PowerShell 执行，不是在 ECS 上）

先建目录（在 ECS 上）：

```bash
mkdir -p /opt/secfile /data/cipher /usr/share/nginx/html /opt/secfile/dist
```

回到本地 PowerShell 执行（把 `<EIP>` 换成实际值）。密码登录下每条 scp 都会提示输入 root 密码；把 4 个文件合并成一条命令可以少输几次：

```powershell
scp "D:\Courses\机密计算机\securefile\backend\target\securefile-1.0.0.jar" "D:\Courses\机密计算机\securefile\sql\init.sql" "D:\Courses\机密计算机\securefile\deploy\nginx.conf" "D:\Courses\机密计算机\securefile\deploy\securefile-mysql-demo.service" root@<EIP>:/opt/secfile/

scp -r "D:\Courses\机密计算机\securefile\frontend\dist\." root@<EIP>:/opt/secfile/dist/
```

两条命令各输一次密码即可。若路径含中文报编码问题，可先在 PowerShell 里 `cd D:\Courses\机密计算机\securefile`，再用相对路径（如 `scp "backend\target\securefile-1.0.0.jar" ...`）。

---

## 第 4 步：初始化 MySQL（ECS 上执行）

```bash
mysql_secure_installation
mysql -u root -p < /opt/secfile/init.sql
```

创建应用专用账号。**重要：命令中 `REPLACE_WITH_DB_PASSWORD` 是一个可直接使用的示例密码（12 位，含大小写+数字+符号，满足密码策略）；你可以原样使用，也可以改成自己记得住的密码，但绝不能写成中文占位文字。**

```bash
mysql -u root -p -e "CREATE USER IF NOT EXISTS 'secfile'@'localhost' IDENTIFIED BY 'REPLACE_WITH_DB_PASSWORD'; CREATE USER IF NOT EXISTS 'secfile'@'127.0.0.1' IDENTIFIED BY 'REPLACE_WITH_DB_PASSWORD'; GRANT ALL PRIVILEGES ON securefile.* TO 'secfile'@'localhost'; GRANT ALL PRIVILEGES ON securefile.* TO 'secfile'@'127.0.0.1'; FLUSH PRIVILEGES;"
```

> 这里同时创建 `localhost` 和 `127.0.0.1` 两个账号：命令行用 socket 连接会被识别为 `localhost`，而应用的 JDBC 用 `127.0.0.1`，两者都要有账号才能连上。
> 记牢这个密码，第 5 步填 `DB_PASSWORD` 时要用**同一个**。

验证（出现 `Enter password:` 时输入刚才设的密码）：

```bash
mysql -h 127.0.0.1 -u secfile -p -e "SHOW TABLES FROM securefile;"
```

> 一定要加 `-h 127.0.0.1`：不加时 MySQL 走本地 socket、被识别为 `secfile@localhost`，若只建了 `@127.0.0.1` 账号就会报 `ERROR 1045`。上一步两个账号都建了，加不加都能连；加上更稳妥。
> 若仍报 1045，先用 root 确认密码一致性：`mysql -u root -p -e "SELECT user,host FROM mysql.user WHERE user='secfile';"`，再用 `ALTER USER 'secfile'@'localhost' IDENTIFIED BY '你的密码'; ALTER USER 'secfile'@'127.0.0.1' IDENTIFIED BY '你的密码'; FLUSH PRIVILEGES;` 重设。

应看到 `sys_user`、`file_meta`、`audit_log` 三张表。

---

## 第 5 步：配置后端服务（ECS 上执行）

编辑服务文件，改掉三个占位值：

```bash
vi /opt/secfile/securefile-mysql-demo.service
```

需要改：

- `Environment=DB_PASSWORD=change_me` → 你的数据库密码（就是第 4 步设的那个，如 `REPLACE_WITH_DB_PASSWORD`）
- `Environment=JWT_SECRET=please-change-this-jwt-secret-to-a-long-random-value` → 至少 32 位随机字符串
- `Environment=DB_USER=secfile` 一般不用改

然后安装并启动：

```bash
cp /opt/secfile/securefile-mysql-demo.service /etc/systemd/system/securefile.service
systemctl daemon-reload
systemctl enable --now securefile
systemctl status securefile
```

看实时日志：

```bash
journalctl -u securefile -f
```

看到 `Started SecureFileApplication` 就说明后端起来了。
本机自检：

```bash
curl http://127.0.0.1:8080/api/auth/tee-status
```

预期：`{"code":0,"message":"success","data":{"enabled":false,"algorithm":"AES-256-GCM"}}`

---

## 第 6 步：配置 nginx（ECS 上执行）

```bash
cp /opt/secfile/nginx.conf /etc/nginx/nginx.conf
mkdir -p /usr/share/nginx/html
cp -r /opt/secfile/dist/. /usr/share/nginx/html/
nginx -t
systemctl restart nginx
systemctl enable nginx
```

`nginx.conf` 已配置：监听 **5173**，根目录 `/usr/share/nginx/html`，`/api/` 反代到 `127.0.0.1:8080`，并支持 Vue history 路由回退。

本机自检：

```bash
curl -I http://127.0.0.1:5173
```

应返回 `HTTP/1.1 200 OK`。

---

## 第 7 步：从你的电脑验证公网访问

PowerShell 执行：

```powershell
ping <EIP>
curl.exe -I http://<EIP>:5173
ssh root@<EIP>
```

浏览器打开：

```
http://<EIP>:5173
```

用演示账号登录：`demo` / `123456`（首次启动时程序会自动创建）。然后：

1. 上传任意文件 → 列表里“加密算法”列显示 `AES-256-GCM (Demo)`
2. 下载解密 → 内容与原文件一致
3. 看审计日志有 UPLOAD / DOWNLOAD 记录
4. 在 ECS 上看数据库和密文：

```bash
mysql -u secfile -p -e "SELECT id,original_name,algorithm,cipher_name FROM securefile.file_meta;"
ls -l /data/cipher/
head -c 64 /data/cipher/*.bin
```

`.bin` 里应是随机字节，搜不到明文。

---

## 第 8 步：常见问题排查

| 现象 | 原因与处理 |
|---|---|
| 浏览器打不开 `EIP:5173` | 检查安全组入方向是否有 TCP 5173；EIP 是否绑定到该 ECS；`systemctl status nginx` |
| SSH 超时 / 密码被拒 | 安全组 22 的源地址是否是你**当前**出口 IP（家庭宽带 IP 会变）；密码错可在控制台「重置密码」后重启；`ssh -v` 看卡在哪 |
| 页面开了但登录/上传报网络错误 | 后端没起来：`systemctl status securefile`、`journalctl -u securefile -n 50` |
| 接口返回 502 | nginx 反代目标不通：确认后端在 `127.0.0.1:8080`（`ss -lntp \| grep 8080`） |
| 404（刷新页面时） | nginx 的 `try_files ... /index.html` 已配置；确认用的是我们提供的 nginx.conf |
| 上传失败 | `/data/cipher` 是否可写；`client_max_body_size 100m` 是否生效；MySQL 账号密码是否正确 |
| `Communications link failure` | mysqld 没启动，或 `secfile@127.0.0.1` 账号没建/密码不对 |
| root 登录报 1045 | 用的是 `mysql_secure_installation` 里设的 **root 密码**（强度 50 那次），不是给 `secfile` 账号设的密码；两者别混。若确实忘记，见下方「重置 root 密码」 |
| 账号建好了但 secfile 仍报 1045 | 先把密码写在命令行里直连测试：`mysql -h 127.0.0.1 -u secfile -pREPLACE_WITH_DB_PASSWORD -e "SHOW TABLES FROM securefile;"`（`-p` 后紧跟密码、无空格）。能成功说明账号没问题，是交互输入时输错了——最常见是**中文输入法把 `@` 输成全角 `＠`**，或输成了早期手册里的旧示例密码 `Dbpw@2026`。当前服务器真实密码以 `grep '^Environment=DB_PASSWORD' /etc/systemd/system/securefile*.service` 为准。切到英文输入法重试 |
| `tee-status` 显示 false | **正常**，普通 ECS 无 TEE；只有带 TrustZone 的裸金属 + 证书才是 true |
| 8080 被外部访问到 | 不该发生：prod/mysql-demo 都绑定了 `127.0.0.1`，检查安全组没开 8080 |
| `journalctl` 出现 `MainMethodRunner.run` / `Class.forName` / `findClass` 堆栈，服务 exit-code | 后端 jar 加载主类失败，按下方「jar 启动失败诊断」排查 |

### jar 启动失败诊断（`MainMethodRunner` / `Class.forName` 堆栈）

先抓真正的报错类型（你看到的堆栈只是尾部，根因在开头）：

```bash
journalctl -u securefile -n 120 --no-pager | grep -iE "Error|Exception|Caused by" | head -20
```

按报错类型对号入座：

- **`UnsupportedClassVersionError`（class file version 55 ... only recognizes up to 52）**：服务器 Java 只有 8（认到 52），本工程 class 是 Java 11（55），必须换成 11 或更高。按下面「升级 Java 并切换默认版本」操作。

### 升级 Java 并切换默认版本（UnsupportedClassVersionError 专用）

```bash
# 1. 确认当前版本（多半是 1.8.x）
java -version

# 2. 安装 Java 17
dnf install -y java-17-openjdk-headless

# 3. 查看已安装的 java，找到 17 的安装路径
alternatives --list java
ls -d /usr/lib/jvm/java-17*

# 4. 把默认 java 切到 17（config 会列出编号，选 java-17 那个）
alternatives --config java
```

`alternatives --config java` 会显示类似：

```
* 1. /usr/lib/jvm/java-1.8.0-openjdk.../bin/java
  2. /usr/lib/jvm/java-17-openjdk.../bin/java
```

输入 `2`（java-17 对应的编号）回车。若无 `alternatives` 命令，用 `update-alternatives --config java`。

验证并重启：

```bash
java -version     # 必须显示 17.x.x
systemctl restart securefile
journalctl -u securefile -f
```

> 若 `alternatives` 切换后 `java -version` 仍是 8，可绕过它：编辑 `/etc/systemd/system/securefile.service`，把 `ExecStart=/usr/bin/java` 改成 Java 17 的绝对路径（如 `/usr/lib/jvm/java-17-openjdk/bin/java`，以第 3 步 `ls` 结果为准），保存后 `systemctl daemon-reload && systemctl restart securefile`。看到 `Started SecureFileApplication` 即成功。
- **`ClassNotFoundException: com.example.securefile.SecureFileApplication`** 或 **jar 损坏**：多半是 scp 上传时中文路径导致文件不完整。在本地 PowerShell 重新上传并校验：

```powershell
scp "D:\Courses\机密计算机\securefile\backend\target\securefile-1.0.0.jar" root@<EIP>:/opt/secfile/
```

在 ECS 上校验 jar 完整性（应输出 `OK`）：

```bash
unzip -t /opt/secfile/securefile-1.0.0.jar | tail -1
```

修好后重启：`systemctl restart securefile && journalctl -u securefile -f`，看到 `Started SecureFileApplication` 即成功。

---

### 重置 root 密码（忘记 root 密码时用）

在 ECS 上按顺序执行：

```bash
# 1. 停库
systemctl stop mysqld

# 2. 跳过授权表启动（此时无需密码即可登录）
mysqld --user=mysql --skip-grant-tables --skip-networking &

# 3. 无密码登录，重设 root（把 NewRoot@2026 换成你的新密码）
mysql -u root
```

在出现的 `mysql>` 提示符里执行：

```sql
FLUSH PRIVILEGES;
ALTER USER 'root'@'localhost' IDENTIFIED BY 'NewRoot@2026';
FLUSH PRIVILEGES;
EXIT;
```

```bash
# 4. 关掉跳过授权表的进程，正常启动
pkill -f 'mysqld --user=mysql --skip-grant-tables'
systemctl start mysqld

# 5. 验证（输入新密码）
mysql -u root -p -e "SELECT 1;"
```

> 注意：新 root 密码要满足密码策略（≥8 位、含数字和符号），且与后面不涉及——应用的 `DB_PASSWORD` 用的是 `secfile` 账号密码，两者相互独立。

---

## 第 9 步：日常运维

```bash
# 重启后端
systemctl restart securefile

# 看日志
journalctl -u securefile -n 100

# 更新程序：本地重新 mvn package 后 scp 覆盖 jar，再重启
# 备份数据库
mysqldump -u root -p securefile > /opt/secfile/backup_$(date +%F).sql

# 密文文件也要备份
tar czf /opt/secfile/cipher_$(date +%F).tar.gz /data/cipher
```

省钱提示：实验做完不用时，先在 ECS 控制台**关机**（不是释放），EIP 解绑后如果不再使用要**释放**，否则可能继续计费。

---

## 安全提醒

1. 演示账号 `demo/123456` 只用于课程展示；正式使用请注册新账号并停用/改密。
2. `JWT_SECRET` 必须改成至少 32 位随机字符串，否则令牌可被伪造。
3. 安全组绝不放行 3306、8080 或“全部端口”。
4. 当前模式是应用层加密，不是硬件 TEE；报告里要如实说明。
