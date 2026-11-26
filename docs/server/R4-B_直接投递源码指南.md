# R4-B 直接 outbox 与 writer 源码指南

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/R4-B_直接投递源码指南.md) · [游客版源码入口](README.md)

供阅读游戏步与网络线程的同学追踪 R4-B。先看一个 MOVE 怎样确定两个收件连接，再看积压和终局保序。战斗报文示例使用后续 R4-C。 [源码入口 · ConnectionOutbox](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionOutbox.java)

本页保留该阶段的协议和验收证据。当前成绩接口与 Java 后端整体验收见 [B10 源码指南](B10_成绩与排行榜源码指南.md) 和 [B11 测试收据](B11_Java后端最终验收.md)。

本页以固定的 R4-B 回退提交 a5551b2 为准。[当前 v2 客户端接入](R4-C_WebSocket_v2_STATE与Android接入.md) · [最终收据](R4_完整重构交付与测试收据.md)。该提交仍在 `/ws/v1/battle` 通信，开局发 GAME_STARTED，恢复原局时连续提供 ROOM_STATE、GAME_STARTED 和完整 SNAPSHOT。[R4-A 设计](R4-A_消息投递安全基线.md)

## 从一次 MOVE 找到两个收件人

1. `BattleWebSocketHandler.handleTextMessage` 验证连接，`processBusiness` 把带有原 Binding、比赛 ID 和输入序号的操作交给 `RoomGameLoop.submit`。每局输入 FIFO 上限 128，单步最多取 32 个，保留一秒期限和每玩家每秒 100 次输入限流。
2. 每局只有一个 `SharedWorld`。调度回调 `RoomMatchService.step` 进入 `tickOnce`，在连接锁、房间锁内截取输入和在线集合，释放两把锁后更新双方飞机、敌机、子弹、Boss 并复制一次不可变视图。
3. 返回时重新取得连接锁，进入房间锁下的 `RoomManager.completeStep`。只有当前局、视图 matchId 和 tick 一致且严格前进的结果会覆盖 `settledWorld`。同一临界区内，`offerToMembers` 按房间内原登录身份选择有效 Binding，将同一个视图引用放入各自的箱子。已有比赛结束或连接换代时，迟到步无法给继任者排队。
4. `BattleWebSocketHandler.drain` 在自己的 outbox 等待。在连接锁内取帧并完成最后一次发送准入，释放锁后才显式投影 DTO、编码 JSON、调用原 socket 的 `sendMessage`。每个实际发送端各做一次投影。已准入的一帧可能在接管后完成，但只能落在原 socket。

[游戏循环](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java) · [比赛服务](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomMatchService.java) · [房间提交](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java) · [传输处理器](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java)

## 开局、积压与终局

- 开局先在锁外造世界、复制 tick 0、登记定时任务。进入最终提交时再验两人身份、在线、准备、房间版本和任务归属。取得连接锁期间，依次把开局材料暂存到两个箱子。第二端缺一格，按对象身份撤回第一端队尾，PREPARED 候选在锁外取消任务。双方原有排队数据和准备状态保留，房主得到 SERVER_BUSY，可以重试。这是对 A 草案“退役过载目标”的细化。仅一次开局暂存不足时，继续保有原连接。
- 每条物理连接只有一个 Binding、一个 256 格 outbox、一个串行 writer。另外至多一帧正在写。非终局最多用 255 格。更新普通快照时移走同局旧普通项，再排到队尾。中途的 PONG、ERROR、大厅状态或恢复基线保持原顺序。终局可使用最后一格，先剔除同局未发普通项，保留旧终局和重要边界。关键控制确实溢出时退役该连接并返回关闭码 1013。
- `endMatch` 只读取最后正式接纳的视图，生成一次 `MatchResult`。自然结果按原登录暂存，然后把终局排进当时符合资格的具体箱子，再释放旧房间和成员索引。另一次 CREATE 无法抢在旧 END 的提交之前。慢端连续重开时，多个 END 各自保留比赛 ID。发送成功、玩家看到结算、未来上榜是三件独立的事。

[连接登记](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionRegistry.java) · [有界箱](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionOutbox.java) · [权威结果](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchResult.java)

## 锁序、故障和停止

首次嵌套取锁遵循 SessionRegistry 低频锁 → ConnectionRegistry → RoomManager → 单个 outbox。箱子只做有界入队、取帧、关闭与唤醒。writer 等待时只持本箱的监视器，醒来后先释放它，再进入连接锁。握手必须先处置旧座位的离线期限，再登记新 socket，否则到期接管者可能在 IDLE 之前误收旧局的超时终局。清理期间已经物理关闭的新端也不能抢占健康端。

每个获准物理连接独占一个 Java 21 守护平台线程。建立中和退役中都占用 128 个名额之一，旧 writer 返回时才释放名额。这样八个独立的阻塞写入不会占住第九端的执行资源。每个平台线程申请 512 KiB 栈，满配请求总量为 64 MiB，实际保留、提交和驻留大小由 JVM 与 OS 决定。Tomcat 标准会话配置 2 秒阻塞发送超时。世界数据在两端间共享，JSON 和协议投影按发送端产生。

网络写、单端编码失败按原 Binding 条件退役。已接纳的世界本身无法投影时，按报告者身份和原比赛复核，只结束当前受影响的一局。Spring `SmartLifecycle` 先封准入，提交 SHUTDOWN，锁外取消任务并停止调度。健康端共享 2.5 秒排空预算，剩余关停预算共用同一条 5 秒截止线。停机对仍在写的原传输发中断，并由至多每个阻塞端一条临时虚拟线程尝试物理关闭。永远忽略关闭及中断的自定义传输可能留有线程，超时记日志；名额持续可见。

[确定性门槛测试](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkConcurrencyTest.java) · [开局与停机竞争](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomMatchLifecycleTest.java) · [积压下的真实比分](https://github.com/kun520c/aircraft-war-android/blob/a5551b2e168bb4cae36e900179227d99c1b5a37d/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopMatchLifecycleTest.java)
