# R4-C · WebSocket v2 STATE 与 Android 接入

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/R4-C_WebSocket_v2_STATE与Android接入.md) · [游客版源码入口](README.md)

Android 解析器可用本页核对主线仍采用的 WebSocket v2 报文。先取两个账号各自的 Bearer，再按连接分别计数 seq。RUNNING 和 ENDED 保留了同场实收数据。 [源码入口 · BattleNetworkDto](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkDto.java)

**页内导读**　[两个账号建立连接](#两个账号建立连接) · [建房、双方准备、开局](#建房双方准备开局) · [移动、冲刺与心跳](#移动冲刺与心跳) · [一条 RUNNING 建立画面](#一条-running-建立画面) · [断线接管与单次结算](#断线接管与单次结算)

本页保留该阶段的协议和验收证据。当前成绩接口与 Java 后端整体验收见 [B10 源码指南](B10_成绩与排行榜源码指南.md) 和 [B11 测试收据](B11_Java后端最终验收.md)。

R4 建立的 v2 协议继续用于 R5 联调。账号使用 HTTP v1，战场只在 `/ws/v2/battle` 提供服务。每条物理连接有独立的输入序号。开局、普通游戏步和接回原机均收到同一种完整 RUNNING。下面的 RUNNING 与 ENDED 取自 R4 同一场普通模式的 Java 客户端实收报文，保留所有实体。登录与操作消息是便于复现流程的示例，凭据使用占位文本。[协议字段与限制](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md#r4-state) · [R5 本轮实测](R5_最终验收与Java简洁性审查.md) · [完整双人测试](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopBattleNetworkIntegrationTest.java)

## 两个账号建立连接

各自先注册，再以 `Content-Type: application/json` 向 `POST /api/v1/auth/login` 发送自己的账号密码。以下示例为房主 A。B 用自己的账号单独登录，两个账号可以使用相同昵称。

```json
{"username":"coop_a_medium","password":"ExampleOnly_password_2026"}
```

响应为 HTTP 200。实际运行时取服务端签发的 accessToken，expiresAt 是固定到期时间。

```json
{
  "playerId": "a024859a-f105-4b48-9e83-5a30e83de545",
  "username": "coop_a_medium",
  "nickname": "同名玩家",
  "tokenType": "Bearer",
  "accessToken": "<A 登录响应中的 Token>",
  "expiresAt": "2026-11-19T12:00:00Z"
}
```

A、B 各自在 WebSocket 握手请求头放 `Authorization: Bearer <自己的 accessToken>`。本机测试 URL 为 `ws://127.0.0.1:8080/ws/v2/battle`。设备联调时换成后端可达地址。有效 Bearer 访问退役的 `/ws/v1/battle` 返回 403。v2 缺失或失效的凭据返回 401。原 Token 到期、退出或被新登录替换时，提示重新认证。每个空闲账号握手后的第一条消息如下。

```json
{"type":"STATE","phase":"IDLE"}
```

## 建房、双方准备、开局

以下每个操作单独占一条文本消息，房主和成员分别计数。A 发 CREATE 后，从 WAITING 取 roomId 发给 B。B 发 JOIN 后，双方都会收到完整 WAITING。

A 建房。

```json
{"type":"CREATE","seq":1,"difficulty":"MEDIUM"}
```

B 加入。

```json
{"type":"JOIN","seq":1,"roomId":"eaaaWPHu30Ps"}
```

A 准备。

```json
{"type":"READY","seq":2,"roomId":"eaaaWPHu30Ps","ready":true}
```

B 准备。

```json
{"type":"READY","seq":2,"roomId":"eaaaWPHu30Ps","ready":true}
```

双方都准备好时，完整名单如下。房间最多两人，席位的在线与准备分别判断。Android 用 playerId 标识同名玩家。

```json
{
  "type": "STATE",
  "phase": "WAITING",
  "roomId": "eaaaWPHu30Ps",
  "difficulty": "MEDIUM",
  "hostPlayerId": "a024859a-f105-4b48-9e83-5a30e83de545",
  "members": [
    {"playerId":"a024859a-f105-4b48-9e83-5a30e83de545","nickname":"同名玩家","ready":true,"online":true},
    {"playerId":"27690338-c4fe-49b5-ba60-0dcb17a2d786","nickname":"同名玩家","ready":true,"online":true}
  ]
}
```

房主 A 开局。双方首条 RUNNING 的 tick 为 0。第二端暂时没有足够出站容量时，房主可能收到 SERVER_BUSY，双方保持准备，可用更大的 seq 重试。

```json
{"type":"START","seq":3,"roomId":"eaaaWPHu30Ps"}
```

## 移动、冲刺与心跳

A 向右移动，随后冲刺，再松杆回中。MOVE 方向持续到下一次有效 MOVE，DASH 的方向、无敌与冷却由权威世界判定。两端可以独立发送。服务端自动射击，客户端只表达方向和技能操作。

```json
{"type":"MOVE","seq":4,"matchId":"d0a7dcbf-d077-4f6e-8c57-62adb9df6958","axisX":1,"axisY":0}
```

```json
{"type":"DASH","seq":5,"matchId":"d0a7dcbf-d077-4f6e-8c57-62adb9df6958"}
```

```json
{"type":"MOVE","seq":6,"matchId":"d0a7dcbf-d077-4f6e-8c57-62adb9df6958","axisX":0,"axisY":0}
```

```json
{"type":"PING","seq":7}
```

PING 对应 PONG。重发已处理的序号得到 ERROR。PONG、ERROR 都不切换画面。

```json
{"type":"PONG","requestSeq":7,"serverTimeMs":1795091696123}
```

```json
{"type":"ERROR","code":"STALE_SEQ","message":"消息序号已处理或过期","requestSeq":7}
```

无法取得合法序号时，ERROR 省略 requestSeq。房间命令核对成员归属，MOVE、DASH、运行中 LEAVE 核对当前 matchId。两种 LEAVE 的示例如下，分别用于不同阶段。4096 字节是服务端的上行限制，Android 需要能够接收包含全部实体的下行帧。

```json
{"type":"LEAVE","seq":3,"roomId":"eaaaWPHu30Ps"}
```

```json
{"type":"LEAVE","seq":8,"matchId":"d0a7dcbf-d077-4f6e-8c57-62adb9df6958"}
```

## 一条 RUNNING 建立画面

下一条是实收的第 60 步。该帧有两名玩家、2 架普通敌机、27 发子弹和一个 Boss。测试固定种子与 Boss 保底出场时机，坐标、血量、弹道、伤害及计分由真实 Core 推进。仅改变排版。

```json
{
  "type": "STATE",
  "phase": "RUNNING",
  "roomId": "eaaaWPHu30Ps",
  "matchId": "d0a7dcbf-d077-4f6e-8c57-62adb9df6958",
  "tick": 60,
  "difficulty": "MEDIUM",
  "field": {"width":512,"height":768},
  "tickMs": 40,
  "players": [
    {"playerId":"a024859a-f105-4b48-9e83-5a30e83de545","entityId":1,"x":320.0,"y":454.59999999999945,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":10,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":124,"online":true},
    {"playerId":"27690338-c4fe-49b5-ba60-0dcb17a2d786","entityId":2,"x":341.0,"y":454.59999999999945,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":0,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":0,"online":true}
  ],
  "enemies": [
    {"entityId":6,"kind":"ELITE_ENEMY","x":226,"y":222,"width":105,"height":68,"hp":30,"maxHp":30,"valid":true},
    {"entityId":11,"kind":"MOB_ENEMY","x":275,"y":10,"width":75,"height":50,"hp":30,"maxHp":30,"valid":true}
  ],
  "bullets": [
    {"entityId":5,"ownerPlayerId":"27690338-c4fe-49b5-ba60-0dcb17a2d786","kind":"HERO_BULLET","x":341,"y":296,"width":10,"height":25,"power":30,"valid":true},
    {"entityId":7,"ownerPlayerId":"a024859a-f105-4b48-9e83-5a30e83de545","kind":"HERO_BULLET","x":170,"y":348,"width":10,"height":25,"power":30,"valid":true},
    {"entityId":8,"ownerPlayerId":"27690338-c4fe-49b5-ba60-0dcb17a2d786","kind":"HERO_BULLET","x":341,"y":348,"width":10,"height":25,"power":30,"valid":true},
    {"entityId":9,"kind":"ENEMY_BULLET","x":226,"y":339,"width":10,"height":18,"power":10,"valid":true},
    {"entityId":12,"ownerPlayerId":"a024859a-f105-4b48-9e83-5a30e83de545","kind":"HERO_BULLET","x":320,"y":448,"width":10,"height":25,"power":30,"valid":true},
    {"entityId":13,"ownerPlayerId":"27690338-c4fe-49b5-ba60-0dcb17a2d786","kind":"HERO_BULLET","x":341,"y":448,"width":10,"height":25,"power":30,"valid":true},
    {"entityId":14,"kind":"ENEMY_BULLET","x":226,"y":239,"width":10,"height":18,"power":10,"valid":true},
    {"entityId":15,"kind":"ENEMY_BULLET","x":262,"y":103,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":16,"kind":"ENEMY_BULLET","x":261,"y":104,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":17,"kind":"ENEMY_BULLET","x":261,"y":105,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":18,"kind":"ENEMY_BULLET","x":260,"y":106,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":19,"kind":"ENEMY_BULLET","x":259,"y":106,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":20,"kind":"ENEMY_BULLET","x":258,"y":107,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":21,"kind":"ENEMY_BULLET","x":257,"y":106,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":22,"kind":"ENEMY_BULLET","x":256,"y":106,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":23,"kind":"ENEMY_BULLET","x":255,"y":105,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":24,"kind":"ENEMY_BULLET","x":255,"y":104,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":25,"kind":"ENEMY_BULLET","x":254,"y":103,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":26,"kind":"ENEMY_BULLET","x":255,"y":102,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":27,"kind":"ENEMY_BULLET","x":255,"y":101,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":28,"kind":"ENEMY_BULLET","x":256,"y":100,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":29,"kind":"ENEMY_BULLET","x":257,"y":100,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":30,"kind":"ENEMY_BULLET","x":258,"y":99,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":31,"kind":"ENEMY_BULLET","x":259,"y":100,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":32,"kind":"ENEMY_BULLET","x":260,"y":100,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":33,"kind":"ENEMY_BULLET","x":261,"y":101,"width":10,"height":18,"power":4,"valid":true},
    {"entityId":34,"kind":"ENEMY_BULLET","x":261,"y":102,"width":10,"height":18,"power":4,"valid":true}
  ],
  "boss": {"entityId":10,"kind":"BOSS_ENEMY","x":258,"y":100,"width":300,"height":200,"hp":180,"maxHp":180,"valid":true}
}
```

逻辑场地为 512 × 768，实体坐标为中心点。按 field 等比缩放，用 `matchId + entityId` 跟踪可见物体，按 playerId 关联登录身份。players、enemies、bullets 都全量替换，上一帧存在而本帧缺失的实体应从画面移走。boss 为 null 时清除 Boss。根据 dashTicks 与 invincibleTicks 显示冲刺或无敌，cooldownTicks 用于冷却。online 指提交这一帧时该玩家的连接状态。敌弹没有玩家 owner，火力用 power，飞机有 hp 与 maxHp。联机道具与成长仍待开发。

## 断线接管与单次结算

1. 每次打开新 socket 增加本地连接代次。从此丢弃旧代次的文本、错误和关闭回调。用相同有效 Bearer 重新握手，等待第一个 STATE，新端的 seq 从 1 开始。重连先不重放旧输入。握手成功后才根据此刻摇杆状态发送新的 MOVE。
2. 首帧 IDLE 返回大厅入口。WAITING 替换完整名单。首帧 RUNNING 允许 tick 0 或同局上次已显示的 tick。在该代次后续只接受当前 matchId 严格增加的 tick。允许缺中间步。切至新比赛时以对应 WAITING 的 roomId 和新 matchId 建立新场景。
3. 玩家离线后，飞机继续按已采纳的方向移动，离线期间停止产生新的自动射击，原有子弹继续结算。原登录、座位和宽限仍有效时，新端直接取得原 world。队友在离线期间自然结束，首条 STATE 也可能直接是 ENDED。
4. 结算按登录会话和 matchId 去重。重复领取可重现相同结果，积分、弹窗和跳转只执行一次。已结算的 matchId 永不因迟到 RUNNING 重新开局。新大厅或新局出现后，不接受旧局切回页面。同一局收到冲突结算应记为协议错误。不同登录及固定期限使用独立状态。
5. 合法活动超时 30 秒，确认离线后座位通常再保留 30 秒。已存在的离线期限不能靠反复空握手延长。自然结果有短时领取窗口，受原登录、席位截止时间、512 项容量及新房归属约束。处理 401 应回到登录，容量过载关闭码 1013 应稍候重连。

该场普通模式下，A 与 B 获得完全相同的自然结算。服务端只结算一次，两人均造成了实际伤害。

```json
{
  "type": "STATE",
  "phase": "ENDED",
  "roomId": "eaaaWPHu30Ps",
  "matchId": "d0a7dcbf-d077-4f6e-8c57-62adb9df6958",
  "finalTick": 158,
  "reason": "BOSS_DEFEATED",
  "difficulty": "MEDIUM",
  "outcome": "VICTORY",
  "endedAtMs": 1795091696123,
  "leaderboardEligible": true,
  "players": [
    {"playerId":"a024859a-f105-4b48-9e83-5a30e83de545","score":130,"bossDamage":60},
    {"playerId":"27690338-c4fe-49b5-ba60-0dcb17a2d786","score":20,"bossDamage":120}
  ],
  "bossKillerPlayerId": "a024859a-f105-4b48-9e83-5a30e83de545"
}
```

胜利、全员阵亡、简单模式时间到分别对应 BOSS_DEFEATED / VICTORY、ALL_PLAYERS_DOWN / DEFEAT、TIME_LIMIT / COMPLETED。主动取消、重连超时、资格失效或停机等收口为 ABORTED。仅存在合法击杀者时提供 bossKillerPlayerId。leaderboardEligible 记录业务资格，B10 排行榜写库待开发。

验证包括独立 Java 客户端从单帧构造类型化实体模型，并逐字段核对 Core、测试真实断开后重登同一局和首帧 ENDED。Android 双真机和真实网络仍待独立验收。[独立画面模型](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/BattleStateClient.java) · [画面与代次测试](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RunningRecoveryTest.java) · [真实断线与胜利](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RecoveryNetworkIntegrationTest.java)
