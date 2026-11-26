# R2 单 Token 认证与测试迁移

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/R2_单Token认证.md) · [游客版源码入口](README.md)

**阶段记录**　供两端核对 R2 引入的单 Token 会话，核心是数据库账号与 JVM 登录状态的分工。认证方式仍在主线使用，当时使用的 v1 战斗握手已升级。 [源码入口 · SessionRegistry](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/SessionRegistry.java) · [现行协议](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md)

本页保留该阶段的协议和验收证据。当前成绩接口与 Java 后端整体验收见 [B10 源码指南](B10_成绩与排行榜源码指南.md) 和 [B11 测试收据](B11_Java后端最终验收.md)。

> 本文保留 R2 的实现和测试证据。R3 退役显式 RESUME，R4 将恢复合并到一条 v2 STATE。当前认证仍使用 R2 的单 Token。[R3 历史源码](R3_握手自动恢复.md) · [现行 v2 接入](R4-C_WebSocket_v2_STATE与Android接入.md)

## 从 R1 迁移测试

基线为 R1 的 `5bc30c7`。下表按业务保证归类，参数化的游戏用例仍沿用原断言。

| R1 测试或场景 | R2 对应契约与验证 |
| --- | --- |
| AuthHttpIntegration、AuthValidation、AuthRateLimit | 保留真实 HTTP 注册、重名、Argon2id、错误口令、请求格式与大小、登录限流和身份隔离。登录只返回一个 Token，Logout 通过 Bearer，旧 Logout 再用返回 401。 |
| AuthTransactionIntegration、AuthCommitFailure | 保留账号事务失败、并发注册、密码验证后复核及并发登录。Refresh 的消费、轮换、重放及其提交故障点随接口退役。 |
| AuthPrimitive、AuthTokenCollision | 覆盖规范 256 位随机 Token、精确到期、索引冲突及容量，失败时其他玩家仍可用。 |
| AuthRestart、AuthDatabaseUnavailable、OnlineAuthorizationDatabaseFailure | 同一个隔离 MySQL 上重建应用后重新登录。账号库不可用时拒绝注册和登录，已建立的内存会话可继续认证、退出。 |
| PlayerAuthorizationCoordinator、OnlineAuthorizationConcurrency、OnlineAuthorizationBoundary | 退役段锁编号、外层事务和提交钩子断言。用可控交错验证登录与禁用、迟到握手与关闭、已认证旧 Logout、大厅操作和撤销的先后。 |
| OnlineAuthorizationProcessingExpiry、RoomMatchStart、RoomMatchIntegration | 保留处理期间到期、准备战场后复核双方 Binding、候选失败回收。验证撤销或到期先于开局，以及开局先于撤销。 |
| BattleAccess、RecoveryTransaction、RunningRecovery | 撤销丢弃旧输入并中止 RUNNING，恢复中的 Logout 结束原局。保留恢复基线、并发游戏步、结束帧与迟到关闭检查。轮换和数据库回滚恢复退役。 |
| BattleWebSocket、RecoveryNetwork、CoopBattleNetwork | 真实 Java 客户端经 HTTP 登录，完成 v1 建房、开战、同一 Boss 和一致结算。临时断网后用同一 Token 显式 RESUME，新的登录不能接管旧局。 |
| game-core、RoomGameLoop、其余房间和投递测试 | 保留单机核心、三档难度、R1 持续移动、CENTER、DASH、旧 Binding、FIFO、快照与结算断言。 |


## 一次登录怎样取得战斗资格

以 `pilot_01` 为例，客户端先注册，再向 `POST /api/v1/auth/login` 提交用户名和密码。Spring Security 读取 MySQL 账号，使用 Argon2id 验证密码。`SessionRegistry.login` 用已验证的密码散列和账号启用状态作为 UPDATE 的条件。更新提交后，服务端撤销上次登录并发布新会话，返回单个 Bearer 和 UTC 到期时间。验证密码期间房间和游戏循环都可以继续运行。[HTTP 请求及完整响应](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md#r2-auth) · [密码认证](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/PasswordLoginProvider.java)

普通 HTTP 请求和 WebSocket 握手从 Authorization 头取 Token。`SessionRegistry.authenticate` 校验格式、按 SHA-256 摘要取玩家并核对固定期限。原文只在登录响应中返回。登记 WebSocket 前再次检查同一个会话，连接向房间提交命令时携带该次登记的 Binding。短线重连须用原有效 Token 并显式发送 v1 RESUME。[会话实现](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/SessionRegistry.java) · [连接登记与消息入口](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java)

## 哪一步决定谁先发生

- 登录与应用内禁用共用 `SessionRegistry` 对象监视器。登录在验密之后进入，复核账号、提交写入并发布会话后释放。禁用在同一入口先撤销内存会话并结束原局，再提交账号禁用。即使禁用写库失败，旧会话也保持失效，账号若仍启用须重新登录。并发登录中最后发布者持有唯一有效 Token。
- Logout 只接受过滤器认证的玩家。`logout` 在已有连接锁内再次检查该会话对象及其到期时间，然后撤掉摘要、更换 Binding 并中止原 RUNNING。先认证后迟到的旧 Logout 得到 401。迟到的网络关闭按传输对象条件删除，已经排队的 MOVE/DASH 仍须通过原 Binding 检查。大厅排队的 ROOM_STATE 在发送前也核对 Binding，其他成员的凭据到期后不能接收新广播。
- `RoomMatchService.start` 在锁外建立战场和登记调度任务。最终发布依次持连接锁和房间锁，在同一临界区复核两名玩家的当前身份、原 Binding、连接、双方 READY、房间版本和最早到期点。先撤销则候选不能发布，先开局则随后撤销会结束原局，失败候选会释放调度资源。恢复与撤销也遵循同一顺序。[开局入口](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomMatchService.java) · [房间提交点](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java)

## 简化规模与单机边界

生产 auth 包顶层类型从 18 个减到 16 个。删除 AuthTransactions、PlayerAuthorizationCoordinator 和 AuthRows，新增 SessionRegistry。计入嵌套声明后从 29 个减到 23 个，AuthMapper 仍是该包唯一接口。认证 Mapper 的 SQL 语句由 16 条减到 4 条，负责注册、按用户名读取账号、复核并记录登录、禁用账号。删除 256 把段锁和生产认证的 beforeCommit、afterCompletion。40 ms 游戏步沿用内存 Binding、固定期限及排队输入检查。[认证 SQL](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/resources/mapper/auth/AuthMapper.xml) · [游戏步](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java)

同一 JVM 的两份索引分别按 Token 摘要查询玩家、按玩家查现有摘要，两者在同一个连接监视器内更新。MySQL 保留账号和历史 Flyway 表，运行时认证不访问旧会话表。默认 `auth.session-ttl=2h`、`auth.session-capacity=1024`。认证碰到到期即清除，接纳新玩家遇到容量压力时清理过期项，仍满则返回 503，现有账号仍可替换自己的会话。重启后重新登录。外部 SQL 和其他 JVM 的写入不会即时踢出当前连接。[配置](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthProperties.java)

R1 移动、CENTER、DASH 和 B09 显式恢复沿用原规则。R3～R5 的连接归属整合、自动恢复、全量 STATE 与投递链简化均待开发。B10 成绩与排行榜尚未开发，Android 双真机尚未验收。[本轮构建记录](GitHub分支集成与历史记录.md#r2-integration)
