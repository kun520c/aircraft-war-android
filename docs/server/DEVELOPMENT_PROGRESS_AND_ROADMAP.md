# 飞机大战 Java 后端｜开发进度、阶段安排与待办跟踪

最后更新：2026-11-12（北京时间）。本页长期维护后端状态和验收证据。任务编号及课程验收以[任务分工](../WORK_SPLIT.md)和[课程需求](../REQUIREMENTS.md)为准，客户端消息以[协议草案](../PROTOCOL.md)为准，设计和问题沿用[工程档案](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md)的稳定 ID。

## 1. 状态和证据口径

- `DONE_DRAFT`：所列代码范围已实现，自动化测试通过，PR 仍为 Draft。仅指该条目列出的范围。
- `DONE_MERGED`：所列范围已进入正式主分支。
- `IN_PROGRESS`：已开始实施，验收结果待补。`PLANNED`：排入计划，尚未实施。
- `BLOCKED`：有具体依赖或外部条件未满足，记录解除条件。`DEFERRED`：明确暂缓，记录重新评估条件。
- `OPTIONAL`：选做，核心验收后再决定。`NEEDS_VALIDATION`：已有实现或测试，但仍缺该维度的关键验收。

每项分别记录**实现状态、PR/主线状态、源码学习、实际联调**。源码指南或讲解记录可用于学习，独立调试、解释和修改能力单独验收。后端 Java 测试客户端走过真实网络，只证明所列后端路径，Android 真机结果另外记录。

## 2. 已实现范围和基线

以下记录截至 2026-11-12。服务端正式账号到等待大厅的提交链为 `main → #12 → #13 → #14 → #15`，相邻 PR 分支为 base。#11 是设计依据，#9/#10 是早期访客探索。下列测试数字是对应阶段历史结果，测试会沿后续分支继承，不能累加。建档阶段核对了记录及当时的 B03-A/Core JUnit XML；下节 B04 另记录本轮完整重跑，历史数量不随新构建回写。

### B01 · Spring Boot 初始化

- **实现** `DONE_MERGED`，2026-11-09。独立 Gradle Wrapper、JDK 21、Spring Boot 与 Actuator 健康检查，复合构建引用共享 Core。
- **Git** `main`，初始提交 [ce2d064](https://github.com/kun520c/aircraft-war-android/commit/ce2d0647c99d08f3d8376acc5b7ca46e249e4498) 已在远端 `main`，无独立实现 PR。[PR #1](https://github.com/kun520c/aircraft-war-android/pull/1) 是任务书文档 PR，提供早期验证记录。
- **测试** M00A 在同源骨架执行 `(cd game-server && ./gradlew clean build)`，1 项通过、0 失败或跳过。`GameServerApplicationTest.reportsHealthy()` 验证 `GET /actuator/health` 为 200 且 `status=UP`，该用例也保留在 B03-A XML。[M00A 验证记录](../core-migration/M00A_BASELINE.md#本轮验证)
- **源码学习** 未记录独立验收。**联调** 本机骨架健康检查已有历史验证，两台电脑与 Android 真机访问待确认。

### B02-A1 · 持久化账号

- **实现** `DONE_DRAFT`，2026-11-11。MyBatis Mapper/XML、MySQL、Flyway V1、Spring 事务与稳定 `playerId`，按规范化用户名约束唯一性。
- **Git** `feature/server-account-persistence`，[PR #12](https://github.com/kun520c/aircraft-war-android/pull/12) 为 Draft，未合并。基础提交 [c4f7245](https://github.com/kun520c/aircraft-war-android/commit/c4f7245ea6611301e125e074f3640d7b8fb844ba)，Mapper 迁移 [24b847f](https://github.com/kun520c/aircraft-war-android/commit/24b847fb5a9303e6d6956e2b167b274e956a3abf)。
- **测试** 服务端 `clean test build` 历史 111 项通过，0 失败、错误或跳过，使用隔离 MySQL Testcontainers 验证真实迁移、约束、竞争、持久化和健康状态。[A1 实现及验证](B02_A1_ACCOUNT_PERSISTENCE.md)
- **源码学习** 已有阅读导航，独立验收待记录。**联调** 数据库基础已在测试容器验证，生产权限/TLS、进程重启恢复和容量待验收。A1 不提供 Android 可调用的独立账号接口。

### B02-A2/A3 · 正式账号认证

- **实现** `DONE_DRAFT`，2026-11-11。注册、登录、刷新、退出及查询当前玩家。Spring Security 验证身份，Argon2id 存密码哈希，Access/Refresh Token 采用不透明凭据。支持刷新轮换、重放撤销和退出撤销。
- **Git** `feature/server-account-auth`，[PR #13](https://github.com/kun520c/aircraft-war-android/pull/13) 为 Draft，未合并，实现 [590170f](https://github.com/kun520c/aircraft-war-android/commit/590170f19a9c18adc10c4eabcbab5af99a2a5958)。
- **测试** 服务端 `clean test build` 历史 15 个套件、202 项通过，0 失败、错误或跳过，覆盖真实 Tomcat、Spring Security、MySQL、并发刷新与故障路径。[A2/A3 验证和导航](B02_A2_A3_AUTH_GUIDE.md)
- **源码学习** 已有阅读导航，独立验收待记录。**联调** Android 对 HTTP 错误、凭据存储、单设备替换、single-flight 刷新及丢响应后的重新登录尚无验收记录。

### B02.2-A · 原生 WebSocket 基础

- **实现** `DONE_DRAFT`，2026-11-12。Bearer 安全握手、单玩家当前连接及替换、旧回调条件清理、JSON v1 信封与应用层 PING/PONG。
- **Git** `feature/server-websocket-foundation`，[PR #14](https://github.com/kun520c/aircraft-war-android/pull/14) 为 Draft，未合并，实现 [7f92120](https://github.com/kun520c/aircraft-war-android/commit/7f921200812acb9570826c69d81ac251e47daa89)。
- **测试** 服务端 `clean test build` 历史 249 项通过，0 失败、错误或跳过，新增 47 项含 37 项真实 HTTP/MySQL/WebSocket 验证和 10 项注册表、Handler 测试。[WebSocket 验证和导航](B02_2_A_WEBSOCKET_GUIDE.md)
- **源码学习** 已有阅读导航，独立验收待记录。**联调** 本机 Java 客户端实测通过，Android 握手/连接替换、设备网络及 WSS 部署待验收。心跳超时和已有连接的主动认证撤销尚未实现。

### B03-A · 双人等待房间

- **实现** `DONE_DRAFT`，2026-11-12。支持 CREATE_ROOM、JOIN_ROOM、READY、LEAVE_ROOM、RESUME 和 ROOM_STATE。等待时断线保留 30 秒，房主离开或恢复超时关闭房间。普通成员离开后释放位置并重置房主准备。双方准备后仍为 WAITING。
- **Git** `feature/server-room-lobby`，[PR #15](https://github.com/kun520c/aircraft-war-android/pull/15) 为 Draft，未合并，业务基线 [88267e4](https://github.com/kun520c/aircraft-war-android/commit/88267e4aa22d886753e85e1644f8a8635b7d63fc)。
- **测试** 建档时 B03-A JUnit XML 为 20 个套件、272 项通过，0 失败、错误或跳过。包含两账号通过真实 HTTP/MySQL/WebSocket 走大厅、恢复和关闭的测试，以及模拟阻塞发送的有界队列测试。[大厅导航](B03_A_ROOM_LOBBY_GUIDE.md) · [历史证据](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#chapter-1)
- **源码学习** 已有阅读导航，独立验收待记录。**联调** Android 房间页面、等待恢复和跨设备网络待实测。START_GAME、权威战场和运行中恢复仍待后续阶段。

### game-core · 单机规则迁移

- **实现** `DONE_MERGED`，2026-11-11。完成单机世界与状态隔离、三档难度、实体生成、弹道、碰撞、道具、升级、冲刺、单机 Boss 和结算等核心规则。多人归属、两架独立英雄同场与服务端权威战场仍待 C02 多人增量和 B06/B07。
- **Git** `feature/core-02b2-shoot-factory` [3a9a3d4](https://github.com/kun520c/aircraft-war-android/commit/3a9a3d4dbc9316722057fbb77c4f9cbaff747c44) 经 [PR #7](https://github.com/kun520c/aircraft-war-android/pull/7) 合并为 `71f6e7770f122d159a363a4a8729c491fc63380e`，`feature/core-legacy-completion` [b56c0c6](https://github.com/kun520c/aircraft-war-android/commit/b56c0c604386519558c7af97fd3882bb46f45a19) 经 [PR #8](https://github.com/kun520c/aircraft-war-android/pull/8) 合并为 `7124539f094001ff28c4b949549fd6372c4c300c`，均在远端 `main`。
- **测试** M12 Core 38 个套件、403 项通过，独立桌面回归 29 项、桌面几何 58 项均通过，三组均 0 失败、错误或跳过。B03-A 建档时 Core XML 为 403 项通过。[M12 验证记录](../core-migration/M12_FINAL_CORE_AUDIT.md)
- **源码学习** 有迁移与审查记录，个人独立验收待记录。**联调** Android 单机从菜单、触控和渲染到结算的真机闭环及最低 API 验证待提供证据。

**B02 与 B03 均只完成上述子阶段。** 已有 JSON PING/PONG 与 WAITING 恢复不能替代故障检测或战场恢复。C05 的会话/大厅、战场/恢复、成绩三批协议均需双方评审，当前 v1 为 Draft。C06 首轮可在 A08/A09 与设备可达后先验证认证、握手、准备、离开和 WAITING 恢复，真实开局、移动及结束随 B05/B06 联调。C07 依赖 B07、B09 与 A11，成绩回归另需 B10、A12。队友实现进度以其交付和联调记录为准，目前未核实。

### B04 · 房间状态机（初始范围与后续修复）

- **实现** `DONE_DRAFT`，2026-11-12 完成规则与兼容回归。`WAITING → RUNNING → FINISHED → CLOSED` 及 `WAITING → CLOSED`，非法/重复转换拒绝；开局检查房主、绑定连接、恰好两人、在线和准备，校验内部对局标识；结束校验同一 matchId。关闭前保留成员 ID 和收件人，之后清理双索引。
- **Git** `feature/server-room-state-machine`，base 为 `feature/server-room-lobby`。文档基线 [1f33205](https://github.com/kun520c/aircraft-war-android/commit/1f3320540e915b54049d2358ea2b99f5ab42c0ce) 已先提交并推送至 B03。实现提交 [31993ba](https://github.com/kun520c/aircraft-war-android/commit/31993ba951ab30656d617c5fa4bf4b265cb2d0c8) 已推送，[PR #16](https://github.com/kun520c/aircraft-war-android/pull/16) 为 OPEN / Draft，base/head 均已核对；未合并。
- **真实业务边界** 状态机规则已准备，真实 RUNNING/FINISHED 业务接入尚未完成。当前仅 WAITING 关闭和大厅门禁在生产路径执行。Manager 内部 commitStart/finishMatch 尚无生产调用者；START_GAME 仍返回 INVALID_INPUT，不生成 GAME_STARTED、假 matchId/tick、快照或结算。未修改 game-core 单机实现。
- **源码学习** [B04 中文指南](B04_ROOM_STATE_MACHINE_GUIDE.md) 已提供，本人独立解释/修改能力待验收。**联调** 原真实 HTTP/MySQL/WebSocket 测试已重跑，Android 真机与双方协议审核未完成。
- **下一步** B05 实现有界输入和串行循环；B06 准备真实双人世界、初始化失败清理与原子提交，再接本轮规则。运行中断线/退出/异常的最小清理必须随首次开放完成；B09 后续补保留与恢复。FINISHED 结果保留时间尚未冻结。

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
- **修复状态**：`DONE_DRAFT`，已修复并通过完整回归。B05 开工时核对 [Draft PR #17](https://github.com/kun520c/aircraft-war-android/pull/17) 仍开放、未合并，base 为 `feature/server-room-state-machine`。修复提交为 [5d56c79](https://github.com/kun520c/aircraft-war-android/commit/5d56c792cc7902290c3b2acd88a089ec39016450)，本地 B05 开工基线与 #17 head [c449819](https://github.com/kun520c/aircraft-war-android/commit/c449819e000cb6e95d41c603a6fa46c6edc27e2b) 一致。
- **实际验证**：本次在 game-server 与 game-core 分别执行 `./gradlew clean test build --no-daemon --console=plain`，两者 BUILD SUCCESSFUL。服务端 23 suites / 299 项通过，Core 38 suites / 403 项通过，失败 0、错误 0、跳过 0。报告仍位于各模块 `build/test-results/test/`，suite 属性与 testcase 数核对一致。
- **用例变化**：新增 RoomManagerConcurrencyTest 7 项，覆盖取消先完成、检查中阻塞取消、双启动、关闭/启动两种已完成顺序及同时竞争、内部入口身份/结束标识。原 GameRoom 独立双启动用例迁移至 Manager 真实入口；原规则断言保留，模型套件增加无锁/错误锁拒绝测试后仍为 15 项，ManagerPhaseTest 5 项改用内部入口准备状态。原账号认证、CREATE/JOIN/READY/LEAVE/RESUME/ROOM_STATE、等待超时、连接替换、PING/PONG 和发送队列回归通过。
- **验证层次**：暂停检查并观测真实 Manager Monitor 的竞争，避免只测 GameRoom 或靠 sleep 猜测；仍属于内部状态提交测试，没有真实战场。旧版本风险由源码交错审查确认，未进行旧版本并发复现，未验证 Android、真实网络压力或性能提升。
- **后续约定**：锁顺序 connections → RoomManager。最终成员/资格检查与提交不释放 Manager 锁；耗时初始化、失败资源回收和网络发送不得在业务锁内运行。两个内部方法只提交规则状态，没有初始化器、候选战场匹配或资源回收实现。
- **B05/B06 验收仍缺**：锁外真实初始化，候选成员/难度/当前连接与最终状态复核、并发初始化去重/淘汰、提交失败回收，以及最小运行中结束/断线清理。单次状态提交成功不等于真实战斗开局。
- **计划**：本次范围小，整体预计完成日期与 B05/B06 工作窗口不调整。用户已展示发现锁差异的源码理解，不据此认定全部源码或独立实现能力已验收。中文说明更新于 [B04 指南第 4 节](B04_ROOM_STATE_MACHINE_GUIDE.md#4-synchronized-如何保护转换)。

<a id="b05-room-loop"></a>
### B05 · 房间调度与玩家输入基础（2026-11-12）

**B05 调度与输入基础已实现，真实战场接入待 B06。**

- **Git** `feature/server-room-loop` 基于 `fix/server-room-phase-lock-boundary`，实现和测试提交 [f20d24f](https://github.com/kun520c/aircraft-war-android/commit/f20d24fe959d11066127c07c5af8441a6bb55558) 已推送。[Draft PR #18](https://github.com/kun520c/aircraft-war-android/pull/18) 已打开，待审核，未合并。
- **输入** `PlayerInput` 保存可信玩家与会话、房间、对局、原始 seq 和操作参数。MOVE 检查有限坐标与逻辑场地范围，ACTION 当前只接受 DASH。每房间容量 128，满时拒绝最新输入。每玩家的当前连接每固定 1 秒窗口最多 100 次有效序号尝试，拒绝重复或倒退的内部提交。通过既有认证和 seq 校验后的战斗消息解析还未接入。
- **步进与清理** `RoomGameLoop.tickOnce()` 每 40 ms 最多推进一步，每次按 FIFO 检查至多 32 条。各房间有独立执行权和队列，复核当前成员、对局与会话，丢弃等候满 1 秒或失效的输入。晚到只执行一步并记录延迟。停止清队列和准入记录，结束触发停止，内部关闭入口移除房间和玩家索引。
- **生产边界** B05 没有后台战斗任务。WebSocket 的 START_GAME、MOVE_INPUT、ACTION_INPUT 仍返回 INVALID_INPUT，当前没有 GAME_STARTED、SNAPSHOT 或战斗结算。内部 RUNNING 夹具只验证输入和步进基础。
- **B06 前置** C02/C03 提供同一世界内的两个独立玩家状态，C04/C05 确认输入、步长、快照与错误反馈。真实世界在业务锁外初始化，重新校验成员、难度与当前连接后，在一次提交中发布世界与 RUNNING 状态，失败回收候选资源。世界应用在同房执行权内、全局锁外完成，再接生产调度、快照与运行中断线、退出和异常结束的最小清理。B09 继续负责完整恢复及保留策略。
- **源码学习与联调** [B05 中文源码指南](B05_ROOM_LOOP_GUIDE.md)已提供，本人独立讲解和修改仍待验收。真实世界、生产调度持续运行、高负载、WSS 和 Android 双设备尚未验证。见工程档案 H-012、H-013、P-024、D-011、V-017。

#### B05 实际验证

实测环境为 macOS 26.7.1 / arm64、Temurin Java 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2。两个模块目录 `game-server/` 和 `game-core/` 各运行一次完整命令。

```sh
./gradlew clean test build --no-daemon --console=plain
```

- 服务端 BUILD SUCCESSFUL，25 个套件、327 项通过，失败 0、错误 0、跳过 0。新增 `PlayerInputTest` 和 `RoomGameLoopTest` 各 14 项，原 299 项通过，包含 HTTP 认证、MySQL、WebSocket 握手与 PING/PONG、WAITING 恢复、B04 房间状态和锁边界。
- Core BUILD SUCCESSFUL，38 个套件、403 项通过，失败 0、错误 0、跳过 0。B05 未修改 Core。
- 新增验证覆盖非法参数、FIFO 与重复提交、容量与限频、固定步与不补步、两房隔离、旧对局和会话拒绝、过期与断线、停止与关闭、未开放的 WebSocket 游戏指令。并发用例用可控单调时钟和 `CountDownLatch` 固定执行先后，检查同房重入、消费前连接替换及尚未提交的步骤停止。Handler 的新用例使用模拟会话，既有真实网络测试继续通过。
- 原始 JUnit XML 位于两模块的 `build/test-results/test/`。suite 属性与 testcase 数分开计数，后续构建会覆盖报告。

## 3. 后续任务和验收

| 任务 | 当前状态与依赖 | 完成门槛 |
| --- | --- | --- |
| B04 房间状态机 | `DONE_DRAFT`（状态规则及大厅兼容）；真实业务接入 `BLOCKED`（待 B06）。基于 B03-A，沿用 C05 房间契约。 | 四态规则及非法/重复转换、权限与并发测试通过，WAITING 关闭接入生产并通过兼容回归。状态提交、最终资格检查与成员/双索引统一由 RoomManager Monitor 保护，ConnectionRegistry 继续保护当前连接归属。真实 RUNNING/FINISHED 事件待 B06 接入。 |
| B03 后续 · START_GAME | `BLOCKED`。依赖 B04 规则、B05 运行基础和 B06 的真实战场初始化。 | 房主、两名在线且已准备的成员通过校验后，只启动一场权威对局。真实初始化成功才发布 GAME_STARTED，失败仍留在 WAITING。 |
| B05 房间循环与输入队列 | `DONE_DRAFT`，[内部实现范围](#b05-room-loop)已完成。真实战场与生产接线待 B06。 | 有界输入、非法或过期拒绝、同房串行、两房间隔离与结束清理由内部入口验证。 |
| B06 双人权威状态与快照 | `PLANNED`。依赖 B05、C02/C03 多人状态与 C05 战场契约。 | 两人独立移动并看到同一 `matchId/tick` 下的状态，可真实开局、结束。开放 RUNNING 前覆盖运行中断线、主动退出和异常结束的最小清理，不能沿用 WAITING 超时删除规则。完整保留和恢复由 B09 补齐。测试慢连接和发送异常不阻塞房间步进。 |
| B07 共享敌机、子弹、Boss 与伤害 | `PLANNED`。依赖 B06、C02 多人增量及双方确认的归属/结算规则。 | 两人能攻击同一 Boss，双方看到一致的 HP 和结果，伤害归属正确，同一步击毁只结算一次。 |
| B08 协作战斗进阶 | `OPTIONAL`。基础 Boss、C07 和核心验收后再决定。 | 选定功能有明确触发规则、自动化测试和双方联调样例。 |
| B09 心跳与运行中恢复 | `PLANNED`。依赖 B06 战场快照及 C05 恢复契约，超时结算联测需真实战斗。 | 验证静默断网发现、同账号保留期内恢复全量快照、旧连接失效、超时与主动退出的统一结果和清理。 |
| B10 MySQL 战绩与排行榜 | `PLANNED`。可按 C05 先准备成绩模型、接口和单机补传。联机写入依赖 B07 权威结算。 | 核对榜单过滤排序、个人历史、来源区分、同键重试、同键异内容拒绝及双人成绩同事务写入；与 Android 验证离线补传和跨设备查询。 |
| B11 综合回归与性能 | `PLANNED`。依赖 B07、B09、B10 和两端核心功能接通。 | 执行协议和双房间并发、重连、共享 Boss、成绩完整回归，记录设备、版本、固定步耗时、广播节奏和慢连接表现，形成可复现演示。 |

## 4. 预计安排

目标为 2026-12-10 左右具备主要后端能力。尽量每天投入约 6 小时，开发、源码学习、测试、代码审查和联调都计入。下表是初步预计工作窗口，不是保证完成的日期；进度随前置评审、实际工作量和测试结果调整，不以赶日期为由跳过测试。

| 预计时间（北京时间） | 计划工作与检查点 |
| --- | --- |
| 11 月 12–14 日 | B04 房间状态机，完成合法转换和大厅回归，能在 IDEA 解释状态、权限与锁边界。 |
| 11 月 15–18 日 | B05 原实现窗口，内部基础已于 11 月 12 日完成。余下时间可用于源码学习、Draft 审查和 C03/C04/C05 的 B06 前置评审。 |
| 11 月 19–24 日 | B06 最小双人权威战场与快照，验证真实开局、双人移动和结束，按条件启动 C06 联调。 |
| 11 月 25–30 日 | B07 共享敌机、子弹、伤害与基础 Boss 战，完成双方一致结算及归属测试。 |
| 12 月 1–4 日 | B09 心跳与运行中恢复，验证静默超时、全量恢复与超期行为。 |
| 12 月 2–7 日 | B10 MySQL 排行榜、战绩和单机补传。可提前设计独立数据模型和接口，等 B07 再接权威结算。 |
| 12 月 8–10 日 | B11 综合回归、联调、修复与验收，记录两机演示和性能证据。 |

B05 内部基础提前完成，B06 的 11 月 19–24 日窗口与 12 月 10 日总体目标暂不调整。实际世界、生产调度和双设备联调仍由 B06 的前置评审与验收决定。B09 与 B10 日期重叠时共享同一人的每日工时，只把不依赖战斗的 B10 准备拆出来推进。若战场契约、设备或测试阻塞，先重排窗口。优先级依次为双人共享战场、共享 Boss、在线排行榜、必要断线恢复与联调、可选增强。B08 不占基础交付窗口。实验五的实际对战口径由双方与教师确认，实验六优先交付在线榜和战绩同步。

## 5. 技术债与风险

- **连接生命周期。** PING/PONG 可用，静默断网未做超时检测，已有 WebSocket 在 Access 失效或退出后没有主动撤销。B09 先落实心跳和运行中恢复，在线认证撤销按实际需求单独安排。WAITING 断线窗口从服务端发现断线时起算。见工程档案 P-019、V-004。
- **发送与容量。** 已将网络发送放到业务锁外，每连接待发队列容量为 256。发送仍可阻塞当前调用线程，真实慢接收者延迟、全局通知积压和总容量未压测。B11 记录实测后再评估发送执行器或写超时。见 H-010、P-016、V-009、V-010。
- **战斗输入与调度。** 容量 128、每步最多 32 项、每连接每固定秒 100 次及 1 秒 TTL 是 B05 内部参数。固定窗口允许窗口交界的突发，单个玩家可占据较多 FIFO 槽位。晚到只推进一步，持续过载时逻辑时间会落后于墙钟。B06 需确认真实世界的接线和停止边界，B11 再测持续高负载和总容量。房间运行状态只存在于当前进程。见 H-012、H-013、P-024、D-011、V-017。
- **跨端和共享契约。** C03/C04 的多人归属、固定步与快照以及 C05 三批契约需要双方确认。当前 Android 真机、设备互通、WSS 和协议审核缺验收记录。先复用样例对照请求/响应，再记录两台设备、版本和网络。见 V-007、V-008。
- **架构与学习。** 外部 MQ、Redis、微服务和分布式锁标为 `DEFERRED`，有可测瓶颈或明确扩展需求时再复评。保留认证、事务、并发保护、输入校验与必要测试。个人源码学习以能独立复现、修改和解释为验收，提交和测试数量不能替代。见 D-008、D-010。

## 6. 更新记录与维护

- **2026-11-12 · B05 调度与输入基础。** 实现有界输入、固定步、消费时身份复核及停止清理。服务端 327 项和 Core 403 项通过。工程档案新增 H-012、H-013、P-024、D-011、V-017，沿用 P-014 复核 B04 锁边界。B05 内部基础提前完成，B06 和整体工作窗口暂不调整。见[实现、提交与测试记录](#b05-room-loop)。

- **2026-11-12 · B04 锁边界修复。** 用户源码学习发现不同 Monitor 风险；[修复提交 5d56c79](https://github.com/kun520c/aircraft-war-android/commit/5d56c792cc7902290c3b2acd88a089ec39016450) / [Draft #17](https://github.com/kun520c/aircraft-war-android/pull/17) 已推送未合并，已统一 Manager 锁并完成服务端 299/Core 403 全绿验证。工程档案沿用 P-014、H-008、D-006，真实初始化/提交失败清理仍为 B05/B06 待办；时间安排不调整。

- **2026-11-12 · B04 规则与兼容验证。** 完成四态、条件和门禁；实现提交 [31993ba](https://github.com/kun520c/aircraft-war-android/commit/31993ba951ab30656d617c5fa4bf4b265cb2d0c8)、[Draft #16](https://github.com/kun520c/aircraft-war-android/pull/16) 已推送且未合并。本轮服务端 292/Core 403 全绿。工程档案沿用 H-008、P-014、P-015、D-009 补充状态转换边界，H-010 的压力与精确调度验证缺口保留。计划窗口暂不调整，后续仍先 B05；真实业务接入和本人源码学习分别待验收。

- **2026-11-12 · 建立基线。** 核对主线、分支、PR 与历史验证，记录 B03-A 的发送设计复核。工程档案更新 H-010、P-016、D-008、D-010，状态分别保留在原条目。下阶段先做 B04 状态规则和兼容验证，实际开局继续等待 B05/B06。

每完成一个阶段，在本页更新对应状态、完成日期和验收边界，在此处追加一条简短记录。若任务延期或被阻塞，同时更新工作窗口与解除条件。提交和 PR 链接使用实际结果，测试记录区分本次执行、历史执行和未验证。实现差异先更新本页，涉及公共契约时同步按 C05 流程维护协议及样例，分工文档继续维护职责和课程验收门槛。

后续记录格式：

- **YYYY-MM-DD · 任务编号及完成范围。** 实现状态、分支/PR/Commit、合并状态。
- **验证与学习。** 测试目录、命令、实际通过/失败/错误/跳过、证据位置，源码独立验收与跨端联调结果。
- **边界与计划。** 剩余验收、新增技术债、下阶段依赖、计划调整、工程档案新增或更新 ID。
