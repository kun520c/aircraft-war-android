# B11 Java 后端最终验收

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/B11_Java后端最终验收.md) · [游客版源码入口](README.md)

**阶段记录**　这是 B11 候选分支的验收收据，适合复核数据库故障、进程重启和并发场景。核对时请先区分本页的测试提交和随后正式合入的主线提交。 [对应测试 · CoopProcessRestartTest](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopProcessRestartTest.java) · [现行协议](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md)

2026-11-22，北京时间。本次验证提交为 `695514f1a29b9228244b7e849569a3822a815954`，依赖 R5 的 `ab917ce989cc68a80119e65a40c4c47c206a0d4b`。本报告与机器收据随 B10 分支交付。[Draft PR #35](https://github.com/kun520c/aircraft-war-android/pull/35) · [机器可读的测试及构建收据](B11_自动化验收收据.json)

## A. 完成状态

B10-A 的迁移、单机补传与查询通过 52 项阶段测试。B10-B 的双人事务、真实战斗、故障和重启通过 17 项阶段测试。两个门槛通过后，B11 从清理后的构建输出执行两模块全量回归，共通过 972 项。Java 后端业务开发完成，可交组员评审和 Android 联调。正式主线集成和课程设备验收见 J 节。

## B. 新增功能

单机离线对局由 Android 保存，恢复原账号后向 `POST /api/v1/scores/solo` 补传。服务端把来源标为 CLIENT_SOLO，进行字段和重复键校验。客户端上报分数的真实性仍依赖客户端。联机自然结果由服务端标为 SERVER_COOP，自动保存各自贡献。三个成绩接口均使用 Bearer，玩家身份来自已认证 principal。

`GET /api/v1/leaderboards` 按指定模式和难度返回合资格成绩记录，同一玩家可以多次上榜。`GET /api/v1/me/matches` 按当前玩家查询，支持模式与难度筛选。两者默认每页 20、最多 100 条，空页返回空数组。来源、昵称、对局标识、时间及联机贡献均有可直接解析的字段。[C05 契约与样例](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md#b10-scores)

## C. 数据库与升级

V3 新增一张 InnoDB 表 match_score。id 为稳定自增主键，player_id 外键引用正式账号，mode 与 match_id 表示命名空间和对局，difficulty、score、finished_at、leaderboard_eligible 表示成绩，coop_slot、outcome、reason、final_tick、boss_damage、boss_killer 表示席位及权威贡献。finished_at 保留协议的 UTC Unix 毫秒。来源从 mode 唯一映射。

- 唯一键 (mode, match_id, player_id) 阻止原玩家重复落行。第二个唯一键 (mode, match_id, coop_slot) 配合 1、2 两个固定席位，阻止相同 matchId 改换整组玩家后新增两条。SOLO 的席位为 NULL。
- 榜单索引按 mode、difficulty、leaderboard_eligible、score DESC、finished_at ASC、id ASC 排列。历史索引按 player_id、finished_at DESC、id DESC 排列。查询只使用绑定参数，并显式投影 DTO。
- 在一次性 MySQL 中先启动原 R5 JAR，以 V1/V2 创建账号，再以本轮 JAR 升级 V3。原账号登录后 playerId 相同。历史 Flyway 校验值仍为 37197100 和 -58220741，V3 为 2031563899。迁移使用独立 DDL 用户，运行时对账号表仅授予 SELECT/INSERT/UPDATE，对成绩表仅授予 SELECT/INSERT。健康检查为 UP。[迁移与 SQL](B10_成绩与排行榜源码指南.md)

## D. 一局 COOP 如何写库

1. SharedWorld.step 在同一个世界结算双方子弹、命中、击杀和分数。RoomGameLoop 返回不可变快照，RoomManager.completeStep 接纳这个游戏步。
2. 击败 Boss、全员阵亡或限时结束时，endMatch 从已接纳的世界构造一次 MatchResult。在 ConnectionRegistry → RoomManager 的锁顺序下冻结终局并向两端排入 ENDED。
3. RoomMatchService.step 解锁后取消本局调度，把该结果交给 CoopScoreWriter。主动离开、认证失效、重连超时、异常和关停生成 ABORTED，均无正式成绩。
4. 独立线程调用 Spring 事务代理 ScoreService.saveCoop。按 UUID 固定两个席位，在一个 READ COMMITTED 事务中写两行。首条键冲突时读回整对记录，原始字段一致即可确认，改人、改分、改贡献或改结算都会拒绝覆盖。
5. 两名玩家可以各自通过个人历史查询同一 matchId，排行榜按各自分数排序。WebSocket 的 leaderboardEligible 表示资格，REST 查询到同场记录才可显示“已同步”。[逐类源码入口](B10_成绩与排行榜源码指南.md)

## E. SOLO 补传与并发

全量验收中，8 个同账号请求同时提交同一键，取得 1 个 201 和 7 个 200，八份回执的 recordId 均为 32。替换账号登录后原 Token 返回 401，原账号新 Token 仍能以相同内容取回原记录。同键改分、难度或完成时间分别返回 409。不同账号可复用同一个 clientMatchId，各自历史只有自己的记录。打包服务上实际执行 Android 指南，同样得到 201、200，改分重试返回 409，个人历史与榜单中的单机记录逐值一致。[可执行请求](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/Android接入与双端联调指南.md#b10-android)

## F. 可靠性边界与故障实测

- 对第二个 COOP 席位注入真实 MySQL CHECK 失败，独立查询为零行。解除故障后两行一并提交，再次交付仍是 ID 16、17。四个并发事务重放同局最终两行，改换成员、贡献或结果均不能覆盖。
- 暂停本次测试的 MySQL 容器，普通 Boss 自然结算后出现持久化重试。此时下一房间已经推进到 tick 8。恢复数据库后原局 `c35bc97b-c7e1-48f3-859d-16ecd13402ef` 的两行均可查。
- 在另一场已收到 ENDED 后，先确认其 INSERT 正在等待数据库表锁，再强制结束拥有该比赛的 JVM。连接同一 MySQL 启动新 JVM，旧 Token 返回 401，原账号重新登录取得完全一致的两份个人历史和 COOP 榜单。原先已提交的 1 条 SOLO 与 4 条 COOP 都保留，提交前终止的 `85d22bfd-8081-4c17-8e60-7c945ae4e6d7` 为零行。
- 单写线程、64 个排队位置，短时故障最多尝试三次。队满、永久错误、重试耗尽和关停未处理项均有 matchId 日志与分类计数。正常关停最多等待五秒，超时记录排队和在途状态。提交结果未知时按 matchId 核对。JVM 堆中尚未提交的结果可能丢失，恢复窗口和重放去重均无法替代持久交接。[故障源码及后续成本](B10_成绩与排行榜源码指南.md#故障如何判定)

## G. 全量测试与运行证据

2026-11-22 13:29:00 至 13:33:38 CST，实测 macOS 26.7.1 arm64、Temurin 21.0.13、Gradle Wrapper 8.14.3、Docker Engine 29.9.2、Testcontainers MySQL 8.4.7。本机回环运行真实 Java HTTP、WebSocket v2 和 Tomcat。两个模块依次执行以下命令，按 XML 套件与 testcase 双计数。

```sh
(cd game-core && ./gradlew clean test build --offline --no-daemon --console=plain)
(cd game-server && ./gradlew clean test build --offline --no-daemon --console=plain)
```

- Core 41 套，执行 465，通过 465，失败 0、错误 0、跳过 0，构建 10 秒。
- Server 46 套，执行 507，通过 507，失败 0、错误 0、跳过 0，构建 4 分 18 秒。阶段门禁的 52 和 17 项与全量重叠。
- 普通 Boss 在 tick 158 击败，双端逐值对齐 157 个共同快照。两人得分 130、20，实际 Boss 伤害 60、120，matchId `915b3fab-6422-4416-9e50-1dabd0ac7522`。困难在 tick 212 击败，对齐 211 个快照，两人得分 140、10，伤害 100、150，matchId `797ae136-4dce-4fb3-9411-70385df016ad`。数据库、双方历史和分类榜单逐字段对照 ENDED。固定种子和测试出场节奏，实际碰撞、伤害、射击和最后一击由 Core 计算。
- 心跳静默和物理断线分别从 tick 111、87 接回同一世界，均在 tick 156 胜利。队友离线期间自然胜利、恢复领取相同终局、原子双人开局、旧终局先于下一场、Logout、重登、禁用和完整 STATE 字段均通过。
- 64 房间、128 条真实 WS、4 次重连，64 次 PING 的中位数 132 µs、p95 为 228 µs，正常关停 8 ms 后 writer 为零。另用门闩阻塞 8 个 writer，第 9 个健康连接 3.489 ms 收到新 tick。320 次手动推进的 p95/p99 为 187/240 µs。慢写关停 2519 ms 后 writer 为零。数值来自本机单次样本。
- 阶段调试曾遇到 JSON 数字节点的 Java 类型差异、无 Boss 时省略击杀者字段、测试账号无法创建触发器，以及跨 JVM 夹具等待父进程注册表。改为核对协议数值和字段、用测试 CHECK 验证第二条写入、用新进程首帧确认握手。修正后两个门禁和全量均通过。

原始收据包保存在 `~/Documents/Reports/aircraft-war-android/2026-11-22-B11-后端验收收据.zip`。其中有两模块 87 份全量 XML、阶段 XML 与日志、SHA-256 清单、Flyway 升级记录、真实 HTTP 回执与 PR 链核对记录。Core 日志、Server 日志和 Boot JAR 的 SHA-256 已写入版本管理的收据。[机器收据](B11_自动化验收收据.json)

收据 ZIP 的 SHA-256 为 `14244f9390f0be5144882ccabf24aebbd7dfb3d22af1c73cc9d82f1b02f3ce05`。已复核 54 份 Markdown、847 个相对链接、159 个本地章节锚点和 16 个固定 GitHub 锚点。协议与 v2 指南中的 28 个 JSON 样例均可解析。另将 6 个成绩样例与实收回执、公开 DTO 和 Boss 贡献语义交叉核验。

## H. Java 简洁性

使用 JDK 21 语法树比较 R5 与本次 Server 生产源码。文件 38 → 43，普通类 35 → 39，record 33 → 37，接口 5 → 6，enum 仍为 9。显式方法 240 → 266，显式构造器 40 → 44。统计包含嵌套类型，排除编译器生成的访问器。5 个新增文件中共有 25 个显式方法，另一个净增方法是原 JSON Reader 的有界对象读取入口。

新增一个成绩表、两个 REST 错误码和一个有界后台执行器，复用原来的房间状态、对局结算、会话和 Spring 事务。后台线程保留当前 matchId 供停机记录，状态标签用于计数。网络 writer、Core 世界规则和协议帧结构沿用 R5。数据库唯一约束、双行事务和有限重试各对应一项已复现的失败场景。

## I. GitHub 与正式集成

分支 `feature/b10-score-leaderboard` 的直接 base 是 `review/r5-final-acceptance`，Draft #35。三个独立回退点按顺序为 `7f731887664b0da640d64135a12f2f8dca3389bb`（V3/REST），`e384e016de1af69b3d025cee6f4c6fbf0cd5cdcd`（联机持久化）和 `695514f1a29b9228244b7e849569a3822a815954`（事务、故障及独立 JVM 端到端）。交付文档随后的提交可在 PR 的 Commits 核对。[Draft PR #35](https://github.com/kun520c/aircraft-war-android/pull/35/commits)

本轮核实 #23 至 #34 均 OPEN/Draft、原 base 可合并、零已提交 review。main 的 `10fafc1a` 起，依次是 #23 `ca0db137`、#24 `fe0907f0`、#25 `5d3c7444`、#26 `0ff91a1f`、#27 `02622ed6`、#28 `4de13ade`、#29 `59b07c1b`、#30 `5bc30c7d`、#31 `0e33918e`、#32 `632bc39e`、#33 `d92c14a5`、#34 `ab917ce9`。相邻 PR 的真实父子关系与祖先检查全部通过。#35 接在 #34 后面。每次上游合并后重新核对后继差异、双方审核和两模块回归。[正式集成步骤](GitHub分支集成与历史记录.md#b11-integration)

## J. Android 交接与课程剩余工作

Java 后端已交付账号、战斗 v2、成绩及故障语义。Android A07/A12 仍需在设备上验证本地存储、原账号离线补传、来源展示和两种同步状态。A08–A11/C07 需两台真机演示同房 Boss、断线恢复、结算与跨账号查询。APK、组员仓库外实现情况、部署 HTTPS/WSS、真实校园弱网和切网体验均待双方验收。公共 Core、C05、正式 PR 集成与课程演示仍需两人审核。[Android 接入与可执行样例](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/Android接入与双端联调指南.md#b10-android)
