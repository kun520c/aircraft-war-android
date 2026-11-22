# 架构与构建

## 模块与数据流

- `game-core` 承载纯 Java 11 游戏模型及规则。单机迁移已随 PR #7/#8 合并，包括三档难度、实体/碰撞、射击/道具、Boss、成长/冲刺及不可变世界视图。旧 `CoreWorld` 每世界仍只有一名英雄；B06-A 新增 `SharedWorld` 的双玩家实体、稳定关联与不可变快照，复用现有实体/视图。B06-B Draft 在内部 loop 接入权威移动和按步快照。B06-C 分支把双玩家世界接到内部原子开局和共享调度。战斗网络由 B06-D 接入。见 [B06-A](server/B06_A_SHARED_WORLD_GUIDE.md) 和 [B06-B](server/B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md) 指南。
- `android-app` 负责输入、渲染、生命周期、音频和 Room 本地存储。单机由本地循环调用共享规则；联机将操作提交服务端，按已收到的快照做渲染插值。
- `game-server` 使用 Java 21 和 Spring Boot。B02-A1 的业务持久化统一采用 MyBatis + Mapper + MySQL + Flyway + Spring 事务，官方 Starter 为 3.0.5。Repository 委托 Mapper XML 执行 SQL，结果显式映射；JDBC 驱动与 HikariCP 作为底层基础设施保留，生产业务不直接使用 JdbcTemplate。启动需要显式数据库配置。A2/A3 已实现注册、登录、刷新、退出和当前玩家 HTTP，见 [认证设计](server/ACCOUNT_AUTH_REDESIGN.md) 与 [源码导航](server/B02_A2_A3_AUTH_GUIDE.md)。B10 后续负责战绩和排行榜业务。
- `legacy-desktop` 独立保留。三个新工程的 Gradle 源集及运行时均与该目录隔离。

## 单机与联机的规则边界

共享实体、生成参数、弹道策略、道具、命中盒、碰撞、伤害、计分与升级等规则从桌面版分批迁入。每局持有独立世界状态，单机由 Android 本地逻辑循环推进，联机由服务端房间推进，Android 联机端消费快照和事件。共享核心的输入、状态和结算模型保持平台无关；WebSocket JSON、会话和数据库适配留在各自模块。

多人增量包括两名玩家的状态与归属、共享 Boss 的触发与击毁、队伍结果和个人分数。先评审逻辑坐标、玩家和实体 ID、输入、固定步及不可变快照，再按[迁移顺序](MIGRATION_PLAN.md#分步迁移)接入两端，避免复制战斗规则。

## 账号认证与事务边界

注册经有界 JSON Reader、字段校验、Argon2id 编码后，在 AuthTransactions 插入 ACTIVE 账号。A1 的 NULL 凭据记录不激活。登录通过 AuthenticationManager、PasswordLoginProvider、UserDetailsService 与 PasswordEncoder，验证成功后锁玩家复核凭据并替换唯一会话；密码运算不占用行锁。

每个受保护 HTTP 请求由 OpaqueTokenAuthenticationFilter 读取单一 Bearer Header，查询 token 哈希及账号/会话状态，建立无秘密的 AuthenticatedPlayer 和 SecurityContext。GET `/api/v1/me` 只使用 principal 的 playerId；无 Servlet Session、Basic、表单登录或 Cookie/Query 认证回退。过滤器错误与 Controller 错误分开捕获，使用同一固定 JSON 错误体。

刷新、退出与密码登录统一按玩家 → 会话 → refresh 顺序锁定。轮换事务保留已消费哈希用于重放检测；重放撤销先提交，再在事务外返回 401。V2 新建认证表，V1 不变，Mapper 与 Spring 事务共用 DataSource。SecureRandom 原始 token 只出现在成功响应，数据库保存 SHA-256 哈希；密码独立使用 Argon2id。

HTTP 认证与持久化由 A2/A3 实现；其后的 B02.2-A 已接安全 WebSocket，B03-A 已接 WAITING 大厅，这些范围及 G03-S1/S2 已合入 main。具体完成程度统一见[开发进度与路线图](server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。

## 服务端房间所有权

**当前大厅实现：** RoomManager 单例的 synchronized 方法保护房间/玩家双索引；Handler 的连接注册表锁把当前连接校验、房间变更与排队串行化。房间快照/收件人在房间锁内取得，方法返回后仍在注册表锁内入队，网络 send/close 在两把业务锁外。每连接 ArrayBlockingQueue 上限 256，CAS 保证一个发送者，finally 释放后再检查队列。没有独立后台消费者，发送调用线程仍可能被网络阻塞；pendingSends 通知与服务器总连接数没有同样的全局上限。见[工程档案 H-010](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#chapter-2)。

B04 将成员、双索引和四态转换统一交给 RoomManager Monitor。`GameRoom` 检查调用者持有同一把锁。大厅沿用 `connections → rooms`，认证变更在其外使用玩家段锁。B06-C 内部结束依次进入 FINISHED、CLOSED，并在同一房间临界区释放两个玩家索引。

B06-C 的 `RoomMatchService` 从真实 WAITING 房间捕获候选，在锁外准备 `SharedWorld`、loop 和预登记任务。按双方授权段号顺序取得锁并查库，最后在 `connections → rooms` 复核原房间版本、READY、绑定和期限，一次发布 RUNNING、matchId、loop、内部开始事件和调度资格。世界计算及复制快照在同房 CAS 内、共享 Monitor 外执行。每步仅使用原批次，`TickResult.inputs()` 用于诊断。

内部结果在同一 RoomManager Monitor 内检查当前运行时、递增 tick 并入队。终止封闭结果接纳后回收运行时，已准入的计算可以返回，其迟到结果被拒绝。服务关闭与发布在同一边界排序，取消和执行器关闭在业务锁外。详见 [B06-C 源码指南](server/B06_C_MATCH_LIFECYCLE_GUIDE.md)。

### B06-D、B07、B09、B10 后续设计

WebSocket 线程解析消息、验证连接身份和房间成员资格，把校验过的有界指令入队。由每个房间的逻辑执行者统一处理房间状态、玩家输入、生成、移动、碰撞和结算。多个房间可共用调度线程池，同一房间的步进须串行。准备、退出、断线和重连等状态变更也交由该执行者处理。

逻辑步以桌面版 40 ms 为起点。执行者应用输入前复核当前对局和连接，按确定顺序推进生成、移动、碰撞、伤害及结算，再生成不可变快照和事件。掉线保留期、连接替换、结束与回收也由同一执行者处理，避免旧连接的已入队操作作用于恢复后的战场。

逻辑循环外异步发送状态和写入 MySQL。慢连接只保留待发送的最新全量快照，房间状态和结束消息按可靠顺序发送，持续积压时关闭连接并走恢复流程。数据库使用同一份结算按对局与玩家去重，两人记录同事务写入。具体字段和恢复顺序见[协议草案](PROTOCOL.md)。

## 构建取舍

统一 Gradle 多项目可共享一个 Wrapper，依赖可直接写成 `project(...)`。其根构建会引入 Android 插件和 SDK 的配置，对仅做 Java 开发的环境增加耦合。

本仓库选择三个独立 Gradle 工程，各自使用固定版本的 Wrapper。Android 和服务端在 `settings.gradle` 中通过 `includeBuild('../game-core')` 引入共享工程。Gradle 将两端声明的 `edu.hitsz.aircraftwar:game-core` 依赖解析到同一个本地工程。各模块可独立导入和运行构建，开发者仍需 Clone 完整仓库。升级 Gradle 时同步维护三套 Wrapper。

当前固定 Gradle 8.14.3、Spring Boot 3.5.16 和 Android Gradle Plugin 8.13.2。构建 JVM 统一使用 JDK 21；核心通过 `--release 11` 限定字节码与 JDK API，Android Java 源码级别为 11。Android 新引入的标准库 API 还须验证最低 API 26 上的可用性。

参考：[Gradle Composite Builds](https://docs.gradle.org/current/userguide/composite_builds.html) · [Spring Boot 构建要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html) · [AGP 兼容性](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
