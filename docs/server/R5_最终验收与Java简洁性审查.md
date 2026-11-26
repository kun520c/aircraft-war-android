# 飞机大战 R5 最终验收与 Java 简洁性审查

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/R5_最终验收与Java简洁性审查.md) · [游客版源码入口](README.md)

**阶段记录**　这是 R5 的后端收口记录。学习者可读六条调用链，评审者可查当时的代码与测试范围。后续 B10 加入成绩持久化，最终数量见主线收据。 [源码入口 · RoomMatchService](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomMatchService.java) · [现行协议](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md)

**页内导读**　[A. 总体结论](#a-总体结论) · [B. Python 文件与非 Java 工具](#b-python-文件与非-java-工具) · [E. 问题与处理](#e-问题与处理) · [I. 尚未完成的课程事项](#i-尚未完成的课程事项) · [J. 个人源码学习验收](#j-个人源码学习验收)

本页保留该阶段的协议和验收证据。当前成绩接口与 Java 后端整体验收见 [B10 源码指南](B10_成绩与排行榜源码指南.md) 和 [B11 测试收据](B11_Java后端最终验收.md)。

2026-11-20，北京时间。验收分支 `review/r5-final-acceptance`。#33 仍为 Draft，base 是 R3 的 `632bc39ec5138b0b0f968511686abe29f03d4a45`，R5 从其 head `d92c14a5e4e61d832b4362907d851dedeb206582` 开始。R4-B 的 `a5551b2e168bb4cae36e900179227d99c1b5a37d` 是历史 v1 回退点，已核对其祖先关系。[R4 Draft #33](https://github.com/kun520c/aircraft-war-android/pull/33)

## A. 总体结论

**GO，限当前 Java 后端工程验收。** 未发现已确认且未解决的 P0/P1。四个生产文件的局部修订便于按命令和 STATE 阶段读代码。Core、Server 从干净输出重跑，分别通过 465 和 497 项。真实双客户端、隔离 MySQL、原局恢复、终局顺序和容量场景通过。构建、测试和运行都使用 Java 工程自带流程。

正式集成仍需双方审核公共 Core 和 v2 约定。Android 双真机、部署后的 HTTPS/WSS、校园弱网及课程结题待验收，B10 排行榜和战绩入库未实现。

## B. Python 文件与非 Java 工具

R4 的 GitHub 递归树包含 357 个文件，查询结果未截断，`.py`、`.pyc` 和 `.pyo` 均为 0。R5 隔离检出的已跟踪、非忽略未跟踪、已忽略三组中也均为 0。检查 R1～R4 的四个现存 worktree，三组结果同样均为 0。课程目录的测试证据和交接压缩包目录项未发现额外 `.py`。

盘点范围内发现 62 个仓库外脚本。下列前缀与各文件名合起来是本机路径，均保留在原位置。

| 位置 | 文件与用途 |
| --- | --- |
| `/private/tmp/aircraft-r1.5sE6YLXk/` | `receipt.py` 汇总测试收据。 |
| `/private/tmp/` 下 R2 | `aircraft-r2-20261119-` 前缀的 `auth-tests.py`、`auth.py`、`battle-tests.py`、`battle.py`、`current-docs.py`、`docfix.py`、`final-boundaries.py`、`lobby-binding.py`、`lobby-close.py`、`mapping.py`、`r2-guide.py`、`race-tests.py`、`recovery-race.py`、`status-docs.py`、`tracker.py` 是当时的批量编辑辅助。`aircraft-r2-doccheck.py`、`aircraft-r2-generate-receipt.py`、`aircraft-r2-metrics.py` 做文档核对、收据和统计。 |
| `/private/tmp/aircraft-r3.7GH4uV/` | `activity.py`、`behaviors.py`、`check_runtime_docs.py`、`checks.py`、`cleanup.py`、`docs.py`、`docs_refine.py`、`extra.py`、`finish_tracker.py`、`guide.py`、`handler.py`、`input.py`、`last_source.py`、`network_tests.py`、`prod.py`、`races.py`、`receipt.py`、`record_doc_check.py`、`recover_tests.py`、`report.py`、`tracker_base.py`、`units.py`。用于阶段性编辑、恢复测试和验收文档核对。 |
| `/private/tmp/aircraft-r4a-qa.ULjA2S/`、`/private/tmp/aircraft-r4bc.hROhur/` | 前者 `verify_design.py` 核对 R4-A 草案和锁图。后者 `audit-code.py`、`audit.py`、`receipt.py`、`verify-docs.py` 用于静态统计、文档和测试收据，所在目录还保留历史 XML、报文和 Gradle 日志。 |
| `/private/tmp/` 下 B06-D、B07、B09 | `b06_d_check_docs.py`、`b06_d_docs_update.py`、`b06_d_protocol_update.py`、`b06_d_tracking_update.py`、`b07-docs-qa.py`、`b07-docs-rest.py`、`b07-docs.py`、`b09_docs_cases.py`、`b09_docs_protocol.py`、`b09_docs_status.py`、`b09_finalize.py`。用于历史阶段编辑和文档验收。 |
| `~/Documents/University/实验课/软件构造实验/` | `2026-11-15-D01-测试证据.lPaBQc/aircraft-d01-linkcheck.py`、`2026-11-15-D01-测试证据.lPaBQc/aircraft-d01-verify.py`、`2026-11-16-B07-测试证据.qjImws/documentation-check.py`、`2026-11-16-B09-测试证据/check_markdown.py` 和 `aircraft-war-core-migration-evidence/m12-20261111/check-production-scope-api.py` 属于历史证据或迁移审查。 |

| 分类 | 处理 |
| --- | --- |
| Java 后端生产与 Core | 生产均为 Java，MyBatis Mapper XML、Flyway SQL 和 Spring 配置有明确运行用途。 |
| 正式后端测试 | JUnit 5、Spring Boot Test、Java HTTP/WebSocket 和 Testcontainers MySQL。 |
| Gradle 和 Shell | 保留三个 Gradle Wrapper 和 Windows 启动器。`tools/migration-baseline/run.sh` 用 Java 验证旧桌面的几何基线，属于课程迁移工具。 |
| 一次性 Python 与旧生成物 | 属于仓库外验证、文档编辑或证据。正式构建、运行和复测无需这些脚本，也未新增 Python 文件或依赖。 |
| 历史证据和其他 worktree | 保留旧 XML、报文、日志、脚本和用户资料，以便复核历史阶段。R5 原始证据另存。 |

在 Gradle、Wrapper、Shell、应用配置中搜索 Python 和本机绝对路径引用未命中。开发指南原有的可选 Python 登录演示已改为可直接重跑的 Java HTTP 用例。[账号联调入口](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/开发环境与运行指南.md#正式账号-http-联调)

## C. Java 语法简洁性

| 位置 | 处理取舍 |
| --- | --- |
| `BattleWebSocketHandler` | 将 JOIN、READY、START、MOVE、DASH 分别写成普通字符串 `switch` 分支。读取一个 `case` 即可追踪请求字段、授权和实际方法。解析前后仍区分接收、锁内准入、锁外开局或取消。 |
| `BattleFrame`、`BattleNetworkDto` | 保留 `sealed interface` 和穷尽类型 `switch`，新增内部帧时编译器会要求补齐投影。复杂转换分到对应阶段的三个具名方法，玩家列表改用增强 `for` 循环。简单实体映射保留方法引用，DTO 保留 `record`，可选字段和显式 `boss:null` 的语义保持。 |
| `RoomManager`、`GameRoom` | 内部快照直接用 `RoomPhase`。清去从 v1 遗留、v2 不读取的 `matchId` 副本与三项心跳/恢复字段。每房间仍由原索引、阶段和 `RoomMatch` 管理，计时由运行逻辑维护。 |
| `ConnectionOutbox`、`SessionRegistry` | 保留原实现。outbox 有界，普通帧可合并，终局有保留名额，关键帧达硬容量时关闭受影响连接。认证低频锁与连接锁各保护独立提交范围。 |
| `RoomGameLoop`、`SharedWorld` | 保留固定步、输入 FIFO、持续方向、已采纳冲刺和在线条件。Core 继续用 Java 11，服务端的 `record`、平台 writer 和停机用虚拟线程位于 Java 21 模块。 |

Java 生产改动集中于四个文件，增 111 行、删 87 行。拆出阶段转换方法与分支会增加少量行数。工程仍用现有 Controller、Service、Mapper、房间和连接组件，沿着网络命令、房间提交、游戏步和 writer 四处设置断点即可开始阅读。`var` 留在类型容易从右侧看出的局部变量。并发代码保留显式锁和代次检查。

<a id="r5-call-chains"></a>

## D. 六条关键调用链

1. **登录与退出**。`AuthController` → `AuthService` → `PasswordLoginProvider` 验证账号和 Argon2id 密码。`SessionRegistry.login` 在账号写入成功后发布内存会话，按摘要和玩家 ID 索引同一个当前身份。`OpaqueTokenAuthenticationFilter` 从 Bearer 查 principal。退出、重登与应用内禁用在连接监视器内撤销旧身份及战斗资格，锁外取消对应调度任务。
2. **建房与开局**。`BattleWebSocketHandler.processBusiness` 验证各命令字段，`RoomManager.create/join/ready` 维护 WAITING 成员和反向索引。`RoomMatchService.start` 捕获双方 Binding 和房间版本，在锁外准备 `SharedWorld` 与任务，锁内检查两个登录仍有效并暂存两个 tick 0 帧。第二端容量不足时回撤第一端并保留双方准备。
3. **游戏步**。`PlayerInput` 保留可信 Binding、seq 与轴值，`RoomGameLoop.submit` 带入有界 FIFO。`tickOnce` 截取输入与在线集合后在锁外执行一次 `SharedWorld.step`。最后一次采纳的 MOVE 决定普通方向，DASH 取它在 FIFO 位置看到的方向。回中后停止。两端玩家、敌机、子弹和 Boss 都在同一个世界更新。
4. **投递**。`RoomManager.publishSnapshot/endMatch` 在连接与房间提交边界锁定具体 socket，把不可变 `BattleFrame` 放入其 `ConnectionOutbox`。普通 RUNNING 可合并，开局和 ENDED 保序。每条物理连接的 writer 取帧、经 `BattleNetworkDto.project` 转换，再在业务锁外编码和发送。
5. **接回原飞机**。`afterConnectionEstablished` 复核原登录、原成员与恢复期限。先处理过期的旧席，再替换 Binding。首条 STATE 来自当前 WAITING、已接纳 RUNNING、原登录可领取的 ENDED 或空闲 IDLE。旧 Binding 的迟到输入、异常与关闭回调不能修改新端。真实掉线期间清除未采纳的输入，已采纳方向及在途弹仍由原世界推进。
6. **结算**。`SharedWorld` 决定击中、伤害、得分、Boss 击杀者和自然结束原因。`RoomManager.completeStep` 以递增 tick 接纳快照并在同一提交竞争中调用 `endMatch`，`MatchResult.from` 读取最后已接纳视图形成不可变结果。随后入队、关房、释放两个玩家索引、取消任务。短时留存的自然结果按原登录领取。

连接监视器 → 房间监视器 → 单连接 outbox 是提交顺序。慢写、数据库账号操作、共享世界计算和任务取消有各自的锁外区段。房间索引与连接登记解决不同查找需求。`RoomMatch.settledWorld` 代表提交后的视图，`SharedWorld` 代表仍可能有一步正在计算的权威模型。结算只取前者，旧输入和写入按 Binding 隔离。现有结构能覆盖这些边界，无需新增协调层。[架构与锁边界](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/项目架构与模块边界.md) · [R4-B 的历史投递源码](R4-B_直接投递源码指南.md)

## E. 问题与处理

| 级别 | 文件、证据与影响 | 处理和验证 |
| --- | --- | --- |
| P0 | 固定基线及本轮回归未发现已确认的阻断故障。 | 覆盖与边界见 F、G、I。 |
| P1 | 启动、登录、双端原子开局、结算唯一性和恢复未发现已确认未解决的问题。 | 真实端到端加锁序门闩复核见 F。 |
| P2，P-029 | `BattleWebSocketHandler.handleTextMessage/processBusiness` 在锁外和锁内重复判断 socket，且数个分支需要再次看 type 才能知道具体校验。`Deferred` 额外携带 `ConnectionState` 已持有的 Binding。 | 保留锁内准入和结束后的接管检查，解析独立，分开命令，复用原状态的 Binding。协议错误顺序与最终授权检查由原握手、过期、非法字段和旧连接测试复核。 |
| P2，P-029 | `GameRoom.State` 持有 v2 不使用的旧字段，并将 `RoomPhase` 转成字符串再由 Handler 比较。`BattleNetworkDto.project` 一处同时展开三类 DTO 与多字段玩家 Lambda。 | 移除内部字段副本，保留枚举，按阶段投影。复核真实 WAITING/members 精确字段、首帧 `boss:null`、双端等值 RUNNING 和 ENDED。 |
| P2 | 开发指南指向 R3，仍用 Python 示例和 v1 历史数据库授权描述。分支约定只写独立任务。R4-C 示例响应 username 有大写。 | 同步 v2/R5 入口和父分支规则，用现有 Java 用例展示 HTTP，按 Mapper 实际访问说明账号表权限。登录示例使用规范小写，R4 实收战场与结算不改。 |

静态审查检查了入口引用、旧 DTO、待办标记、日志、绑定身份和两条锁链。额外保留的 writer/队列计数由停机日志或容量断言读取。`PlayerInput` 仍使用历史名称 `ACTION_INPUT` 并校验唯一离散动作 `DASH`，与输入模型测试成套。本轮保持此边界。发送异常只记录异常类型或比赛标识，解析异常通向通用协议错误，未发现记录原始 Token、密码或请求正文的日志调用。Flyway V1/V2 与 R4 对应文件一致。未引入新的生产状态、依赖及部署配置。

## F. 测试覆盖审计

覆盖以本轮已执行的用例和其中的业务断言为准。网络层用例在随机端口嵌入式 Tomcat 上使用 Java 客户端及独立 MySQL。门闩用例控制确切的顺序、时钟或写入口，并检查最终状态。

| 业务要求 | 对应生产代码 | 测试方法 | 关键断言 | 层次 | 剩余缺口 |
| --- | --- | --- | --- | --- | --- |
| 注册、登录、查询、退出、错密/禁用 | `AuthService`、`PasswordLoginProvider`、`SessionRegistry` | `AuthHttpIntegrationTest.registrationLoginMeAndBearerLogoutRoundTripKeepsIdentity`、`passwordsUseSaltedArgon2idAndDisabledOrUnknownFailuresAreIndistinguishable` | 注册/登录身份一致，退出后同 Token 返回 401。相同密码不同盐，禁用和未知账号响应一致。 | HTTP + MySQL | 设备凭据存储待验收。 |
| 旧 Token、严格到期、并发登录、容量 | `SessionRegistry.login/authenticate/logout/checkCapacity` | `AuthHttpIntegrationTest.laterLoginReplacesSessionAndDelayedOldLogoutCannotRevokeNewLogin`、`accessIsValidOnlyStrictlyBeforeFixedExpiry`。`AuthTransactionIntegrationTest.concurrentPasswordLoginsLeaveExactlyOneUsableSession`。`SessionCapacityHttpTest.fullRegistryAllowsReplacementAndReclaimsOnlyExpiredSessions` | 旧会话被拒，迟到退出不撤销新会话。等于截止时无效。并发后只剩一个凭据有效，满表仍可换登并回收过期条目。 | HTTP + MySQL、可控时钟 | 多 JVM 会话不在课程实现范围。 |
| 建房、加入、准备、退出、房主关闭 | `RoomManager.create/join/ready/leave`、`GameRoom` | `BattleWebSocketIntegrationTest.roomLobbySupportsCreateJoinReadyLeaveAndCloseWithRealAccounts`、`RoomManagerTest.hostLeavesClosesRoomAndReleasesBothIndexes` | 两人收到名单，房满及跨房拒绝，成员离开重置房主 ready，房主离开释放两人。WAITING 与成员 JSON 字段精确匹配。 | 真 WS + MySQL、单元 | 双真机大厅待验收。 |
| 开局及重复开局 | `RoomMatchService.start`、`RoomManager.captureStart/publishMatch` | `BattleNetworkIntegrationTest.startAdmissionErrorsNeverCreateASecondWorld`。`RoomMatchStartTest.twoCapturedCandidatesRaceAmongFullyConstructedWorldsAndLoserCancelsOnlyItsTask` | 单人、未准备、非房主、重复开局被拒。竞争中只登记一个有效世界，失败候选取消自己的任务。 | 真 WS + MySQL、门闩 | 无已知范围内缺口。 |
| 开局与撤销、期限和旧座竞争 | `SessionRegistry.requireCurrent`、`RoomManager.publishMatch` | `BattleNetworkIntegrationTest.claimedNetworkStartCannotCommitAfterCredentialMutation`、`RoomMatchStartTest.finalPublicationDistinguishesLobbyAndBindingChangesFromRepeatedReady`、`finalDeadlineIsSampledAfterTheLastBindingCheckAndPublicationPreparation` | 解锁准备期间撤销身份、换 Binding、改名单或关房，迟到开局不会提交。重复相同 ready 可继续。最终期限按提交前时间判定。 | 真 HTTP/WS + MySQL、门闩 | 无已知范围内缺口。 |
| 固定步、MOVE/CENTER/DASH 与 FIFO | `RoomGameLoop.submit/tickOnce`、`SharedWorld.step` | `RoomGameLoopTest.directionChangesDashAndCenteringRemainInOrderWithinOneStep`、`tickUsesFortyMillisecondsAndLateCallDoesNotCatchUp`。`BattleNetworkIntegrationTest.twoRealClientsHoldMoveCenterDashLeaveAndStartANewMatch` | FIFO 顺序影响冲刺取向。每次迟到也只走一个 40 ms 步。位移方向和长度、持续推进、回中静止及冲刺状态有数值断言。 | 单元、真 WS + MySQL | Android 摇杆采样频率待验收。 |
| 同场 Boss、贡献、得分与立即重开 | `SharedWorld`、`MatchResult`、`BattleNetworkDto` | `CoopBattleNetworkIntegrationTest.realAccountsShareEnemiesDamageBossSettleOnceAndStartAgain`、`naturalTimeLimitOrRealPlayerDeathsSendOneConsistentResult` | 逐字段比对同 tick 双端战场。两个玩家均造成实际伤害，Boss HP 到零，双方结果等值。新 matchId、旧操作拒绝。简单限时和全员失能也结算。 | 真 HTTP + MySQL + 双 WS，固定种子 | Android 渲染与玩法手感待验收。 |
| 最后一击与退出/撤销 | `RoomManager.completeStep/endMatch`、`MatchResult.from` | `CoopMatchLifecycleTest.naturalBossVictoryAndLeaveOrRevocationHaveOnlyOneWinner` | 四种顺序下前序提交获胜，退出先发生不会计入迟到伤害，只发一次 ENDED 并只取消一次任务。 | 真实 Core + 门闩 | 无已知范围内缺口。 |
| 开局两端容量原子性 | `RoomManager.publishMatch`、`ConnectionOutbox.stage/rollback` | `BattleNetworkConcurrencyTest.secondSocketOneSlotShortFailsStartForBothAndSameReadyPlayersCanRetry` | 第二端少一格时两端均无 tick 0，两个 ready 保留，腾出后重试成功。 | 受控 outbox + writer | 无已知范围内缺口。 |
| 合并、旧 END 与新局顺序、终局值完整 | `ConnectionOutbox.offer`、`RoomManager.endMatch` | `BattleNetworkConcurrencyTest.aNewOrdinaryTickStaysAfterAnInterveningControlFrame`、`severalUnsentEndsPrecedeEveryFollowingLobbyOnTheSameSlowSocket`。`CoopMatchLifecycleTest.saturatedSnapshotQueueRetainsActualBossScoresBeforeRoomCleanup` | 控制帧次序保留，多局积压终局不被下一房覆盖，普通帧丢弃也保留权威伤害和双方结果。 | 受控 writer + Core | 低带宽真实 socket 待验收。 |
| 64 房/128 连接、慢 writer、停机 | `MatchScheduler`、`BattleWebSocketHandler.drain/close` | `BattleCapacityIntegrationTest.sixtyFourLiveRoomsAdvanceOnRealSocketsAndShutdownWithinOneSharedBudget`。`BattleNetworkConcurrencyTest.eightBlockedWritersCannotDelayNinthAndRetiredWriterStillOccupiesSlot`、`shutdownUnblocksStalledWriteAndPreservesHealthyTerminalWithinOneBudget` | 128 个 writer、同房等值终局、停机归零。8 条未放行时第 9 条收到 tick，未退出的旧 writer 仍占容量，新端在槽位回收后可进。 | 真 WS + MySQL、受控传输 | 生产长时负载和公网慢链路未测。 |
| 原登录自动恢复、离线领取 | `RoomManager.prepareArrival/retainedEnd`、`BattleWebSocketHandler.initialState` | `RecoveryNetworkIntegrationTest.realBossBattleResumesWithSameTokenAndBothPlayersWin`、`teammateWinsWhileOtherPlayerIsOfflineAndOriginalSessionClaimsSameResult`。`RunningRecoveryTest.retainedResultsAreBoundedAndRevocationRemovesOfflineClaim` | 新端首帧同局，飞机实体、累计分数和伤害保留。旧端关闭回调无效。队友离线获胜后首帧等值 ENDED。容量与撤销可回收。 | 真 WS + MySQL、可控时钟和单元 | 物理关闭覆盖 TCP 正常断开。校园弱网和真机休眠待测。 |
| v2 字段、seq、旧 match/socket、重复结算 | `BattleWebSocketHandler`、`BattleNetworkDto`、`ConnectionRegistry` | `BattleWebSocketIntegrationTest.invalidStaleAndUnsupportedMessagesHaveExplicitSequencedErrors`、`oldPathRejectsEvenAnAuthenticatedWebSocketUpgrade`。`BattleNetworkConcurrencyTest.writeFailureAfterTakeoverCannotDetachReplacementOrInterruptItsInputs`。`CoopBattleNetworkIntegrationTest.realAccountsShareEnemiesDamageBossSettleOnceAndStartAgain` | 旧地址 403，序号错误准确关联。迟到失败不影响新 Binding。独立 Java 画面模型拒绝旧代次、旧局和重复结算。 | 真 WS + MySQL、门闩、独立 Java 画面模型 | Android 解析器须做同样的独立验收。 |
| 恶意 JSON、无效身份、伪造 playerId、凭据日志 | `AuthRequestReader`、`OpaqueTokenAuthenticationFilter`、`BattleWebSocketHandler` | `AuthValidationHttpTest.rejectsMalformedStructureWithoutCoercion`。`AuthHttpIntegrationTest.rejectionResponsesAndLogsNeverContainSecrets`。`BattleWebSocketIntegrationTest.malformedInputDoesNotBecomePingAndConnectionCanRecover`。`BattleNetworkIntegrationTest.forgedIdentityCrossRoomWrongMatchActionAndReplayAreRejected` | 畸形输入不执行业务、合法后续请求可继续。伪造字段/跨房和旧序号被拒，认证错误响应和日志不含凭据。 | HTTP/WS + MySQL | 部署代理和 TLS 配置需实测。 |
| 三档、碰撞、射击、道具及 Java 11 | `CoreWorld`、`SharedWorld`、难度、实体和射击/道具策略 | `DifficultyRulesTest.threeDifficultiesKeepTheirOwnHeroesCyclesAndBossRules`、`InstanceIsolationTest.twoOrdinaryHeroesDoNotShareLocationOrStatus`、`CollisionRulesTest.collisionThresholdsAreStrictAndSymmetric`、`ShootStrategyTest.circleFiresTwentyBulletsUsingTruncation`、`PropEffectTest.simpleFactoryCreatesAllFivePropsWithLegacySizesAndMotion`、`AuditFullReplayTest.fullStateAndEventsReplayDespiteAnUnrelatedWorldConsumingExtraRandomness` | 难度参数、实体独立及严格碰撞边界、射击弹道、五类道具、可确定回放。全量编译输出为 class major 55。 | Core 单元/回放、构建产物 | Android APK 本轮未构建，设备单机闭环待验收。 |

## G. 本轮构建、运行与收据

代码验收 HEAD `c234d592e804cfe0b5655797ac6688bd8a449581`。北京时间 12:06:44 开始，12:10:29 结束，按 Core → Server 依次执行以下命令。环境实测为 macOS 26.7.1 arm64、Temurin 21.0.13、Gradle Wrapper 8.14.3、Docker Desktop Engine 29.9.2、Testcontainers MySQL 8.4.7。Gradle 使用隔离缓存和本地已缓存依赖，Docker socket 使用当前 Desktop context。测试无复用容器，应用数据源使用新建专用数据库。

```sh
(cd game-core && ./gradlew clean test build --offline --no-daemon --console=plain)
(cd game-server && ./gradlew clean test build --offline --no-daemon --console=plain)
```

| 模块 | 测试套数 | 本轮通过/总数 | 失败 | 错误 | 跳过 | 构建时间 |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Core | 41 | 465 / 465 | 0 | 0 | 0 | 10 秒 |
| Server | 42 | 497 / 497 | 0 | 0 | 0 | 3 分 34 秒 |

- XML 按 `testsuite` 和实际 `<testcase>` 计数交叉核对并检查运行时间。用例中打印的 `R4` 是继承的日志标签。本轮第一次 Core 构建通过，Server 的两个测试文件还引用旧快照访问器，编译失败且服务端测试没有执行。修正后从新提交完整重跑，失败日志单独保留。
- Core 的 61 个生产 class 均为 major 55，`jdeps` 显示只依赖 `java.base`。Core 使用 JDK 21 的 `--release 11`，Android 的 Core 仍由相邻 Gradle composite 构建引入，Android 编译目标也为 Java 11。
- 本轮 Boot JAR 另在只绑定回环地址的全新 MySQL 8.4.7 容器中启动。应用 DML 用户与 Flyway 迁移用户分开，`/actuator/health` 实得 HTTP 200/`UP`，V1/V2 在新库均成功。测试进程和自建容器随后释放。

| 本轮观测 | 结果 |
| --- | --- |
| 普通/困难真实双端 | 分别比对 157/211 帧，两端在 tick 158/212 收到等值 VICTORY，总 Boss 伤害 180/250，总得分均为 150。两局均立即重开。 |
| 原 Token 恢复 | 心跳静默、物理断开分别从 tick 117/87 接回同一世界，均在 156 自然胜利。离线队友取到与在线端相同的首条 ENDED。心跳边界推进可控时钟并等待真实调度扫描。 |
| 容量和健康停机 | 64 房间、128 条真实 WS、4 次重连。64 次 PING 中位 135 µs、p95 345 µs。关停 9 ms，双方都收到 SHUTDOWN，writer 归零。 |
| 8 个阻塞 writer | 使用门闩阻塞写入口，全部释放前第 9 端于 3.068 ms 收到新 tick。320 次手动推进 p95 222 µs、p99 316 µs。模拟忽略中断的慢写关停 2509 ms 后 writer 归零。 |

上述耗时是这次本机样本。真实 WS 用例验证了本机网络与 Tomcat，慢 writer 使用受控传输。测试夹具固定种子或 Boss 出场节奏，伤害、位移、子弹和结算由真实 Core 计算。

原始证据保存于 `~/Documents/University/实验课/软件构造实验/2026-11-20-R5-验收证据.zip`。其中包含本轮 `core.log`、`server.log`、83 份 JUnit XML、逐文件 SHA-256 清单、汇总 JSON、首次 Server 编译失败日志及打包服务检查。Git 提交保留本节收据。

- 证据 ZIP SHA-256 `818956ac37f345d2386cd48c4aa7b6ffff50cdeec0a877ccf551e776bf45fe66`
- `core.log` SHA-256 `c34ea32e41b20133454060e05a83f2eb9d2748048615b66ac2108a500e415ac4`
- `server.log` SHA-256 `fdae5e246203c4b77c4a0b1febff73098abe3c8d032e8c5750b66c1ec36091de`
- Boot JAR SHA-256 `4b848f5d0c64bba381d6d00112d8484613c3346c00aa40c11f9175102a58ca57`

<a id="r5-git"></a>

## H. 文档、GitHub 与集成计划

- `7f7ceb948de008810b5ea9d67d1e010a4276e4fd` 提交 `BattleWebSocketHandler`、`BattleNetworkDto`、`GameRoom`、`RoomManager` 的简化，以及相应协议和房间断言。`c234d592e804cfe0b5655797ac6688bd8a449581` 同步 `RoomMatchStartTest`、`RoomManagerConcurrencyTest` 剩余断言，也是完整测试时的代码 HEAD。
- 文档提交覆盖 `README.md`、`AGENTS.md`、`docs/REQUIREMENTS.md`、`ARCHITECTURE.md`、`PROTOCOL.md`、`ANDROID_BACKEND_INTEGRATION_GUIDE.md`、`DEVELOPMENT_GUIDE.md`、`WORK_SPLIT.md`、`文档导航.md`，以及 `docs/server/` 的进度、Git 跟踪、工程档案、R2 指南、R4-C 示例、R4 历史收据与本报告。最后一个提交仅含 Markdown。最终 HEAD 由远端分支及 Draft PR 固定记录，收据在其对应树中。[R5 远端提交](https://github.com/kun520c/aircraft-war-android/commits/review/r5-final-acceptance)
- 检查 52 份 Markdown 中 799 个相对链接，其中 148 个含 Markdown 章节锚点，另核对 16 个 GitHub 固定提交锚点。解析 23 个 JSON 代码块和两个 cURL 请求体，核对字段、房间/比赛/成员关系、轴值、消息序号和自然结果。R4-C 的 RUNNING 和 ENDED 与 R4 实收 JSON 一致。统一随机房间码、matchId 和玩家 ID 后，本轮两份实收帧也逐值一致。历史数字按原文保留。
- R5 开始时托管工作树工具未返回，可写课程目录内以本地 clone 建立自有 Git 元数据和 `review/r5-final-acceptance`，按固定 SHA 验证。原脏检出、其他 worktree 与既有 PR 保留。R5 PR base 为 `refactor/r4-delivery-simplification`。回退从固定 `d92c14a` 审查，可逐项逆序 revert R5 的普通提交。

远端 `main` 为 `10fafc1a225640cb13aeb2120b543ec740f7479f`。下面 11 个 PR 均为 Open / Draft，当前 base 下 GitHub 均显示可合并，已逐项验证 base SHA 是 head 祖先及差异范围。查询无已提交 GitHub review。#24/#25 的文档分支处在真实祖先链，#26 直接依赖 #25。各项均涉及协议文档，含 Core 的 PR 需要额外复核公共规则。

| PR | 真实 base | 核对 head | 主线集成检查 |
| --- | --- | --- | --- |
| [#23 B06-B](https://github.com/kun520c/aircraft-war-android/pull/23) | `main` | `ca0db137` | 第一项，双方复核移动和共享 Core，跑两模块。 |
| [#24 D01](https://github.com/kun520c/aircraft-war-android/pull/24) | `feature/b06-b-authoritative-movement` | `fe0907f0` | 双方复核文档当时的协议表述，待 #23 合入。 |
| [#25 D02](https://github.com/kun520c/aircraft-war-android/pull/25) | `docs/d01-documentation-alignment-20261115` | `5d3c7444` | 随 #24 后集成历史交接，检查主线文档入口。 |
| [#26 B06-C](https://github.com/kun520c/aircraft-war-android/pull/26) | `docs/d02-chat-handoff-20261115` | `0ff91a1f` | 双人授权、开局回撤及资源回收复验。 |
| [#27 B06-D](https://github.com/kun520c/aircraft-war-android/pull/27) | `feature/b06-c-match-lifecycle` | `02622ed6` | 复核历史 v1 网络输入和送达边界。 |
| [#28 B07](https://github.com/kun520c/aircraft-war-android/pull/28) | `feature/b06-d-battle-websocket` | `4de13ade` | 双方审核共享 Boss、计分及 Core，复验自然结束。 |
| [#29 B09](https://github.com/kun520c/aircraft-war-android/pull/29) | `feature/b07-shared-coop-battle` | `59b07c1b` | 双方审核 Core 及历史显式恢复，按此阶段协议复验。 |
| [#30 R1](https://github.com/kun520c/aircraft-war-android/pull/30) | `feature/b09-running-recovery` | `5bc30c7d` | 双方确认持续方向、回中和离线后的 Core 规则。 |
| [#31 R2](https://github.com/kun520c/aircraft-war-android/pull/31) | `refactor/r1-movement-recovery` | `0e33918e` | 双方确认单 Token、刷新退役和撤销。复验隔离 MySQL。 |
| [#32 R3](https://github.com/kun520c/aircraft-war-android/pull/32) | `refactor/r2-single-token-auth` | `632bc39e` | 复验历史 v1 自动恢复和原会话条件。 |
| [#33 R4](https://github.com/kun520c/aircraft-war-android/pull/33) | `refactor/r3-auto-resume` | `d92c14a5` | 双方确认唯一 v2 路径及 Android 更新顺序，复验投递、终局、恢复和容量。 |

在双方审核和对应回归完成后，可沿 #23 → #24 → #25 → #26 → #27 → #28 → #29 → #30 → #31 → #32 → #33 → R5 集成。使用保留祖先的 merge commit。每次上游合并后重新读取 `origin/main` 和后继 base/head，检查祖先与三点差异，复核 GitHub 的合并性，按新 base 再执行两模块测试。v1 中间提交用于历史集成验证，设备联调使用 v2。当前核验只覆盖原 base，改 base 后的状态需重新检查。[Git 集成跟踪](GitHub分支集成与历史记录.md#r5-integration)

R4 树无仓库工作流，GitHub 查询 R4 的 PR 触发运行为空。最小 Actions 流程可以复用 JDK 21、两条 Wrapper 命令和 runner 的 Docker。私有仓库 runner 权限和额度尚未核实，本轮沿用已有验收流程，收据以 G 的实际执行为准。

## I. 尚未完成的课程事项

- Android A08～A12 的仓库外实现状态待组员确认。当前仓库仅有 Android 骨架，标准 SDK 路径缺少 Platform 36/Build Tools 35.0.0，本轮未构建 APK。实机入房、同场 Boss、重连、双端结算和本地成绩待验收。
- HTTPS/WSS、证书和部署环境、校园弱网／休眠／切网体验待实测。真实连接测试在本机，MySQL 使用临时容器。
- B10 排行榜、战绩持久化、单机成绩补传未实现。当前自然结算是内存结果，具备 B10 输入所需的来源和资格字段。
- 公共 Core/协议与组员的审核、任务书验收和课堂演示待完成。历史 Draft 链保留独立评审顺序。

## J. 个人源码学习验收

本人逐项口述，并在 IDEA 用一个断点或一次可观察值验证。当前状态为待个人验收。

- [ ] 登录。指出密码在哪核对、Token 摘要在哪存，演示为什么刚换登后旧 Token 查询 `/me` 返回 401。
- [ ] 建房与开局。演示两人 READY 前 START 被拒，从 `RoomManager.captureStart` 跟到 `publishMatch`，说出第二个 outbox 满时如何回撤。
- [ ] 一次 MOVE。跟 `processBusiness` → `RoomGameLoop.submit/tickOnce` → `SharedWorld.step`，在一条 RUNNING 中找到自己的 x/y。再发 CENTER，看位置稳定。
- [ ] 共享世界。指出 `RoomMatch` 如何持有单个 loop，说明两个玩家为什么各有飞机、却看见相同的 Boss HP 和 tick。
- [ ] 一次 STATE。沿 `publishSnapshot` → `ConnectionOutbox` → writer → `BattleNetworkDto`，说出为什么慢端可以跳过普通步，以及为何仍可收到原局终局。
- [ ] 重接原机。用原 Token 重连，比较首帧的 matchId 和 entityId。指出旧 socket 关闭时的 Binding 检查。
- [ ] Boss 结算。定位真实扣血、贡献和击杀得分，然后比较两个客户端收到的 `finalTick`、结果原因及两名玩家的成绩。
