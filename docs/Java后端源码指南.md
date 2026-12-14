# 实验五 Java 后端源码指南

先在 IntelliJ IDEA 打开 `game-server/`，旁边保留 `game-core/`。演示时只需要跟一局。先看 [RoomService.command 和 tick](../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomService.java)，再看 [SharedWorld.step](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java) 和 [ScoreService.saveCoop](../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/ScoreService.java)。[启动方法](开发环境与运行指南.md) · [请求和消息样例](通信协议与成绩接口.md)

## 从连接到结算

| 验收动作 | 代码位置 | 观察什么 |
| --- | --- | --- |
| 两人连接 | [GuestService.create / require](../game-server/src/main/java/edu/hitsz/aircraftwar/server/guest/GuestService.java) → [WebSocketConfig.beforeHandshake](../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/WebSocketConfig.java) → [BattleWebSocketHandler.afterConnectionEstablished](../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java) → `RoomService.open` | MySQL 用凭据摘要查出玩家编号。可以同名，同一编号只允许一条连接。 |
| 建房、加入、准备 | `BattleWebSocketHandler.handleTextMessage` → `RoomService.command` → [GameRoom.setReady](../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java) | `rooms` 按六位房号查房。`players` 第一人是房主，`ready` 中有两人才允许房主开始。 |
| 开局、移动、冲刺 | `GameRoom.start` → `SharedWorld.create`。后续 `MOVE / DASH` 由 `command` 直接调用 `setDirection / dash` | 每房创建一个战场。右推、按冲刺、松手，飞机会向右冲完再停。 |
| 推进战斗 | `RoomService.tick` → `SharedWorld.step` | 移动、出怪、自动射击、碰撞、清理、判断结束。普通和困难档共享一个 Boss，简单档存活 1500 步也能完成。 |
| 同步双方状态 | `SharedWorld.snapshot` → [BattleMessages.running](../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleMessages.java) → `GameRoom.broadcast` → [PlayerConnection.send](../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/PlayerConnection.java) | 比较两端同一 `matchId / tick` 的 `players`。按 `playerId` 找自己的位置、生命和分数。 |
| 结束并保存 | `RoomService.finish` → [MatchResult.from](../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchResult.java) → `ScoreService.saveCoop` → [ScoreMapper.insertCoop](../game-server/src/main/resources/mapper/score/ScoreMapper.xml) | 移除房间，直接取两个 `getScore`，双方收到同一份 `ENDED`，正常终局用同一份分数写两行。 |
| 看榜、查历史、补传单机成绩 | [ScoreController.leaderboard / history / upload](../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/ScoreController.java) → `ScoreService` → `ScoreMapper` | 榜单按模式和难度筛选，分数降序。个人历史与单机上传只认当前游客。 |

## 老师问到计分和结束时

`SharedWorld.shoot` 让仍存活的两架飞机按相同周期开火。`hit` 识别子弹命中，`damageEnemy` 给最后一击的玩家计分，小怪 10 分、Boss 100 分。子弹发射后，即使玩家已经阵亡，归属仍然不变。冲刺撞毁小怪也记 10 分，撞上 Boss 会使该玩家阵亡。

一人阵亡，队友继续打。两人都阵亡才判负。同一步击败 Boss 并全灭，优先判胜。掉线由 `RoomService.disconnect` 调用 `finish`，候场解散回大厅，对局中向队友发送 `ABORTED`。中断不会触发写库，重新连接从大厅开始。

## 为什么保留线程和事务

- WebSocket 和 `@Scheduled` 会同时访问房间。`RoomService` 的 `synchronized` 让准备、开局、推进和退出依次执行。每轮结束 40 ms 后推进下一轮。
- 一条连接用一个单线程执行器，消息按顺序发送。若上一条还在排队，就跳过新的中间画面。第 0 帧和终局照常发送。慢手机不占用定时器。
- 正常终局交给 Spring 自带线程池写库。`lockPlayers` 按编号顺序锁定两名游客，避免同局并发写入时互相等待。`@Transactional` 让两行一起成功或一起回滚，唯一键限制每局的玩家和席位。结果页可以先显示终局，提交成功后榜单才可见。写库失败不自动补写。

在 `game-server/` 下运行 `./gradlew test --tests '*CoopBattleNetworkIntegrationTest' --tests '*CoopScoreTransactionTest'`，需要 Docker。第一个[用例](../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopBattleNetworkIntegrationTest.java)通过两个真实 WebSocket 检查胜利、全灭、掉线和榜单。第二个[用例](../game-server/src/test/java/edu/hitsz/aircraftwar/server/score/CoopScoreTransactionTest.java)在临时 MySQL 中让第二行插入失败，验证第一行也会回滚。
