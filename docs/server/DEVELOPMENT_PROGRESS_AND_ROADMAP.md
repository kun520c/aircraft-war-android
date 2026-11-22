# 飞机大战 Java 后端｜开发进度、阶段安排与待办跟踪

最后更新：2026-11-22（北京时间）。本页长期维护后端状态和验收证据。任务编号及课程验收以[任务分工](../WORK_SPLIT.md)和[课程需求](../REQUIREMENTS.md)为准，客户端消息以[运行协议](../PROTOCOL.md)为准，设计和问题沿用[工程档案](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md)的稳定 ID。

新对话接手入口：[D02 工程交接包](../handoff/2026-11-15-d02-chatgpt/HANDOFF_INDEX.md)。交接包是 2026-11-15 的基线快照；后续阶段仍以本页、协议、工程档案和实时 Git 状态持续维护。

**当前状态（2026-11-22）**　`feature/b10-score-leaderboard` 从 R5 固定 SHA `ab917ce` 交付成绩业务。联机资格来自原结算，双方同事务提交。离线单机可用原账号和原对局标识重试。主线集成、Android 双机与部署网络待验收。[B10 源码](B10_成绩与排行榜源码指南.md) · [B11 回归收据](B11_Java后端最终验收.md)

[R5 判定与本轮回归](R5_最终验收与Java简洁性审查.md) · [当前 Android 协议](R4-C_WebSocket_v2_STATE与Android接入.md) · [R4 阶段收据](R4_完整重构交付与测试收据.md) · [当前 Git 集成顺序](GIT_INTEGRATION_TRACKER.md#b11-integration)

## 1. 状态和证据口径

- `DONE_DRAFT`：所列代码范围已实现，自动化测试通过，PR 仍为 Draft。仅指该条目列出的范围。
- `DONE_MERGED`：所列范围已进入指定正式分支并完成相应验证；没有证据的验收维度仍单独标 `NEEDS_VALIDATION`。
- `IN_PROGRESS`：已开始实施，验收结果待补。`PLANNED`：排入计划，尚未实施。
- `BLOCKED`：有具体依赖或外部条件未满足，记录解除条件。`DEFERRED`：明确暂缓，记录重新评估条件。
- `OPTIONAL`：选做，核心验收后再决定。`NEEDS_VALIDATION`：已有实现或测试，但仍缺该维度的关键验收。

每项分别记录**实现状态、PR/主线状态、源码学习、实际联调**。源码指南或讲解记录可用于学习，独立调试、解释和修改能力单独验收。后端 Java 测试客户端走过真实网络，只证明所列后端路径，Android 真机结果另外记录。

## 2. 已实现范围和基线

> **历史阶段记录：** 以下各阶段的实现边界、“尚未开发”“下一步”和测试数字反映该阶段交付时的状态，不代表今天仍未实现。当前结论见页首和第 3 节；原验收结果不回写为新测试数字。

以下阶段测试及初始分支信息按各节日期记录，合并状态已按后续集成更新。服务端正式账号到等待大厅的原提交链为 `main → #12 → #13 → #14 → #15`，相邻 PR 分支为 base。#11 是设计依据，#9/#10 是早期访客探索。下列测试数字是对应阶段历史结果，测试会沿后续分支继承，不能累加。建档阶段核对了记录及当时的 B03-A/Core JUnit XML；下节 B04 另记录本轮完整重跑，历史数量不随新构建回写。

### B01 · Spring Boot 初始化

- **实现** `DONE_MERGED`，2026-11-09。独立 Gradle Wrapper、JDK 21、Spring Boot 与 Actuator 健康检查，复合构建引用共享 Core。
- **Git** `main`，初始提交 [ce2d064](https://github.com/kun520c/aircraft-war-android/commit/ce2d0647c99d08f3d8376acc5b7ca46e249e4498) 已在远端 `main`，无独立实现 PR。[PR #1](https://github.com/kun520c/aircraft-war-android/pull/1) 是任务书文档 PR，提供早期验证记录。
- **测试** M00A 在同源骨架执行 `(cd game-server && ./gradlew clean build)`，1 项通过、0 失败或跳过。`GameServerApplicationTest.reportsHealthy()` 验证 `GET /actuator/health` 为 200 且 `status=UP`，该用例也保留在 B03-A XML。[M00A 验证记录](../core-migration/M00A_BASELINE.md#本轮验证)
- **源码学习** 未记录独立验收。**联调** 本机骨架健康检查已有历史验证，两台电脑与 Android 真机访问待确认。

### B02-A1 · 持久化账号

- **实现** `DONE_MERGED`，2026-11-11。MyBatis Mapper/XML、MySQL、Flyway V1、Spring 事务与稳定 `playerId`，按规范化用户名约束唯一性。
- **Git** `feature/server-account-persistence`，[PR #12](https://github.com/kun520c/aircraft-war-android/pull/12) 已合入 main。基础提交 [c4f7245](https://github.com/kun520c/aircraft-war-android/commit/c4f7245ea6611301e125e074f3640d7b8fb844ba)，Mapper 迁移 [24b847f](https://github.com/kun520c/aircraft-war-android/commit/24b847fb5a9303e6d6956e2b167b274e956a3abf)。
- **测试** 服务端 `clean test build` 历史 111 项通过，0 失败、错误或跳过，使用隔离 MySQL Testcontainers 验证真实迁移、约束、竞争、持久化和健康状态。[A1 实现及验证](B02_A1_ACCOUNT_PERSISTENCE.md)
- **源码学习** 已有阅读导航，独立验收待记录。**联调** 数据库基础已在测试容器验证，生产权限/TLS、进程重启恢复和容量待验收。A1 不提供 Android 可调用的独立账号接口。

### B02-A2/A3 · 正式账号认证

以下为该阶段交付时的历史。当前 HTTP 与会话规则见 [R2 契约](../PROTOCOL.md#r2-auth)。

- **实现** `DONE_MERGED`，2026-11-11。注册、登录、刷新、退出及查询当前玩家。Spring Security 验证身份，Argon2id 存密码哈希，Access/Refresh Token 采用不透明凭据。支持刷新轮换、重放撤销和退出撤销。
- **Git** `feature/server-account-auth`，[PR #13](https://github.com/kun520c/aircraft-war-android/pull/13) 已合入 main，实现 [590170f](https://github.com/kun520c/aircraft-war-android/commit/590170f19a9c18adc10c4eabcbab5af99a2a5958)。
- **测试** 服务端 `clean test build` 历史 15 个套件、202 项通过，0 失败、错误或跳过，覆盖真实 Tomcat、Spring Security、MySQL、并发刷新与故障路径。[A2/A3 验证和导航](B02_A2_A3_AUTH_GUIDE.md)
- **源码学习** 已有阅读导航，独立验收待记录。**联调** Android 对 HTTP 错误、凭据存储、单设备替换、single-flight 刷新及丢响应后的重新登录尚无验收记录。

### B02.2-A · 原生 WebSocket 基础

- **实现** `DONE_MERGED`，2026-11-12。Bearer 安全握手、单玩家当前连接及替换、旧回调条件清理、JSON v1 信封与应用层 PING/PONG。
- **Git** `feature/server-websocket-foundation`，[PR #14](https://github.com/kun520c/aircraft-war-android/pull/14) 已合入 main，实现 [7f92120](https://github.com/kun520c/aircraft-war-android/commit/7f921200812acb9570826c69d81ac251e47daa89)。
- **测试** 服务端 `clean test build` 历史 249 项通过，0 失败、错误或跳过，新增 47 项含 37 项真实 HTTP/MySQL/WebSocket 验证和 10 项注册表、Handler 测试。[WebSocket 验证和导航](B02_2_A_WEBSOCKET_GUIDE.md)
- **源码学习** 已有阅读导航，独立验收待记录。**联调** 本机 Java 客户端实测通过，Android 握手/连接替换、设备网络及 WSS 部署待验收。心跳超时和已有连接的主动认证撤销尚未实现。

### B03-A · 双人等待房间

- **实现** `DONE_MERGED`，2026-11-12。支持 CREATE_ROOM、JOIN_ROOM、READY、LEAVE_ROOM、RESUME 和 ROOM_STATE。等待时断线保留 30 秒，房主离开或恢复超时关闭房间。普通成员离开后释放位置并重置房主准备。双方准备后仍为 WAITING。
- **Git** `feature/server-room-lobby`，[PR #15](https://github.com/kun520c/aircraft-war-android/pull/15) 已合入 main，业务基线 [88267e4](https://github.com/kun520c/aircraft-war-android/commit/88267e4aa22d886753e85e1644f8a8635b7d63fc)。
- **测试** 建档时 B03-A JUnit XML 为 20 个套件、272 项通过，0 失败、错误或跳过。包含两账号通过真实 HTTP/MySQL/WebSocket 走大厅、恢复和关闭的测试，以及模拟阻塞发送的有界队列测试。[大厅导航](B03_A_ROOM_LOBBY_GUIDE.md) · [历史证据](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#chapter-1)
- **源码学习** 已有阅读导航，独立验收待记录。**联调** Android 房间页面、等待恢复和跨设备网络待实测。START_GAME、权威战场和运行中恢复仍待后续阶段。

### game-core · 单机规则迁移

- **实现** `DONE_MERGED`，2026-11-11。完成单机世界与状态隔离、三档难度、实体生成、弹道、碰撞、道具、升级、冲刺、单机 Boss 和结算等核心规则。多人归属、两架独立英雄同场与服务端权威战场仍待 C02 多人增量和 B06/B07。
- **Git** `feature/core-02b2-shoot-factory` [3a9a3d4](https://github.com/kun520c/aircraft-war-android/commit/3a9a3d4dbc9316722057fbb77c4f9cbaff747c44) 经 [PR #7](https://github.com/kun520c/aircraft-war-android/pull/7) 合并为 `71f6e7770f122d159a363a4a8729c491fc63380e`，`feature/core-legacy-completion` [b56c0c6](https://github.com/kun520c/aircraft-war-android/commit/b56c0c604386519558c7af97fd3882bb46f45a19) 经 [PR #8](https://github.com/kun520c/aircraft-war-android/pull/8) 合并为 `7124539f094001ff28c4b949549fd6372c4c300c`，均在远端 `main`。
- **测试** M12 Core 38 个套件、403 项通过，独立桌面回归 29 项、桌面几何 58 项均通过，三组均 0 失败、错误或跳过。B03-A 建档时 Core XML 为 403 项通过。[M12 验证记录](../core-migration/M12_FINAL_CORE_AUDIT.md)
- **源码学习** 有迁移与审查记录，个人独立验收待记录。**联调** Android 单机从菜单、触控和渲染到结算的真机闭环及最低 API 验证待提供证据。

**B02/B03 阶段范围说明（历史）。** 已有 JSON PING/PONG 与 WAITING 恢复不能替代故障检测或战场恢复。C05 的会话/大厅、战场/恢复、成绩三批协议均需双方评审，当前 v1 为 Draft。C06 首轮可在 A08/A09 与设备可达后先验证认证、握手、准备、离开和 WAITING 恢复，真实开局、移动及结束随 B05/B06 联调。C07 依赖 B07、B09 与 A11，成绩回归另需 B10、A12。队友实现进度以其交付和联调记录为准，目前未核实。

### B04 · 房间状态机（初始范围与后续修复）

- **实现** `DONE_MERGED`，2026-11-12 完成规则与兼容回归。`WAITING → RUNNING → FINISHED → CLOSED` 及 `WAITING → CLOSED`，非法/重复转换拒绝；开局检查房主、绑定连接、恰好两人、在线和准备，校验内部对局标识；结束校验同一 matchId。关闭前保留成员 ID 和收件人，之后清理双索引。
- **Git** `feature/server-room-state-machine`，base 为 `feature/server-room-lobby`。文档基线 [1f33205](https://github.com/kun520c/aircraft-war-android/commit/1f3320540e915b54049d2358ea2b99f5ab42c0ce) 已先提交并推送至 B03。实现提交 [31993ba](https://github.com/kun520c/aircraft-war-android/commit/31993ba951ab30656d617c5fa4bf4b265cb2d0c8) 已推送，[PR #16](https://github.com/kun520c/aircraft-war-android/pull/16) 在本阶段为 OPEN / Draft，后续随 G03-S2 合入 main。
- **B04 阶段的业务边界** 当时完成了状态机规则、WAITING 关闭和大厅门禁。Manager 内部 commitStart/finishMatch 尚无生产调用者；START_GAME 仍返回 INVALID_INPUT，不生成 GAME_STARTED、假 matchId/tick、快照或结算。未修改 game-core 单机实现。
- **源码学习** [B04 中文指南](B04_ROOM_STATE_MACHINE_GUIDE.md) 已提供，本人独立解释/修改能力待验收。**联调** 原真实 HTTP/MySQL/WebSocket 测试已重跑，Android 真机与双方协议审核未完成。
- **B04 当时的下一步** B05 实现有界输入和串行循环；B06 准备真实双人世界、初始化失败清理与原子提交，再接本轮规则。运行中断线/退出/异常的最小清理必须随首次开放完成；B09 后续补保留与恢复。FINISHED 结果保留时间尚未冻结。

#### 初始 B04 实际验证（2026-11-12，31993ba）

环境实测为 macOS 26.7.1 / arm64、Temurin Java 21.0.13、Gradle 8.14.3、Docker Desktop 4.96.3 / Engine 29.9.2，使用现有隔离 MySQL Testcontainers。没有降低安全检查、修改数据库配置或自动跳过测试。

```sh
cd game-server
./gradlew clean test build --no-daemon --console=plain
# 另在 game-core 目录执行同一命令
```

- 服务端：BUILD SUCCESSFUL，22 个套件、292 项通过，失败 0、错误 0、跳过 0。原 272 项保留，新增 GameRoomLifecycleTest 15 项、RoomManagerPhaseTest 5 项。覆盖枚举全部 16 种状态对、业务资格、重复/非法转换、失败不变、两线程单赢家和状态门禁；原账号认证、真实大厅/握手、恢复/替换、慢连接队列及序号测试全部通过。
- Core：BUILD SUCCESSFUL，38 个套件、403 项通过，失败 0、错误 0、跳过 0。此次未重跑旧桌面 29 项与几何 58 项，其结果仍仅是 M12 历史证据。
- XML 位于仓库的 `game-server/build/test-results/test/`、`game-core/build/test-results/test/`，数量来自 XML suite 属性和 testcase 双重计数。它们会被后续构建覆盖，未将构建产物提交仓库。
- 验证层次：新增用例属于状态机/Manager 规则测试，未来态通过独立模型或测试反射准备；不是实际战场初始化或端到端开局。原真实 WebSocket 用例验证双方准备后 START_GAME 仍拒绝。未验证真实战场初始化竞争/失败回收、战斗循环、Android、外部 WSS、真实慢连接压力或性能收益。

<a id="b04-lock-boundary"></a>
#### B04 锁边界修复（2026-11-12）

- **审查结论**：用户源码学习时发现不同 Monitor 风险。旧 ready() 的 phase 检查只短暂取得 GameRoom 锁；在其通过门禁后，未来直接按 GameRoom 锁开局仍可能与成员写入交错。旧文档约定额外持 Manager 锁，但没有强制入口；当前未开放 START_GAME，所以记录为设计风险，沿用工程档案 P-014。
- **实际修改**：`fix/server-room-phase-lock-boundary` 基于 `be7cab1`；RoomManager 新增包内 synchronized commitStart/finishMatch，与大厅操作同锁。GameRoom 去除自身同步，用所属 Manager 引用及 Thread.holdsLock 检查生命周期调用的锁约定。可变房间仍只留在私有索引中，网络仍只接收快照。
- **修复状态**：`DONE_MERGED`，已修复并通过完整回归。B05 开工时核对 [PR #17](https://github.com/kun520c/aircraft-war-android/pull/17) 仍开放、未合并，base 为 `feature/server-room-state-machine`。修复提交为 [5d56c79](https://github.com/kun520c/aircraft-war-android/commit/5d56c792cc7902290c3b2acd88a089ec39016450)，本地 B05 开工基线与 #17 head [c449819](https://github.com/kun520c/aircraft-war-android/commit/c449819e000cb6e95d41c603a6fa46c6edc27e2b) 一致。
- **实际验证**：本次在 game-server 与 game-core 分别执行 `./gradlew clean test build --no-daemon --console=plain`，两者 BUILD SUCCESSFUL。服务端 23 suites / 299 项通过，Core 38 suites / 403 项通过，失败 0、错误 0、跳过 0。报告仍位于各模块 `build/test-results/test/`，suite 属性与 testcase 数核对一致。
- **用例变化**：新增 RoomManagerConcurrencyTest 7 项，覆盖取消先完成、检查中阻塞取消、双启动、关闭/启动两种已完成顺序及同时竞争、内部入口身份/结束标识。原 GameRoom 独立双启动用例迁移至 Manager 真实入口；原规则断言保留，模型套件增加无锁/错误锁拒绝测试后仍为 15 项，ManagerPhaseTest 5 项改用内部入口准备状态。原账号认证、CREATE/JOIN/READY/LEAVE/RESUME/ROOM_STATE、等待超时、连接替换、PING/PONG 和发送队列回归通过。
- **验证层次**：暂停检查并观测真实 Manager Monitor 的竞争，避免只测 GameRoom 或靠 sleep 猜测；仍属于内部状态提交测试，没有真实战场。旧版本风险由源码交错审查确认，未进行旧版本并发复现，未验证 Android、真实网络压力或性能提升。
- **后续约定**：锁顺序 connections → RoomManager。最终成员/资格检查与提交不释放 Manager 锁；耗时初始化、失败资源回收和网络发送不得在业务锁内运行。两个内部方法只提交规则状态，没有初始化器、候选战场匹配或资源回收实现。
- **B05/B06 验收仍缺**：锁外真实初始化，候选成员/难度/当前连接与最终状态复核、并发初始化去重/淘汰、提交失败回收，以及最小运行中结束/断线清理。单次状态提交成功不等于真实战斗开局。
- **计划**：本次范围小，整体预计完成日期与 B05/B06 工作窗口不调整。用户已展示发现锁差异的源码理解，不据此认定全部源码或独立实现能力已验收。中文说明更新于 [B04 指南第 4 节](B04_ROOM_STATE_MACHINE_GUIDE.md#4-synchronized-如何保护转换)。

<a id="b05-room-loop"></a>
### B05 · 房间调度与玩家输入基础（2026-11-12）

**B05 调度与输入基础已实现，真实战场接入待 B06。**

- **Git** `feature/server-room-loop` 基于 `fix/server-room-phase-lock-boundary`，实现和测试提交 [f20d24f](https://github.com/kun520c/aircraft-war-android/commit/f20d24fe959d11066127c07c5af8441a6bb55558) 已推送。[PR #18](https://github.com/kun520c/aircraft-war-android/pull/18) 在 B05 阶段以 Draft 打开，后续随 G03-S2 合入 main。
- **输入** `PlayerInput` 保存可信玩家与会话、房间、对局、原始 seq 和操作参数。B05 初始目标坐标定义已被下述 B05.1 摇杆方向协议取代：现行 MOVE 校验有限且在 `[-1, 1]` 的 `axisX/axisY`，ACTION 仍只接受 DASH。每房间容量 128，满时拒绝最新输入。每玩家的当前连接每固定 1 秒窗口最多 100 次有效序号尝试，拒绝重复或倒退的内部提交。通过既有认证和 seq 校验后的战斗消息解析还未接入。
- **步进与清理** `RoomGameLoop.tickOnce()` 每 40 ms 最多推进一步，每次按 FIFO 检查至多 32 条。各房间有独立执行权和队列，复核当前成员、对局与会话，丢弃等候满 1 秒或失效的输入。晚到只执行一步并记录延迟。停止清队列和准入记录，结束触发停止，内部关闭入口移除房间和玩家索引。
- **生产边界** B05 没有后台战斗任务。WebSocket 的 START_GAME、MOVE_INPUT、ACTION_INPUT 仍返回 INVALID_INPUT，当前没有 GAME_STARTED、SNAPSHOT 或战斗结算。内部 RUNNING 夹具只验证输入和步进基础。
- **B06 前置** C02/C03 提供同一世界内的两个独立玩家状态，C04/C05 确认输入、步长、快照与错误反馈。真实世界在业务锁外初始化，重新校验成员、难度与当前连接后，在一次提交中发布世界与 RUNNING 状态，失败回收候选资源。世界应用在同房执行权内、全局锁外完成，再接生产调度、快照与运行中断线、退出和异常结束的最小清理。B09 继续负责完整恢复及保留策略。
- **源码学习与联调** [B05 中文源码指南](B05_ROOM_LOOP_GUIDE.md)第一轮生产源码讲解完成，部分关键场景已经口头复核；能解释队满拒绝、CAS、固定步比较、消费复核和停止锁边界，并主动提出共享 Monitor 竞争及输入语义问题。独立编码、调试与修改能力尚待验收，不自动改为 READY。真实世界、生产调度持续运行、高负载、WSS 和 Android 双设备尚未验证。见工程档案 H-012、H-013、P-024、D-011、V-017。

#### B05 实际验证

实测环境为 macOS 26.7.1 / arm64、Temurin Java 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2。两个模块目录 `game-server/` 和 `game-core/` 各运行一次完整命令。

```sh
./gradlew clean test build --no-daemon --console=plain
```

- 服务端 BUILD SUCCESSFUL，25 个套件、327 项通过，失败 0、错误 0、跳过 0。新增 `PlayerInputTest` 和 `RoomGameLoopTest` 各 14 项，原 299 项通过，包含 HTTP 认证、MySQL、WebSocket 握手与 PING/PONG、WAITING 恢复、B04 房间状态和锁边界。
- Core BUILD SUCCESSFUL，38 个套件、403 项通过，失败 0、错误 0、跳过 0。B05 未修改 Core。
- 新增验证覆盖非法参数、FIFO 与重复提交、容量与限频、固定步与不补步、两房隔离、旧对局和会话拒绝、过期与断线、停止与关闭、未开放的 WebSocket 游戏指令。并发用例用可控单调时钟和 `CountDownLatch` 固定执行先后，检查同房重入、消费前连接替换及尚未提交的步骤停止。Handler 的新用例使用模拟会话，既有真实网络测试继续通过。
- 原始 JUnit XML 位于两模块的 `build/test-results/test/`。suite 属性与 testcase 数分开计数，后续构建会覆盖报告。

<a id="b05-1-joystick-input"></a>
### B05.1 · 360° 摇杆方向输入（2026-11-14）

- **实现** 当时为 `DONE_DRAFT`，现为 `DONE_MERGED`。用户在源码学习中发现目标坐标协议不符合 Android 虚拟摇杆玩法。将 `targetX/targetY` 改为有限 `[-1, 1]` 的 `axisX/axisY`，支持任意角度与 `(0, 0)` 回中，保存原始小数幅度；不使用四/八方向枚举。B06 首版约定只控制方向、使用服务端固定基础速度，模拟量速度留待未来评审。
- **Git** 从 [PR #18](https://github.com/kun520c/aircraft-war-android/pull/18) 的 `e3d899ad0671412462a3537880f01f2c82ae0a6e` 创建 `refactor/server-joystick-input`，base 为 `feature/server-room-loop`。生产、测试与协议提交 [2e46e85](https://github.com/kun520c/aircraft-war-android/commit/2e46e8529ee48c89bbf5fb6ea30238e77ab9c0c4)，见[PR #19][pr-b05-1]，本阶段以 Draft 提出，随后随 G03-S2 合入 main。
- **修改边界** 修改 `PlayerInput` 紧凑构造器、`move()` 和 record 分量访问器；`RoomGameLoop` 仅增加方向/TTL 注释，FIFO、容量、40 ms、原始 seq、限频、消费复核、旧连接拒绝及 CAS 行为不变。DASH、旧单机 `CoreWorld.moveHero(x, y)` 均保持原行为。START_GAME/MOVE_INPUT/ACTION_INPUT 仍返回 INVALID_INPUT，没有 GAME_STARTED、SNAPSHOT、真实权威坐标或 Android UI。
- **B06 契约** `r = hypot(axisX, axisY)`；`r <= 0.1` 为径向死区并将方向置零，`r > 0.1` 归一化为单位方向，包含原始长度大于 1 的输入。以服务端固定基础速度按 40 ms 推进，在同一双人世界使用权威位置处理边界、碰撞、冻结、减速和冲刺。维护方向持续生效，回中、断线、连接失效和控制超时停止普通移动；基础速度值、超时阈值及刷新策略待 B06 确认。队列 TTL 与方向状态有效期分开。评审同一步多次转向的轨迹/碰撞影响后才可决定最新方向策略，不能当作路径点、随意丢转向或合并 DASH。这些尚未实现。
- **档案与学习** 更新 H-012、D-011、V-017，并新增设计问题 P-025；[B05 / B05.1 中文源码指南](B05_ROOM_LOOP_GUIDE.md)解释意图与权威状态的区别。用户已发现业务语义偏差，独立实现/调试能力仍单独验收。M00B 坐标输入章节保留为已被取代的历史记录。

#### B05.1 实际验证

2026-11-22 复查时，下列两份 B05.1 临时日志已无法在原路径读取。阶段测试数字沿用原记录。[B05/B05.1 源码与验证说明](B05_ROOM_LOOP_GUIDE.md)

在仓库 `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android` 的 `game-server/`、`game-core/` 中依次执行：

```sh
./gradlew clean test build --no-daemon --console=plain
```

- **环境与源码**：macOS 26.7.1 / ARM64、Temurin Java 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2，使用原隔离 MySQL Testcontainers。验证的是上述生产提交对应的改动工作树，保留了用户原有 Handler 空行和未跟踪学习资料，它们未纳入本次提交。没有跳过测试或降低安全检查。
- **服务端**：BUILD SUCCESSFUL，25 suites / 348 tests，失败 0、错误 0、跳过 0。`PlayerInputTest` 34 项覆盖上下左右、各象限斜向、任意角度、小幅输入与死区边界原样保留、零向量、NaN/正负 Infinity、刚超出 `[-1, 1]` 的数值、MOVE/DASH 互斥和原身份/序号边界。`RoomGameLoopTest` 15 项覆盖同一步转向/DASH/回中 FIFO，并保留容量、限频、TTL、旧连接、两房隔离、CAS、停止与网络门禁；原 HTTP/MySQL/WebSocket/B04 回归通过。死区与归一化的世界效果未实现，不能把参数保留测试称为移动效果测试。
- **Core**：BUILD SUCCESSFUL，38 suites / 403 tests，失败 0、错误 0、跳过 0。Core 未改动，单机规则和鼠标控制回归通过；没有重跑旧桌面独立测试。
- **证据**：suite 属性与 testcase 计数一致。XML 在 `game-server/build/test-results/test/`、`game-core/build/test-results/test/`，HTML 报告在对应 `build/reports/tests/test/index.html`；临时执行日志 `/tmp/b05-1-game-server-build.log`、`/tmp/b05-1-game-core-build.log`。这些本地产物会被清理或后续构建覆盖，未上传仓库。协议的 20 个 JSON 代码块均可解析，MOVE 示例保留 v1 七字段信封。
- **未验证**：B06 权威移动、持续方向和安全停止、实际轨迹/碰撞、生产调度/高负载、Android 摇杆 UI/手感、双设备联调和 WSS。B06 及总体预计窗口不调整。

<a id="b06-a-shared-world"></a>
### B06-A · 双玩家共享世界基础（2026-11-14）

2026-11-22 复查时，下列两份 B06-A 临时构建日志已无法在原路径读取。阶段测试数字沿用原记录。[B06-A 源码与验证说明](B06_A_SHARED_WORLD_GUIDE.md)

**B06-A 双玩家领域世界基础已合入 main。** 以下是该阶段提交及原验证范围。

- **B06-A 开工时核实基线**：本地与远端 #19 head 均为 `36665a860a1cc9ee7eab90156692aca48df0577d`，#19 为 OPEN/Draft，base `feature/server-room-loop`；远端 main 为 `7124539f094001ff28c4b949549fd6372c4c300c`，已包含在当前链中。普通 fetch 后在固定项目目录创建 `feature/server-shared-world`，本轮 Draft 的 base 为 `refactor/server-joystick-input`。未创建 worktree、变基、强推、合并或关闭历史 PR。
- **阶段 PR**：[#20](https://github.com/kun520c/aircraft-war-android/pull/20)，当时 base `refactor/server-joystick-input`，head `feature/server-shared-world`，在 B06-A 阶段以 Draft 推送，后续随 G03-S2 合入 main。生产及测试固定在下述 f60cc68，后续提交仅补文档证据和 PR 链接。
- **实现与证据**：[f60cc68](https://github.com/kun520c/aircraft-war-android/commit/f60cc689fb9d5d87b3914722b9a570e0988806bf)。新增 `SharedWorld`、`PlayerAircraftView`、`SharedWorldView`，实际拥有两架英雄，提供校验初始化、稳定身份、真实伤害和死亡、单人只读查询及整局不可变快照。采用 Core 组合复用，旧 `CoreWorld`、单机视图、实体/难度规则和所有原测试断言保持。详见 [B06-A 生产源码指南](B06_A_SHARED_WORLD_GUIDE.md)。
- **档案补录**：[964f9e9](https://github.com/kun520c/aircraft-war-android/commit/964f9e9e9ac3ddf273d5fffee9c2dfdc1024db90) 完善 H-012、H-013、P-024、P-025、D-011、V-017，V-016 补入 B05 第一轮讲解/部分口头复核，独立编码调试能力仍待验收。B06-A 新增 H-014/D-012，不把设计预防记成线上事故。
- **范围边界**：初始 HP 来自显式服务端参数，不代表三档难度已应用。已提供包含只读集合与不可变嵌套值的领域快照，尚无网络 DTO 或 SNAPSHOT 广播；没有伪造 tick、空 step、敌机/Boss/得分。世界须外部串行访问；未来在同房执行权内、全局锁外推进并复制。未改 Handler、RoomManager 或 RUNNING 发布行为。
- **B06-A 当时的后续交接**：B06-B 实现摇杆持续方向/死区/归一化/固定速度/安全停止及同一步顺序；B06-C 处理候选初始化、成员最终复核、世界/循环/RUNNING 原子发布、失败回收和共享调度；B06-D 接网络广播与最小结束清理；B07 接共享敌机、子弹、Boss、伤害归属与结算。START_GAME 开放前必须具有运行/失败/结束闭环。
- **学习状态**：B06-A 待本轮复盘，不自动 READY；集中理解 `create → 私有实体所有权 → applyDamage → snapshot`。不虚构用户独立写代码、测试或压测。

#### B06-A 实际验证

分别在固定仓库的 `game-core/`、`game-server/` 执行（两模块依次运行，避免 Composite Build 争用 Core 输出）：

```sh
./gradlew clean test build --no-daemon --console=plain
```

- **环境**：实际 macOS 26.7.1 / ARM64、Temurin Java 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2，原 MySQL Testcontainers，未降低认证或安全断言。初次误在仓库根目录调用 Wrapper，因根目录无 gradlew 未启动测试；随后在上述模块目录完整执行成功。
- **Core**：BUILD SUCCESSFUL，39 suites / 425 tests，失败 0、错误 0、跳过 0。保留单机 38 套件/403 项，新增 `SharedWorldTest` 22 项：两名同局/稳定 ID/顺序、非法数量和身份/HP/对局、真实 HP 与死亡跨玩家跨世界隔离、完整矩形出生边界、集合与嵌套值不变、历史快照、未知玩家/负伤害不污染、失败不返回半成品且不改入参。身份 API 只接收 UUID，不接收昵称，因此同名不会用于合并身份。
- **server**：BUILD SUCCESSFUL，25 suites / 348 tests，失败 0、错误 0、跳过 0。`RoomGameLoopTest` 15 项、`PlayerInputTest` 34 项保留；队列/FIFO/限频/TTL/CAS/连接替换/结束清理与 B04、HTTP/MySQL/WebSocket 全量回归通过。`battleCommandsRemainUnavailableOnWebSocket` 继续验证 START_GAME/MOVE_INPUT/ACTION_INPUT 拒绝，真实网络大厅测试保留 START_GAME 门禁。
- **Java 与依赖**：Core 原 `options.release = 11` 保持；`javap -verbose .../SharedWorld.class` 输出 major version 55；`jdeps --multi-release 11 --print-module-deps game-core/build/libs/game-core-0.1.0-SNAPSHOT.jar` 仅输出 `java.base`，无服务器/Android 生产依赖。测试在 Java 21 上运行，不等于已在 Java 11 JVM 或 Android 最低 API 真机运行。
- **证据位置**：XML 的 tests 汇总与 testcase 实际数量一致，位于 `game-core/build/test-results/test/`、`game-server/build/test-results/test/`；HTML 位于各模块 `build/reports/tests/test/index.html`。临时命令日志为 `/tmp/b06-a-core-build.log`、`/tmp/b06-a-server-build.log`；会被后续构建/清理覆盖，不上传 build 产物。
- **未执行/限制**：没有修改旧 Core 共用生产逻辑，本轮不重跑 legacy-desktop 独立桌面/几何套件，M12 的 29/58 项仅为历史证据；Core 原几何测试随完整 Core 测试已重跑。Android 构建/真机、双设备、WSS、高负载、持续调度、世界并发任意调用、真正开局/移动/Boss/结算均未验收。没有把集合只读等同于复制过程中并发安全。
- **本地保留**：原 Handler 空行补丁逐字节保持，Core 学习稿、课程 ZIP、未命名目录及其他未跟踪资料不暂存。本次验证源码对应上述固定实现提交，加上用户原有无行为变化的 Handler 空行；构建产物不入库。

<a id="b06-b-movement"></a>
### B06-B · 权威摇杆移动与安全停止（2026-11-14）

- **实现** `DONE_DRAFT`。在两架私有飞机上按 40 ms、240 单位/秒推进，径向死区 0.1，死区外归一化。按完整矩形钳制并保留小数中心。同一步末条有效 MOVE 决定一次普通位移，DASH 保留 FIFO 审计次序。
- **安全停止** MOVE 从入队起算 250 ms，通用队列 TTL 仍为 1000 ms。步提交时复核排队及持续方向的连接授权代际、到期和成员资格。应用内认证变更在实际 commit 前令战斗授权失效。快照与步号在同一房间 CAS 权限内产生。
- **Git** 基于 `10fafc1` 的 `feature/b06-b-authoritative-movement`，截至 2026-11-15 [PR #23](https://github.com/kun520c/aircraft-war-android/pull/23) Open / Draft，head `ca0db13790b38617896d9a4e8b08ef8600f6f43d`，base main；尚未合并。生产与测试 [25e7a6e](https://github.com/kun520c/aircraft-war-android/commit/25e7a6e9888020610b0d166fa07c35c33a17bb4c)。源码 Before/After、锁边界和接线条件见 [B06-B 指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。
- **实际测试** 分别在 `game-core/` 和 `game-server/` 执行 `./gradlew clean test build --offline --no-daemon --console=plain`，均为 BUILD SUCCESSFUL。macOS ARM64、Temurin 21.0.13、Gradle 8.14.3，服务端使用 Docker Engine 29.9.2 / Testcontainers MySQL 8.4.7。Core 40 套件 439 项，服务端 31 套件 392 项，失败、错误和跳过各为 0。与 G03-S2 最终 XML 按 suite/classname、case 名核对（规范化 Core 对象标识），原 425/376 项均保留。Core JAR 全部 56 个生产 class 的 major version 为 55。
- **中间回归** 首次服务端构建缺 `Instant` import，修正后全量测试发现 RUNNING 断线直接清除成员连接破坏原阶段语义。现只撤销该成员控制资格，原断线/超期回归断言保留。最终全量重跑通过。
- **专项** 新增 Core 移动 14 项、服务端循环 11 项、真实 MySQL 认证变更与内部移动组合 5 项。最后一组以可信内部调用构造对局和 MOVE。Android 真机、多人碰撞/冲刺、生产调度、外部撤销探测和负载验收待后续。
- **学习（2026-11-15）** G03 和 B06-B 的分项原理已通过多轮问答；G03 综合口述得到反馈并作过修正，B06-B 最终完整项目口述尚未进行。独立实现、调试、修改尚未验收；生产代码与测试主要由 Codex 完成。见 [V-016](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#chapter-6)。
- **交接** B06-C 需要在锁外准备候选、最终复核双方资格并原子发布 RUNNING 和 loop；调度只调用 `tickOnce()`，对结果发布及停止做当前对局校验。B06-D 处理对外战斗消息与最小结束清理。验收延续 V-002/V-017。

<a id="b06-c-match-lifecycle"></a>
### B06-C · 双玩家授权、原子开局与内部调度（2026-11-15）

- **实现** `DONE_DRAFT`，[PR #26](https://github.com/kun520c/aircraft-war-android/pull/26)。从真实 WAITING 房间捕获双方可信 Binding，锁外准备世界及预登记任务。在共享物理段锁内按各自 Access 哈希查库，随后同一房间临界区发布 matchId、独占世界的 loop、RUNNING、调度资格和开始事件。
- **生命周期** 内部服务驱动实际共享调度，每次晚到只推进 40 ms 逻辑步。资格失效、取消、世界/结果异常及停机走条件终止。FINISHED 后立即 CLOSED 并释放玩家索引。内部结束封闭结果入口，迟到快照丢弃，队满保留终结位置。
- **验证** 实现提交 [`dee230a`](https://github.com/kun520c/aircraft-war-android/commit/dee230a4e29b2f57feb0bb1f5e248f340c906266)。Core 40 套件 439 项、server 35 套件 439 项，失败、错误、跳过均为 0。真实 HTTP、MySQL 和 WebSocket 建房后由内部入口开局并验证实际调度、正常结束及断线/替换中止。退化实验 9 项中 5 项按预期失败，同组原实现 9 项通过。
- **该阶段后续** 当时战斗网络仍返回 INVALID_INPUT；现已由下节 B06-D 接入可信输入、统一 outbox 与最小网络终止。Android 双机、WSS、部署及负载待验收。
- **文档与学习** [B06-C 源码指南](B06_C_MATCH_LIFECYCLE_GUIDE.md) 提供可运行证据和四段学习顺序。个人独立复现、调试和口述待验收，生产代码和测试主要由 Codex 完成。

<a id="b06-d-battle-network"></a>
### B06-D · 战斗 WebSocket 与网络生命周期（2026-11-16）

- **实现** `DONE_DRAFT`，[PR #27](https://github.com/kun520c/aircraft-war-android/pull/27)。代码与测试固定于 `a0c1a6fa370b8f28c173f3785cfa37e3bd7a2c4b`，分支 `feature/b06-d-battle-websocket`，直接依赖 #26 `0ff91a1`。START 在认领请求后退出业务锁及单人授权，再执行原双人最终授权；运行中 LEAVE 同样锁外调用并最终复核原 Binding/运行时。MOVE/ACTION 保留可信身份和原 seq，既有限流、TTL、250 ms 控制期限未改。
- **网络** 单一 Spring 消费者将内部不可变结果显式映射 DTO，经同一 outbox 异步发送。每连接 256 条、8 个发送线程、128 个待执行任务、128 条保留发送状态的连接，投递上下文最多 256 份。结束封闭已出队和待发快照，已准入的帧先于结束完成；原 Binding 阻止旧事件投递给新连接。
- **真实主链** 两个不同 HTTP 账号、隔离 MySQL、独立 Java WebSocket，从网络 START 到双方移动、回中、方向超时、DASH 无世界效果、主动退出和下一局；不是调用内部 start 的主链演示。
- **验证** 新增 30 项真实网络与 15 项受控 Mock 并发测试；定向 142 项全通过。Core 完整 40 套件/439 项、server 37 套件/484 项，失败/错误/跳过均为0；退化 3 项中 2 项按预期失败，恢复后同组3项通过。完整数据见 [B06-D 指南](B06_D_BATTLE_NETWORK_GUIDE.md#验证与原始证据)。
- **B06-D 当时边界** 两架飞机真实状态、DASH 只消费、无战斗成绩。后续 B07 已扩展敌机/子弹/Boss、DASH 和结果，B09 已完成后端恢复；B10、Android 审核、真机/WSS/负载仍待验收。
- **学习** 提供四个源码入口，V-016 个人独立实现、调试、解释仍为 NEEDS_LEARNING；不能用测试数量或 Draft PR 代替本人验收。

<a id="b07-shared-coop"></a>
### B07 · 共享战斗、协作 Boss 与权威结果（2026-11-16）

- **实现** `DONE_DRAFT`（[PR #28](https://github.com/kun520c/aircraft-war-android/pull/28)，未合并）。复用旧实体/工厂/射击/碰撞及难度数值，单局一个 SharedWorld；三个新增小类，不引入调度框架。代码和测试固定在 `ccde81f`。
- **规则** 两人自动射击，普通/精英 10 分、Boss 100 分按最后有效一击归属；独立 HP/分数/Boss 贡献/方向 DASH。EASY 1500 步时限，MEDIUM/HARD 团队 100/120 分或第 500 步生成 180/250 HP Boss，击败首个胜利，双方阵亡失败。
- **结果** 接纳世界状态与结束同锁竞争；即使快照队满也保留真实最终分数，清理前取得 MatchResult。leaderboardEligible 仅表示 B10 业务资格，ranked=false，没有成绩写库。
- **验证** 真 HTTP + Testcontainers MySQL + 双 WS 的普通/困难 Boss 主链、双方失败和简单时限已完成专项；完整 Core 41 套件/460 项、Server 39 套件/491 项，失败/错误/跳过均为 0，XML 双重计数一致。[指南及原始证据](B07_SHARED_COOP_BATTLE_GUIDE.md#验证失败记录与原始证据)。门闩覆盖自然胜利/主动退出竞争和满队列结果。
- **B07 当时边界** 多人道具、升级、精锐/王牌及音画暂缓。当时原认证保守中止不变，正常 Refresh 安全续战留给 B09，现已由下节完成后端验收。C05 规则/字段审核、Android 双机、WSS、负载和个人源码能力仍待验收，`NEEDS_LEARNING` 不变。

<a id="b09-running-recovery"></a>
### B09 · 运行中断线恢复、心跳与安全续战（2026-11-16）

- **实现与 Git** `DONE_DRAFT`，[Draft PR #29](https://github.com/kun520c/aircraft-war-android/pull/29)；base B07 `4de13ad`，代码验收 SHA `966e9669636a4a9310af16bc1751aa27482dda62`。最终文档提交及当前完整 HEAD 以 PR / [Git 收据](GIT_INTEGRATION_TRACKER.md#b09-integration)为准，未合并 main。
- **恢复** 合法活动静默满 30 秒由原 1 秒扫描识别；首次确认离线起保留 30 秒，反复建连接不延期。世界继续推进，离线输入/持续方向清除、停止新自动射击；已有子弹、伤害、HP、分数和冷却继续。新连接以原 sessionId/authVersion 的有效 Access 显式 RESUME，取得 ROOM_STATE → GAME_STARTED → 最新已接纳全量 SNAPSHOT，仍为原 matchId/world。
- **安全** Refresh 提交前撤销旧 Binding，提交结果只决定是否可重新查库恢复，不提前授予授权；原绝对会话期限不延长。Logout、新登录、重放和禁用仍结束原局；超时 RECONNECT_TIMEOUT → ABORTED。自然结果按原会话短时有界缓存，不写榜单。
- **实际验收** 19:24（北京时间）完成 Core → Server 的两次独立 `clean test build --offline --no-daemon --console=plain`：Core 41 suites / 464 tests，Server 42 suites / 527 tests，失败、错误、跳过均为 0。真实 HTTP/MySQL/双 WebSocket 的心跳、Refresh、Access 到期、双方轮换四条 Boss 胜利链及撤销、事务/游戏步/发送竞争通过；详见 [完整证据、失败修复与六个源码入口](B09_运行中断线恢复与安全续战.md)。
- **边界** 单 JVM 内存恢复；Android UI/双真机、WSS、生产部署、跨 JVM、持续压测和真实网络分区未验证。个人能力 `NEEDS_LEARNING`；B08 暂缓，B10 待开发。

<a id="r1-movement"></a>
### R1 · 普通移动与断线（2026-11-19）

房间负责校验新输入。飞机保存最后一次被游戏步采纳的普通方向。清理离线成员的队列后，队友继续战斗，离线飞机按原方向进入后续游戏步。旧指南中的 250 ms 自动停车到 B09 为止。完整构建、真实双客户端 Boss 战和分支提交见 [R1 Git 收据](GIT_INTEGRATION_TRACKER.md#r1-integration)。 当前成绩与完整后端验收见 [B11](B11_Java后端最终验收.md)。

### R2 · 单 Token 会话（2026-11-19）

默认两小时到期，单账号同时一个会话。账号仍经 MyBatis 事务访问 MySQL。握手、双人开局和恢复在内存中复核资格，应用内禁用、Logout、重登与到期终止原 RUNNING。R2 当时仍用显式 RESUME。R3 已实现握手自动恢复，全量 STATE 和投递链简化留待后续。下列 B 阶段条目保留当时的交付口径。[开局与撤销解释](R2_单Token认证.md)

## 3. 后续任务和验收

| 任务 | 当前状态与依赖 | 完成门槛 |
| --- | --- | --- |
| B04 房间状态机 | `DONE_MERGED`（状态规则及大厅兼容）。B06-C 已验收内部真实运行。基于 B03-A，沿用 C05 房间契约。 | 四态规则及非法/重复转换、权限与并发测试通过，WAITING 关闭接入生产并通过兼容回归。状态提交、最终资格检查与成员/双索引统一由 RoomManager Monitor 保护，ConnectionRegistry 继续保护当前连接归属。网络战斗事件已在 B06-D 分支接入。 |
| B03 后续 · START_GAME | B06-D 为 `DONE_DRAFT`，见 #27 及上节。依赖 #26。 | 房主、两名在线且已准备的成员通过校验后，只启动一场权威对局。真实初始化成功才发布 GAME_STARTED，失败仍留在 WAITING。 |
| B05 房间循环与输入队列 | `DONE_MERGED`，[内部实现范围](#b05-room-loop)已完成。B06-B 接内部共享世界，B06-C 完成内部实际调度，网络已在 B06-D 分支接入。 | 有界输入、非法或过期拒绝、同房串行、两房间隔离与结束清理由内部入口验证。 |
| B05.1 摇杆方向输入 | `DONE_MERGED`，[方向模型与契约](#b05-1-joystick-input)完成，B06-B 已实现内部移动。 | 360° 分量、零向量、非法值与参数互斥验证，B05 原行为完整回归，协议/档案一致。 |
| B06 双人权威状态与快照 | **B06-A 已合并，B06-B 为 `DONE_DRAFT`，B06-C 为 `DONE_DRAFT`，B06-D 为 `DONE_DRAFT`，见 #27。** 见 [B06-C 记录](#b06-c-match-lifecycle)。依赖 B05/B05.1、C02/C03 多人状态与 C05 战场契约。 | B06 当时实现固定速度、死区/归一化、回中及超时停车；R1 已更新方向生命周期，离线与在线均沿最后采纳的方向移动。两人独立移动并看到同一 `matchId/tick` 下的状态，可真实开局、结束。开放 RUNNING 前覆盖运行中断线、主动退出和异常结束的最小清理，不能沿用 WAITING 超时删除规则。完整保留和恢复已由 B09 Draft 补齐。测试慢连接和发送异常不阻塞房间步进。 |
| B07 共享敌机、子弹、Boss 与伤害 | `DONE_DRAFT`（[PR #28](https://github.com/kun520c/aircraft-war-android/pull/28)，未合并），直接依赖 #27，见 [本轮记录](#b07-shared-coop)。 | 双人真实射击与 Boss 贡献、一次击毁/结果、DASH、自然结束、竞态、重开和完整回归；Android 审核及双机另验。 |
| B08 协作战斗进阶 | `OPTIONAL`，用户决定暂缓，等待与 Android 组员商量；没有选定 Boss 第二阶段或联合技能。 | 选定功能有明确触发规则、自动化测试和双方联调样例。 |
| B09 心跳与运行中恢复 | `DONE_DRAFT`，[PR #29](https://github.com/kun520c/aircraft-war-android/pull/29)，直接依赖 B07；后端验收见上节，跨端另验。 | 验证静默断网、同账号保留期恢复、超时/主动退出及清理；正常 Refresh 后安全续战且旧 Token 失效，Logout/禁用/重放撤销仍阻止旧授权，覆盖换代与连接/游戏步并发。 |
| B10 MySQL 战绩与排行榜 | Java 后端已完成。SOLO 及 COOP 的回退点分开保存。 | Android 验证离线补传、跨设备查询和本地同步状态。 |
| B11 综合回归与性能 | Java 后端 `DONE_DRAFT`。本轮 Core 465/465、Server 507/507，故障、容量与独立 JVM 验收通过。 | C07 双机、部署 HTTPS/WSS 和校园网络由双方另验。见[完整收据](B11_Java后端最终验收.md)。 |

<a id="b08-deferred"></a>
### B08 当前决定

`OPTIONAL` / 暂缓。用户将与 Android 组员商量后再决定是否实施及范围；当前没有 B08 实现分支或源码指南，不假造交付。

<a id="b10-preparation"></a>
### B10 实现与交接

B10-A 回退点 `7f73188`，B10-B 回退点 `e384e01`，事务与独立 JVM 验证提交 `695514f`。SOLO 上传、条件榜单与个人历史使用同一 MySQL。COOP 通过不可变 MatchResult 异步交付，短时结果领取沿用 R5 的内存窗口。[成绩协议](../PROTOCOL.md#b10-scores) · [Android 请求样例](../ANDROID_BACKEND_INTEGRATION_GUIDE.md#b10-android)

## 4. 预计安排（历史计划，非当前待办）

**2026-11-16 的安排。** B06-C 已于 11 月 15 日完成，B06-D、B07、B09 已于 11 月 16 日完成各自后端 Draft 验收；下一步为 Draft 审阅、源码学习、Android 对接和 B10。下表保留原计划以对照实际进度，不据此宣称早期阶段仍待开发。

历史目标为 2026-12-10 左右具备主要后端能力。尽量每天投入约 6 小时，开发、源码学习、测试、代码审查和联调都计入。下表是初步预计工作窗口，不是保证完成的日期；进度随前置评审、实际工作量和测试结果调整，不以赶日期为由跳过测试。

| 预计时间（北京时间） | 计划工作与检查点 |
| --- | --- |
| 11 月 12–14 日 | B04 房间状态机，完成合法转换和大厅回归，能在 IDEA 解释状态、权限与锁边界。 |
| 11 月 15–18 日 | B05 原实现窗口，内部基础已于 11 月 12 日完成，B05.1 方向语义纠正于 11 月 14 日完成。余下时间可用于源码学习、Draft 审查和 C03/C04/C05 的 B06 前置评审。 |
| 11 月 19–24 日 | B06 最小双人权威战场与快照，验证真实开局、双人移动和结束，按条件启动 C06 联调。 |
| 11 月 25–30 日 | B07 共享敌机、子弹、伤害与基础 Boss 战，完成双方一致结算及归属测试。 |
| 12 月 1–4 日 | B09 心跳与运行中恢复，验证静默超时、全量恢复与超期行为。 |
| 12 月 2–7 日 | B10 MySQL 排行榜、战绩和单机补传。可提前设计独立数据模型和接口，等 B07 再接权威结算。 |
| 12 月 8–10 日 | B11 综合回归、联调、修复与验收，记录两机演示和性能证据。 |

当时计划说明（不代表当前安排）：B05 内部基础提前完成，B06 的 11 月 19–24 日窗口与 12 月 10 日总体目标暂不调整。实际世界、生产调度和双设备联调仍由 B06 的前置评审与验收决定。B09 与 B10 日期重叠时共享同一人的每日工时，只把不依赖战斗的 B10 准备拆出来推进。若战场契约、设备或测试阻塞，先重排窗口。优先级依次为双人共享战场、共享 Boss、在线排行榜、必要断线恢复与联调、可选增强。B08 不占基础交付窗口。实验五的实际对战口径由双方与教师确认，实验六优先交付在线榜和战绩同步。

## 5. 技术债与风险

- **连接生命周期。** B09 后端已完成静默检测、RUNNING 恢复和正常 Refresh 续战，应用内撤销在事务边界失效 Binding，扫描尝试物理关闭；PING 不查库，不构成新认证。逻辑截止精确，通知可能受调度/网络延迟。直接 SQL、其他 JVM 及真实数据库网络分区不享有本 JVM 排序保证。见 P-019、V-001、V-002、V-004 与 B09 指南。
- **发送与容量。** 已将网络发送放到业务锁外，每连接待发队列容量为 256。B06-D 已使用有界异步发送执行器、总连接发送状态上限和 Tomcat 写超时，受控阻塞验证健康连接隔离；真实慢 socket 延迟、容量和部署负载仍待 B11。见 H-010、P-016、V-009、V-010。
- **战斗输入与调度。** 容量 128、每步最多 32 项、每连接每固定秒 100 次及 1 秒 TTL 是 B05 内部参数。固定窗口允许窗口交界的突发，单个玩家可占据较多 FIFO 槽位，回中输入也可能被队满拒绝。R1 保留排队 TTL、两人独立移动和同一步转向/DASH 的 FIFO 顺序。若回中被拒绝，客户端需在可发送时用新 seq 提交当前意图。完整冲刺已由 B07 实现；设备手感、刷新节奏和双方规则确认仍待评审。晚到只推进一步，持续过载时逻辑时间会落后于墙钟。B06-C 已验证共享调度、停止与内部发布。B06-D 已验证实际网络出口与受控反压，B11 再测持续高负载和总容量。房间运行状态只存在于当前进程。见 H-012、H-013、P-024、P-025、D-011、V-017。
- **跨端和共享契约。** C03/C04 的多人归属、固定步与快照以及 C05 三批契约需要双方确认。当前 Android 真机、设备互通、WSS 和协议审核缺验收记录。先复用样例对照请求/响应，再记录两台设备、版本和网络。见 V-007、V-008。
- **架构与学习。** 外部 MQ、Redis、微服务和分布式锁标为 `DEFERRED`，有可测瓶颈或明确扩展需求时再复评。保留认证、事务、并发保护、输入校验与必要测试。个人源码学习以能独立复现、修改和解释为验收，提交和测试数量不能替代。见 D-008、D-010。

## 6. 更新记录与维护

> 以下为按当时状态保存的历史记录；旧记录中的“下一步 B05/B06”“未合并”等不覆盖页首当前结论。

- **2026-11-16 · B09 与文档导航。** 后端完整验收通过并创建 Draft #29，Core 464 / Server 527；新增中文导航和 B09 中文指南，修正顶部过时摘要，给早期指南加历史提示。B08 OPTIONAL 暂缓，B10 PLANNED，学习仍 NEEDS_LEARNING。

- **2026-11-16 · B07。** 共享战斗、协作 Boss、真实分数、DASH 和一次结算已实现；证据与状态见本轮记录。B09 正式包含正常 Refresh 授权续接，B10 成绩写库未实现。

- **2026-11-16 · B06-D。** 网络 START/MOVE/ACTION、单消费者 DTO 投递、有界异步发送、最小退出/终止和原 Binding 隔离已接入；工程验收与正式 Draft 链接见 [本轮记录](#b06-d-battle-network)。不改变 B07/B09/B10 范围或个人学习状态。

- **2026-11-14 · B06-A 世界基础。** 新增双玩家领域世界、身份关联、状态隔离和深不可变快照；Core 425 / server 348 项通过。H-014/D-012 登记成果，B06-B/C/D 仍待开发，11 月 19–24 日总体窗口暂不调整。见[本轮记录](#b06-a-shared-world)。

- **2026-11-14 · B05.1 方向输入纠正。** 用户源码学习发现坐标协议与 360° 摇杆不符；已完成模型、验证、协议及 B06 设计约定。服务端 348 项/Core 403 项完整通过，更新 H-012、D-011、V-017，新增 P-025。真实移动和安全停止仍待 B06，窗口不调整。见[源码、Draft PR 与验证记录](#b05-1-joystick-input)。

- **2026-11-12 · B05 调度与输入基础。** 实现有界输入、固定步、消费时身份复核及停止清理。服务端 327 项和 Core 403 项通过。工程档案新增 H-012、H-013、P-024、D-011、V-017，沿用 P-014 复核 B04 锁边界。B05 内部基础提前完成，B06 和整体工作窗口暂不调整。见[实现、提交与测试记录](#b05-room-loop)。

- **2026-11-12 · B04 锁边界修复。** 用户源码学习发现不同 Monitor 风险；[修复提交 5d56c79](https://github.com/kun520c/aircraft-war-android/commit/5d56c792cc7902290c3b2acd88a089ec39016450) / [Draft #17](https://github.com/kun520c/aircraft-war-android/pull/17) 已推送未合并，已统一 Manager 锁并完成服务端 299/Core 403 全绿验证。工程档案沿用 P-014、H-008、D-006，真实初始化/提交失败清理仍为 B05/B06 待办；时间安排不调整。

- **2026-11-12 · B04 规则与兼容验证。** 完成四态、条件和门禁；实现提交 [31993ba](https://github.com/kun520c/aircraft-war-android/commit/31993ba951ab30656d617c5fa4bf4b265cb2d0c8)、[Draft #16](https://github.com/kun520c/aircraft-war-android/pull/16) 已推送且未合并。本轮服务端 292/Core 403 全绿。工程档案沿用 H-008、P-014、P-015、D-009 补充状态转换边界，H-010 的压力与精确调度验证缺口保留。计划窗口暂不调整，后续仍先 B05；真实业务接入和本人源码学习分别待验收。

- **2026-11-12 · 建立基线。** 核对主线、分支、PR 与历史验证，记录 B03-A 的发送设计复核。工程档案更新 H-010、P-016、D-008、D-010，状态分别保留在原条目。下阶段先做 B04 状态规则和兼容验证，实际开局继续等待 B05/B06。

每完成一个阶段，在本页更新对应状态、完成日期和验收边界，在此处追加一条简短记录。若任务延期或被阻塞，同时更新工作窗口与解除条件。提交和 PR 链接使用实际结果，测试记录区分本次执行、历史执行和未验证。实现差异先更新本页，涉及公共契约时同步按 C05 流程维护协议及样例，分工文档继续维护职责和课程验收门槛。

后续记录格式：

- **YYYY-MM-DD · 任务编号及完成范围。** 实现状态、分支/PR/Commit、合并状态。
- **验证与学习。** 测试目录、命令、实际通过/失败/错误/跳过、证据位置，源码独立验收与跨端联调结果。
- **边界与计划。** 剩余验收、新增技术债、下阶段依赖、计划调整、工程档案新增或更新 ID。

[pr-b05-1]: https://github.com/kun520c/aircraft-war-android/pull/19

## 2026-11-14 G02 集成核查（历史）

核查时 main 为 `af5b00b02c3583f95d582ac5d22646baec62d37c`，G01-A 的 #12/#13/#14 分别由 `318cd31`、`70ad968`、`af5b00b` 合并。#15～#20 均仍为开放 Draft；房间权限在线撤销与并发安全门禁未通过，G01-B/C 停止，不能把本文件中各阶段的分支实现当作 main 功能。详情、修复方向与历史测试范围见 [Git 收口记录](GIT_INTEGRATION_TRACKER.md)。

[Android 交接指南](../ANDROID_BACKEND_INTEGRATION_GUIDE.md)为本地文档，客户端尚未开发或验收。后续改变客户端可见行为的 PR 须同时检查协议、交接指南及本进度。B06-B 所依赖的 #18～#20 及 G03-S1/S2 修复现已进入 main；开发时拉取最新 main 并核对包含 `902403f`，不得用旧 #20 树覆盖修复。

本轮另在隔离导出的 main `af5b00b` 实测 Gradle 离线 `test build`：Core 38 suites/403 tests、server 18 suites/249 tests，失败、错误、跳过均为 0。该结果不替代 #15～#20 测试或在线撤销安全验收。

<a id="g03-security-gate"></a>
## 2026-11-14 G03 安全门禁与档案补录（修复前历史）

以下保留原 G03 当时的未实现/阻塞结论；后续已经由 G03-S1/S2 实施及顺序集成更新，见下节。

- **审查**：G02/G03 已复核实际握手、缓存身份、认证事务与房间/输入提交路径，扩充 [P-019](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03)。授权检查与房间修改之间尚无可证明同步边界，不能以连接当前性替代账号授权。修复方案仅为候选，生产修复 `PLANNED`；未新增 H 亮点或 D 决策。
- **测试**：G03 在 #15 head `1f3320540e915b54049d2358ea2b99f5ab42c0ce` 隔离副本执行服务端 `./gradlew test --no-daemon --console=plain`，20 suites / 272 tests 通过，失败、错误、跳过均为 0。临时 XML 路径与证据限制见 P-019。该基线含原 HTTP/MySQL/WebSocket 回归，不能证明在线撤销安全；本次文档补录只复核 XML，没有重跑测试。[V-002 专项矩阵](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#v002-g03)全部未验证，修复前最小场景亦未完成专项红灯复现。
- **Git 与前置**：main 核查基线为 `af5b00b02c3583f95d582ac5d22646baec62d37c`，#15～#20 仍为开放 Draft，集成状态 `BLOCKED`。解除条件是完成修复、证明事务提交与房间修改的排序、通过专项与回归，再依次核查 #15 → #16 → #17 → #18 → #19 → #20 的真实差异与 Merge Commit 文件树。不得因变更 base 丢失安全修复；此前 B06 开发窗口仅保留为历史计划，不作为完成承诺，最终 B06-B 起点待集成后给出准确 SHA。
- **Android 与学习**：同步现有指南和协议，标记“后端暂定基线，Android 联调待验收”；Token 失效重认证、新连接 RESUME、刷新后旧 WS 的最终拒绝/关闭语义须随修复验收。当前无 Android 设备结果，源码学习保持 `NEEDS_LEARNING`，通过独立解释及修改代码另行验收。


## 2026-11-14 G03-S2 最终审查、集成与 B06-B 交接

- #22 原 `44b2694` 在 cleanup 跨期限场景 6 项红灯，`f21432a9a7c943404c29f0e75cc131d0264ffcdc` 最小修复后新增 7 项全绿；到期以最后授权准入判断，已准入短调用允许跨期完成。
- #22 Merge Commit 合入 #15，#15～#20 逐层普通 merge、回归、核对树后依次合 main。服务端各层 300/320/327/355/376/376，最终 Core 425，失败/错误/跳过均 0。#18 中间构造器编译错误已修复并完整重跑，原始失败日志保留。[全部 SHA 与证据](GIT_INTEGRATION_TRACKER.md#g03-s2-integration)
- B02-A1/A2/A3、B02.2-A、B03-A、B04、B05/B05.1、B06-A 所列实现范围现为 `DONE_MERGED`；历史阶段测试数量不回写。该次集成时 B06-B/C/D 及 Android 均未完成。B06-B 已在后续独立分支完成内部移动，B06-C/D 仍需满足授权/开局/网络门禁，不能将内部 loop 测试当成网络游戏安全验收。
- P-019 保留原发现路径、方案比较、AOP/TOCTOU 讨论、固定 SHA 源码与真实红绿；H-015/D-013 更新实际成果，个人掌握度仍 NEEDS_LEARNING。V-002 仅完成当前单 JVM WAITING 范围，外部 SQL、多实例、空闲通知、提交确认不明和未来方向停止不作同等保证。
