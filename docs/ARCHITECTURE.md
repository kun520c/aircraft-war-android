# 架构与构建

当前联调分支 `feature/b10-score-leaderboard` 依赖 R5 Draft #34，`main` 上的完整集成待双方审核。[B10 成绩调用链](server/B10_成绩与排行榜源码指南.md) · [R5 六条调用链](server/R5_最终验收与Java简洁性审查.md#r5-call-chains)

## 模块与数据流

- `game-core` 承载纯 Java 11 游戏模型及规则。单机迁移已随 PR #7/#8 合并，包括三档难度、实体/碰撞、射击/道具、Boss、成长/冲刺及不可变世界视图。旧 `CoreWorld` 每世界仍只有一名英雄；B06-A 新增 `SharedWorld` 的双玩家实体、稳定关联与不可变快照，复用现有实体/视图。B06-B Draft 在内部 loop 接入权威移动和按步快照。B06-C 分支把双玩家世界接到内部原子开局和共享调度。B06-D 分支已接入最小战斗网络，game-core 不包含网络 DTO。见 [B06-A](server/B06_A_SHARED_WORLD_GUIDE.md) 和 [B06-B](server/B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md) 指南。
- `android-app` 目前为工程骨架，正式客户端尚未开发。计划由 Android 实现输入、渲染、生命周期、音频和 Room 本地存储，单机调用共享规则，联机发送操作并根据快照渲染。
- `game-server` 使用 Java 21 和 Spring Boot。B02-A1 的业务持久化统一采用 MyBatis + Mapper + MySQL + Flyway + Spring 事务，官方 Starter 为 3.0.5。Repository 委托 Mapper XML 执行 SQL，结果显式映射；JDBC 驱动与 HikariCP 作为底层基础设施保留，生产业务不直接使用 JdbcTemplate。启动需要显式数据库配置。R2 将账号持久化与 JVM 会话分开，见 [R2 源码与测试](server/R2_单Token认证.md)。B10 使用同一数据源和事务管理器访问成绩表。
- `legacy-desktop` 独立保留。三个新工程的 Gradle 源集及运行时均与该目录隔离。

## 单机与联机的规则边界

共享实体、生成参数、弹道策略、道具、命中盒、碰撞、伤害、计分与升级等规则从桌面版分批迁入。每局持有独立世界状态，单机由 Android 本地逻辑循环推进，联机由服务端房间推进，Android 联机端按完整 STATE 重建画面。共享核心的输入、状态和结算模型保持平台无关；WebSocket JSON、会话和数据库适配留在各自模块。

多人增量包括两名玩家的状态与归属、共享 Boss 的触发与击毁、队伍结果和个人分数。先评审逻辑坐标、玩家和实体 ID、输入、固定步及不可变快照，再按[迁移顺序](MIGRATION_PLAN.md#分步迁移)接入两端，避免复制战斗规则。

## 账号认证与事务边界

注册经有界 JSON Reader、用户名与昵称校验、Argon2id 编码后，通过 MyBatis 事务插入账号。登录由 Spring Security 的 AuthenticationManager 交给 PasswordLoginProvider。锁外验证密码，进入 SessionRegistry.login 的低频账号锁后以一条带账号状态和已验证密码散列条件的 UPDATE 记录登录。账号事务提交成功后发布内存会话。应用内禁用在同一把锁内先撤销会话再更新账号，即使数据库提交结果不明，旧会话也已失效。

SessionRegistry 只保留 Token 的 SHA-256 摘要，按摘要和玩家 ID 索引同一个当前会话。Bearer 过滤器从内存取 principal。替换和退出与连接登记共享 ConnectionRegistry 的短临界区。Logout 在区内比较请求已认证的那一份 principal，随后令旧 Binding 失效，释放 WAITING 成员或结束原 RUNNING。调度任务在业务锁外取消。账号锁仅用于登录最后复核和应用内禁用，游戏线程不会取得它。

默认 TTL 两小时，容量 1024，容量耗尽时先清过期项，仍满时允许现有账号换登，拒绝新账号占位。数据库保留账号、散列和状态，以及旧 Flyway 的历史表。服务重启须重新登录。外部 SQL 或其他实例修改账号不会推送本 JVM 撤销。[HTTP 契约](PROTOCOL.md#r2-auth)

## 服务端房间所有权

ConnectionRegistry 维护玩家当前有效 Binding。RoomManager 维护成员、房间索引、每局已接纳的不可变视图和唯一结算。每个实际 socket 只有一条出站队列和一个平台 writer。握手、游戏步和结算在同一连接与房间提交边界选择收件端，解锁后发送。普通帧可按同局合并，开局、接管基线及终局保序。每连接 256 格，全服最多 128 名 writer，建立中和退役中均计入。两名玩家共享同一次世界计算。[R4-B 锁序、资源和故障源码指南](server/R4-B_直接投递源码指南.md)

`GameRoom.State` 是向 Handler 交付的内部房间快照，包含 `RoomPhase`、难度、房主和成员名单。`BattleNetworkDto` 将不可变帧转换为 v2 JSON，运行中比赛标识取自已接纳的 `SharedWorldView`，心跳与恢复期限由运行时维护。[v2 字段与样例](PROTOCOL.md#r4-state)

<a id="r1-movement"></a>
### 方向、输入和世界

MOVE 和 DASH 共用每局有界输入 FIFO。40 ms 步先取输入及在线集合，锁外更新一次 SharedWorld 并复制不可变快照。在 RoomManager 内复核身份和递增 tick 后接纳。即使普通帧被替换，本步伤害和分数仍进入最终结算。掉线后清理未采纳输入，保持已采纳方向。单机与联机领域规则继续由 Core 持有。

### 恢复和结果

握手后首条 STATE 为 IDLE、WAITING、RUNNING 或 ENDED。RUNNING 的在线位在提交时冻结。新端直接建立同一世界，自己的 seq 重新从 1 起算。自然结果可在原登录的有效窗口内领取。排行榜资格随结算下发。锁外独立成绩线程用同一个 MatchResult 一次提交两条记录，榜单和个人历史只读已提交数据。[当前协议](PROTOCOL.md#r4-state)

## 构建取舍

统一 Gradle 多项目可共享一个 Wrapper，依赖可直接写成 `project(...)`。其根构建会引入 Android 插件和 SDK 的配置，对仅做 Java 开发的环境增加耦合。

本仓库选择三个独立 Gradle 工程，各自使用固定版本的 Wrapper。Android 和服务端在 `settings.gradle` 中通过 `includeBuild('../game-core')` 引入共享工程。Gradle 将两端声明的 `edu.hitsz.aircraftwar:game-core` 依赖解析到同一个本地工程。各模块可独立导入和运行构建，开发者仍需 Clone 完整仓库。升级 Gradle 时同步维护三套 Wrapper。

当前固定 Gradle 8.14.3、Spring Boot 3.5.16 和 Android Gradle Plugin 8.13.2。构建 JVM 统一使用 JDK 21；核心通过 `--release 11` 限定字节码与 JDK API，Android Java 源码级别为 11。Android 新引入的标准库 API 还须验证最低 API 26 上的可用性。

参考：[Gradle Composite Builds](https://docs.gradle.org/current/userguide/composite_builds.html) · [Spring Boot 构建要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html) · [AGP 兼容性](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
