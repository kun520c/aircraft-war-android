# D01｜全项目 Markdown 审计与状态对齐收据

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](R2_单Token认证.md)。


> **历史快照（2026-11-15）：** 本文保留当时进度、下一步和测试证据；其中 B06-C/D、B07/B09 的计划描述不代表今天仍未实现。最新状态请看[中文文档导航](../文档导航.md)和[长期进度表](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。

核查日期：2026-11-15（Asia/Shanghai）。本文件是审计时点的导航和收据；未来变更仍须重新核实远端。范围是仓库全部 **31 份已跟踪 Markdown**，加本次新增收据共 32 份。对全部文件执行清单、链接/锚点、固定 Git 引用和状态词扫描；对协议、Android 交接、B02～B06、G03、Core 迁移和主要进度/档案作重点源码及证据核对。历史报告按其时间范围保存，不表示逐一重新执行所有历史实验。原工作区的未提交、未跟踪文件不纳入本次基线或提交。

## 当前 Git 与状态口径

- GitHub 当前 main：[`10fafc1a225640cb13aeb2120b543ec740f7479f`](https://github.com/kun520c/aircraft-war-android/commit/10fafc1a225640cb13aeb2120b543ec740f7479f)。`#12`～`#21` 均已合并 main；[#22](https://github.com/kun520c/aircraft-war-android/pull/22) 先合入 #15 分支，再随 #15～#20 顺序进入 main。`902403ffec472833810899072dc30dae9f237f29` 是 #20 的业务集成提交，不是本次核查时的 main HEAD。
- [#23](https://github.com/kun520c/aircraft-war-android/pull/23)：Open / Draft，base `main`，head `feature/b06-b-authoritative-movement` / [`ca0db13790b38617896d9a4e8b08ef8600f6f43d`](https://github.com/kun520c/aircraft-war-android/commit/ca0db13790b38617896d9a4e8b08ef8600f6f43d)；其父级实现及测试提交 [`25e7a6e9888020610b0d166fa07c35c33a17bb4c`](https://github.com/kun520c/aircraft-war-android/commit/25e7a6e9888020610b0d166fa07c35c33a17bb4c)。本地 `git merge-base --is-ancestor` 确认上述 main 和 G03 #22 head 都是 #23 HEAD 的祖先。
- 本文档增量以 #23 HEAD 为父基线，独立文档分支 `docs/d01-documentation-alignment-20261115` 应以 `feature/b06-b-authoritative-movement` 为 PR base。文档提交和实际 PR 以 Git/GitHub 为准；文件不试图自写尚未生成的提交 SHA。尚未合并业务 PR。
- 旧访客探索 #9/#10 已关闭且未合并；#11 设计 PR 仍 Open / Draft。它们的早期历史状态不应替代当前 GitHub 状态。

| 状态 | 本仓库统一含义 |
| --- | --- |
| `DONE_MERGED` | 所述范围已合入指定正式分支，且该范围相应验证有证据；其他验收维度仍须分别标注。 |
| `DONE_DRAFT` | 所述代码和测试已完成，但仍位于未合并的 Draft PR；不等于正式分支、部署或跨端验收完成。 |
| `IN_PROGRESS` | 已开始开发或验证，所列范围尚未完成。 |
| `PLANNED` | 尚未实现，保留前置条件和验收门槛。 |
| `BLOCKED` | 有明确阻塞或依赖，须记录解除条件。 |
| `NEEDS_VALIDATION` | 相关实现存在，但所列验收维度尚无充分证据。 |

`DEFERRED`、`OPTIONAL` 可作为计划优先级补充，不能替代上述实现状态。已提交、已合并、已部署、已联调、已实测是独立事实。

## 能力基线与仍需接线的调用

- **`DONE_MERGED`，范围限定**：B02-A1 账号持久化、B02-A2/A3 HTTP 正式认证、B02.2-A WebSocket 基础、B03-A WAITING 大厅与恢复、B04 状态规则及锁修复、B05 输入队列、B05.1 方向模型、B06-A 双玩家世界模型和只读视图；G03-S1/S2 的单 JVM WAITING 授权修复也已合并。参见[进度明细](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)及 [G03 集成](GIT_INTEGRATION_TRACKER.md#g03-s2-integration)。
- **`DONE_DRAFT`，范围限定**：B06-B 在内部 loop 以 40 ms、240 逻辑单位/秒执行双玩家方向移动；`hypot` 径向死区 `≤ 0.1`，死区外归一化；每步每玩家末条有效 MOVE 决定一次普通位移，DASH 只按 FIFO 消费而无世界效果。`inputs` 为有界 FIFO/本步已消费诊断结果，`controls` 为每玩家持续有效方向，两者不可混同。通用队列 TTL 为 1000 ms，MOVE 控制期限为成功入队后 250 ms。double 中心按整机矩形钳制，整数实体坐标是兼容投影。一次 CAS 执行权覆盖推进与不可变快照复制，`finally` 释放；拷贝发生在 `connections → RoomManager` 共享锁外。详见 [B06-B 源码指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。
- **G03 与 B06-B 的衔接**：G03 的玩家分段锁与 `TransactionTemplate` 覆盖认证实际提交/回滚及受协调的 WAITING 授权准入，并依据 Access hash、会话撤销状态、认证版本及有效截止时间复核数据库。B06-B Draft 将已复核的连接/截止时间作为 Binding 代际；应用内认证变更在实际提交前使内存战斗授权失效，入队、消费和持续方向均复核资格。已批准步允许完成，提交失败或结果不明时保守失效并要求重新握手。高频步不查库；直接 SQL、其他 JVM、空闲主动通知及数据库故障全生命周期不享有同等保证。旧握手缓存缺口、TOCTOU、用户提出的横切关注点/AOP 思考、候选方案、真实 Before/After 和 S1/S2 红绿见 [P-019](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03-s1)、[D-013/V-002](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#v002-g03)。这不是已发生生产事故的证据。
- **已写但没有生产调用链**：`RoomManager.commitStart()`、`finishMatch()`、`openLoop()` 与 `RoomGameLoop.submit()`、`tickOnce()` 用于内部测试/夹具，不能证明已经生产开局或调度；`SharedWorld.applyDamage()` 是领域入口，未接入网络命中/战斗生产路径。`SharedWorld.movePlayer()` 在 Draft 的 loop 内被调用，但该 loop 尚无生产调度者。结论依据本次对 `game-server/src/main/java` 和 `game-core/src/main/java` 的调用搜索与实现核对。
- **Android 可先联调的后端范围**：账号注册/登录/刷新/退出/查询、Bearer 握手、PING/PONG、WAITING 房间创建/加入/准备/离开及 WAITING 恢复。后端自动化通过不表示 Android 已实现、双方已评审或设备联调完成。`START_GAME`、`MOVE_INPUT`、`ACTION_INPUT` 当前均走 Handler 的未实现分支，返回 `INVALID_INPUT`；没有战斗 `SNAPSHOT` 下发。Android、协议和错误语义以[交接指南](../ANDROID_BACKEND_INTEGRATION_GUIDE.md)及[协议](../PROTOCOL.md)为准。
- **`PLANNED`**：B06-C 生产开局和调度；B06-D 战斗网络接线及最小结束清理；B07 共享敌机/子弹/Boss、多人伤害归属与完整 DASH 等。`NEEDS_VALIDATION`：协议双方评审、Android 双设备、WSS、真实部署、持续负载、慢连接、多实例和外部撤销边界。不得由单元测试全绿推导其通过。

## B06-C 开工交接

1. 使用包含并保留 #23 修复的已审查基线；若以 main 为正式发布目标，先处理 #23 的审核与合并状态。对共享 Core/协议变化仍按项目约定交叉审核。
2. 共享锁外构造候选世界与 loop；最终复核同一 WAITING 房间、房主、双方成员/连接/ready/难度、授权代际及截止时间，原子发布 matchId、世界、loop 与 RUNNING。不能将当前夹具的 `commitStart()` 和 `openLoop()` 两段式拼接为生产开局。失败或竞争失败在锁外回收候选。
3. 调度只调用房间 `tickOnce()`，快照/步号同一执行权产生；发布前再次验证 room、matchId 和 loop，屏蔽结束或替换后的在途结果。覆盖调度注册失败、异常、结束、停止、资源回收和竞争。
4. B06-D 再接网络及最小关闭路径；明确慢连接/发送顺序与实际授权策略。RUNNING 恢复、外部 SQL/多 JVM 撤销窗口、完整 DASH、碰撞、Boss 和 Android 真机分别验收，不能扩大本阶段保证。

## 学习与个人贡献

用户已在 ChatGPT 完成 G03 和 B06-B 的多轮分项问答：G03 包括 `ReentrantLock`/可重入/分段定位、`ThreadLocal` 嵌套检查、`TransactionTemplate` 提交时点、Access hash/Refresh/Logout/revoked_at、统一在线授权与 TOCTOU、`CountDownLatch` 控制的红绿并发测试；B06-B 包括向量归一化、固定步和速度、FIFO 与持续方向、CAS/finally、不可变快照与防御性复制、double 中心/Clamp、控制时限及 Binding 代际。G03 综合口述曾得到反馈并作过修正；B06-B 最终完整项目口述尚未进行。**尚未验收用户独立实现、调试或修改这些机制；实际生产代码与测试主要由 Codex 完成。** 继续跟踪 [V-016](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#chapter-6)，简历用语参见 R-006，不能把理解等同独立工程实现。

## 测试与证据

- **本轮重跑**：在隔离克隆、代码 HEAD `ca0db13790b38617896d9a4e8b08ef8600f6f43d` 的 `game-core/` 与 `game-server/` 分别运行 `./gradlew clean test build --offline --no-daemon --console=plain`，均 `BUILD SUCCESSFUL`。Core 40 suites / **439 tests**、server 31 suites / **392 tests**，两者 failures/errors/skipped 均为 0。环境实测 macOS 26.7.1 ARM64、Temurin 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2；服务端使用真实 Testcontainers MySQL 8.4.7。测试未触碰原工作区或个人业务数据库。
- **历史 B06-B**：复核原始 40/31 份 JUnit XML，分别为 439/392、失败/错误/跳过均 0；原 `verification.txt` 记录 G03-S2 原有 Core 425/server 376 测试未移除。保留首次缺少 `Instant` import 的编译失败和 RUNNING 断线中间回归失败日志，不把它们掩盖为从未失败。
- **历史 G03**：S1 基线 272 项通过；修复前专项 XML 为 10 项中 9 失败，修复后专项 21 项、完整 server 回归 293 项通过；S2 到期准入红灯 6/6 失败，修复后分层 server 300/320/327/355/376/376、最终 Core 425 项通过。审计时重新解析了保留 XML；这些是历史结果，不冒充本轮逐层重跑。原始 23 个 G03 S1 Before/After 片段逐一与其固定 SHA、文件和行范围核对一致。
- **本地证据位置**：`/Users/kun/Documents/University/实验课/软件构造实验/2026-11-15-D01-测试证据.lPaBQc/`。`core/`、`server/` 保存本轮日志和 XML；`historical-b06-b/`、`historical-g03-s1/`、`historical-g03-s2/` 为历史测试日志/XML 副本，未复制原工作区差异或私有文件清单；`SHA256SUMS.txt` 为文件逐项哈希。原始证据未覆盖。该目录不进入 Git，也不是可由其他协作者直接访问的 CI 制品。
- **日志哈希**：本轮 `core/build.log` SHA-256 `33fbb724724b1e676e783b0c7e95c46217bc37d86dd3f3aa81642220e31598e6`；`server/build.log` SHA-256 `2c5c441df99664ec2bbbb7bfa50e2f19e8cfe4b16b24ee478725d7469ae49950`。GitHub #23 HEAD 的提交状态查询无条目，按 PR 事件查询无工作流运行；这不代表 CI 已通过，也不覆盖所有 check-run 类型。

## Markdown 审计矩阵

表中“状态”表示文档角色及对应能力边界；具体完成状态仍以本页和[进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)为准。“保留”表示本轮未发现需要改写的当前结论，不代表对所有历史主张重新实测。

| 文件 | 状态 / 发现 | 本轮处理 |
| --- | --- | --- |
| [AGENTS.md](../../AGENTS.md) | 有效协作约定；共享接口需审核 | 保留；本次按用户要求采用依赖 #23 的隔离文档分支 |
| [README.md](../../README.md) | 入口过时，将已合并认证写成 Draft | 修正 main/Draft 边界并加入本收据及 B06-B 导航 |
| [ANDROID_BACKEND_INTEGRATION_GUIDE.md](../ANDROID_BACKEND_INTEGRATION_GUIDE.md) | 后端可联调范围有效；main SHA 与内部授权时点需更新 | 对齐 main/#23；区分内部 RUNNING 测试与网络/Android 验收 |
| [ARCHITECTURE.md](../ARCHITECTURE.md) | 旧文本将 B02/B03 写成 Draft、否认内部世界接线 | 改为 main 已合并范围和 B06-B Draft 的内部 loop，保留未来架构为目标 |
| [DEVELOPMENT_GUIDE.md](../DEVELOPMENT_GUIDE.md) | 模拟流程误称仅有 HTTP，未限定 START_GAME | 修正现有联调步骤并增加八项文档与证据门禁 |
| [MIGRATION_PLAN.md](../MIGRATION_PLAN.md) | 初始化 `Difficulty` 描述缺历史范围 | 标注 M00A 时点，链接当前进度 |
| [PROTOCOL.md](../PROTOCOL.md) | 协议是后端暂定基线，战斗网络未实现 | 标明 #23 仍为 Draft；保留 G03、错误码和历史版本记录 |
| [REQUIREMENTS.md](../REQUIREMENTS.md) | 课程目标与验收范围，非实现清单 | 保留；Boss、榜单仍为目标 |
| [WORK_SPLIT.md](../WORK_SPLIT.md) | B02 在线授权与 B06-B 状态过时 | 同步 G03 已合并、B06-B Draft 及 B06-C/D 待办 |
| [ASTRA_CORE_AUDIT_20261111.md](../core-migration/ASTRA_CORE_AUDIT_20261111.md) | 独立审计历史；当时建议 #8 继续 Draft | 增加历史时点说明，保留发现及未验收范围 |
| [M00A_BASELINE.md](../core-migration/M00A_BASELINE.md) | 旧版几何及课程取证；PR 状态为当时快照 | 增加历史说明，保留基线和原始证据 |
| [M00B_CONTRACT.md](../core-migration/M00B_CONTRACT.md) | 单机/多人契约设计历史，部分方向已被后续取代 | 增加时点及最新入口，不改历史设计 |
| [M00B_REVIEW.md](../core-migration/M00B_REVIEW.md) | 早期课程及规则评审，#1 未合并为当时状态 | 增加时点说明，不把未批准规则当现状 |
| [M03_M08_STATUS.md](../core-migration/M03_M08_STATUS.md) | 2026-11-11 M12 节称“当前”且 #8 当时 Draft | 限定历史时点，注明 #8 后续合并 |
| [M09_FINALIZATION_REPORT.md](../core-migration/M09_FINALIZATION_REPORT.md) | 历史主流程/HUD 修复；#8 Draft 为当时状态 | 增加历史说明，保留 A09/A10 证据 |
| [M10_SHOOT_CYCLE_REPORT.md](../core-migration/M10_SHOOT_CYCLE_REPORT.md) | 历史射击规则与火力时序；后续 M11 冻结 | 增加历史说明，保留当时取舍 |
| [M11_RULE_FREEZE_REPORT.md](../core-migration/M11_RULE_FREEZE_REPORT.md) | 单机规则历史冻结；课程差异待人工确认 | 增加历史说明，保留测试与未验收项 |
| [M12_FINAL_CORE_AUDIT.md](../core-migration/M12_FINAL_CORE_AUDIT.md) | 单机 Core 历史封板；#8 当时 Draft | 增加历史说明，保留缺陷、报告和 Android 限制 |
| [ACCOUNT_AUTH_REDESIGN.md](ACCOUNT_AUTH_REDESIGN.md) | A2/A3 已合并，但“没有 WebSocket/房间”只限当时 | 增加阶段说明和后续 G03 指引 |
| [B02_2_A_WEBSOCKET_GUIDE.md](B02_2_A_WEBSOCKET_GUIDE.md) | #14 已合并；旧握手认证与当前 G03 容易混淆 | 明确旧连接不逐消息查库是 B02.2-A 当时状态 |
| [B02_A1_ACCOUNT_PERSISTENCE.md](B02_A1_ACCOUNT_PERSISTENCE.md) | #12 的持久化与历史验证，已说明阶段范围 | 保留；真实部署/数据库运维不由测试推导 |
| [B02_A2_A3_AUTH_GUIDE.md](B02_A2_A3_AUTH_GUIDE.md) | #13 HTTP 认证已合并；实施范围为历史 | 保留，协议与跨端验收继续单列 |
| [B03_A_ROOM_LOBBY_GUIDE.md](B03_A_ROOM_LOBBY_GUIDE.md) | #15 大厅已合并；相对源码已被 G03/B04 扩展 | 标明历史类结构与当前源码差异 |
| [B04_ROOM_STATE_MACHINE_GUIDE.md](B04_ROOM_STATE_MACHINE_GUIDE.md) | #16/#17 已合并；旧指南否认后续内部世界 | 标记历史方案，明确 B06-C 必须原子发布及当前网络仍拒绝 |
| [B05_ROOM_LOOP_GUIDE.md](B05_ROOM_LOOP_GUIDE.md) | #18/#19 已合并；内容含 B05 历史行为 | 标明历史源码范围，指向 B06-B 内部变化 |
| [B06_A_SHARED_WORLD_GUIDE.md](B06_A_SHARED_WORLD_GUIDE.md) | #20 已合并；“B06-B 未完成”为阶段历史 | 保留原文并增加 #23 Draft 与 C/D 当前状态 |
| [B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md) | 内部移动、授权和快照在 #23 Draft | 补精确 PR 状态、inputs/controls、CAS 与代际说明 |
| [DEVELOPMENT_PROGRESS_AND_ROADMAP.md](DEVELOPMENT_PROGRESS_AND_ROADMAP.md) | 状态主表基本有效；旧安全风险仍写成当前 | 修正 G03 及 Git 状态，补学习记录与最新入口 |
| [ENGINEERING_HIGHLIGHTS_AND_ISSUES.md](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md) | G03 证据和 B06 设计已归档；少数历史措辞歧义 | 沿用 H/P/D/V，补 R-006 和真实学习进度，不虚构事故 |
| [GIT_INTEGRATION_TRACKER.md](GIT_INTEGRATION_TRACKER.md) | G01/G02/G03 记录是历史，顶部 main 非最新 | 补 main/#23 及祖先关系，保留旧状态和合并证据 |
| [tools/migration-baseline/README.md](../../tools/migration-baseline/README.md) | 桌面回归工具和运行条件仍有效 | 保留；未将历史桌面测试说成本轮重跑 |
| 本文件 | 新增审计收据；代码基线为 #23 HEAD | 记录范围、矩阵、证据、学习状态和 B06-C 起点 |

## 文档验证与长期维护

执行全仓 Markdown 本地链接、相对路径、章节锚点、引用式链接及固定 Git blob/提交/源码行范围检查；解析 42 个 `json` 代码块；核验 G03 23 个固定源码节选；H-001～H-015、P-001～P-025、D-001～D-013、R-001～R-006、V-001～V-017 的主条目无重复。固定 40 位 SHA 使用本地 Git 对象核对，PR #8～#23 相关状态用 GitHub 复核。外部官方文档执行 HTTP 可访问性检查，MySQL Connector/J 文档返回 403，不能据此判断死链；其他检查到的官方页面返回 200。HTTP 检查不证明外站页面内每个锚点长期有效。

每个后续阶段都应依[阶段完成的文档与证据门禁](../DEVELOPMENT_GUIDE.md#阶段完成的文档与证据门禁)同步状态、Git、测试、工程档案、Before/After、协议/Android、下一阶段前置和用户学习状态。历史数字不能跨阶段相加；引用本地临时/个人路径时写清可访问范围。

### D02 复核补正

D02 基于本收据对应的提交继续核对：协议和 Android 指南原文把 Android 开发进度写得过于绝对，现限定为“本仓库只有初始化骨架，队友仓库外进度未核实”；历史 tracker 的 11 月 14 日用户确认仍作为当时记录保留。工程档案 H-007 的“仅握手认证”补上 B02.2-A 时点和 G03 后续边界；D-009、V-003 补齐 B06-A 已合并与 B06-B Draft 的区别。上述为文档事实范围修正，不修改协议字段或生产代码。[D02 交接入口](../handoff/2026-11-15-d02-chatgpt/HANDOFF_INDEX.md)。
