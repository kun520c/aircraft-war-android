# 后端源码掌握指南

在 IntelliJ IDEA 中导入 `game-server/`，保留相邻的 `game-core/`。先沿下面五条路径跟一次业务，再根据测试断言解释“这份数据是谁写的、谁有权继续改”。调试实时用例时可只暂停当前线程，避免全 JVM 停顿触发心跳超时。

生产源码按游客、成绩与战斗分包，`http/` 负责 JSON 校验和统一错误。V4 的业务表是 `guest_player` 与 `match_score`，历史 V1～V3 和 V4 按序执行。迁入的旧玩家凭据摘要可为 NULL，保留原成绩归属。当前游客凭据只在设备保存原值，数据库按摘要查找。[源码目录](../../game-server/src/main/java/edu/hitsz/aircraftwar/server) · [迁移 SQL](../../game-server/src/main/resources/db/migration) · [HTTP/WS 实测示例](../通信协议与成绩接口.md)

## 1. 一个游客如何保留自己的成绩

在 `GuestController.create` 看请求只交昵称。到 `GuestService.create` 观察 UUID、32 字节随机数和一次 INSERT。数据库只收摘要。下一次 `me` 和 `WebSocketConfig.beforeHandshake` 都走 `GuestService.require`，按摘要投影为 UUID 和昵称。两个请求可以创建不同的 Guest 对象，但同一个 UUID 仍对应同一位游客。此处使用请求线程，不取得房间锁。建议在 `GuestMapper.byHash` 的调用处断住，只观察公开 ID，避免在日志打印凭据。[游客入口](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/guest/GuestService.java) · [Mapper](../../game-server/src/main/resources/mapper/guest/GuestMapper.xml) · [真实 HTTP 身份测试](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/guest/GuestHttpTest.java)

## 2. 房主按下 START 会创建几个世界

`BattleWebSocketHandler.handleTextMessage` 在锁外解析 JSON，交给 `RoomService.command`。在 `dispatch` 看 CREATE/JOIN 如何在同一把锁内调用 `roomOf`、检查重复入房并登记席位，READY 只修改本席。在 `RoomService.start` 断住，观察 current、room.members 和 room.world。房主、在线、准备、两席检查及创建首帧均受同一把锁保护。发布一次后第二个 START 看到的 room.world 已有值。用例同时发出两个 START，另一个请求被拒绝。[WebSocket 入口](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java) · [房间服务](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomService.java) · [开局竞态测试](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomServiceTest.java)

## 3. 一条 MOVE 如何出现在两块屏幕

`GameTicker.advance → RoomService.tick → GameRoom.step → SharedWorld.step`。在 GameRoom 的输入出队处观察 connection 与 current 中的实例、接收时间、MOVE 到 DASH 的顺序。然后看 Core 的 tick++、碰撞和 snapshot。服务端在 `BattleMessages.running` 将浮点玩家中心、稳定实体 ID、HP 与分数复制一次，向双方入队。两个 `PlayerConnection.writeUntilClosed` 各自编码并发给各自的 socket。建议给某个 tick 打条件断点，比较两个玩家收到的同一 tick。[输入队列](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java) · [共享战场](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java) · [双端实战与历史](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopBattleNetworkIntegrationTest.java)

## 4. 新连接为何能续战，旧连接为何不能夺回控制

在 `RoomService.open` 的 `c.offerFirst(first)` 和 `current.put(id, c)` 各打一个断点。先按单调时钟处理已过期的席位，再构造首帧。WAITING 首帧把接入者显示为在线、未准备，RUNNING 使用 room.latest。用已停止的新连接尝试接管时，只会走到第一个断点，原玩家还能以原来的准备状态开局。首帧入队成功才会走到第二个断点，随后停止旧连接，清输入、准备状态和宽限。让旧连接晚报关闭，在 `disconnect` 看 `current.remove(id, connection)` 的返回值。writer 在房间锁外发送和关闭固定 socket。[连接队列和发送线程](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/PlayerConnection.java) · [慢连接与晚失败测试](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/TransportIsolationTest.java) · [首帧和宽限测试](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomServiceTest.java)

## 5. 一次终局如何变成两行成绩

在 `RoomService.finish` 检查用于 `MatchResult.freeze` 的最后完整快照。reason 决定 outcome 与保存资格。从 rooms 移除活动房后写入短期 results，并沿原 members 发送 ENDED。RoomService.tick 释放房间锁后将自然结果交给 `CoopScoreWriter.submit`。在写线程的 `ScoreService.saveCoop` 断住，观察两名玩家按 UUID 排定席位并取得 MySQL 主键行锁，然后执行两次 INSERT。同键重放比较已存的两席。不一致返回冲突。让测试的第二次 INSERT 违反 CHECK，事务结束后在独立查询中应看到零行。SOLO 的入口则只取请求凭据的 UUID。[结果](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchResult.java) · [写线程](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/CoopScoreWriter.java) · [事务服务](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/ScoreService.java) · [MySQL 回滚与重放测试](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/score/CoopScoreTransactionTest.java)

## 沿输入、恢复和落库设置断点

1. **游客到终局。** 从 `GuestService.require → RoomService.open → command/dispatch → start` 看同一 UUID 如何进入 members，以及哪个连接在 current 中。跟一次 `GameRoom.step → SharedWorld.step`，在 inputs 出队处比较 MOVE 和 DASH 的顺序。接管时观察 `offerFirst` 成功后 current 才换实例。房客退出先删本席，向本人发 IDLE，再向余席发 WAITING。房主解散或整局结束先移出 rooms，向原成员发终态，每轮广播遍历完再处理队满掉线。此时 `roomOf` 已找不到旧房，避免向队友追加旧帧。results 独立保留可恢复的终局。
2. **终局到同步。** 在 `RoomService.finish → RoomService.tick → CoopScoreWriter.submit → ScoreService.saveCoop` 跟踪 matchId，观察锁外写线程和两席事务。在 `ScoreController.history` 用各自的游客查这局，比较两条记录的 playerId 和同一个 matchId。单机结束沿 `PendingSolo.bind → GuestAccess.upload → ScoreController.upload → ScoreService.saveSolo` 跟同一个 clientMatchId，重试应取回相同 recordId。客户端读到本人历史里的同局记录后再标记联机成绩已同步。[Android 样例](../../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network) · [成绩端点](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/ScoreController.java)

在 `game-server/` 运行以下场景。网络与成绩测试会创建专用 MySQL 测试容器。自然对局用例让真实行锁延迟成绩提交，观察下一房已经推进、释放行锁后两份历史才出现。

```sh
./gradlew test --tests '*RoomServiceTest' --tests '*TransportIsolationTest'
./gradlew test --tests '*CoopBattleNetworkIntegrationTest' --tests '*CoopScoreTransactionTest' --tests '*ScoreHttpIntegrationTest'
```

## 阶段源码与设计记录

B01～B11、R1～R5 和旧主线集成报告记录当时的正式账号、会话和房间实现。打开固定提交可同时查看当时的文档、相对源码链接和测试。[历史文档目录](https://github.com/kun520c/aircraft-war-android/tree/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server) · [PR #39 阶段收据](2026-11-26-游客后端重构交付报告.md)
