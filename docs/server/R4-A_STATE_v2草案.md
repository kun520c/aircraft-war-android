# R4-A｜WebSocket v2 STATE 草案（未实施）

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/R4-A_STATE_v2草案.md) · [游客版源码入口](README.md)

**阶段记录**　供协议维护者比较 R4-A 的草案和 R4-C 的落地报文。先区分 IDLE、WAITING、RUNNING、ENDED，再对照现行消息投影。 [源码入口 · BattleNetworkDto](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkDto.java) · [现行协议](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md)

本页保留该阶段的协议和验收证据。当前成绩接口与 Java 后端整体验收见 [B10 源码指南](B10_成绩与排行榜源码指南.md) 和 [B11 测试收据](B11_Java后端最终验收.md)。

> 2026-11-20 实施附记。下面为 R4-A 设计原文，文中的“当前”指 R4-A 提交。四个 phase 已按草案落地。可选 requestSeq、bossKillerPlayerId 和实体的非适用字段省略，未出现 Boss 时为 null。运行中的同伴在线变化随下一次接纳的 RUNNING 发布。 [R4-B 实现](R4-B_直接投递源码指南.md) · [可联调的 v2](R4-C_WebSocket_v2_STATE与Android接入.md) · [实际验收](R4_完整重构交付与测试收据.md)

**今天实际运行的仍是 [`/ws/v1/battle`](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/docs/PROTOCOL.md#r3-auto-recovery)。** 建议 C 独立切换到 `/ws/v2/battle`，版本由路径表达，不做双协议、自动降级或泛型信封。B 不改变线上的 v1 消息。以下是字段契约和可解析的设计样例，不是 v2 抓包。

## 客户端发送什么

所有上行都有 `type` 和本 socket 的正整数 `seq`。第一次必须是 1，之后严格增加，可以跳号，上限 `9007199254740991`。新 socket 从 1 开始；不继承旧端排队的输入。先验有效会话、当前 Binding 和过期时间，再按操作验房间、matchId、当前控制资格和参数；合法信封占用序号，业务拒绝也不允许重复执行。身份只取握手 Bearer 对应的 principal，禁止报文自填 playerId、token、得分、结束原因或客户端 tick。不在 URL 传 token。

| type | 除 type、seq 外的全部字段 |
|---|---|
| `PING` | 无。`PONG.requestSeq` 关联本次心跳。 |
| `CREATE` / `JOIN` | 前者只有 `difficulty`（EASY/MEDIUM/HARD），后者只有 12 位 `roomId`。 |
| `READY` / `START` | 均需 `roomId`；READY 另有布尔 `ready`；START 仍只允许房主，须双人在线且都已准备。 |
| `MOVE` / `DASH` | 均需 `matchId`；服务端从受信成员索引定位房间，拒绝不是该房间当前局的 ID。MOVE 另有有限数值 `axisX/axisY ∈ [-1,1]`，`(0,0)` 停止；DASH 不接受位置、方向或任意 action。 |
| `LEAVE` | WAITING 指定 `roomId`，RUNNING 指定 `matchId`，两者互斥；状态不符即拒绝。迟到的大厅退出不能取消已开局的比赛。 |

例如 A 的这条连接已入局，seq 7 发 MOVE；seq 8 冲刺；seq 9 心跳：

```json
{"type":"MOVE","seq":7,"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","axisX":1,"axisY":0}
```

```json
{"type":"DASH","seq":8,"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde"}
```

```json
{"type":"PING","seq":9}
```

没有 RESUME、获取快照、客户端结算或终局已读 ACK。保留原有输入 FIFO、限速、TTL、合法消息大小/深度/重复键限制；拒绝未知或不适用字段。序号既不替代授权，也不要求网络对每个 MOVE 逐条下行确认。

## 服务端只发三种 type

`STATE` 是可独立解释的状态；`phase` 只有 IDLE、WAITING、RUNNING、ENDED。`ERROR` 与 `PONG` 不驱动比赛状态机。单 socket 保序，下行不再复制 v1 七字段信封或增加 serverSeq。房间、比赛、tick 只在适用阶段出现。

**IDLE。** 无房间也无可领取结果。房主关闭大厅后，对不再属于该房间的连接也发 IDLE；不把 CLOSED/FINISHED 增加为协议阶段。

```json
{"type":"STATE","phase":"IDLE"}
```

**WAITING。** READY 和在线不是同一个概念；名单是完整替换，含房主和两个席位中的实际成员。主动离开者看到 IDLE，留在房间的人看到新名单。

```json
{
  "type":"STATE","phase":"WAITING","roomId":"K7P2XZ4gT9_q","difficulty":"MEDIUM",
  "hostPlayerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26",
  "members":[
    {"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","nickname":"甲","ready":true,"online":true},
    {"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","nickname":"乙","ready":false,"online":false}
  ]
}
```

**RUNNING。** 开局、RUNNING 恢复、普通步使用同一种完整状态。`field` 为逻辑宽高，坐标为中心点；两名玩家即使离线/死亡也保留。对象按稳定 `entityId` 标识，不能用数组下标追踪。`enemies` 不含单独的 `boss`。每帧都给全量敌机和子弹数组；还没有 Boss 时 `boss:null`，没有子弹时 `bullets:[]`。`SharedWorldView` 没有联机道具集合，v1 的 `props` 恒为空，草案不虚构掉落物。

```json
{
  "type":"STATE","phase":"RUNNING","roomId":"K7P2XZ4gT9_q","matchId":"0b44a8df-b723-4802-8724-ef23b6517bde",
  "tick":21,"difficulty":"MEDIUM","field":{"width":512,"height":768},"tickMs":40,
  "players":[
    {"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","entityId":1,"x":170.0,"y":685.0,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":0,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":0,"online":true},
    {"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","entityId":2,"x":341.0,"y":685.0,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":0,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":0,"online":true}
  ],
  "enemies":[{"entityId":3,"kind":"MOB_ENEMY","x":147,"y":54,"width":75,"height":50,"hp":30,"maxHp":30,"valid":true}],
  "bullets":[
    {"entityId":4,"kind":"HERO_BULLET","ownerPlayerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","x":170,"y":673,"width":10,"height":25,"power":30,"valid":true},
    {"entityId":5,"kind":"HERO_BULLET","ownerPlayerId":"8b9d705e-9211-4791-9372-df476e0a0144","x":341,"y":673,"width":10,"height":25,"power":30,"valid":true}
  ],
  "boss":{"entityId":6,"kind":"BOSS_ENEMY","x":254,"y":100,"width":300,"height":200,"hp":180,"maxHp":180,"valid":true}
}
```

`online` 不来自 Core；在生命周期提交（握手则为握手提交）取两个成员的在线位，和不可变 `SharedWorldView` 一起冻结，不能在 worker 稍后查询。它描述提交时的连接，不追溯改变本步输入截止时的射击资格。其他在线玩家在下一次接纳的完整步获知在线变化；握手者无需等下一步。`invincible` 可由 `dashTicks > 0 || invincibleTicks > 0` 推出。不适用的 hp、power、owner 字段省略，例如敌弹无玩家 owner。

**ENDED。** 扁平投影同一份 MatchResult，`finalTick` 就是终局 tick，不再复制一个可能矛盾的 `tick` 或嵌套一份同内容 `result`。自然胜利另有 `bossKillerPlayerId`；无击杀者则省略，含义为 null。`leaderboardEligible` 是资格，不代表已经写库/上榜，也不是对端确认。

```json
{
  "type":"STATE","phase":"ENDED","roomId":"K7P2XZ4gT9_q","matchId":"0b44a8df-b723-4802-8724-ef23b6517bde",
  "finalTick":223,"reason":"ALL_PLAYERS_DOWN","difficulty":"MEDIUM","outcome":"DEFEAT",
  "endedAtMs":1795046400000,"leaderboardEligible":true,
  "players":[
    {"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","score":40,"bossDamage":0},
    {"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","score":20,"bossDamage":90}
  ]
}
```

**样例来源。** 这两份战斗样例是同一条真实 Core 轨迹的设计投影：`SharedWorld.create(matchId, [甲,乙], MEDIUM, 2, 21, 1500)`，两个玩家在线，每步 `world.step(Map.of(), Map.of())`。可信测试参数把 Boss 保底出场设为 21，未改 Core，也不是客户端参数。第 21 步的每个实体字段取自 [R3 的 BattleNetworkDto](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkDto.java) 对 `world.snapshot()` 的实际输出（两发子弹，无省略）；继续执行到第 223 步取得双方实际终局分数、伤害和原因。房间码、昵称、在线位、固定结束时钟由示例上下文提供。上行 MOVE/DASH 只演示语法，并未注入这条取样轨迹。

**ERROR / PONG。** 能解析合法请求序号时 ERROR 回 `requestSeq`，否则省略。以下为重复 seq 8 和 seq 9 的心跳响应，两者都不推进战场。

```json
{"type":"ERROR","requestSeq":8,"code":"STALE_SEQ","message":"消息序号已处理或过期"}
```

```json
{"type":"PONG","requestSeq":9,"serverTimeMs":1795046400000}
```

## Android 的接受规则（C 才实现和验收）

1. 只处理当前物理连接实例的回调；先换连接代次，再接收首帧。新连接第一条状态来自服务端：IDLE、原 WAITING、原局完整 RUNNING 或原登录可领取的 ENDED。不要拿本机缓存的 roomId 发恢复指令。
2. RUNNING 只在新连接权威首帧，或当前连接已获准的对应 WAITING→RUNNING 边界建立新 matchId。UUID 不可排序；已在另一局的任意异 ID 快照或终局直接忽略，不据此切局。当前局普通 tick 必须严格递增；同一 match 的重连首帧允许**等于**最后 tick 以重建画面，不接受更小值。另一场已获准的新局从 tick 0 单独计数。
3. 把 field、双方状态、所有敌弹/己弹/敌机、Boss 作为一个模型整体替换；删除本帧已消失的实体。跳 tick 不补演碰撞、伤害或得分。恢复后松杆发 `MOVE(0,0)`，仍持杆则发当前方向，不重放旧 socket 的序号和操作。普通整帧可合并，首次全量基线和终局不能与普通帧一起丢弃。
4. 对当前局或合法恢复首帧，`finalTick >=` 该局最后已见 tick 即可终止，允许没有看过最后一击的快照。以 `(登录会话, matchId)` 幂等更新结果页，同一终局重收不再弹窗/累加分；已终局拒绝后续 RUNNING，即使 tick 更高。已进入新大厅/新局时，迟到旧 ENDED 不得抢走当前界面。同一 ID 却有矛盾比分/回退终局应报告协议异常并重新握手，不拼接两条结果。
5. 无线断网后不能承诺收到 ENDED；在原登录、期限及缓存均有效且未进入新房时重新握手可取同一份**自然结果**。超时、淘汰、撤销、服务重启、非自然中止分别遵守现有规则，不伪造离线送达记录。C 的传输测试应覆盖两种最后一击交错、重复 ENDED、旧连接 UI 回调、跳 tick、跨房间及满箱；双真机另验。
