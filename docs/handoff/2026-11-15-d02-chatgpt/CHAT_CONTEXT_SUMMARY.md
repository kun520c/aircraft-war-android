# Aircraft War Android｜复制到新 ChatGPT 的项目上下文

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](../../server/R2_单Token认证.md)。


> **历史快照（2026-11-15）：** 本文保留当时进度、下一步和测试证据；其中 B06-C/D、B07/B09 的计划描述不代表今天仍未实现。最新状态请看[中文文档导航](../../文档导航.md)和[长期进度表](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。

请用简体中文接手这个两人课程项目：仓库为私有 [kun520c/aircraft-war-android](https://github.com/kun520c/aircraft-war-android)。课程目标是 Android 单机、双人共享战场、实时协作 Boss 战和在线排行榜；我负责 Java 后端，队友负责 Android，双方共同维护共享 Java Core 和协议。请基于实际代码、提交、测试和文档做判断，不依赖旧聊天记录，不把项目目标说成已交付功能。

## 截至 2026-11-15 的真实基线

- main 为 `10fafc1a225640cb13aeb2120b543ec740f7479f`，包含 G03-S1/S2 与 B01、B02 的账号/认证/WebSocket、B03-A WAITING、B04 状态规则、B05/B05.1 输入基础、B06-A 双玩家共享世界的已合并范围。
- [PR #23](https://github.com/kun520c/aircraft-war-android/pull/23) 是 Open / Draft，base main，head `feature/b06-b-authoritative-movement` / `ca0db13790b38617896d9a4e8b08ef8600f6f43d`；B06-B 内部移动实现及测试在 `25e7a6e9888020610b0d166fa07c35c33a17bb4c`，未进 main。[PR #24](https://github.com/kun520c/aircraft-war-android/pull/24) 是 D01 文档审计 Open / Draft，base 为 #23 分支，head `docs/d01-documentation-alignment-20261115` / `fe0907f01d6ea35b7676b6f13ca918b19295f584`。[PR #25](https://github.com/kun520c/aircraft-war-android/pull/25) 是 D02 交接 Open / Draft，head 为 `docs/d02-chat-handoff-20261115`，base 为 D01 分支，尚未进 main；精确交接包 SHA 以包含本文件的提交或 #25 head 为准。历史账号设计 #11 也仍是 Open / Draft。下一次工作必须重新核实 Git 状态。
- 服务端 JDK 21、Spring Boot 3.5.16、Spring Security、MyBatis 3.0.5、MySQL、Flyway、原生 WebSocket 和 Gradle；`game-core` 用 Java 21 工具链编译为 Java 11，server 与 Android 通过复合构建依赖它。Android 仓库内只有初始化骨架；队友仓库外进度、协议确认和设备结果尚未核实。`legacy-desktop` 是只读参考。
- main 可作为后端侧联调起点：账号注册/登录/刷新/退出/查询，Bearer WebSocket 握手、PING/PONG、创建/加入/准备/离开 WAITING 房间及显式 WAITING 恢复。`START_GAME`、`MOVE_INPUT`、`ACTION_INPUT` 仍返回 `INVALID_INPUT`；没有生产战斗调度、网络快照、共享 Boss、战斗恢复、结算或在线榜。**目前不是已完成的双人联网游戏。** 内部夹具的 `commitStart`、`openLoop`、`tickOnce` 和领域 `applyDamage` 不是生产调用链。
- D01 在代码 `ca0db137...` 的隔离克隆分别运行 Core 和 server 的 `./gradlew clean test build --offline --no-daemon --console=plain`：Core 439 项、server 392 项，失败/错误/跳过均为 0；server 使用真实 Testcontainers MySQL 8.4.7。D02 重新核对了保存的 XML 数量与日志哈希，没有重跑 Java 测试。历史 G03 还有红绿测试及最终 425/376 集成结果，不要相加或冒充新提交已测。真实 Android 双机、WSS/部署、Java 11 运行时、多实例、慢连接和负载均未验收。

## 必须保留的架构与安全不变量

- G03 针对握手后 logout、refresh、新登录、到期、禁用等场景：握手身份不能代替持续授权；查库之后再独立拿房间锁存在 TOCTOU。单 JVM 中，256 段公平玩家锁协调受支持的认证变更与 WAITING 受保护命令；`TransactionTemplate` 在玩家锁内完成真实 commit/rollback，避免 `@Transactional` 方法体解锁后代理才提交。拒绝外层事务和嵌套玩家边界。低频命令按 Access hash、会话/状态/版本/期限查库，最终准入再看时间；普通 refresh 的 sessionId/version 可不变，旧 hash 仍须失效。
- 锁顺序为玩家协调边界 → 数据库查询结束 → `ConnectionRegistry → RoomManager` 短临界区；不持房间/连接 Monitor 等数据库或网络。房间状态、成员及双索引共用 RoomManager Monitor。只保证单 JVM 受协调入口；直接 SQL、其他 JVM、空闲主动撤销及成功查询后的外部故障不享有同等保证。PING 不查库也不表示授权有效。
- B06-A 的 `SharedWorld` 在一个世界内拥有两个独立玩家/实体，并复制不可变快照；复制时仍须防并发。B06-B Draft 内部 loop 使用容量 128 的 FIFO、每步最多检查 32 项、40 ms 固定步，每玩家最后一条有效 MOVE 决定一次普通位移；DASH 仅按 FIFO 消费。`inputs` 是队列或已消费诊断，`controls` 是持续方向，不能把已消费输入重放。`JoystickDirection` 径向死区 ≤0.1，外侧归一化；240 单位/秒、每步 9.6 单位，double 权威中心按飞机完整矩形钳制。CAS 同房执行权覆盖推进及不可变快照复制，`finally` 释放；世界计算在共享锁外。
- MOVE 控制有效期 250 ms 从成功入队起算；通用队列 TTL 为 1000 ms，两者不同。连接登记的 `Binding` 对象及授权截止时间构成代际，入队、消费、沿用方向都复核；应用内认证变更的 `beforeCommit` 先使战斗资格失效，随后提交失败/结果不明也保守失效并要求重新握手。已准入的步可完成，后续结果发布必须防结束或换局竞态；40 ms loop 不查 MySQL。用户曾质疑末条 MOVE 覆盖中间转向的精度，目前暂接受无中间路径段，未来碰撞和 DASH 时必须复评。

## 下一阶段与 Android 协作

B06-C 的目标是先在共享锁外准备候选 matchId、SharedWorld、loop，然后最终复核同一 WAITING 房间、房主、两名成员/ready/连接/难度、授权代际与截止时间，原子发布 matchId、世界/loop 和 RUNNING；处理并发重复开局、失败回收、真实调度、单房执行权、调度拒绝、FINISHED/关闭与异常。不能把当前 `commitStart → openLoop` 两段夹具拼成生产开局。两人最终授权不能直接嵌套现有 `forPlayer`：它禁止嵌套，必须设计并证明无死锁、无授权提交窗口的方案。对在途 tick 结果要按 room/matchId/loop/phase 防旧结果发布；检查后解锁发送本身仍有竞态，必须证明最终入队/发送与结束通知的顺序。

B06-D 再接 START_GAME、可信游戏输入、GAME_STARTED/SNAPSHOT 和运行中断线/主动退出/异常最小清理；只有 B06-C 安全开局及调度、B06-D 网络/结束闭环、G03 回归和所需双方协议审核通过，才可安全开放 START_GAME。完整 RUNNING 恢复由 B09 负责；B07 做共享敌机、Boss、伤害归属与结算；B10 做 MySQL 战绩/在线榜和幂等；B11 做综合回归和双机/性能验收。按现有路线推进，不凭空引入 MQ、Redis 或微服务。

协议唯一权威是仓库 `docs/PROTOCOL.md`，v1 尚为后端暂定基线，未见 Android 同学确认。握手只用 `Authorization: Bearer <accessToken>`；v1 七字段 `version/type/roomId/playerId/seq/tick/payload`，上行 playerId/tick 为 null，seq 每连接每方向从 1 递增，重连重置；未来按 matchId/tick 应用战斗快照。Refresh 必须 single-flight 并原子保存新凭据；响应丢失或旧 refresh 重放后按协议重新密码登录，不重放旧 refresh。旧 WS 不主动收到所有撤销通知；新有效连接在服务端识别断线后的 WAITING 30 秒窗口显式 RESUME，恢复后重新 ready。静默断网检测与 RUNNING 恢复未实现。未来摇杆 `axisX/axisY` 有限且在 [-1,1]，X 向右、Y 向下，(0,0) 回中；50 ms 持杆刷新只是联调起点，网络消息当前未开放。

## 后续每个阶段的工作顺序

1. 核实当前分支、远端 SHA、PR、源码及用户未提交改动。
2. 评估需求、课程约束与设计取舍；生成可执行的 Codex 任务。
3. 审阅实际源码、测试、提交和失败证据；维护长期开发进度及任务状态。
4. 沿用 H/P/D/R/V 编号维护工程档案，保存固定 SHA 的真实 Before/After、红绿测试及可访问的证据范围。
5. 影响客户端时同步唯一权威协议、Android 指南、版本及样例，安排双方评审。
6. 合并前执行安全、并发和回归门禁，区分已测/未测，不自动合并；保留遗留问题及下一阶段前置。
7. 每个开发阶段完成后及时开始本人源码学习并更新学习状态；文档和学习是正式交付，不能留到以后。

## 我的学习和面试偏好

请先讲原理再讲真实 Java 源码，每次只学一个核心知识点，逐行解释并用反例、受控并发及小练习检验；发现错误请直接指出，不要简单附和。G03 的锁、TransactionTemplate、Access hash、TOCTOU、红绿测试和 B06-B 的向量、FIFO/持续方向、CAS、快照、double、超时、Binding 已完成多轮分项问答；G03 综合口述已获得反馈并修正，B06-B 完整项目口述尚未进行。独立编码、调试和修改尚未验收，生产代码与测试主要由 Codex 完成。请以真实贡献训练实习面试表达，尤其是“握手认证为何不能代替持续授权”和“玩家锁为何必须覆盖事务真实提交/回滚”，不要编造线上事故或说我独立手写全部代码。
