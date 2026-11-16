# D02｜Aircraft War Android 新对话工程交接入口

> **历史快照（2026-11-15）：** 本文保留当时进度、下一步和测试证据；其中 B06-C/D、B07/B09 的计划描述不代表今天仍未实现。最新状态请看[中文文档导航](../../文档导航.md)和[长期进度表](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。

更新时间：2026-11-15（Asia/Shanghai）。本包为有时点的证据快照，不取代实时 Git、生产源码及现行协议。仓库为私有仓库；新对话若没有访问权限，可复制 [CHAT_CONTEXT_SUMMARY.md](CHAT_CONTEXT_SUMMARY.md)，并提供本包或授权后的固定链接。

课程项目将桌面飞机大战迁移至 Android，目标包括双人共享战场、实时协作 Boss 战和在线排行榜。用户负责 Java 后端，队友负责 Android，双方共同维护 `game-core` 和协议。**目前不是已完成的双人联网游戏**：main 具备账号与等待大厅及内部基础，B06-B 的内部移动仍在 Draft；生产开局、战斗网络与跨端验收均待完成。

## 基线与版本定位

- 当前 main：[`10fafc1a225640cb13aeb2120b543ec740f7479f`](https://github.com/kun520c/aircraft-war-android/commit/10fafc1a225640cb13aeb2120b543ec740f7479f)，含 G03-S1/S2、B04、B05/B05.1、B06-A 的已合并范围。
- [#23](https://github.com/kun520c/aircraft-war-android/pull/23) 是 Open / Draft，base `main`，head `feature/b06-b-authoritative-movement` / [`ca0db13790b38617896d9a4e8b08ef8600f6f43d`](https://github.com/kun520c/aircraft-war-android/commit/ca0db13790b38617896d9a4e8b08ef8600f6f43d)。内部生产及测试实现提交 [`25e7a6e9888020610b0d166fa07c35c33a17bb4c`](https://github.com/kun520c/aircraft-war-android/commit/25e7a6e9888020610b0d166fa07c35c33a17bb4c)。
- D01 文档审计 [#24](https://github.com/kun520c/aircraft-war-android/pull/24) 是 Open / Draft，base 为 #23 的功能分支，head `docs/d01-documentation-alignment-20261115` / [`fe0907f01d6ea35b7676b6f13ca918b19295f584`](https://github.com/kun520c/aircraft-war-android/commit/fe0907f01d6ea35b7676b6f13ca918b19295f584)。其基线包含未合并的 #23；[D01 收据与 D02 补正](../../server/DOCUMENTATION_ALIGNMENT_20261115.md)记录依据。
- 本包及 D01 补正位于从 D01 HEAD 派生的 `docs/d02-chat-handoff-20261115`；[#25](https://github.com/kun520c/aircraft-war-android/pull/25) 为 Open / Draft，base 是 D01 分支。**本包尚未进入 main，依赖链为 main ← #23 ← #24 ← #25。** 历史账号设计 [#11](https://github.com/kun520c/aircraft-war-android/pull/11) 仍是 Open / Draft，落后当前 main 且 GitHub 显示不可直接合并；不能将其当作当前实现或已合并 PR，须单独审查再决定处置。
- 本包的**精确版本是包含本索引的交接文档提交 SHA**：通过 D02 PR 的 head 或在该提交检出后运行 `git rev-parse HEAD` 获取，交付回执同时提供该 SHA 及固定链接。提交内容无法自写其自身 SHA；上方 D01 和代码 SHA 是固定父基线，不冒充交接包自身版本。此目录的相对链接按同一提交解析。

## 推荐阅读顺序及用途

1. [CHAT_CONTEXT_SUMMARY.md](CHAT_CONTEXT_SUMMARY.md)：可整段复制到新对话的自包含摘要；即使暂时无法打开私有仓库，也保留关键约束。
2. [PROJECT_CURRENT_STATE.md](PROJECT_CURRENT_STATE.md)：基线、模块、已实现与未实现能力、验证层次和已知风险。
3. [ARCHITECTURE_AND_ENGINEERING_CASES.md](ARCHITECTURE_AND_ENGINEERING_CASES.md)：G03、B04～B06-B 的锁、事务、所有权、源码和工程档案索引。
4. [DEVELOPMENT_ROADMAP_AND_B06C.md](DEVELOPMENT_ROADMAP_AND_B06C.md)：B06-C 设计问题、Codex 分批任务、测试矩阵、B06-D 边界及后续路线。
5. [ANDROID_AND_PROTOCOL_HANDOFF.md](ANDROID_AND_PROTOCOL_HANDOFF.md)：Android 协作与接口现状。**字段、错误顺序、版本以 [PROTOCOL.md](../../PROTOCOL.md) 为唯一权威**。
6. [LEARNING_AND_INTERVIEW_HANDOFF.md](LEARNING_AND_INTERVIEW_HANDOFF.md)：本人已学、未验收能力、教学方式及面试案例。
7. 返回本页的长期工作顺序，再按需读取 [D01 收据](../../server/DOCUMENTATION_ALIGNMENT_20261115.md)、[开发进度](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)、[工程档案](../../server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md)、[Android 原指南](../../ANDROID_BACKEND_INTEGRATION_GUIDE.md)。

## 阶段状态

- **已合并，限定所列范围**：B01 初始化、B02 正式账号/认证及 WebSocket 基础、B03-A WAITING 大厅、B04 状态机、B05/B05.1 内部队列及输入、B06-A 共享世界、G03-S1/S2 WAITING 在线授权。单机 Core 已完成对应迁移，Android 端验收不能由此推导。
- **已实现待审**：B06-B 内部权威移动/安全停止为 #23 Draft；D01 为依赖 #23 的 #24 Draft；本 D02 为后续文档 Draft，均未进 main。
- **待开发/验收**：B06-C 生产原子开局与调度，B06-D 战斗网络与最小结束，B07 共享 Boss/战斗，B09 运行中恢复，B10 成绩榜，B11 联调与综合验证；Android 进度与协议确认需向队友核实。历史日期只是计划窗口，不是完成承诺。

## 每阶段必须执行的工作顺序

1. 核实当前分支、远端 main、相关 PR SHA、源码及未提交文件。
2. 对照课程要求和现有路线评估需求、风险与设计取舍，列出依赖和验收边界。
3. 生成可执行的 Codex 阶段任务，约定范围、锁/事务约束和测试；小步提交，保留历史。
4. 审阅**实际源码、测试和提交**，核对差异与失败记录，不只采信任务报告。
5. 更新 [开发进度](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)、[任务分工](../../WORK_SPLIT.md)所需的当前状态和真实 Git 基线。
6. 维护 [H/P/D/R/V 工程档案](../../server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md)，沿用稳定编号，标记事实、设计风险、历史与未验证事项；不编造事故或个人贡献。
7. 影响客户端时同步 [PROTOCOL.md](../../PROTOCOL.md)、[Android 原指南](../../ANDROID_BACKEND_INTEGRATION_GUIDE.md)、样例与版本，安排双方审核及实际联调。
8. 保存有固定 SHA 的真实 Before/After、复现条件、红绿测试和原始证据可访问范围，保留中间失败。
9. 合并前执行授权、并发、安全、功能及回归门禁，确认已测/未测和 PR 依赖，不自动合并。
10. 当阶段代码完成后及时开展本人源码学习与独立复现/调试，更新 V-016 和相应 R/H 学习状态。
11. 确认遗留风险、Android 确认事项和下一阶段的具体前置条件，再结束本阶段。

文档、证据与学习状态是每阶段正式交付，不推迟为无责任人的“以后再说”。历史交接包保持时间快照；新变化先更新长期权威入口，必要时新增新的交接包，并写明新旧版本关系。
