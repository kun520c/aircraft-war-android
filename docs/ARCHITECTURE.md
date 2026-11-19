# 架构与构建

当前学习入口：[中文文档导航](文档导航.md)。B06-B/C/D、B07、B09 和 R1 位于未合并的 Draft 链；main 范围与当前证据见[长期进度](server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。

## 模块与数据流

- `game-core` 承载纯 Java 11 游戏模型及规则。单机迁移已随 PR #7/#8 合并，包括三档难度、实体/碰撞、射击/道具、Boss、成长/冲刺及不可变世界视图。旧 `CoreWorld` 每世界仍只有一名英雄；B06-A 新增 `SharedWorld` 的双玩家实体、稳定关联与不可变快照，复用现有实体/视图。B06-B Draft 在内部 loop 接入权威移动和按步快照。B06-C 分支把双玩家世界接到内部原子开局和共享调度。B06-D 分支已接入最小战斗网络，game-core 不包含网络 DTO。见 [B06-A](server/B06_A_SHARED_WORLD_GUIDE.md) 和 [B06-B](server/B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md) 指南。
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

**当前网络实现：** RoomManager Monitor 保护房间/玩家双索引；短临界区沿用 ConnectionRegistry → RoomManager。Handler 认领 START/运行中 LEAVE 的原 seq、Binding 和原运行时后，退出所有 Monitor 与单玩家授权边界，再进入应用服务的最终复核。普通 WAITING 命令仍在单玩家授权内处理。MOVE/ACTION 只按原会话和原 seq 构造 PlayerInput，沿用 loop 的内存准入。

每连接 outbox 容量 256；8 个发送线程、128 个待执行任务、128 条保留发送状态的连接（包括尚未退出的旧发送）。同连接 CAS 只保留一个 drain，无额外 pendingSends 队列。空队列检查和释放发送权同锁进行，消除丢唤醒及停机重提交窗口。实际串行发送才分配全连接 seq；Tomcat 写超时 2000 ms。游戏调度与事件消费都不执行阻塞网络 I/O。详见 [B06-D](server/B06_D_BATTLE_NETWORK_GUIDE.md)。

B04 将成员、双索引和四态转换统一交给 RoomManager Monitor。`GameRoom` 检查调用者持有同一把锁。大厅沿用 `connections → rooms`，认证变更在其外使用玩家段锁。B06-C 内部结束依次进入 FINISHED、CLOSED，并在同一房间临界区释放两个玩家索引。

B06-C 的 `RoomMatchService` 从真实 WAITING 房间捕获候选，在锁外准备 `SharedWorld`、loop 和预登记任务。按双方授权段号顺序取得锁并查库，最后在 `connections → rooms` 复核原房间版本、READY、绑定和期限，一次发布 RUNNING、matchId、loop、内部开始事件和调度资格。世界计算及复制快照在同房 CAS 内、共享 Monitor 外执行。每步仅使用原批次，`TickResult.inputs()` 用于诊断。

内部结果在同一 RoomManager Monitor 内检查当前运行时、递增 tick 并入队。终止封闭结果接纳后回收运行时，已准入的计算可以返回，其迟到结果被拒绝。服务关闭与发布在同一边界排序，取消和执行器关闭在业务锁外。详见 [B06-C 源码指南](server/B06_C_MATCH_LIFECYCLE_GUIDE.md)。

### B06-D 投递与生命周期

RoomManager 在原子开局时同时保存最小 MatchDelivery，固定原 matchId/roomId，保留当前双方 Binding；不保存世界，不按玩家 ID 自动转投新连接。B09 仅在通过原会话校验的显式 RESUME 提交中原子替换对应收件人。结束立即设置投递终止状态，防止已出队或未发送快照迟到；原房间索引仍立即清除。单一 Spring SmartLifecycle 消费者从容量 256 的 FIFO 读取，在 Monitor 外显式映射 DTO，再交每连接 outbox。处理 Ended 后释放上下文，最多保留 256 份。

GAME_STARTED 必须先于本局快照；快照 tick 严格递增，关键结束入队时清掉本局积压的普通快照；B09 恢复全量基线保留在紧随其后的 GAME_ENDED 之前。在途发送可完成，串行发送器保证它不能越过 GAME_ENDED。每次入队和发送准入都复核原 Binding；撤销/到期连接关闭；新连接仅在 B09 显式恢复成功后取得本局投递资格，不能接收恢复基线之前的迟到快照。转换或投递异常关闭受影响连接、结束对应局并继续消费；消费者不可恢复故障停止战斗传输并记录日志。停机先停止开局和调度、排入保留结束事件，再排空消费者，限时等待发送，最后关闭连接与执行器。

B06-D 交付时的 DTO 只有两架飞机和最小生命周期通知。B07 现已扩展为真实实体、个人分数、DASH 和统一结果，仍使用原消费者/outbox，真实 socket 主链与受控 Mock 反压分别验证。

### B07 共享规则与结算边界

一个 SharedWorld 管理两架 HeroAircraft、一批普通/精英、唯一 Boss 和带 ownerPlayerId 的子弹。SharedBattleRules 只读取旧难度数值钩子，不构造 CoreWorld。玩家小数中心与独立 DASH 计数保存在世界，射击/实体/碰撞复用旧实现。稳定的实体生成顺序决定同一步最后一击，10/100 分奖励仅执行一次。EASY 时限、MEDIUM/HARD 首个 Boss、全部阵亡形成自然终局。

RoomGameLoop 原 CAS 覆盖输入应用、全部世界计算和不可变快照。RoomMatch.settledWorld 记录已被生命周期接纳的最新状态，独立于快照 FIFO 是否能排队；RoomManager.completeStep 同锁接纳与条件结束，endMatch 在资源清理前复制 MatchResult。退出先结束则丢弃整个迟到步，正常终局先结束则之后退出不能覆盖。结果只含值，不把实体、连接或凭据带入 DTO。更多顺序、范围与学习入口见 [B07 指南](server/B07_SHARED_COOP_BATTLE_GUIDE.md)。

<a id="r1-movement"></a>
### R1 的方向和输入归属

`RoomGameLoop.submit()` 校验连接、成员、房间、对局和序号后入队。`tickOnce()` 在固定步取出仍有资格且排队不足 1 秒的输入。按 FIFO 遇到 DASH 时记下当时的方向，后续 MOVE 仍可成为本步最后的普通方向。世界计算在房间执行权内、共享锁外完成。

`SharedWorld.PlayerAircraft.moveDirection` 是普通方向的唯一持久状态，初始为 CENTER。`step()` 把本步采纳的方向写到飞机，`advancePlayer()` 优先推进已开始的 DASH，随后沿普通方向移动。`markOffline()` 撤销成员连接，`detach()` 清除待处理输入和连接计数。认证和离线回调均无需写游戏世界。

### B09 原会话恢复与授权续接

一个房间仍只持有原 SharedWorld、loop 和 matchId。Member 保存原 sessionId/authVersion、绝对会话期限及首次离线截止点；Binding 表示当前 Access 与传输资格。正常 Refresh 的事务 beforeCommit 在 `connections → rooms` 下置 pending、标记离线、清除待处理输入并失效旧 Binding；afterCompletion 区分轮换/撤销，事务结果不明也不复活旧 Binding，恢复必须在玩家协调锁内重新查库。撤销提交直接条件结束原局，数据库永不进入 40 ms 游戏循环。

RESUME 沿原低频认证边界，非阻塞 CAS 检查 loop 已计算 tick 与 settledWorld 一致；忙则 SERVER_BUSY，释放共享 Monitor 后由客户端新 seq 重试。同一恢复提交更新 Member、participants、MatchDelivery、Flight 与 outbox，按 ROOM_STATE → GAME_STARTED → 已接纳不可变全量 SNAPSHOT 排队。恢复的有限 DTO 投影在此短提交内完成；JSON 字符串序列化、网络 I/O 和世界计算均在共享 Monitor 外。不跨线程读取可变世界，不复制第二个战场。

复用每秒扫描：合法活动静默满 30 秒即撤销连接输入资格，首次确认离线起保留 30 秒。离线飞机沿已采纳方向移动并正常承受伤害，自动射击暂停，已发子弹继续飞行和计分。自然 MatchResult 最多缓存 512 个按账号/原会话隔离的条目，期限为结束后 30 秒与原离线截止的较早者；新建/加入房间和撤销清旧结果。详见 [B09 设计、竞态与证据](server/B09_运行中断线恢复与安全续战.md)。

B10 仍待开发：在循环外消费 MatchResult，按 matchId/playerId 幂等、双人成绩同事务。leaderboardEligible 只是业务资格，ranked 仍 false；短时恢复缓存不是可靠写库队列。没有成绩数据库、外部 MQ 或新生命周期框架；公共协议和多人规则仍待组员审核。

## 构建取舍

统一 Gradle 多项目可共享一个 Wrapper，依赖可直接写成 `project(...)`。其根构建会引入 Android 插件和 SDK 的配置，对仅做 Java 开发的环境增加耦合。

本仓库选择三个独立 Gradle 工程，各自使用固定版本的 Wrapper。Android 和服务端在 `settings.gradle` 中通过 `includeBuild('../game-core')` 引入共享工程。Gradle 将两端声明的 `edu.hitsz.aircraftwar:game-core` 依赖解析到同一个本地工程。各模块可独立导入和运行构建，开发者仍需 Clone 完整仓库。升级 Gradle 时同步维护三套 Wrapper。

当前固定 Gradle 8.14.3、Spring Boot 3.5.16 和 Android Gradle Plugin 8.13.2。构建 JVM 统一使用 JDK 21；核心通过 `--release 11` 限定字节码与 JDK API，Android Java 源码级别为 11。Android 新引入的标准库 API 还须验证最低 API 26 上的可用性。

参考：[Gradle Composite Builds](https://docs.gradle.org/current/userguide/composite_builds.html) · [Spring Boot 构建要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html) · [AGP 兼容性](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
