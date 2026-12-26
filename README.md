# FTP文件传输助手

[![MIT 许可证](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Version](https://img.shields.io/badge/Version-v1.3.0-blue.svg)](pom.xml)
[![Java](https://img.shields.io/badge/Java-8%2B-orange.svg)](https://www.oracle.com/java/)
[![Apache Commons Net](https://img.shields.io/badge/Commons--Net-3.11.1-blue.svg)](https://commons.apache.org/proper/commons-net/)

基于 Java 的 FTP/FTPS 文件传输工具，包含支持多线程并发、RBAC 权限控制与安全防护的服务端，以及支持远程文件管理与预览的客户端。

## 目录

- [功能特性](#功能特性)
- [项目结构](#项目结构)
- [快速开始](#快速开始)
- [配置与安全](#配置与安全)
  - [启用 FTPS (TLS)](#启用-ftps-tls)
  - [用户管理](#用户管理)
- [传输模式与访问控制](#传输模式与访问控制)
- [部署](#部署)
- [故障排查](#故障排查)
- [许可证与参考资料](#许可证与参考资料)

---

## 功能特性

### 服务端

- **并发处理**：基于线程池（`ExecutorService`）处理多客户端并发连接，支持总连接数、单 IP 连接数与超时控制。
- **连接管理**：提供实时连接管理页面，可查看已连接客户端的用户名、IP、端口、协议（FTP/FTPS）、连接时间与最后活动时间，支持手动踢出指定连接及右键/工具栏快捷加入 IP 黑/白名单并立即对现有连接生效。
- **用户认证与 RBAC**：支持 SQLite（默认）和 TXT 文件存储账号，密码以 bcrypt 哈希保存，提供 `BASICO`（只读）、`INTERMEDIO`（读写）、`ADMINISTRADOR`（完全权限）三级权限。
- **FTPS (TLS)**：遵循 RFC 4217，支持显式 FTPS（`AUTH TLS`、`PBSZ 0`、`PROT P`），仅允许 TLS 1.2 和 TLS 1.3。
- **安全防护**：内置登录失败限流、被动模式数据 IP 校验、主动模式开关、符号链接禁止、密码强度校验、上传大小上限、单连接限速及 IP/CIDR 黑白名单（支持单选启用白名单或黑名单，也可同时关闭）。
- **日志与管理**：支持图形化管理站点、账号与实时日志（完整日志写入 `logs/ftp-server.log`）。
- **传输模式**：支持被动模式（默认推荐）和主动模式。
- **支持的 FTP 命令**：`AUTH TLS`、`PBSZ`、`PROT`、`USER`、`PASS`、`SYST`、`FEAT`、`OPTS UTF8`、`NOOP`、`PASV`、`PORT`、`LIST`、`STOR`、`RETR`、`SIZE`、`MDTM`、`DELE`、`MKD`、`RMD`、`RNFR`、`RNTO`、`CWD`、`CDUP`、`PWD`、`QUIT`。

### 客户端

- **多服务端连接**：支持通过 **文件 → 新建连接…** 弹窗同时连接多个 FTP/FTPS 服务器，并在 **文件** 菜单中快速切换；各连接独立维护当前目录、浏览历史、搜索筛选条件与剪贴板，支持在设置中开启启动时自动恢复上次连接的所有服务器。
- **远程文件管理**：支持连接/断开、上传、下载、多选批量下载与删除、新建文件夹、重命名、复制路径、查看属性、排序、当前目录筛选及刷新。
- **只读文件预览**：双击文件可预览文本、代码、Markdown、CSV/TSV、常见图片及 OOXML 文档（`docx`/`xlsx`/`pptx`）；其他文件支持另存到本机或调用系统程序打开（仅限安全白名单格式）。
- **常用快捷键**：`Ctrl+L` 编辑地址、`Alt+←`/`Alt+→`/`Alt+↑` 导航、`Ctrl+F` 筛选、`F5` 刷新、`F2` 重命名、`Delete` 删除、`Ctrl+Shift+N` 新建文件夹。
- **编码与传输**：使用 UTF-8 编码支持中文及特殊字符文件名；自动使用二进制模式传输文件。
- **操作记录**：默认隐藏，勾选 **查看 → 操作记录** 可查看连接、传输、文件修改与错误记录。

### 界面预览

<p align="center">
  <img src="static/images/client.png" alt="客户端界面" width="1080">
</p>

<p align="center">
  <img src="static/images/server.png" alt="服务端管理界面" width="1080">
</p>

<p align="center">
  <img src="static/images/users.png" alt="用户管理界面" width="1080">
</p>

---

## 项目结构

```text
ftp_file_transfer/
├── pom.xml
├── src/FTP/
│   ├── Client/
│   │   ├── ClientGUI.java            # 客户端入口与主界面
│   │   ├── ClientPrefs.java          # 客户端偏好设置
│   │   ├── ClientSettings.java       # 客户端设置窗口
│   │   ├── ClientSetupWizard.java    # 客户端首次启动向导
│   │   ├── NewConnectionDialog.java  # 新建连接弹窗
│   │   ├── ServerLogin.java          # 连接参数与凭据封装
│   │   ├── FileTransfer.java         # 剪切/复制/粘贴任务规划
│   │   ├── FilePreviewWindow.java    # 只读文件预览窗口
│   │   ├── PreviewParsers.java       # 文档/表格/编码解析
│   │   ├── PasswordVault.java        # 本地密码加密保存
│   │   └── RemoteFiles.java          # FTP/FTPS 会话封装
│   ├── Server/
│   │   ├── FtpServer.java            # 服务端入口与监听循环
│   │   ├── ServerGUI.java            # 服务端管理界面
│   │   ├── ServerSetupWizard.java    # 服务端首次启动向导
│   │   ├── SiteSettings.java         # 站点设置窗口
│   │   ├── ServerConfig.java         # 服务端设置与校验
│   │   ├── ConnectionPanel.java      # 在线连接管理页面
│   │   ├── IpRulesDialog.java        # IP 黑白名单设置窗口
│   │   ├── FtpClientHandler.java     # 单连接协议处理器
│   │   ├── ServerFunctions.java      # FTP 命令实现
│   │   ├── FileOperations.java       # 服务端文件复制与移动
│   │   ├── LoginThrottle.java        # 登录失败限流
│   │   ├── UserPanel.java            # 账号管理页面
│   │   ├── UserStore.java            # 用户存储接口
│   │   ├── SqliteUserStore.java      # SQLite 用户存储
│   │   ├── FileUserStore.java        # TXT 用户存储
│   │   ├── User.java / UserInfo.java / UserProfile.java
│   │   ├── PasswordTool.java         # TXT 账号哈希工具
│   │   └── MigrateUsersToDb.java     # TXT → SQLite 迁移工具
│   └── Util/
│       ├── FileLogger.java           # 日志记录与轮转
│       ├── SecurityUtil.java         # 路径/IP/TLS/密码校验
│       ├── TraySupport.java          # 系统托盘支持
│       ├── LinuxSniTray.java         # Linux SNI 托盘适配
│       ├── SvgTrayVector.java        # 托盘矢量图标绘制
│       ├── ShellIcon.java            # 界面图标
│       ├── WinTheme.java / WinUI.java# 共用控件与工具
│       └── Util.java                 # 通用工具
├── lib/                              # 运行时依赖 JAR（commons-net、jbcrypt、sqlite-jdbc、slf4j-api）
├── state/                            # SQLite 用户数据库目录（ftp_users.db）
├── share/                            # 默认共享目录
├── logs/                             # 运行日志目录（ftp-server.log）
├── static/                           # 图标、文档截图与 Linux 托盘脚本
├── LICENSE
└── README.md
```

---

## 快速开始

### 环境要求

- **JDK** 8 或更高版本
- **Maven**（或直接使用 `javac` 配合 `lib/` 中的依赖）

### 构建

在项目根目录 `ftp_file_transfer` 下执行：

```bash
# 推荐：Maven 打包（同时将运行时依赖复制到 lib/）
mvn package
```

如果 `lib/` 中已包含全部依赖，也可以直接用 `javac` 编译到 `bin/`：

```powershell
# Windows (PowerShell)
if (-not (Test-Path bin)) { New-Item -ItemType Directory -Path bin }
javac -d bin -cp "lib\*" -encoding UTF-8 src\FTP\Client\*.java src\FTP\Server\*.java src\FTP\Util\*.java
```

```bash
# Linux / macOS
mkdir -p bin
javac -d bin -cp "lib/*" -encoding UTF-8 src/FTP/Client/*.java src/FTP/Server/*.java src/FTP/Util/*.java
```

### 运行

使用 Maven 打包后的 JAR 运行（保留项目中的 `lib/` 目录）：

```bash
java -jar target/ftp_file_transfer-server.jar
java -jar target/ftp_file_transfer.jar
```

如使用 `javac` 编译，可按类路径启动（Windows 将 `:` 改为 `;`）：

```bash
java -cp "bin:lib/*" FTP.Server.FtpServer
java -cp "bin:lib/*" FTP.Client.ClientGUI
```

### 首次连接

1. 启动服务端后，按向导确认监听地址（默认 `127.0.0.1`）、控制端口（默认 `2121`）、共享目录（默认 `share`）和用户来源（默认 SQLite `state/ftp_users.db`）。
2. 在 **FTP 用户** 页面单击 **添加用户** 创建账号并分配角色。
3. 启动客户端，填写服务器地址 `127.0.0.1`、端口 `2121` 以及刚创建的账号和密码，选择 **被动模式** 后单击 **连接**。

如需修改站点设置，先停止站点，保存修改后再重新启动。停止或关闭站点会断开已连接的客户端。

---

## 配置与安全

所有配置都在首次启动的配置向导和图形界面的设置窗口中完成。修改服务端设置前需先停止站点，再进入 **基本设置**、**连接限制**、**SSL 设置** 或 **安全防护** 页面编辑。

| 设置页面 | 设置项 | 默认值 | 说明 |
| --- | --- | --- | --- |
| 基本设置 | 监听地址 | `127.0.0.1` | 设为 `0.0.0.0` 或指定网卡地址可接收外部连接 |
| 基本设置 | 控制端口 | `2121` | 服务端监听的控制端口 |
| 基本设置 | 共享目录 | `share` | 服务端根目录 |
| 基本设置 | 用户来源 | SQLite（`state/ftp_users.db`） | 可切换为 TXT 用户文件 |
| 基本设置 | 被动端口范围 | `51000-51020` | 勾选“指定被动端口范围”后生效，否则自动分配 |
| 基本设置 | 被动模式公网 IP | 空 | NAT 或云主机环境下对外通告的 IPv4 地址 |
| 连接限制 | 最大连接数 | `50` | 最大并发连接数 |
| 连接限制 | 单 IP 最大连接数 | `5` | `0` 为不限 |
| 连接限制 | 空闲超时（毫秒） | `300000` | 登录后空闲超时时间 |
| 连接限制 | 未登录超时（秒） | `30` | 未完成登录时的超时时间 |
| FTP SSL 设置 | 启用 FTPS | 关闭 | 启用显式 FTPS（`AUTH TLS`） |
| FTP SSL 设置 | 仅允许加密连接（控制通道） | 关闭 | 要求控制连接先完成 `AUTH TLS` |
| FTP SSL 设置 | 要求加密数据通道（`PROT P`） | 开启 | 启用 TLS 时要求数据连接加密 |
| FTP SSL 设置 | TLS 协议版本 | `TLSv1.2,TLSv1.3` | 可选双版本、仅 TLSv1.3 或仅 TLSv1.2 |
| FTP SSL 设置 | 密钥库文件与密码 | 空 | 支持 PKCS12（`.p12`/`.pfx`）和 JKS（`.jks`） |
| 安全防护 | 登录失败限流 | 开启（5 次 / 5 分钟） | 按 IP 和账号限制失败次数并临时锁定 |
| 安全防护 | 被动模式数据 IP 校验 | 开启 | 校验被动数据连接来源 IP 与控制连接一致 |
| 安全防护 | 允许主动模式（`PORT`） | 关闭 | 是否允许主动模式 |
| 安全防护 | 禁止访问符号链接 | 开启 | 防止通过符号链接越权访问 |
| 安全防护 | 密码强度策略 | 开启 | 创建或修改账号时校验密码格式 |
| 安全防护 | 单文件上传上限（MB） | `100` | `0` 为不限 |
| 安全防护 | 单连接限速（KB/s） | `0` | `0` 为不限 |
| 安全防护 | IP 黑白名单 | 关闭 | 支持单选启用白名单或黑名单（IPv4/IPv6 或 CIDR 网段） |

### 启用 FTPS (TLS)

1. **准备密钥库**（PKCS12 或 JKS）。本地测试可用 `keytool` 生成带 SAN 的自签名证书：

   ```bash
   keytool -genkeypair -alias ftp -keyalg RSA -keysize 2048 \
     -storetype PKCS12 -keystore ftp.p12 -validity 365 -storepass changeit \
     -dname "CN=localhost" -ext "SAN=DNS:localhost,IP:127.0.0.1"
   ```

2. **开启服务端 FTPS**：停止站点后打开 **FTP SSL 设置**，勾选 **启用 FTPS**（按需勾选控制通道与数据通道强制加密），选择 `ftp.p12` 并填写密钥库密码，保存后重新启动站点。
3. **客户端连接**：客户端开启了主机名/端点校验。使用自签名证书时，需先将导出的公钥证书导入信任库，并在启动客户端时通过 `-Djavax.net.ssl.trustStore` 与 `-Djavax.net.ssl.trustStorePassword` 指定，然后勾选 **启用 FTPS** 连接。

### 用户管理

- **SQLite（推荐）**：默认路径 `state/ftp_users.db`，不存在时自动创建。在 **FTP 用户** 页面管理账号、角色与启停状态。
- **TXT 文件（向后兼容）**：每行格式为 `username:bcryptHash:PROFILE`（可用角色：`BASICO`、`INTERMEDIO`、`ADMINISTRADOR`）。使用 `PasswordTool` 生成哈希账号：

  ```bash
  # Windows 将 classPath 分隔符 : 改为 ;
  java -cp "bin:lib/*" FTP.Server.PasswordTool adduser <用户名> <密码> ADMINISTRADOR files/users/users.txt
  ```

- **TXT 迁移至 SQLite**：

  ```bash
  java -cp "bin:lib/*" FTP.Server.MigrateUsersToDb files/users/users.txt state/ftp_users.db
  ```

---

## 传输模式与访问控制

### 传输模式

- **被动模式（推荐）**：客户端发送 `PASV`，由服务端开放数据端口供客户端连接，适合 NAT 或防火墙后的客户端。
- **主动模式**：客户端开放本地端口并通过 `PORT` 通知服务端连接，需在服务端 **安全防护** 中勾选 **允许主动模式（PORT）**，且客户端需具备可达地址或端口转发。

### RBAC 权限矩阵

| 命令 | BASICO | INTERMEDIO | ADMINISTRADOR |
| --- | :---: | :---: | :---: |
| `LIST`、`RETR`、`SIZE`、`MDTM`、`CWD`、`CDUP`、`PWD` | ✓ | ✓ | ✓ |
| `STOR`、`DELE` | ✗ | ✓ | ✓ |
| `MKD`、`RMD`、`RNFR`、`RNTO` | ✗ | ✗ | ✓ |

---

## 部署

1. **打包**：执行 `mvn package` 生成 `target/ftp_file_transfer-server.jar` 并更新 `lib/`。
2. **网络设置**：在配置向导或 **基本设置** 中将监听地址设为 `0.0.0.0` 或指定网卡地址；位于 NAT 后时，填写被动模式公网 IP 和被动端口范围。
3. **防火墙**：仅放行控制端口及被动端口范围，例如：

   ```bash
   sudo ufw allow 2121/tcp
   sudo ufw allow 51000:51020/tcp
   ```

4. **安全建议**：公网环境在 **FTP SSL 设置** 中启用 FTPS 并强制控制与数据通道加密，同时在 **安全防护** 中保持限流与符号链接限制开启。
5. **启停**：执行 `java -jar target/ftp_file_transfer-server.jar` 启动；停止前先确认文件传输已结束。

---

## 故障排查

| 问题 | 解决方法 |
| --- | --- |
| `Address already in use` | 控制端口已被占用，在 **基本设置** 中改用空闲端口 |
| `Permission denied`（Linux/macOS） | 使用 `sudo` 绑定低端口，或在 **基本设置** 中使用 `2121` 等非特权端口 |
| `ClassNotFoundException` | 确认 `lib/` 目录完整，且 Windows 使用 `;`、Linux/macOS 使用 `:` 分隔类路径 |
| `Connection refused` | 确认服务端已启动、主机与端口正确，且防火墙已放行 |
| 找不到共享目录 | 在 **基本设置** 中选择已存在的目录 |
| 认证失败 / 用户文件不存在 | 确认 **基本设置** 中的用户来源正确；SQLite 需已添加用户，TXT 需使用 `PasswordTool` 生成 bcrypt 哈希 |
| 无法建立 FTPS 连接 | 确认服务端 **FTP SSL 设置** 已启用 FTPS 且密钥库有效；使用自签名证书时检查客户端信任库与证书 SAN |

---

## 许可证与参考资料

本项目采用 **MIT 许可证**，详情见 [LICENSE](LICENSE)。

- [RFC 959 - File Transfer Protocol](https://tools.ietf.org/html/rfc959)
- [RFC 4217 - Securing FTP with TLS](https://tools.ietf.org/html/rfc4217)
- [Apache Commons Net](https://commons.apache.org/proper/commons-net/)
