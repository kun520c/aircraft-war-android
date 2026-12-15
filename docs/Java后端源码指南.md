# 实验五 Java 后端源码指南

## 现场讲解 · 约 2 分 20 秒

用 IDEA 打开 PR #47 分支里的 `game-server/` 和相邻的 `game-core/`。预先打开下面三个文件，按行号跳转，现场只讲四段引用里的话。页码按《实验5.pdf》的文件页序计算。

**开局** [RoomService.java 108][start] → **计分与同步** [SharedWorld.java 237][points]、[RoomService.java 168][sync] → **全灭与结算** [SharedWorld.java 140][down]、[RoomService.java 191][final] → **在线榜** [ScoreMapper.xml 53][sort]。

**我讲** Java 服务端、双人战场和 MySQL 在线成绩。**陈珂讲** Android 正式网络接入、触控、画面绘制、分数刷新、结算页和榜单界面。这些客户端实现不用我准备，双设备联调由两人一起做。

### 1. 两人怎样连到同一局 · 35 秒

**PPT 第 4 页**要求两人建立联机连接。我们采用第 5 页的独立 Java 服务端和第 7 页可选的 WebSocket。我负责验证游客、配对和开局。

- 建连时，[WebSocketConfig.beforeHandshake][handshake] 校验游客 → [BattleWebSocketHandler.afterConnectionEstablished][handler] → `RoomService.open` 登记连接，发送大厅状态 `IDLE`。
- 收到指令后，`BattleWebSocketHandler.handleTextMessage` → [RoomService.command 第 82～109 行][commands] → `CREATE` 建房、`JOIN` 加入、双方 `READY`、房主 `START` → [GameRoom.start][room] 创建一个 `SharedWorld`，广播第 0 帧。

指向 `RoomService.command` 第 108～112 行。列表第一人是房主，`ready` 是已准备玩家的集合。

```java
if (waiting && room.players.getFirst() == player && room.ready.size() == 2) {
    room.start(random.nextLong());
} else {
    error(player, cmd, "INVALID_STATE");
}
```

> 两台手机分别和 Java 服务端建立 WebSocket 连接，握手时由服务端验证游客身份。房主建房拿到六位房号，队友用房号加入。看这里，只有房主能开始，而且两人都得准备好。接着调用 start 创建一个共享战场，把第一帧发给双方。

### 2. 一人得分，另一人怎样看到 · 40 秒

**PPT 第 4 页**要求任一方分数变化时，对方实时看到更新。我负责统一计分并推送双方状态。

[RoomService.tick][tick] → [SharedWorld.step][step] → `resolvePlayerBullets` → `hit` → [damageEnemy][kill]。回到 `tick`，对局继续就取 `snapshot()` → [BattleMessages.running][running] 把双方分数放入 `RUNNING` 的 `players` → [GameRoom.broadcast][broadcast] → [PlayerConnection.send][send]。

先指 `SharedWorld` 第 237 行的 `killer.score += enemy == boss ? 100 : 10;`，再回到 `RoomService` 第 168～173 行。

```java
EndReason reason = room.world.step();
if (reason == null) {
    room.broadcast(BattleMessages.running(room.id, room.world.snapshot()));
} else {
    finish(room, reason.name());
}
```

> 手机只发移动、冲刺这些操作，分数由服务端算。看这一行，谁打出最后一击，分就加给谁，小怪 10 分，Boss 100 分。回到 tick，上一轮结束 40 毫秒后，服务端会再调用 step 推进一步。只要对局还在继续，就把两个人的分数放进同一帧，广播给双方。

### 3. 两人阵亡后怎样发最终成绩 · 35 秒

**PPT 第 4～5 页**要求双方阵亡时结束，两端同步展示最终分数。我负责判断终局并发出两人的成绩。

[SharedWorld.step 第 140～141 行][end] 判断 `!players.get(0).isAlive() && !players.get(1).isAlive()` → 返回 `ALL_PLAYERS_DOWN` → `RoomService.tick` 调用 [finish][finish] → [MatchResult.from][result] 取两人的最终分 → `room.broadcast` 发送 `ENDED`，其中 `players` 给出双方的 `playerId` 和 `score`。

指向 `RoomService.finish` 第 191～193 行。这里先安排发送，再判断是否保存。

```java
MatchResult result = MatchResult.from(room, reason, clock.millis());
room.broadcast(result);
if (!result.isLeaderboardEligible()) return;
```

> 这里用逻辑与判断两人是否都已阵亡。一个人阵亡时，队友还能继续得分。两个人都阵亡后，finish 取出两人的最终分数，把同一份 ENDED 消息发给双方。手机拿到这份结果就可以显示成绩，不用等数据库写完。

### 4. 在线排行榜怎样查 · 30 秒

**PPT 第 3 页**要求另做至少一项网络功能。我们选择第 7、16、18 页介绍的在线排行榜，我负责成绩入库和 HTTP 查询。

- 正常联机终局由 `finish` 异步调用 [ScoreService.saveCoop][save] → [ScoreMapper.insertCoop][insert]，两名玩家各写一行。
- 查普通难度联机榜用 `GET /api/v2/leaderboards?mode=COOP&difficulty=MEDIUM`。从 [ScoreController.leaderboard][controller] → [ScoreService.leaderboard][service] → [ScoreMapper.leaderboard][mapper] → [ScoreMapper.xml 第 53～55 行][sql]。

```sql
WHERE s.mode = #{mode} AND s.difficulty = #{difficulty} AND s.leaderboard_eligible = TRUE
ORDER BY s.score DESC, s.finished_at ASC, s.id ASC
LIMIT #{size} OFFSET #{offset}
```

> 我们选的另一项网络功能是在线排行榜。正常结束后，服务端在同一个事务里保存两个人的成绩，每人一条。手机用 HTTP 查榜，请求经过 Controller、Service 到 Mapper。这段 SQL 先按模式、难度和上榜资格筛选，再按分数从高到低排，分页返回。

## 课前细读 · 现场不用逐项展开

1. **建连与开局。** 首次通过 `POST /api/v2/guests` 取得游客凭据。连接 `/ws/v3/battle` 时，[握手方法][handshake]校验 `Authorization` 请求头，昵称相同也能区分两人。候场用 `roomId`，开局后用 `matchId`。房主发的是 `START`，两端收到的是 `STATE` 消息，`phase` 为 `RUNNING`，`tick` 为 0。
2. **方向与位移。** [MOVE 和 DASH][inputs] 分别调用 [setDirection 和 dash][directions]。前者保存方向，后者锁定按下时的方向，摇杆居中就向上冲。[advance][move] 每步移动一次，冲刺共 6 步，每步 25 个逻辑像素。位置保留小数，碰撞用整数中心。冲刺 6 步走完进入无敌（计数 6）；无敌计数减到 4 时回到按下冲刺前的位置（与单机 HeroAircraft 一致），减到 0 才开始冷却。
3. **沿一发子弹找分数。** [step][step] 依次移动玩家、生成和移动敌机、射击、移动子弹、处理碰撞、清理、判终局。[shoot][shoot] 给玩家弹记下发射者，`hit` 把 `shot.owner` 传给 `damageEnemy`。即使玩家阵亡，已发出的子弹仍能为他得分。
4. **冲刺能否撞毁小怪。** 看[机身碰撞][ram]里的 `canRam`。按下冲刺后的第 6 步是最后一次冲刺位移，第 7 步已恢复普通移动。此时无敌计数分别为 6 和 5，都能撞毁小怪。第 8 步无敌计数减到 4 时弹回冲刺前的位置（同单机）；倒数 4 步碰到小怪只免伤。撞上存活的 Boss 仍会阵亡。
5. **沿一帧找两人的分数。** `@Scheduled` 在上一轮结束 40 ms 后再调用 `tick`。`synchronized` 让指令和定时推进依次修改房间。[running 第 45～51 行][running] 遍历两名玩家，分别读 `player.getScore()` 放进 `players`。每条连接各自按序发送，慢连接可跳过中间帧。在两端找同一 `matchId` 和 `tick` 的消息，按 `playerId` 对照两份分数。
6. **终局和上榜。** [step 末尾][end] 依次判断击败 Boss、双人全灭、简单档满 1500 步。同一步击败 Boss 并全灭，优先判胜。游戏中退出或掉线为 `ABORTED`，不写库。正常终局用 [@Transactional][save] 保证两行一起提交或回滚，数据库唯一键防止同局玩家或席位重复。收到 `ENDED` 时写库可能还没完成，提交后榜单才可见。同分按完成时间、记录编号升序排列。

[双 WebSocket 联机测试](../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopBattleNetworkIntegrationTest.java#L115-L175)中，普通档两名玩家依次阵亡。第 225 步的终局消息按房主、队友顺序给出 20、40 分，榜单按分数降序返回 40、20 分。

[启动服务](开发环境与运行指南.md) · [消息与接口示例](通信协议与成绩接口.md)

[points]: ../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java#L237
[sync]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomService.java#L168-L173
[down]: ../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java#L140-L141
[final]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomService.java#L191-L193
[sort]: ../game-server/src/main/resources/mapper/score/ScoreMapper.xml#L53-L55
[start]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomService.java#L108-L112
[commands]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomService.java#L82-L109
[inputs]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomService.java#L114-L129
[tick]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomService.java#L162-L173
[finish]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomService.java#L185-L203
[handshake]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/WebSocketConfig.java#L30-L43
[handler]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L23-L44
[room]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java#L25-L36
[broadcast]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java#L39-L41
[directions]: ../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java#L98-L111
[step]: ../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java#L114-L146
[end]: ../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java#L137-L145
[shoot]: ../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java#L188-L205
[kill]: ../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java#L225-L239
[ram]: ../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java#L253-L273
[move]: ../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java#L355-L380
[running]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleMessages.java#L43-L54
[send]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/PlayerConnection.java#L33-L42
[result]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchResult.java#L21-L46
[save]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/ScoreService.java#L54-L64
[insert]: ../game-server/src/main/resources/mapper/score/ScoreMapper.xml#L44-L49
[controller]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/ScoreController.java#L31-L35
[service]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/ScoreService.java#L66-L68
[mapper]: ../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/ScoreMapper.java#L21-L22
[sql]: ../game-server/src/main/resources/mapper/score/ScoreMapper.xml#L51-L56
