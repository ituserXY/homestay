# homestay

完整部署、验收、备份与回退请查阅[部署手册](docs/DEPLOYMENT.md)。

栖遇民宿预订系统包含微信原生小程序、Vue 3 管理后台、浏览器住客预览和 Spring Boot 后端。管理端和住客端均通过 HTTP 访问同一 MySQL 数据库。项目对应方案第 6、7、13 章，支付和退款只做模拟。

## 本机入口

| 入口 | 用途 |
| --- | --- |
| [后台](http://localhost:5173/) | 管理员与房东，切换角色需重新认证 |
| [住客预览](http://localhost:5173/guest.html) | 使用微信模板和页面逻辑，浏览器中模拟微信登录 |
| [健康检查](http://127.0.0.1:18080/api/health) | database 为 1 表示数据库可访问 |
| [Swagger UI](http://127.0.0.1:18080/swagger-ui/index.html) | 查看接口，通用操作的字段见下文 |
| [后台截图](docs/admin.png) · [住客截图](docs/guest.png) | 界面参考 |

本机使用独立 MySQL 8.4 实例，监听 127.0.0.1 的 3308 端口，Java 17 服务使用 18080，Vite 使用 5173。开发时 /api 和 /uploads 转发至 Java 服务。旧 .demo.json 保留在本机，未迁移到数据库。

### 本机重启

在本项目根目录分别打开三个 PowerShell 终端，依次运行。已经运行的服务可以跳过。第一条命令使用本机为兼容中文路径建立的目录联接，实际数据库文件位于 .local 下。

```powershell
$base = "$env:LOCALAPPDATA\QiyuMysqlLocal"
& "$base/bin/mysqld.exe" --no-defaults "--basedir=$base" "--datadir=$base/data" --port=3308 --bind-address=127.0.0.1 --mysqlx=0 --console
```

```powershell
.\run-api.ps1
```

```powershell
Set-Location homestay-admin
npm.cmd run dev
```

本机的 .local/runtime.env 存放随机数据库凭据和 JWT 密钥。请保留整个 .local 目录并自行备份，切勿上传或共享。run-api.ps1 只加载应用配置，不会将 MySQL 管理员密码传给 Java 进程。

### 新环境

1. 安装 JDK 17、Maven 3.9、MySQL 8 和 Node.js 22.12 以上版本。创建 utf8mb4 编码的空库 homestay 及其专用应用账号，授权范围限定为该库。首次启动会执行 [schema.sql](homestay-server/src/main/resources/schema.sql)。
2. 配置 DB_URL、DB_USER、DB_PASSWORD、JWT_SECRET 和 PORT。JWT_SECRET 使用至少 32 字节随机值。数据库示例地址为 `jdbc:mysql://127.0.0.1:3308/homestay?serverTimezone=Asia/Shanghai&characterEncoding=UTF-8`。默认监听回环地址，前端代理预期 PORT=18080。
3. 本地演示可设置 DEMO_MODE=true，空库首次启动时导入示例数据。默认关闭演示，此时空库首次启动需设置至少 12 位的 ADMIN_PASSWORD，系统创建 admin 账号。关闭演示模式不会自动移除旧库的体验账号，正式环境请使用新库。
4. 在 homestay-server 目录执行 `mvn clean package` 和 `java -jar target/homestay-1.0.jar`。在 homestay-admin 目录执行 `npm ci`、`npm run dev`。生产构建使用 `npm run build`，静态服务需代理 /api 与 /uploads。
5. 微信开发者工具导入 homestay-miniprogram。模拟器可在开发设置中关闭域名校验并使用 localhost。真机需要将 app.js 的 server 设为可访问的 HTTPS 地址，配置 AppID、合法域名、隐私声明和定位权限。仅在后端配置 WX_APP_ID 与 WX_APP_SECRET 后，原生端才会走 wx.login 和服务端 code2Session。未配置时，演示模式显式使用体验账号。浏览器预览不能代替微信真机测试。

## 演示流程

演示库账号为 admin（管理员）、landlord（房东林远）、13800000000（住客小满），密码均为 123456。演示库仅用于本地测试，请使用虚构信息。

1. 房东新增民宿和房型，选择入住区间设置库存、停售或日历价。管理员填写审核意见通过后，房东上架。新房东可在后台登录页提交申请，管理员在用户管理启用账号。
2. 住客登录并领取优惠券，选择林远名下的“洱海畔 · 听风别墅”，核对逐晚房价和积分抵扣。下单锁定库存，立即模拟支付。新订单未支付 15 分钟后由定时任务取消。
3. 房东确认、完成订单。住客在订单详情评价并查看积分流水。另一笔已支付订单可测试申请和审核退款。
4. 在房源、订单或平台客服入口咨询，管理端分配、回复或关闭会话。渠道管理可模拟同步并导入外部订单，重复订单号不会重复导入。

## 后端设计与接口

- [服务源码](homestay-server/src/main/java/cn/qiyu) 使用 Spring Boot 3、Spring JDBC、BCrypt、JWT 和 MySQL。每类业务对象有独立的 hs_ 表，按实体 ID 保存单条 JSON 记录，凭据分表。当前采用数据库版本行锁串行化写事务，适合毕业设计数据量。高并发部署前应细化锁粒度，并将聚合读取改成按业务分页的索引查询。
- /api/auth/login 接收 username 或 phone 和 password。/api/auth/register 注册住客，指定 role 为 LANDLORD 则提交房东申请。/api/auth/wechat 接收 code。登录后请求头使用 `Authorization: Bearer <token>`，令牌有效期 24 小时。管理员禁用账号会使旧令牌失效。
- GET /api/state 按访问角色返回页面所需数据。GET /api/version 用于检查变化。服务端只接受业务命令，不接受客户端覆盖整库。列表支持 page、size 等参数。
- 房型报价 GET /api/room-types/{id}/quote 接收 start、end、guests、claim 和 use。POST /api/orders 额外传 rid、contact、phone、requestId，可用 expected 核对报价。服务端按入住日含、离店日不含重新计算价格和库存。支付、退款、评价、领取优惠券和积分调整均经过事务校验。
- 管理端使用 /api/admin 或 /api/landlord 前缀。POST /{资源} 新增，PUT /{资源}/{id} 编辑，POST /{资源}/{id}/action 接收 action 和 reason，动作名称与管理端按钮一致。图片通过 multipart 文件字段 file 上传至 /api/files/images，解码后重新编码为 PNG，保存在服务工作目录 public/uploads 下。
- 短信验证码在演示模式下模拟发送并弹窗显示，短信、站内消息和渠道同步有独立记录。未接入商业短信、分销或真实支付服务。部署前请配置 HTTPS，保护密钥和上传目录，关闭演示模式并单独接入短信供应商。
- 示例照片来自 Unsplash，地址见 photo-sources.py。图标使用 Lucide。

## 验证

- 后端执行 `mvn test`，默认使用独立 H2 内存库。指定 TEST_DB_URL、TEST_DB_USER、TEST_DB_PASSWORD 可使用空的 MySQL 测试库。测试会写入数据，请勿指向日常业务库。
- [集成测试](homestay-server/src/test/java/cn/qiyu/FlowTest.java) 覆盖身份隔离、验证码、客服、房源审核上架、并发预订、价格防篡改、重复支付、退款释放库存、积分、评价和渠道导入。
- 前端执行 `npm test` 检查 21 个页面及本地报价逻辑。开发服务启动后，安装有 Edge 的环境可执行 `node check.mjs` 检查菜单和预订确认页。修改原生页面后需重启 Vite 更新预览。
