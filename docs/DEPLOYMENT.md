# 栖遇民宿预订系统部署手册

适用版本为后端 1.0、代码基线 9cb1ce2。本文面向项目开发者、毕业设计演示人员和服务器维护人员。

## 01 选择部署方式

| 使用场景 | 阅读顺序 | 完成标志 |
| --- | --- | --- |
| 在原电脑继续演示 | 02 → 10 → 11 | 两端登录并完成一笔订单 |
| 在新电脑搭建开发环境 | 03 → 04 → 05 → 10 → 11 | 构建通过，数据库可持久化 |
| 在 Linux 单机部署 | 03 → 04 → 06 至 11 | HTTPS、服务重启及真机验收通过 |
| 运维、恢复和升级 | 12 至 15 | 备份可恢复，旧版本可回退 |

### 请求和数据流

管理后台与浏览器住客预览共用一个站点。开发时 Vite 在 5173 端口提供页面并转发请求。服务器由 Nginx 在 443 端口接收 HTTPS 请求。微信小程序直接访问同一站点的域名。

```text
Vue 管理后台     /#/login      ┐
浏览器住客预览   /guest.html   ├─ Vite 或 Nginx
微信原生小程序                 ┘       │
                         /api/ 和 /uploads/
                                       ↓
                     Spring Boot  127.0.0.1:18080
                         ├─ MySQL 8
                         └─ 工作目录/public/uploads/
```

### 验证范围

本机已验证 Windows、Java 17、MySQL 8.4、浏览器双端和微信模板编译。Linux 示例采用 Ubuntu 24.04、systemd、Nginx 和本机 MySQL。Linux 配置、域名证书、微信正式登录和真机体验需在目标环境验收。

**上线边界**　支付、退款和分销是模拟业务。短信验证码仅在演示模式下提供。当前版本适合教学和受控试运行，不应直接收集真实交易或敏感身份数据。

## 02 原电脑快速启动

项目根目录为 `D:\codex\论文3`。先在 PowerShell 7 中检查服务。已正常运行的进程无需重复启动。每个持续运行的命令使用独立终端。

```powershell
Set-Location 'D:\codex\论文3'
Get-NetTCPConnection -State Listen -LocalPort 3308,18080,5173 `
  -ErrorAction SilentlyContinue | Select-Object LocalPort,OwningProcess
Invoke-RestMethod 'http://localhost:5173/api/health'
```

如果返回 code 200、database 1，再打开后台和住客页确认页面能加载。若缺少服务，按下列顺序启动。

### 终端一 · MySQL

```powershell
$base = "$env:LOCALAPPDATA\QiyuMysqlLocal"
& "$base/bin/mysqld.exe" --no-defaults "--basedir=$base" `
  "--datadir=$base/data" --port=3308 --bind-address=127.0.0.1 `
  --mysqlx=0 --console
```

等待 ready for connections。此目录是指向本项目 .local 下 MySQL 安装目录的联接。若联接失效，先确认数据实际位置，切勿对已有数据目录重复初始化。

### 终端二 · Java 服务

```powershell
Set-Location 'D:\codex\论文3'
.\run-api.ps1
```

脚本读取 .local/runtime.env 中的应用配置并进入 homestay-server。若 JAR 缺失，先执行第 04 节的打包命令。看到 Started Application 后继续。

### 终端三 · 网站

```powershell
Set-Location 'D:\codex\论文3\homestay-admin'
npm.cmd run dev
```

打开 [管理后台](http://localhost:5173/#/login) 和 [住客预览](http://localhost:5173/guest.html)。停止前台服务时先退出 Vite 和 Java，再正常关闭 MySQL。保留 .local、上传目录和未提交的配置文件。

## 03 新环境准备与源码检查

### 取得完整版本

优先使用本机包含后端的完整工程或交付包。编写时本地 main 含后端提交 9cb1ce2，远端 main 尚未同步该提交。只取得前端版本时先补齐源码，不能靠安装依赖生成后端。

```powershell
git log -1 --oneline
Test-Path homestay-server/pom.xml
Test-Path homestay-admin/package-lock.json
Test-Path homestay-miniprogram/app.json
```

三项均应为 True。若要从本机传输已提交代码，可在仓库根目录执行下列命令。归档不含本机数据库、上传文件、密钥、依赖或编译产物。

```powershell
git archive --format=zip --output=../homestay-source.zip HEAD
Get-FileHash ../homestay-source.zip -Algorithm SHA256
```

### 环境要求

| 组件 | 建议版本 | 检查命令 |
| --- | --- | --- |
| JDK / Maven | 17 / 3.9.x | java -version、mvn -v |
| MySQL | 8.x，本机为 8.4 | mysql --version |
| Node.js / npm | Node 22.12+，本机为 26.x | node -v、npm -v |
| 微信开发者工具 | 原生小程序项目 | 导入 app.json 所在目录 |
| Linux 运行时 | JRE 17、MySQL 8、Nginx | 第 06 节安装 |

### 构建前确认

Maven 显示的 Java 主版本应为 17。首次构建需要访问 Maven 仓库及 npm registry。使用现有 package-lock.json 执行 npm ci，保留开发依赖。浏览器预览会调用微信模板编译器，建议在已验证的 Windows 环境完成构建后只上传产物。

三个工程必须保留同级目录结构。Vite 构建时读取 ../homestay-miniprogram 下的页面、样式和 model.js。修改小程序源文件后重启 Vite 或重新构建站点。

## 04 构建与测试

以下命令在完整源码根目录的 PowerShell 7 中执行。新电脑先安装第 03 节工具。本机可直接使用项目内的便携 JDK 和 Maven。打包前停止占用目标 JAR 的 Java 进程。

### 生成后端 JAR

```powershell
if (Test-Path .local/jdk17*) {
  $env:JAVA_HOME = (Resolve-Path .local/jdk17*).Path
  $m = (Resolve-Path .local/apache-maven-*/bin/mvn.cmd).Path
} else {
  $m = 'mvn.cmd'
}
& $m -B -ntp -f homestay-server/pom.xml clean package
if ($LASTEXITCODE) { throw 'Maven build failed' }
Get-FileHash homestay-server/target/homestay-1.0.jar
```

成功时出现 BUILD SUCCESS。可执行文件为 homestay-1.0.jar。不要发布 .jar.original。默认测试使用 H2。要复测 MySQL，提前设置 TEST_DB_URL、TEST_DB_USER、TEST_DB_PASSWORD，指向独立空库并授予建表及读写权限，测试会写入样例数据。

### 生成网站与交付包

```powershell
Push-Location homestay-admin
npm.cmd ci
if ($LASTEXITCODE) { throw 'npm ci failed' }
npm.cmd test
if ($LASTEXITCODE) { throw 'Template tests failed' }
npm.cmd run build
if ($LASTEXITCODE) { throw 'Vite build failed' }
tar -czf ../web.tar.gz -C dist .
Pop-Location
Get-FileHash web.tar.gz
```

确认 dist 内有 index.html、guest.html、assets。测试应列出 21 个页面。Windows 的 tar 从 dist 内部打包，解压后首页应直接位于站点根目录。保存两份 SHA-256 值，上传后核对。

**远程网页预览**　构建前将发布副本 homestay-miniprogram/app.js 中的 server 改为网站的 HTTPS 源地址。网页请求适配器会替换本机 API 地址，但上传图片仍会拼接 server。若保留 localhost，其他电脑可能无法查看新上传的图片。

**交付清单**　Linux 主机只需网站压缩包和可执行 JAR。微信开发者工具另需完整 homestay-miniprogram 目录。数据库迁移按第 12 节单独处理。

## 05 新 Windows 电脑配置

### 创建空库和专用账号

以下示例假定已安装 MySQL 8，端口 3306。在管理员 MySQL 会话中执行。将密码占位符换成随机强密码，应用使用同一密码。若已有同名库，先确认用途再决定是否复用。

```sql
CREATE DATABASE homestay CHARACTER SET utf8mb4;
CREATE USER 'homestay'@'127.0.0.1'
  IDENTIFIED BY 'REPLACE_WITH_RANDOM_PASSWORD';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE
  ON homestay.* TO 'homestay'@'127.0.0.1';
```

### 配置应用并启动

在新电脑项目根目录执行。下例启用本地演示库，密钥仅在当前 PowerShell 会话生效。长期运行应将密钥保存到受保护的配置中，重启时复用。避免在命令行历史中输入明文密码。

```powershell
$env:DB_URL='jdbc:mysql://127.0.0.1:3306/homestay?serverTimezone=Asia/Shanghai&characterEncoding=UTF-8'
$env:DB_USER='homestay'
$env:DB_PASSWORD=Read-Host 'DB password' -MaskInput
$env:JWT_SECRET=[Convert]::ToHexString(
  [Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
$env:DEMO_MODE='true'
$env:PORT='18080'
.\run-api.ps1
```

另开终端进入 homestay-admin，执行 npm.cmd run dev。第 04 节已安装依赖，无需重复 npm ci。若运行环境是较旧的 PowerShell 7，请升级至 7.4 或使用密码管理器生成 64 位随机十六进制字符串。

### 首次启动的判断

Spring Boot 启动时运行 schema.sql。演示模式仅在 hs_users 为空时导入 seed.json。已有用户时不会重置密码或重灌示例。若启用非演示模式，先按第 07 节提供 ADMIN_PASSWORD。旧 .demo.json 不会自动导入。

## 06 Linux 单机准备

采用在 Windows 构建、Linux 运行的方式。示例假设新 Ubuntu 24.04 主机、单实例、已分配域名和有效 TLS 证书。以下 Linux 命令在管理员维护终端执行，先用 sudo -i 进入 root 会话。应用使用独立低权限账号。

### 安装服务与建立目录

```bash
apt-get update
apt-get install -y openjdk-17-jre-headless mysql-server nginx curl openssl
systemctl enable --now mysql
java -version
mysql --version
id qiyu || useradd --system --home-dir /srv/qiyu \
  --shell /usr/sbin/nologin qiyu
install -d -m 755 /srv/qiyu /srv/qiyu/releases
install -d -o qiyu -g qiyu -m 750 /srv/qiyu/public/uploads
install -d -m 700 /etc/qiyu /var/backups/qiyu /root/qiyu-incoming
```

使用 mysql 管理员会话执行第 05 节中的建库、建账号和授权 SQL。主机和端口应与 DB_URL 一致。用下列命令验证 TCP 连接，手动输入应用数据库密码。

```bash
mysql -h 127.0.0.1 -P 3306 -u homestay -p homestay -e 'SELECT 1'
```

### 安装首个版本

经受控文件传输将第 04 节的两个产物放入 /root/qiyu-incoming。以下使用 v1 作为首次版本号。比对校验值后再解压，仅使用可信构建产物。

```bash
cd /root/qiyu-incoming
sha256sum homestay-1.0.jar web.tar.gz
R=/srv/qiyu/releases/v1
mkdir "$R" && mkdir "$R/web"
install -m 644 homestay-1.0.jar "$R/app.jar"
tar -xzf web.tar.gz -C "$R/web" --no-same-owner
chmod -R a+rX "$R/web"
test -s "$R/web/index.html" && ln -s "$R" /srv/qiyu/current
```

服务监听地址保持 127.0.0.1。公网仅开放 HTTPS、必要的 HTTP 跳转或证书验证，以及受限来源的运维端口。MySQL、Java、Vite 不直接暴露。

## 07 环境配置和首次初始化

Linux 下用 root 创建 /etc/qiyu/app.env，权限 600。首次创建使用 umask 077 和 touch，已有配置先备份。不要把本机 runtime.env 直接复制到服务器。

```bash
(umask 077; touch /etc/qiyu/app.env)
chmod 600 /etc/qiyu/app.env
openssl rand -hex 32
```

将生成的随机值用于 JWT_SECRET。使用管理员编辑器逐行写入下列配置，替换全部占位符。以下是 systemd 环境文件格式，不需要 export，也不应把它作为 Shell 脚本执行。

```ini
PORT=18080
DB_URL="jdbc:mysql://127.0.0.1:3306/homestay?serverTimezone=Asia/Shanghai&characterEncoding=UTF-8"
DB_USER=homestay
DB_PASSWORD=REPLACE_DB_PASSWORD
JWT_SECRET=REPLACE_RANDOM_64_HEX
DEMO_MODE=false
ADMIN_PASSWORD=REPLACE_INITIAL_ADMIN_PASSWORD
WX_APP_ID=
WX_APP_SECRET=
TZ=Asia/Shanghai
```

| 配置项 | 代码行为与操作要求 |
| --- | --- |
| PORT | JAR 默认 8080。示例反代和 Vite 统一使用 18080 |
| DB_URL / DB_USER | 默认 127.0.0.1:3308/homestay、homestay。示例新库改用 3306 |
| DB_PASSWORD | 必填，仅供数据库专用账号使用 |
| JWT_SECRET | 至少 32 个字符。更换后旧登录令牌失效 |
| DEMO_MODE | 默认为 false。切换为 false 不会删除已存在的演示账号 |
| ADMIN_PASSWORD | 非演示空库首次启动至少 12 位。初始化后妥善保存，修改此项不会重置账号 |
| WX_APP_ID / WX_APP_SECRET | 成对配置，留空时不能使用真实微信登录 |

**空库验收**　非演示首次启动只创建 admin 和积分规则。先登录后台新增分类，再提交房东申请并由管理员启用。需要独立演示时另建库，禁止混用体验账号与真实账号。

## 08 使用 systemd 托管后端

将下列内容写入 /etc/systemd/system/qiyu.service。工作目录固定为 /srv/qiyu，保证每次发布都能访问同一份 public/uploads。应用只需读取版本目录，写入上传目录。

```ini
[Unit]
Description=Qiyu Homestay API
After=network-online.target mysql.service
Wants=network-online.target
Requires=mysql.service

[Service]
Type=simple
User=qiyu
Group=qiyu
WorkingDirectory=/srv/qiyu
EnvironmentFile=/etc/qiyu/app.env
ExecStart=/usr/bin/java -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai -jar /srv/qiyu/current/app.jar
Restart=on-failure
RestartSec=8
TimeoutStopSec=45
NoNewPrivileges=true
PrivateTmp=true
UMask=0027

[Install]
WantedBy=multi-user.target
```

### 首次启动与验证

```bash
systemd-analyze verify /etc/systemd/system/qiyu.service
systemctl daemon-reload
systemctl enable --now qiyu
systemctl status qiyu --no-pager
journalctl -u qiyu -n 80 --no-pager
curl -fsS http://127.0.0.1:18080/api/health
```

正常应返回 code 200、database 1、demo false。健康接口只执行 SELECT 1，不能证明管理员初始化或业务表均正确。继续请求 /api/state 并验证登录。若日志出现初始化失败，停止服务，检查空库、权限和 ADMIN_PASSWORD 后再启动。

环境文件变化后执行 systemctl restart qiyu。修改服务单元还需先 daemon-reload。不要把完整环境变量、令牌或用户数据写入故障截图。

## 09 配置 Nginx 与 HTTPS

将示例写入 /etc/nginx/sites-available/qiyu。替换 stay.example.com 和证书路径。证书需匹配已解析到服务器的域名。示例部署在域名根路径，使用 Vue 哈希路由。

```nginx
server {
    listen 80;
    server_name stay.example.com;
    return 301 https://stay.example.com$request_uri;
}
server {
    listen 443 ssl;
    server_name stay.example.com;
    ssl_certificate /etc/qiyu/fullchain.pem;
    ssl_certificate_key /etc/qiyu/privkey.pem;
    root /srv/qiyu/current/web;
    index index.html;
    client_max_body_size 3m;

    location ~ ^/(api|uploads)/ {
        proxy_pass http://127.0.0.1:18080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_read_timeout 30s;
    }
    location / { try_files $uri $uri/ =404; }
}
```

```bash
ln -s /etc/nginx/sites-available/qiyu /etc/nginx/sites-enabled/qiyu
nginx -t && systemctl reload nginx
systemctl enable nginx
curl -fsS https://stay.example.com/api/health
curl -I https://stay.example.com/guest.html
```

仅首次建立软链接。proxy_pass 不附加 URI，保留 /api/ 和 /uploads/ 前缀。Swagger 保持本机访问。按需限制 /guest.html 和后台入口。若使用严格 CSP，预览编译器依赖动态执行，建议隔离预览站点，避免为整个管理后台放宽策略。

参考 [Nginx 反向代理文档](https://nginx.org/en/docs/http/ngx_http_proxy_module.html)。证书续期后重新检查配置并重载，监控到期时间。

## 10 微信小程序与浏览器预览

### 本机模拟器

导入 homestay-miniprogram 目录，确认 app.json 注册了 21 个页面。项目初始 AppID 为 touristappid，app.js 默认地址为 http://localhost:5173。仅在本机模拟器调试时关闭域名校验，先确认 Vite 与 API 服务均运行。

### 真机和体验版

1. 为小程序准备独立的发布副本。将 project.config.json 的 appid 替换为实际 AppID，恢复 setting.urlCheck 为 true。原生项目不需要上传 Vue 的 dist。
2. 修改发布副本 app.js 第一行。域名后不加斜杠或 /api，程序会自行拼接接口路径和上传图片地址。

```javascript
const server = "https://stay.example.com";
```

3. 在微信公众平台配置对应的请求和下载合法域名，按实际能力配置位置接口权限与用户隐私说明。核对 app.json 的位置用途描述。真机的 localhost 指向手机本身。
4. 将同一小程序的 WX_APP_ID 和 WX_APP_SECRET 放到后端环境文件并重启 Java。确认服务可通过 HTTPS 访问 api.weixin.qq.com。AppSecret 不得进入小程序、浏览器包或 Git。
5. 在真机登录，检查收藏和订单能在退出重登后保留。分别测试同意和拒绝定位、上传图片加载、客服及订单刷新。生成体验版验收后，再按平台流程提交审核。

### 登录方式与限制

配置微信凭据后，原生端调用 wx.login，将临时 code 发给 /api/auth/wechat，服务端完成身份交换。/api/state 返回 wechat=true 只表示已填写两项配置，仍需真实账号验收。浏览器无法调用 wx.login。

未配置微信且启用演示时，快捷登录使用体验账号。非演示模式可用账号密码，短信验证码及依赖它的手机号变更需另接短信服务。网页预览使用 Leaflet 与在线地图服务，不能替代原生授权测试。

## 11 联调与交付验收

### 先检查三层服务

```powershell
$api='http://127.0.0.1:18080/api'
(Invoke-RestMethod "$api/health").data
(Invoke-RestMethod 'http://localhost:5173/api/health').data
(Invoke-RestMethod "$api/state").data.users.Count
```

两次健康检查均应返回 database 1。最后一项是匿名可见用户数，应为 0。Linux 使用域名检查反代，并在本机访问回环地址检查上游。开发接口文档位于 [Swagger UI](http://127.0.0.1:18080/swagger-ui/index.html)。

### 演示账号

| 角色 | 账号 | 用途 |
| --- | --- | --- |
| 管理员 | admin | 分类、房源审核、用户启用 |
| 房东 | landlord | 林远名下房源和订单 |
| 住客 | 13800000000 | 领券、下单、支付、评价 |

仅初始化演示库时，上述账号密码均为 123456。非演示环境使用初始化密码和注册账号。请用测试信息执行以下流程，并记录订单号与结果。

### 业务验收清单

1. 房东上传 JPEG 或 PNG，创建民宿和房型。管理员审核前住客不可见。审核通过后房东再上架，住客可搜索到房源。
2. 设置指定日期库存为 1，修改当晚价格。两位住客同时预订，只有一笔成功。离店日不占用当晚库存。
3. 住客领取优惠券并使用积分。核对逐晚合计和实付金额。模拟支付后订单变为待确认，支付流水只有一条。
4. 房东确认并完成一笔订单，核对积分增加和一次性评价。另一笔已支付订单申请退款并审核通过，检查库存、优惠券及积分回退。
5. 住客发起客服咨询，后台回复。切换其他住客验证订单和会话隔离。管理员查看操作日志、通知、统计及渠道同步结果。
6. 重启 Java 服务，核对订单、图片和登录状态。未支付的新订单到期后应自动取消，默认有效期 15 分钟，后台约每 30 秒扫描一次。

## 12 备份数据库与上传文件

完整恢复需要同一个时间点的数据库、上传目录、应用版本和配置。以下命令适用于第 06 节的 Linux 主机，假定本机 root 能通过 MySQL 套接字登录。其他环境请使用受保护的客户端配置文件。

### 维护窗口内备份

暂停外部写入并通知使用者。停止应用后执行，避免上传目录和数据库内容不一致。命令包含子 Shell，退出时会尝试重新启动应用。若启动失败，保留维护状态并检查日志。

```bash
(
  set -eu
  umask 077
  B=/var/backups/qiyu/$(date +%Y%m%d-%H%M%S)
  mkdir "$B"
  readlink -f /srv/qiyu/current > "$B/release.txt"
  systemctl stop qiyu
  trap 'systemctl start qiyu' EXIT
  mysqldump --single-transaction --no-tablespaces \
    --set-gtid-purged=OFF homestay > "$B/db.sql"
  test -s "$B/db.sql"
  tar -czf "$B/uploads.tar.gz" -C /srv/qiyu/public uploads
  cd "$B"
  sha256sum db.sql uploads.tar.gz release.txt > SHA256SUMS
  sha256sum -c SHA256SUMS
  printf '%s\n' "$B"
)
```

确认输出路径、退出状态和校验结果。服务启动后复查 health。将备份加密复制到独立存储，另行保护 app.env、证书及原版本发布包。不要把含密码的文件放到站点目录。

### Windows 本机备份

停 Java 服务，保留 MySQL。以下命令使用密码提示框，密码保存在本机 .local/runtime.env 的 DB_PASSWORD 项。请为每次备份选择新的文件名。

```powershell
$bin="$env:LOCALAPPDATA\QiyuMysqlLocal\bin"
& "$bin/mysqldump.exe" -h 127.0.0.1 -P 3308 -u homestay -p `
  --single-transaction --no-tablespaces --set-gtid-purged=OFF `
  --result-file=../homestay-backup.sql homestay
```

同时复制 homestay-server/public/uploads。参考 [MySQL 备份选项](https://dev.mysql.com/doc/refman/8.4/en/mysqldump.html)。

## 13 恢复演练与数据迁移

不要在唯一可用的业务库上首次验证备份。以下步骤在隔离的 Linux 恢复环境执行，使用新的数据库名和独立上传目录。先将 B 改成实际备份路径。

### 校验并导入

```bash
B=/var/backups/qiyu/20261228-180000
cd "$B"
sha256sum -c SHA256SUMS
tar -tzf uploads.tar.gz | head
cat release.txt
```

全部校验通过且归档路径正确后继续。以下命令假定 homestay_restore 尚不存在；若同名库已存在，选择新的库名，避免覆盖。

```bash
(
  set -eu
  mysql -e 'CREATE DATABASE homestay_restore CHARACTER SET utf8mb4'
  mysql homestay_restore < db.sql
  mysql homestay_restore -e 'SELECT COUNT(*) FROM hs_users;
    SELECT COUNT(*) FROM hs_orders;
    SELECT COUNT(*) FROM hs_payments;
    SELECT COUNT(*) FROM hs_refunds;'
  mkdir -p /srv/qiyu-restore/public
  tar -xzf uploads.tar.gz -C /srv/qiyu-restore/public
  chown -R qiyu:qiyu /srv/qiyu-restore/public/uploads
)
```

### 恢复后的核对

为恢复库授予独立应用账号所需权限。在隔离环境中使用备份对应版本的 JAR，将 DB_URL 指向恢复库，工作目录设为 /srv/qiyu-restore，端口与主实例分开。不要让恢复服务连接原库。

核对备份时记录的用户数、订单数、支付和退款笔数。抽查一笔已退款、一笔已完成订单及其图片。确认 credentials、revision 和积分流水存在。恢复测试会触发到期订单清理，应先保存导入后的原始计数。

### 切换前决策

记录备份时间点之后可能丢失的数据，确认是否需要补录或增量恢复。经业务负责人确认后，在维护窗口切换数据库和图片路径，保留旧库及原文件，按第 11 节复验后再开放访问。

## 14 发布升级与回退

### 升级前

按第 12 节备份。保留当前 JAR、dist、环境文件、数据库版本与小程序版本。比较新旧 schema.sql 和业务对象字段。项目每次启动运行建表脚本，现有表结构不会因 CREATE TABLE IF NOT EXISTS 自动升级。

按第 06 节解压新产物，示例使用 /srv/qiyu/releases/v2。发布目录只存代码和静态资源。以下示例要求 current 是软链接，两个版本的数据库结构相互兼容。

```bash
cd /srv/qiyu
readlink -f current > /var/backups/qiyu/previous-release
test -s releases/v2/app.jar && test -s releases/v2/web/index.html
```

确认上述检查通过。暂停访问，将新软链接一次性替换到 current，避免原地覆盖正在使用的文件。

```bash
systemctl stop qiyu
ln -s /srv/qiyu/releases/v2 next-v2 && mv -Tf next-v2 current
systemctl start qiyu
journalctl -u qiyu -n 40 --no-pager
```

待服务就绪后检查直连与 HTTPS 健康接口、登录、图片及一笔测试订单。确认实际版本路径。微信客户端可能仍在使用旧版接口，发布前要验证兼容性。

### 回退应用版本

若服务持续启动失败、订单金额异常或关键页面无法使用，停写并查看日志。确认旧版兼容当前数据且 previous-release 指向正确目录，再执行以下命令。

```bash
cd /srv/qiyu
OLD=$(cat /var/backups/qiyu/previous-release)
test -s "$OLD/app.jar" && test -s "$OLD/web/index.html" && (
  set -e
  systemctl stop qiyu
  ln -s "$OLD" rollback-link
  mv -Tf rollback-link current
  systemctl start qiyu
)
```

应用回退不会自动恢复数据库或小程序。若新版本已写入不兼容数据，先保存现场，再按第 13 节演练恢复和差异核对。

## 15 故障排查与交接

优先从数据库到 Java、反向代理、浏览器和微信客户端逐层排查。记录时间、请求路径、HTTP 状态和脱敏后的错误信息。

| 症状 | 检查和处理 |
| --- | --- |
| 启动提示端口占用 | 查 3308、18080、5173 的进程。不要直接结束未知服务。更换 Java 端口需同步修改代理 |
| Access denied 或连接超时 | 检查数据库是否运行、端口、授权主机和密码。用应用账号通过 TCP 登录验证 |
| Java 启动后又退出 | 查看日志最后的异常。核对 JWT_SECRET、空库 ADMIN_PASSWORD、建表权限及 JDK 版本 |
| 页面正常但接口 502 | 先直连 18080，再查 Vite 或 Nginx 代理。确认没有把 /api/ 前缀截掉 |
| 401、403 或登录后跳回 | 重新登录，检查令牌过期、密钥变更、用户状态、角色和房源归属 |
| 登录后房源列表为空 | 核对所连数据库、演示数据、审核及上架状态，至少有一个启用房型 |
| 上传失败或图片 404 | 检查 PNG/JPEG、单文件 2 MB、1200 万像素限制，以及 public/uploads 写权限和工作目录 |
| 微信请求失败 | 真机不能使用 localhost。检查合法域名、证书链、AppID、隐私授权和服务器外网访问 |
| 预览未更新或构建失败 | 确认三个工程同级，执行 npm ci 并重启 Vite。浏览器预览不支持真实 wx.login |

### 常用检查命令

```bash
systemctl status mysql qiyu nginx --no-pager
journalctl -u qiyu --since '15 minutes ago' --no-pager
nginx -t
ss -lntp
df -h /srv /var
```

Windows 本机既有后台日志位于 .local/api.log、.local/api.err、.local/mysql.log 和 homestay-admin 下的 vite.log、error.log。手动前台启动时直接查看相应终端。

**交接记录**　填写部署日期、负责人、源码提交号、产物校验值、访问地址、备份位置、恢复演练日期和未通过项目。只记录密钥托管位置，勿抄写密钥。当前版本采用全局写事务锁和角色聚合读取，大规模并发上线前需单独压测。
