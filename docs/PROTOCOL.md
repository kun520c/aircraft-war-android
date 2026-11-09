# 联机与排行榜协议草案

状态为待双方评审，草案协议版本为 `1`。文档用于接口设计和模拟客户端；初始化服务只提供 `GET /actuator/health`。

## 连接与身份

1. 客户端通过 `POST /api/v1/sessions` 提交 `nickname`，服务端返回 `playerId`、短期 `accessToken` 和 `expiresAt`。两名玩家必须分别建立会话。
2. 客户端连接 `/ws/v1/battle`，握手带 `Authorization: Bearer <accessToken>`。服务端从会话确定玩家身份及房间资格。共享环境使用 HTTPS/WSS，令牌放请求头并从日志脱敏。
3. 房间码为服务端生成的不透明字符串，容量为 2。创建者是房主。房间状态为 `WAITING`、`RUNNING`、`FINISHED`、`CLOSED`。双方准备且在线时仅房主可开始。
4. 重连用原会话建立新连接，再发送 `RESUME`。服务端验证保留期内的成员资格，接管连接并使旧连接失效，返回房间状态和当前全量快照。重连保留期、心跳间隔和掉线判定由 `ROOM_STATE` 下发，值由双方确认。

## WebSocket 消息信封

每条消息是 UTF-8 JSON 对象，下列键均存在。

- `version` 是整数，当前为 `1`。
- `type` 是大写字符串，业务字段放在对象 `payload` 中，无业务字段时为 `{}`。
- `roomId` 是房间码。创建、房间外心跳和未知房间的错误返回 `null`；加入或重连填入目标房间码。
- `playerId` 是服务端分配的字符串。上行固定为 `null`；下行仅在事件指向某个玩家时填写，房间广播为 `null`。
- `seq` 是每条连接按方向分别递增的正整数，从 1 开始。新连接重新计数，重复或过期的上行消息拒绝。单个操作的错误回包可用 `payload.requestSeq` 关联原请求。
- `tick` 是非负整数，仅随服务端对局快照或战斗事件下发，从 0 开始，上行和房间管理消息为 `null`。序号、步数和毫秒时间戳均限于 JSON 安全整数范围。

## 上行消息

- `CREATE_ROOM` 的 `difficulty` 取 `EASY`、`MEDIUM`、`HARD`。初始难度随房间建立，协作 Boss 联调用 `MEDIUM` 或 `HARD`。
- `JOIN_ROOM` 使用信封中的目标房间码，`READY` 的 `ready` 为布尔值，`START_GAME` 和 `LEAVE_ROOM` 无业务字段。
- `MOVE_INPUT` 携带有限数值 `targetX`、`targetY`，表示目标逻辑坐标。服务端限制坐标、移动速度和消息频率，在逻辑步应用目标。射击默认随规则自动推进。
- `ACTION_INPUT` 携带 `action` 字符串。初版 `DASH`，扩展动作待双方确认。服务端按玩家当前状态和冷却决定是否执行。
- `PING` 无业务字段，服务端以 `PONG` 回传 `requestSeq` 和 `serverTimeMs`。 `RESUME` 携带信封房间码，无业务字段。

## 下行消息

- `ROOM_STATE` 携带 `state`、`difficulty`、`hostPlayerId`、`members` 和 `heartbeatIntervalMs`、`heartbeatTimeoutMs`、`reconnectGraceMs`。成员项包含 `playerId`、`nickname`、`ready` 和 `connected`。在创建、加入、准备、连接变更和重连后发送。
- `PLAYER_JOINED` / `PLAYER_LEFT` 携带 `nickname`，信封标记成员身份；`GAME_STARTED` 携带 `matchId`、`worldWidth`、`worldHeight` 和 `tickMs`。
- `SNAPSHOT` 是完整战场状态。携带 `matchId`，`players`（含 `playerId`、坐标、`hp`、`maxHp`、`score`），`enemies`、`bullets`、`props` 和 `boss`。后四类战斗实体使用稳定的 `entityId`、`kind` 和坐标；敌机、Boss 有生命值，子弹有 `ownerEntityId`，玩家子弹额外标记 `ownerPlayerId`。Boss 单独携带状态，不在 `enemies` 重复列出，无 Boss 时为 `null`。客户端用 `matchId` 和 `tick` 丢弃过期快照。
- `GAME_EVENT` 携带 `eventId`、`eventType`、`entityId`，用于命中、Boss 出场或击毁、道具等音画效果。事件可按 `eventId` 去重；血量、得分和 Boss 状态以快照为准。
- `GAME_ENDED` 携带 `matchId`、`reason`、`results`（每项为 `playerId`、`score`）和 `endedAtMs`。退出或掉线超时也由服务端确定结束原因。
- `ERROR` 携带稳定的 `code`、可读的 `message`、`requestSeq`（无关联时为 `null`）。初稿错误码包括 `UNSUPPORTED_VERSION`、`UNAUTHENTICATED`、`NOT_IN_ROOM`、`ROOM_FULL`、`INVALID_STATE`、`INVALID_INPUT`、`STALE_SEQ` 和 `RESUME_EXPIRED`。未知消息或畸形 JSON 走 `INVALID_INPUT`，版本不兼容时终止连接。

## JSON 示例

房主创建普通难度房间，上行第一条消息。

```json
{"version":1,"type":"CREATE_ROOM","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"difficulty":"MEDIUM"}}
```

开局后发送移动意图，服务端决定实际位置。

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ","playerId":null,"seq":4,"tick":null,"payload":{"targetX":280.5,"targetY":620}}
```

服务端广播逻辑步 184 的状态，两名玩家共享同一 Boss。

```json
{
  "version": 1,
  "type": "SNAPSHOT",
  "roomId": "K7P2XZ",
  "playerId": null,
  "seq": 99,
  "tick": 184,
  "payload": {
    "matchId": "match-42",
    "players": [
      {"playerId":"player-1","x":280,"y":620,"hp":920,"maxHp":1000,"score":40},
      {"playerId":"player-2","x":360,"y":640,"hp":850,"maxHp":1000,"score":60}
    ],
    "enemies": [],
    "bullets": [],
    "props": [],
    "boss": {"entityId":"e-21","kind":"BOSS","x":240,"y":125,"hp":150,"maxHp":180}
  }
}
```

## 在线成绩 REST 边界

- `GET /api/v1/leaderboards?mode=COOP&difficulty=MEDIUM&page=0&size=20` 查询榜单。模式取 `SOLO` 或 `COOP`，按得分降序、完成时间升序和记录 ID 稳定排序。
- `GET /api/v1/me/matches?page=0&size=20` 查询已鉴权玩家的历史战绩。记录含对局 ID、难度、模式、得分和完成时间。
- `POST /api/v1/scores/solo` 接收单机 `clientMatchId`、`difficulty`、`score` 和 `finishedAtMs`。按 `playerId + clientMatchId` 幂等写入，拒绝同键不同内容，标识成绩来源。 `COOP` 成绩在服务端内部按 `matchId + playerId` 写入，客户端上传字段无法修改联机结果。

## 版本记录

- `v1` 草案定义身份、房间、输入、快照、事件、重连和榜单边界。开始实现前双方确认坐标、节奏、长度限制和错误语义。协议变更与 JSON 样例同 PR 审核；不兼容变更递增协议版本。
