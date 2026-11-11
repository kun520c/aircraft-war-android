# 联机与排行榜协议草案

协议版本为 `1`，尚未冻结，仍须双方评审。2026-11-11 的 main 服务端仅提供 `GET /actuator/health`；下文注册登录、WebSocket、房间与成绩均为设计提案，尚未实现。

## 账号认证替代提案与历史状态

正式账号、Spring Security、不透明 access/refresh token 和 MySQL 的完整契约以[账号认证重设计](server/ACCOUNT_AUTH_REDESIGN.md)为准。新入口为 `/api/v1/auth/register`、`/auth/login`、`/auth/refresh`、`/auth/logout`（后三项同样带 `/api/v1` 前缀）及 `/api/v1/me`；具体请求、响应、HTTP 状态和错误顺序统一在该文档第 6 节维护。

旧 C05a 访客契约位于 [Draft PR #9](https://github.com/kun520c/aircraft-war-android/pull/9)，B02.1 访客实现及历史测试位于以 #9 为 base 的 [Draft PR #10](https://github.com/kun520c/aircraft-war-android/pull/10)。两者均未合并；访客方案拟被替代，不能据此宣称 main 已提供 `/api/v1/sessions` 或新账号功能。旧契约与验收记录按原提交留存，不篡改历史。

本设计从 main 独立修订文档，与 #9/#10 没有 Git 依赖，但会修改同名文档；不能依次合并三者。#9/#10 本轮保持原状，安全处置见重设计第 12 节。短期不兼容变更包括取消未来访客入口、注册/登录分离、稳定 playerId、新凭据响应及不同端点字节上限；须在 Android 接入前共同确认。

## 连接与房间

1. 客户端先注册正式账号，再以 username/password 登录获取 accessToken、refreshToken 和各自到期时间。playerId 注册后稳定；username 唯一且规范化为小写，nickname 仅显示、可重复。两人游戏使用两个账号；初版同一账号后一次密码登录替换旧登录会话。注册成功不自动登录。
2. 客户端连接 `/ws/v1/battle`，握手带 `Authorization: Bearer <accessToken>`。Spring Security 从有效凭据构建可信身份，再校验房间成员资格。共享环境使用 HTTPS/WSS，令牌不放 URL、Cookie 或消息 payload，日志脱敏；未知、过期或已撤销 token 不能建立新连接。握手阶段失败使用 HTTP 错误，成功升级后才使用 WebSocket ERROR。
3. 房间码 `roomId` 是服务端生成的不透明字符串，容量为 2。创建者是房主。房间按 `WAITING → RUNNING → FINISHED → CLOSED` 推进，等待阶段可直接关闭。仅 `WAITING` 接收新成员，双方在线且准备后仅房主可开始。等待时房主离开则关闭，另一人离开则释放名额并重置房主的准备状态。掉线超过保留期按离开处理。
4. 每次开局生成唯一 `matchId`，一房一局。主动离开或掉线超时由房间执行者结束正在进行的对局；`FINISHED` 在结果保留期后关闭并回收。心跳间隔、超时、重连与结果保留期由双方在实现前确定，前三项通过 `ROOM_STATE` 下发。

## WebSocket 消息信封

每条消息是 UTF-8 JSON 对象，下列键均存在。

- `version` 是整数，当前为 `1`。
- `type` 是大写字符串，业务字段放在对象 `payload` 中，无业务字段时为 `{}`。
- `roomId` 是房间码。创建、房间外心跳和未知房间的错误返回 `null`；加入或重连填入目标房间码。
- `playerId` 是服务端分配的字符串。上行固定为 `null`；下行仅在事件指向某个玩家时填写，房间广播为 `null`。
- `seq` 是每条连接按方向分别递增的正整数，从 1 开始。新连接重新计数，重复或过期的上行消息拒绝。单个操作的错误回包可用 `payload.requestSeq` 关联原请求。
- `tick` 是非负整数，从初始战场状态 0 开始，随服务端快照、战斗事件与结束结果下发。上行和房间管理消息为 `null`。序号、步数和毫秒时间戳均限于 JSON 安全整数范围。

## 上行消息

- `CREATE_ROOM` 的 `difficulty` 取 `EASY`、`MEDIUM`、`HARD`。初始难度随房间建立，协作 Boss 联调用 `MEDIUM` 或 `HARD`。
- `JOIN_ROOM` 使用信封中的房间码，`READY` 的 `ready` 为布尔值，`START_GAME` 和 `LEAVE_ROOM` 无业务字段。
- `MOVE_INPUT` 携带当前 `matchId` 与有限数值 `targetX`、`targetY`，表示目标逻辑坐标。服务端校验范围、移动速度及消息频率，按逻辑步应用输入。射击随共享规则自动推进。
- `ACTION_INPUT` 携带当前 `matchId` 与 `action` 字符串。初版为 `DASH`，服务端按玩家当前状态与冷却决定是否执行。
- `PING` 无业务字段，服务端以 `PONG` 回传 `requestSeq` 和 `serverTimeMs`。`RESUME` 携带信封房间码，无业务字段。

## 下行消息

- `ROOM_STATE` 携带 `state`、`difficulty`、`hostPlayerId`、`matchId`（开局前为 `null`）、`members`、`heartbeatIntervalMs`、`heartbeatTimeoutMs` 和 `reconnectGraceMs`。成员项包含 `playerId`、`nickname`、`ready` 和 `connected`。房间状态或成员状态变化时发送。
- `PLAYER_JOINED` / `PLAYER_LEFT` 携带 `nickname`，信封标记成员身份。`GAME_STARTED` 携带 `matchId`、`worldWidth`、`worldHeight` 和 `tickMs`，重连时可作为当前对局的元数据再次发送。
- `SNAPSHOT` 是完整战场状态，携带 `matchId`、`players`、`enemies`、`bullets`、`props` 和 `boss`。每个实体有稳定的 `entityId` 与中心坐标 `x`、`y`，ID 在同一对局内唯一且不复用。玩家项另含 `playerId`、`hp`、`maxHp`、`score`；同一玩家可用 `playerId` 跨连接识别。其余实体含 `kind`，敌机与 Boss 含 `hp`、`maxHp`。子弹携带创建它的 `ownerEntityId`，即使发射者已销毁也保留归属，`ownerPlayerId` 在敌弹上为 `null`。Boss 单独列出，无 Boss 时为 `null`。客户端按当前 `matchId` 及递增的 `tick` 应用快照。
- `GAME_EVENT` 携带 `matchId`、`eventId`、`eventType`、`entityId`，用于命中、Boss 出场或击毁、道具等音画效果。客户端按 `matchId + eventId` 去重；血量、得分与 Boss 状态以快照为准。
- `GAME_ENDED` 携带 `matchId`、`reason`、`ranked`、`results`（每项含 `playerId`、`score`）和 `endedAtMs`。客户端按 `matchId` 幂等展示。结果表示权威结算完成，榜单以数据库提交后的查询结果为准。
- `ERROR` 携带稳定的 `code`、可读的 `message`、`requestSeq`（无关联时为 `null`）。草案错误码包括 `UNSUPPORTED_VERSION`、`UNAUTHENTICATED`、`NOT_IN_ROOM`、`ROOM_FULL`、`INVALID_STATE`、`INVALID_INPUT`、`STALE_SEQ`、`RESUME_EXPIRED`，账号提案补充 `AUTH_EXPIRED`、`AUTH_REVOKED`、`SESSION_REPLACED`。对局不匹配返回 `INVALID_STATE`，未知消息、畸形 JSON 或非 null 的上行 playerId 返回 `INVALID_INPUT`，版本不兼容时终止连接。认证关闭码分别为到期 4001、替换 4002、撤销 4003；详见重设计第 9 节。

## 战场与结算提案

- 逻辑坐标原点在左上，x 向右、y 向下；以桌面 `512 × 768` 和 `40 ms` 固定步作为评审起点。房间每步按确定顺序消费输入、推进共享规则并生成不可变状态。双方按 `matchId + tick` 对照战场。快照频率可低于逻辑步频率，限流和广播节奏在 C04/C05 确认。
- 服务端按造成最后一次有效伤害的玩家归属击毁分数。同一步两人命中按核心定义的稳定处理顺序结算，敌机和 Boss 的死亡仅触发一次；同一玩家的击毁分数、升级分数等按对应规则累加。拟以两人累计分数触发协作 Boss，Android 可实时展示各自的分数与最终结果。团队成败和个人贡献由同一权威对局产生。
- 联机结束条件拟为普通/困难击毁首个 Boss（`BOSS_DEFEATED`）、两人均失去战斗能力（`ALL_PLAYERS_DOWN`）、简单模式达到约定时限（`TIME_LIMIT`）、主动离开（`PLAYER_LEFT`）或掉线超期（`RECONNECT_TIMEOUT`）。前两类与正常时限结束可进入榜单，退出/超期保留历史但不计排名。条件、分数归属、时限及异常场次资格须在 B07 前评审，单机沿用原结算规则。

## 重连和去重

- 保留期内使用有效 access token 建立新连接并发送 `RESUME`；access 失效时先用 refresh 轮换，refresh 无效则重新密码登录，playerId 保持不变。绝不接受过期 token、客户端 playerId、昵称或房间码作为恢复凭据。房间执行者核验可信身份和保留期，以 connection generation 原子替换成员连接；旧输入及旧连接关闭回调不能作用于新连接。掉线期间战场继续推进，离线玩家保留飞机与分数，停止采纳其输入及自动射击。
- 自然到期不强制中断已认证的 RUNNING 对局：该连接只可继续当前 matchId，不能创建/加入/开始另一局；当前结果发送后关闭。WAITING/房间外到期关闭并走掉线保留流程。显式退出、禁用、重放撤销和新登录替换不适用到期豁免；HTTP 刷新不原地改写旧连接身份。具体事务、关闭和故障边界以重设计第 8、9 节为准。
- 恢复方依次收到 `ROOM_STATE`，若在 `RUNNING` 再收到该局的 `GAME_STARTED` 和当前全量 `SNAPSHOT`，若已 `FINISHED` 则收到保留的 `GAME_ENDED`。过期或房间回收返回 `RESUME_EXPIRED`。客户端接管新连接后清除旧快照及插值缓存，以全量快照重建渲染，随后发送新的操作意图；旧连接的输入和音画事件无需重放。
- 房间执行者在应用输入时复核连接归属、当前 `matchId` 和可操作状态。连接 `seq` 只用于同一连接的去重，比分和成绩由对局标识关联。

## JSON 示例

房主创建普通难度房间，上行第一条消息。

```json
{"version":1,"type":"CREATE_ROOM","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"difficulty":"MEDIUM"}}
```

双方准备后服务端广播房间状态，以下为其中一条连接的消息。示例中的时间值用于联调。

```json
{
  "version": 1,
  "type": "ROOM_STATE",
  "roomId": "K7P2XZ",
  "playerId": null,
  "seq": 5,
  "tick": null,
  "payload": {
    "state": "WAITING",
    "difficulty": "MEDIUM",
    "hostPlayerId": "player-1",
    "matchId": null,
    "members": [
      {"playerId":"player-1","nickname":"Pilot_A","ready":true,"connected":true},
      {"playerId":"player-2","nickname":"Pilot_B","ready":true,"connected":true}
    ],
    "heartbeatIntervalMs": 5000,
    "heartbeatTimeoutMs": 15000,
    "reconnectGraceMs": 30000
  }
}
```

房主开局后服务端广播对局元数据。

```json
{"version":1,"type":"GAME_STARTED","roomId":"K7P2XZ","playerId":null,"seq":7,"tick":null,"payload":{"matchId":"match-42","worldWidth":512,"worldHeight":768,"tickMs":40}}
```

开局后发送移动意图，服务端决定实际位置。

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ","playerId":null,"seq":4,"tick":null,"payload":{"matchId":"match-42","targetX":280.5,"targetY":620}}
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
      {"playerId":"player-1","entityId":"e-1","x":280,"y":620,"hp":920,"maxHp":1000,"score":40},
      {"playerId":"player-2","entityId":"e-2","x":360,"y":640,"hp":850,"maxHp":1000,"score":60}
    ],
    "enemies": [],
    "bullets": [
      {"entityId":"e-22","kind":"HERO_BULLET","x":280,"y":600,"ownerEntityId":"e-1","ownerPlayerId":"player-1"}
    ],
    "props": [],
    "boss": {"entityId":"e-21","kind":"BOSS","x":240,"y":125,"hp":150,"maxHp":180}
  }
}
```

重连后用新连接的序号请求恢复。联机操作仍以服务端返回的当前对局为准。

```json
{"version":1,"type":"RESUME","roomId":"K7P2XZ","playerId":null,"seq":1,"tick":null,"payload":{}}
```

两端收到同一份结算，以下为其中一条连接的消息。

```json
{
  "version": 1,
  "type": "GAME_ENDED",
  "roomId": "K7P2XZ",
  "playerId": null,
  "seq": 122,
  "tick": 230,
  "payload": {
    "matchId": "match-42",
    "reason": "BOSS_DEFEATED",
    "ranked": true,
    "results": [{"playerId":"player-1","score":140},{"playerId":"player-2","score":60}],
    "endedAtMs": 1794224000000
  }
}
```

## 在线成绩 REST 边界

- `GET /api/v1/leaderboards?mode=COOP&difficulty=MEDIUM&page=0&size=20` 使用有效 access token 查询榜单。模式取 `SOLO` 或 `COOP`，按得分降序、完成时间升序和记录 ID 稳定排序，仅包含可排名记录。SOLO 明确标注 CLIENT_REPORTED，不与 SERVER_AUTHORITATIVE 的 COOP 混榜；账号认证不能证明离线分数真实。
- `GET /api/v1/me/matches?page=0&size=20` 查询已鉴权玩家的历史战绩。记录含对局 ID、难度、模式、得分、完成时间及成绩来源。跨设备比较通过共同榜单完成。
- `POST /api/v1/scores/solo` 接收单机 `clientMatchId`、`difficulty`、`score` 和 `finishedAtMs`，需要有效 access token，实际请求体上限提案为 2048 字节。Android 首次保存时生成对局标识，断网或提交失败重试仍使用相同标识和内容。playerId 只从认证上下文取得；首次成功 201，同键同内容重试 200 且返回同一 recordId，同键异内容 409/IDEMPOTENCY_CONFLICT。完整字段限制、来源与响应见重设计第 11 节。补传前须认证为本地记录的原账号；未登录游客成绩初版仅本地保留，单机开局不要求登录。
- `COOP` 成绩由服务端内部按 `matchId + playerId` 写入，两名成员的记录在同一数据库事务提交。战场循环外用同一份不可变结算重试；单机上报接口只接受 `SOLO` 来源。对局结束、榜单记录及本地成绩的重试互相独立。

单机补传请求体示例。同一玩家重试时复用这份请求体。

```json
{"clientMatchId":"solo-local-42","difficulty":"MEDIUM","score":240,"finishedAtMs":1794224000000}
```

## 版本记录

- `v1` 账号替代提案（2026-11-11）：以持久化账号替代尚未合并的 C05a/B02.1 访客路径，新增注册/登录/刷新/退出和当前玩家契约，明确稳定身份、自然到期继续权、连接替换及离线归属。账号功能、Spring Security、MySQL 和 WebSocket 均未实现；仍待负责人及 Android 审核。样例同步使用允许的昵称字符；保留尚未冻结的 v1 编号，不宣称已发布版本向后兼容。
- `v1` 初始草案定义身份、房间、输入、快照、事件、重连和榜单边界。开始实现前双方确认坐标、节奏、长度限制和错误语义。协议变更与 JSON 样例同 PR 审核；冻结后的不兼容变更递增协议版本。
- `v1` 任务书同步草案（2026-11-09）拟新增输入 `matchId`、玩家实体 `entityId`、房间 `matchId`、事件对局标识和结算 `ranked`，并明确重连接管及成绩归属。变更会影响旧草案的模拟客户端。双方须评审字段、示例和结算规则后再冻结首版。
