# 联机与排行榜协议草案

协议版本为 `1`，尚待双方评审。按会话与房间、战场与恢复、成绩三批确认后再实现对应部分。初始化服务只提供 `GET /actuator/health`。

## C05a 访客会话契约提案

本节是 B02.1 的最小前置改稿，**待双方审核，尚未实现**。2026-11-11 核查基线为 `7124539f094001ff28c4b949549fd6372c4c300c`：当前协议仍为草案，[PR #1](https://github.com/kun520c/aircraft-war-android/pull/1) 无评审提交或讨论记录，已检索的仓库 PR/Issue 中未找到会话契约的双方确认依据。已有草案合并及本次候选值均不能代替审核。

以下使用确定表述是为了让双方逐项审阅和编写后续测试，全部仍属提案。确认时须记录后端与 Android 两方的审核人、对应提交 SHA、结论和评审链接；修改候选值后同步样例，再实现 B02.1。本节不确认后文的 WebSocket、房间、恢复或成绩契约。

### 请求与昵称

- 沿用 `POST /api/v1/sessions`，无需已有身份或 token。请求使用 UTF-8 JSON，`Content-Type: application/json`（可带 `charset=UTF-8`）。
- 请求体是只含一个 `nickname` 字段的 JSON 对象，字段必须出现一次且为字符串。缺失、`null`、错误类型、未知字段（包括客户端 `playerId` / `accessToken`）、重复字段、空请求体、非对象或畸形 JSON 均拒绝，不将数字等类型自动转成字符串。
- 先拒绝原始昵称中的控制字符 `U+0000–U+001F`、`U+007F–U+009F`，包括首尾的制表符和换行；拒绝未配对的 UTF-16 代理项。再去除首尾空白，按 Unicode 码点计数，长度为 **1–20**，不按 UTF-16 长度或可见字形计数。
- 本提案的可去除空白范围明确为 `U+0020`、`U+00A0`、`U+1680`、`U+2000–U+200A`、`U+2028–U+2029`、`U+202F`、`U+205F`、`U+3000`。内部空白保留，不做大小写转换或 Unicode 规范化。单个 `🚀` 计 1 个码点，组合字符和多个码点组成的 emoji 按实际码点数计数。
- 保存去除首尾空白后的昵称。昵称仅用于显示，不是身份主键；同名或重复提交请求，每次成功都创建独立身份与凭据。此接口不承诺幂等重试，响应丢失后重试可能另建会话。

### 成功响应与凭据

- 返回 **HTTP 201 Created**、`Content-Type: application/json` 和 `Cache-Control: no-store`。响应体只含非空字符串 `playerId`、`accessToken`、`expiresAt`，不套用 WebSocket 信封。
- `playerId` 由服务端生成，为不透明身份标识。客户端只保存和比较，不解析其结构；它不是秘密，也不能单独用于鉴权。禁止用客户端指定的 ID、昵称或旧 ID 恢复身份。
- `accessToken` 是持有即能代表该访客的不透明秘密凭据。候选方案为 `SecureRandom` 生成 **32 字节**随机值，经 URL-safe Base64 编码且不补 `=`（43 个字符）。不使用 JWT，不从昵称、时间或 `playerId` 推导；不能覆盖已有会话，生成冲突时重新生成。
- `expiresAt` 是服务端登记会话时刻加有效期得到的绝对时间，使用 UTC RFC 3339 字符串：`YYYY-MM-DDTHH:mm:ss[.fraction]Z`，可省略小数秒，存在时为 1–9 位。客户端须解析为时间，不把它当整数时间戳，也不依赖固定小数位数；以服务端判断为准。
- 有效期候选为 **2 小时**，由服务端正时长配置管理，签发后不因校验或使用而顺延。每个响应给出自己的实际到期时间，客户端不得硬编码两小时。共享环境使用 HTTPS，后续握手使用 WSS；日志不得记录完整 token 或完整签发响应。

### 进程内身份、过期与容量

- 本阶段仅支持单进程内会话；服务重启即丢失全部会话，旧 token 此后无效。有效 token 在当前进程内可查回原身份；丢失或过期后再次创建得到新身份，不承诺跨服务重启恢复、长期个人历史归属或跨实例识别。
- 服务端提供供后续握手调用的内部 token 校验服务，不新增 HTTP 校验接口。空、未知或过期 token 均不能获得可信身份；已登记且 `now < expiresAt` 时才返回该会话的不可变玩家身份。`now == expiresAt` 和之后都无效。采用可注入的 `Clock`，返回值不得暴露可变存储或 token 索引。
- 容量候选为每进程 **10,000** 个未过期会话，由正整数配置管理；这是待审默认值，尚无压测结论。创建前回收过期条目，再原子地完成容量判断与登记；校验命中过期条目也将其移除。无流量时可延迟回收，但存储条目总量不得突破上限，不能挤掉仍有效的会话。
- 并发创建不能用 `ConcurrentHashMap.size()` 后单独 `put()` 充当原子容量控制；后续实现需使用覆盖回收、容量判断和登记的同步方式。不为每个会话新建线程或定时任务。若回收后仍满，返回约定的 503，不登记本次身份或凭据。
- 长期身份、续签、身份恢复接口、WebSocket 已连接后的到期处置和重连保留期内的续签路径均留给后续契约。B02.1 不实现 WebSocket Handler、心跳、房间、数据库或 Redis，也不修改 Core / Android 公共接口。

### HTTP 错误

本接口下列错误返回 `Content-Type: application/json`、`Cache-Control: no-store`，体中只有字符串 `code` 与 `message`。`code` 是客户端分支依据，`message` 是可读说明，不保证逐字不变；错误体不回显昵称、token、堆栈或内部异常。它们独立于后文的 WebSocket `ERROR`，不带 `requestSeq`。

- **400 / `INVALID_REQUEST`**：JSON、请求对象或字段结构/类型不符合上述约定。
- **400 / `INVALID_NICKNAME`**：字符串昵称含控制字符、未配对代理项，或去除首尾空白后不在 1–20 码点范围内。
- **503 / `SESSION_CAPACITY_EXCEEDED`**：合法请求到达时，回收后容量仍满。不承诺固定可重试时刻，不返回凭据。
- **415 / `UNSUPPORTED_MEDIA_TYPE`**：缺少或不支持请求的媒体类型。作为 HTTP 边界补充项一并待审。

校验顺序为媒体类型、JSON 及字段结构、昵称内容、容量。同一请求同时存在多个问题时，按此顺序返回首类错误；非法输入即使遇到满容量也返回 400。

### 会话 JSON 样例

这些是待审联调数据，不是已运行的接口结果。示例 token 是人为构造的无效占位值，不能作为生产随机值或真实凭据使用。

正常请求：`POST /api/v1/sessions`，`Content-Type: application/json`；保存的昵称为 `飞行员🚀`。

```json
{"nickname":"  飞行员🚀  "}
```

成功响应：HTTP 201；假设登记时刻为 `2026-11-11T08:00:00Z`、有效期为候选 2 小时。两个 ID 的具体格式不构成身份生成规则。

```json
{
  "playerId": "guest-example-a",
  "accessToken": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
  "expiresAt": "2026-11-11T10:00:00Z"
}
```

再次提交相同请求的成功响应：HTTP 201，身份与凭据独立；示例也展示小数秒。

```json
{
  "playerId": "guest-example-b",
  "accessToken": "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBA",
  "expiresAt": "2026-11-11T10:00:00.123Z"
}
```

非法昵称请求（JSON 合法，字符串内含换行）：

```json
{"nickname":"飞行\n员"}
```

响应：HTTP 400。

```json
{"code":"INVALID_NICKNAME","message":"昵称需为 1–20 个 Unicode 码点，且不能包含控制字符"}
```

错误字段类型请求（不得转换成字符串）：

```json
{"nickname":42}
```

响应：HTTP 400。缺失/空值字段、未知字段或畸形请求也使用此错误码。

```json
{"code":"INVALID_REQUEST","message":"请求体必须是仅含字符串 nickname 的 JSON 对象"}
```

畸形请求示例（故意缺少结尾，不是合法 JSON），同样返回上述 HTTP 400 / `INVALID_REQUEST`：

```text
{"nickname":
```

容量耗尽时的合法请求：

```json
{"nickname":"候补飞行员"}
```

响应：HTTP 503，未创建会话。

```json
{"code":"SESSION_CAPACITY_EXCEEDED","message":"会话容量已满，请稍后重试"}
```

将正常请求以 `Content-Type: text/plain` 发送时，响应为 HTTP 415：

```json
{"code":"UNSUPPORTED_MEDIA_TYPE","message":"请使用 application/json 请求体"}
```

### 待双方决定与后续验收

1. 是否采用上述昵称码点计数、空白范围、先拒绝控制字符的顺序、代理项拒绝及同名独立身份语义。
2. 是否采用仅含 `nickname` 的严格请求结构、重复/未知字段拒绝，以及 400/415/503 的错误码、错误体和优先级。
3. 是否采用 201 与三个成功字段、UTC `Z` 及 0–9 位小数秒格式、`no-store`，以及 32 字节 URL-safe token 方案。
4. 是否采用 2 小时有效期、每进程 10,000 会话的默认容量、固定到期和请求触发回收；确认部署规模后再定容量，后续实现记录配置键。
5. 是否接受当前进程内访客身份、重启失效和失败重试可能创建新身份的边界；长期身份和 WebSocket 连接到期策略必须后续单独评审。

上述项目均待后端与 Android 两方针对同一改稿明确确认。确认前只提交文档 Draft PR，不实现生产接口，也不把 C05a 状态改成已完成。

B02.1 后续测试须覆盖同名两次创建独立身份/凭据、有效和未知 token、可控时间下的到期前/瞬间/之后、昵称及字段/JSON 错误、HTTP 状态/字段/时间格式、并发容量上限和回收后继续创建，以及现有健康检查。并发测试使用同步屏障等确定方式，不依赖长时间 `Thread.sleep`；本轮文档检查不能代替这些实现测试。

## 连接与房间

1. 客户端通过 `POST /api/v1/sessions` 获取访客会话，具体请求、响应和当前身份边界见 [C05a 提案](#c05a-访客会话契约提案)。两名玩家分别建立会话，服务端以 `playerId` 识别玩家。在线成绩接入前，双方仍须单独确认同一安装跨重启恢复原身份的凭据保存、续签及过期策略，保障个人历史和补传仍属于原玩家；C05a 不提供这项能力。
2. 客户端连接 `/ws/v1/battle`，握手带 `Authorization: Bearer <accessToken>`。服务端从会话确定身份，再校验房间成员资格。共享环境使用 HTTPS/WSS，令牌放请求头并从日志脱敏。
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
- `ERROR` 携带稳定的 `code`、可读的 `message`、`requestSeq`（无关联时为 `null`）。初稿错误码包括 `UNSUPPORTED_VERSION`、`UNAUTHENTICATED`、`NOT_IN_ROOM`、`ROOM_FULL`、`INVALID_STATE`、`INVALID_INPUT`、`STALE_SEQ` 和 `RESUME_EXPIRED`。对局不匹配返回 `INVALID_STATE`，未知消息或畸形 JSON 返回 `INVALID_INPUT`，版本不兼容时终止连接。

## 战场与结算提案

- 逻辑坐标原点在左上，x 向右、y 向下；以桌面 `512 × 768` 和 `40 ms` 固定步作为评审起点。房间每步按确定顺序消费输入、推进共享规则并生成不可变状态。双方按 `matchId + tick` 对照战场。快照频率可低于逻辑步频率，限流和广播节奏在 C04/C05 确认。
- 服务端按造成最后一次有效伤害的玩家归属击毁分数。同一步两人命中按核心定义的稳定处理顺序结算，敌机和 Boss 的死亡仅触发一次；同一玩家的击毁分数、升级分数等按对应规则累加。拟以两人累计分数触发协作 Boss，Android 可实时展示各自的分数与最终结果。团队成败和个人贡献由同一权威对局产生。
- 联机结束条件拟为普通/困难击毁首个 Boss（`BOSS_DEFEATED`）、两人均失去战斗能力（`ALL_PLAYERS_DOWN`）、简单模式达到约定时限（`TIME_LIMIT`）、主动离开（`PLAYER_LEFT`）或掉线超期（`RECONNECT_TIMEOUT`）。前两类与正常时限结束可进入榜单，退出/超期保留历史但不计排名。条件、分数归属、时限及异常场次资格须在 B07 前评审，单机沿用原结算规则。

## 重连和去重

- 保留期内使用同一玩家身份建立新连接并发送 `RESUME`。C05 须明确令牌在保留期内过期时的同身份续签路径。服务端在房间循环中核验身份、接管成员连接并使旧连接及其待处理输入失效。掉线期间战场继续推进，离线玩家保留飞机与分数，停止采纳其输入及自动射击。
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
      {"playerId":"player-1","nickname":"Pilot A","ready":true,"connected":true},
      {"playerId":"player-2","nickname":"Pilot B","ready":true,"connected":true}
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

- `GET /api/v1/leaderboards?mode=COOP&difficulty=MEDIUM&page=0&size=20` 查询榜单。模式取 `SOLO` 或 `COOP`，按得分降序、完成时间升序和记录 ID 稳定排序，仅包含可排名记录。
- `GET /api/v1/me/matches?page=0&size=20` 查询已鉴权玩家的历史战绩。记录含对局 ID、难度、模式、得分、完成时间及成绩来源。跨设备比较通过共同榜单完成。
- `POST /api/v1/scores/solo` 接收单机 `clientMatchId`、`difficulty`、`score` 和 `finishedAtMs`。Android 首次保存时生成对局标识，断网或提交失败重试仍使用相同标识和内容。服务端按 `playerId + clientMatchId` 幂等写入，校验字段范围并拒绝同键异内容。补传前须恢复原提交身份。
- `COOP` 成绩由服务端内部按 `matchId + playerId` 写入，两名成员的记录在同一数据库事务提交。战场循环外用同一份不可变结算重试；单机上报接口只接受 `SOLO` 来源。对局结束、榜单记录及本地成绩的重试互相独立。

单机补传请求体示例。同一玩家重试时复用这份请求体。

```json
{"clientMatchId":"solo-local-42","difficulty":"MEDIUM","score":240,"finishedAtMs":1794224000000}
```

## 版本记录

- `v1` 初始草案定义身份、房间、输入、快照、事件、重连和榜单边界。开始实现前双方确认坐标、节奏、长度限制和错误语义。协议变更与 JSON 样例同 PR 审核；冻结后的不兼容变更递增协议版本。
- `v1` 任务书同步草案（2026-11-09）拟新增输入 `matchId`、玩家实体 `entityId`、房间 `matchId`、事件对局标识和结算 `ranked`，并明确重连接管及成绩归属。变更会影响旧草案的模拟客户端。双方须评审字段、示例和结算规则后再冻结首版。
- `v1` C05a 会话改稿（2026-11-11，待双方审核）沿用 `POST /api/v1/sessions`，补齐昵称、201 响应、UTC 到期时间、400/415/503 错误及 JSON 样例，提出 token、有效期、容量与进程内身份边界。没有新增续签/恢复接口，也不代表其余 v1 草案获确认；待审决定见本节清单。
