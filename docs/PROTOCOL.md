# 联机与排行榜协议草案

R3 沿用 R2 单 Token HTTP 和 WebSocket v1 七字段。握手成功后由服务端先发状态。R1 的方向和 B07 的共享战斗规则继续生效。R4 的统一 STATE、B10 排行榜与 Android 双真机验收仍待实施。[自动恢复与完整示例](#r3-auto-recovery)

<a id="r2-auth"></a>
## 正式账号 HTTP

| 请求 | 身份与结果 |
| --- | --- |
| `POST /api/v1/auth/register` | UTF-8 JSON，最多 4096 字节。成功 201，重名 409。 |
| `POST /api/v1/auth/login` | UTF-8 JSON，最多 2048 字节。成功 200。账号不存在、已禁用或密码错误均为 401 `INVALID_CREDENTIALS`。 |
| `GET /api/v1/me` | 当前 Bearer，200 返回注册时相同的四个玩家字段。 |
| `POST /api/v1/auth/logout` | 当前 Bearer，空请求体。成功 204，响应无实体。凭据过期、已退出或已替换时返回 401 `UNAUTHENTICATED`。 |

注册和登录保留严格字段、编码及大小校验。429 带 `Retry-After`，密码计算繁忙为 503 `AUTH_BUSY`，账号库或会话容量不可用为 503 `AUTH_SERVICE_UNAVAILABLE`。受保护接口的 401 带 `WWW-Authenticate: Bearer`，账号响应使用 `Cache-Control: no-store`。

一个账号同时只有一个有效会话。Token 由 32 个安全随机字节生成，前缀 `aw_at_`，后接 43 个规范 Base64URL 字符。固定期限默认两小时，以响应中的 UTC `expiresAt` 为准。到期需重新登录。`/api/v1/auth/refresh` 已退役。应用重启后须重新登录，账号及密码散列保留在 MySQL。[会话边界与测试](server/R2_单Token认证.md)

### HTTP 联调样例

以下均为示例账号、时间和占位 Token。在本机运行完整交互可使用[开发指南](DEVELOPMENT_GUIDE.md#正式账号-http-联调)。

```sh
curl -i http://127.0.0.1:8080/api/v1/auth/register -H 'Content-Type: application/json' \
  -d '{"username":"pilot_01","password":"ExampleOnly_password_2026","nickname":"飞行员甲"}'
```

注册响应为 201，后续带有效 Bearer 查询 `/me` 得到相同 JSON。

```json
{"playerId":"b2b766fc-0caa-4d4c-bec6-b8b8be952db2","username":"pilot_01","nickname":"飞行员甲","createdAt":"2026-11-19T08:00:00Z"}
```

```sh
curl -i http://127.0.0.1:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"pilot_01","password":"ExampleOnly_password_2026"}'
```

示例在 08:05 UTC 登录，200 响应有六个字段。

```json
{"playerId":"b2b766fc-0caa-4d4c-bec6-b8b8be952db2","username":"pilot_01","nickname":"飞行员甲","tokenType":"Bearer","accessToken":"aw_at_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","expiresAt":"2026-11-19T10:05:00Z"}
```

以下报文中的占位值替换为本次登录返回的 `accessToken`。

```http
GET /api/v1/me HTTP/1.1
Host: 127.0.0.1:8080
Authorization: Bearer aw_at_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA
```

```http
POST /api/v1/auth/logout HTTP/1.1
Host: 127.0.0.1:8080
Authorization: Bearer aw_at_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA
Content-Length: 0
```

退出返回 204。再次使用相同请求头访问 `/me` 或退出均返回 401。

```json
{"code":"UNAUTHENTICATED","message":"请提供有效的登录凭据"}
```

## B02.2-A 已实现的通信范围（已合并，待跨端审核）

- 客户端向 `GET /ws/v1/battle` 发起 Upgrade，使用一个 `Authorization: Bearer <accessToken>` 请求头。缺失、无效或到期凭据在握手时返回 HTTP 401。查询参数、Cookie、Basic 均不能证明身份。
- 连接登记前，Handler 再次检查该 principal 仍属于当前会话，且传输已打开。只有登记成功的新连接可以替换旧连接。迟到的关闭和错误回调只清理自己的映射。
- 每次指令提交使用对应的当前 Binding。撤销会使旧连接失权，下一条房间指令可收到 `ERROR / UNAUTHENTICATED` 与关闭码 1008。扫描或连接替换可能先完成关闭。
- 心跳 PING 的 payload 为 `{}`，roomId、playerId 和 tick 为 null。PONG 返回 requestSeq 和 serverTimeMs。心跳只更新有效连接的活动时间。

### WAITING 恢复

原登录会话重新握手时自动获得原房间的 ROOM_STATE。真实离线清除 ready，30 秒内可接回原成员。已有有效连接的无缝接管保留 ready。

### B02.2-A 输入、序号与错误细则

这些细则补齐原草案未规定的边界，不修改现有 v1 信封及错误码，该变更随 B02.2-A 合入 main，跨端验收待完成。

- 每条完整文本消息上限 **4096 UTF-8 字节**，包含空白与转义；分片合并后同样受限。同时设置容器会话的文本缓冲上限；超限关闭 1009，不保证 ERROR 回包。二进制应用消息不支持，关闭 1003。PING/PONG 是 JSON 消息类型，不是 WebSocket 控制帧。
- JSON 必须恰有信封的七个字段；拒绝缺失/额外/重复字段、多个根值、类型强转及深度超过 4 的输入。畸形 JSON、未知/未实现消息、非法字段或序号返回 ERROR/INVALID_INPUT，连接可继续使用；不回显原始报文。
- 上行 seq 必须为 1 至 9007199254740991 的整数。首个合法信封从 1 开始，之后严格增大，允许跳号；重复或倒退返回 STALE_SEQ。结构或首序号无效不占用序号；通过信封与序号校验后即占用序号，即使业务类型/内容未支持。所有下行（包括 IDLE/PONG/ERROR/ROOM_STATE/GAME_STARTED/SNAPSHOT/GAME_ENDED）共用另一组从 1 开始的序号，新连接双方都重新计数。
- ERROR.payload.requestSeq 在可可靠提取合法整数时回传，否则为 null；畸形 JSON 不尝试猜测序号。整数 version 不等于 1 时返回 UNSUPPORTED_VERSION，再关闭 1008；非整数 version 作为 INVALID_INPUT。信封结构校验先于版本检查，版本检查先于连接序号顺序检查。
- 发生传输或发送错误时先条件清理映射，再尝试关闭（1011）；不依赖错误连接一定触发关闭回调。下行序号达到安全整数上限后关闭 1008，避免溢出。

空闲连接收到首帧 IDLE 后可发送第一条 PING。以下时间为示例。

```json
{"version":1,"type":"PING","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{}}
```

```json
{"version":1,"type":"PONG","roomId":null,"playerId":null,"seq":2,"tick":null,"payload":{"requestSeq":1,"serverTimeMs":1794441600000}}
```

重复发送 seq=1 的示例响应：

```json
{"version":1,"type":"ERROR","roomId":null,"playerId":null,"seq":3,"tick":null,"payload":{"code":"STALE_SEQ","message":"消息序号已处理或过期","requestSeq":1}}
```

握手基础见 [B02.2-A 学习指南](server/B02_2_A_WEBSOCKET_GUIDE.md)，当前房间实现见 [B03-A 生产源码学习指南](server/B03_A_ROOM_LOBBY_GUIDE.md)。

## B03-A 已实现的 WAITING 大厅（已合并，待跨端审核）

继续使用 v1 七字段信封、4096 字节上限和原有认证。身份只取握手中的 `AuthenticatedPlayer`，所有上行 `playerId`、`tick` 必须为 null。每个账号最多属于一个房间，每房最多两人，断线保留成员也占容量。

### 请求与响应

- `CREATE_ROOM`：信封 `roomId=null`；payload 仅含 difficulty 字符串，值取 `EASY`、`MEDIUM`、`HARD` 之一，大小写敏感。服务器用 SecureRandom 生成 9 字节随机值，编码为 12 位无填充 Base64URL 房间码（72 位随机空间），碰撞重试。房主初始未准备、在线。
- `JOIN_ROOM`：信封填目标 roomId，payload 为 `{}`。房间码须匹配 `[A-Za-z0-9_-]{12}`；同一成员重复加入也拒绝。只保存可加入的 WAITING 房间，已关闭的房间码失效。
- `READY`：信封填自己的 roomId，payload 恰为 `{"ready":true}` 或 `{"ready":false}`。字符串、数字、null 不能替代布尔值。双方准备成功仍为 WAITING，不产生 matchId 或 GAME_STARTED。
- `LEAVE_ROOM`：信封填自己的 roomId，payload 为 `{}`。普通成员离开后，从成员和玩家索引中移除，房主 ready 重置；原在线成员（含离开者）收到只剩房主的 WAITING 快照。离开者根据自己的 playerId 已不在 members 中确认离开。
- 房主主动离开或恢复超时：删除房间和全部玩家索引，原在线成员收到 `state=CLOSED`、`members=[]` 的最终 ROOM_STATE。CLOSED 只是销毁通知，服务器不保留关闭房间对象；双方 WebSocket 继续可用，可创建/加入其他房间。
- 所有房间操作成功都使用 ROOM_STATE 同步，信封 roomId 为对应房间码，playerId/tick 为 null，payload 使用下文列出的字段。无需 PLAYER_JOINED/PLAYER_LEFT。离线成员不接收广播；已断开或被替换的连接不继续发送队列中的消息。
- 每条连接最多排队 256 条消息，全部消息由异步发送器处理。快照容量不足允许丢弃新快照；关键消息无法入队则立即撤销资格，清积压并关闭 1013，不保证 ERROR/结束必达。单进程最多保留 128 条连接发送状态（含等待在途发送退出的旧连接），8 个工作线程、最多 128 个待执行任务、每连接最多一个 drain；无重复 pendingSends 队列。Tomcat 阻塞写超时为 2000 ms。WAITING 按原窗口恢复；B09 RUNNING 可恢复传输故障进入 30 秒离线窗口。容量限制与下述心跳检测各自生效。
- 房间消息的 ERROR 信封 roomId 统一为 null，不回显未验证的房间；payload.requestSeq 仍关联原请求。广播 ROOM_STATE 不带 requestSeq，客户端依据本连接递增 seq 应用完整状态。

### 断线、替换与到期

传输错误、发送失败、关闭回调或心跳超时使成员离线。服务端将 ready 清为 false，向仍在线的队友广播并保留席位 30 秒。同会话仍在线时直接替换 WebSocket，房主和准备状态保留，新连接立即收到原房间状态。

真实断线的玩家回来后用 READY 重新准备。旧连接迟到关闭不会撤销新连接。仅握手不会刷新首次断线的截止，恢复后的首条有效应用消息才清除此截止。

`now >= reconnectDeadline` 就不可恢复；处理新请求和建立新连接前会先清理到期成员。另有 Spring 每轮完成后间隔 1 秒的定时扫描，无请求时也清理，通知时间可能受调度和网络发送延迟影响。房主到期关闭房间，普通成员到期释放名额并重置房主准备。

ROOM_STATE 中 `heartbeatIntervalMs=10000` 是建议 JSON PING 间隔，B09 的 `heartbeatTimeoutMs=30000` 是真实合法活动超时，`reconnectGraceMs=30000` 是识别离线后另起的恢复窗口。连接认证登记时初始化活动时间，只有当前有效内存授权下被接纳的合法应用消息更新；无效 JSON、旧 seq、错误 payload、未知类型和无效授权不能续命。每秒扫描在 `now >= lastActivity + 30000ms` 时立即移除输入资格并尝试关闭物理连接，不依赖 TCP 回调。实际通知会受扫描/网络延迟影响；窗口从服务端首次确认离线起算，不从客户端实际掉网时刻起算。PING/PONG 不是数据库认证或 Token 续期。

### 业务错误码

- `ROOM_FULL`：目标 WAITING 房间已占满两个位置。
- `NOT_IN_ROOM`：READY/LEAVE_ROOM 的目标不是发送者所属房间。
- `INVALID_STATE`：已有房间却又创建/加入、重复加入、目标房间不存在/已关闭，或当前连接没有该成员的操作资格。
- `INVALID_INPUT`：未知或尚未实现消息、无效房间码、错误的 payload 字段/类型。非法身份字段、版本及序号继续遵守前节校验顺序。

战斗消息见下节。重启后须重新登录，首次连接收到 IDLE。账号注册及登录访问 MySQL，握手、恢复、开局、输入和每步资格复核使用 JVM 内存。

### 可执行的双客户端顺序

A/B 使用各自真实登录 Token 建立连接，各自上行 seq 从 1 开始。房间码使用 A 第一次 ROOM_STATE 的真实 roomId，下面代码中的 `K7P2XZ4gT9_q` 仅为结构示例。

A 创建：

```json
{"version":1,"type":"CREATE_ROOM","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"difficulty":"MEDIUM"}}
```

B 加入：

```json
{"version":1,"type":"JOIN_ROOM","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{}}
```

A/B 分别准备（各自发送 seq=2）：

```json
{"version":1,"type":"READY","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":2,"tick":null,"payload":{"ready":true}}
```

B 主动离开使用 seq=3、type=LEAVE_ROOM、payload={}。若 B 关闭网络连接，A 收到 B 离线且仍占位的状态。B 用原有效 Bearer 重建连接。两端得到最新 ROOM_STATE。再由 A 使用尚未用过的 seq 发送 LEAVE_ROOM，可观察 CLOSED 通知。自动化的真实 HTTP/MySQL/WebSocket 样例位于 `BattleWebSocketIntegrationTest`。

## B06-D 网络开局和最小终止（后端实现，跨端待审核）

四态为 `WAITING → RUNNING → FINISHED → CLOSED`。FINISHED 后立即 CLOSED，释放房间和两个玩家索引；B09 只另存短时有界的自然 MatchResult，不保留关闭的房间/loop。READY 不自动开局。房主使用当前可信连接发送有效房间码、`payload={}` 的 START_GAME，只有双方在线、READY 且双人最终授权有效时才能发布唯一对局。非房主、单人、未准备、并发重复请求返回 INVALID_STATE；候选或授权失败不发布世界，也不修改 WAITING 成员准备状态（认证拒绝后的断线清理仍按安全规则发生）。

START_GAME 在连接锁内认领原 Binding 和 seq，锁外准备世界与调度任务，随后在同一连接锁内复核双方当前会话，再由房间复核双方在线、READY、Binding、房间版本及最早到期时间。成功仅发布一次。失败释放候选任务，容量不足返回 SERVER_BUSY。

RUNNING 的 LEAVE_ROOM 沿用同一七字段信封和空 payload，以当前 roomId 表达主动退出。服务内重新核验认领时的原 Binding、原 roomId/matchId/loop 与成员身份后结束；旧请求不能作用于下一局。WAITING 的离开和 30 秒保位规则见上节。

原会话内的断线、发送失败或连接替换进入恢复窗口。Logout、新登录、应用内禁用和 Token 到期会终止原 RUNNING。尚有有效连接的队友可收到 GAME_ENDED。网络故障可能丢失消息，恢复规则见下节。

## WebSocket 消息信封

每条消息是 UTF-8 JSON 对象，下列键均存在。

- `version` 是整数，当前为 `1`。
- `type` 是大写字符串，业务字段放在对象 `payload` 中，无业务字段时为 `{}`。
- `roomId` 是房间码。创建、房间外心跳和未知房间的错误返回 `null`；加入或重连填入目标房间码。
- `playerId` 是服务端分配的字符串。上行固定为 `null`；下行仅在事件指向某个玩家时填写，房间广播为 `null`。
- `seq` 是每条连接按方向分别递增的正整数，从 1 开始。新连接重新计数，重复或过期的上行消息拒绝。单个操作的错误回包可用 `payload.requestSeq` 关联原请求。
- `tick` 是非负整数，从初始战场状态 0 开始，随服务端快照、战斗事件与结束结果下发。上行和房间管理消息为 `null`。序号、步数和毫秒时间戳均限于 JSON 安全整数范围。

## 上行消息

- CREATE_ROOM、JOIN_ROOM、READY、PING 的字段沿用上述大厅契约；difficulty 驱动 B07 的 EASY/MEDIUM/HARD 生命、生成、射击和 Boss 参数。
- START_GAME：有效当前 roomId，payload 严格为 `{}`，房主当前连接发起。
- MOVE_INPUT：payload 严格为 `{"matchId":"当前局 UUID","axisX":0.6,"axisY":-0.8}`。分量必须为有限数值且在 [-1,1]，拒绝字符串、NaN、Infinity、未知/多余字段。playerId 仅从已认证会话取得，上行 playerId/tick 必须为 null。不接受坐标、伤害或客户端速度。
- ACTION_INPUT：payload 严格为 `{"matchId":"当前局 UUID","action":"DASH"}`，不接受其他动作或坐标。B07 已实现权威冲刺、独立冷却和无敌窗口，精确顺序见下节。死亡或冷却中的动作不产生额外效果；重放 seq 仍拒绝。
- LEAVE_ROOM：当前 roomId，payload 严格为 `{}`。WAITING 按大厅规则离开，RUNNING 的合法参与者主动结束本局。新连接的恢复目标由服务端从可信会话推导。

MOVE/ACTION 与 PING、房间命令共享原始连接 seq。输入队列每房 128 项、每步最多检查 32 项；每玩家每固定秒最多 100 次输入尝试。限流返回 RATE_LIMITED、队满返回 INPUT_QUEUE_FULL，已消费原始 seq 不能重放。旧 session/Binding、错误 roomId/matchId、非成员、已停止 loop 或过期资格返回 INVALID_STATE，失效后的已排队输入在步准入丢弃。

<a id="b06-joystick-movement"></a>
<a id="r1-movement"></a>
### 摇杆移动与断线（v1，R1）

R1 交付时使用显式 RESUME。R3 首帧自动恢复后，仍由 Android 发送当前方向或 CENTER。

1. **方向与步长。** 原始分量在 `[-1, 1]`，由 `hypot(axisX, axisY)` 求长度。长度 ≤ 0.1 清除普通移动方向，包含精确回中。死区外归一化，任意角度同速。服务端每 40 ms 逻辑步以 240 逻辑单位/秒推进，空旷处走 9.6 单位。消息携带方向，权威中心由世界积分和钳制。晚到只计算一步。
2. **场地与精度。** 两架飞机独立移动，完整逻辑矩形留在 512 × 768 场地内。内部中心与快照保留小数。B07 碰撞沿用旧整数命中盒投影；小数中心始终是积分来源，不会因投影或冲刺回跳。多人道具、冻结/减速暂缓。
3. **持续方向。** 每步只采纳仍有效的 MOVE。没有新 MOVE 时继续沿上次方向移动，松杆发送 `(0,0)`，被游戏步采纳后停车。MOVE 与 DASH 排队达到 1000 ms 同样丢弃。B06-B 至 B09 的 250 ms 方向期限已成为历史。
4. **资格检查。** 入队和游戏步取出输入时，分别校验当前对局、成员、连接和 Binding。断线后清除旧连接待采纳的输入。已准入的游戏步可以完成，后续步沿已生效的方向移动。即使队列为空，服务端也检查会话资格和恢复截止时间。
5. **同一步顺序。** 依 FIFO 检查最多 32 项，保留 MOVE 和 DASH 的审计顺序。对每名玩家，最后一条有效 MOVE（含回中）决定该步普通移动。中间方向没有额外路径段。B07 在 DASH 的 FIFO 位置捕获前序有效方向，以步首精确坐标为起点。每玩家本步首个有效动作决定冲刺方向，后面的 MOVE 不改变这次冲刺。冲刺覆盖该步普通位移，沿固定方向每步 25 单位、持续 6 步（240ms）；回中时向上。结束当步进入 6 步无敌计数，随后各步先递减再碰撞，减到 0 当步可受伤并置冷却 125 步（5 个逻辑秒）。冷却步首仍大于 0 的请求拒绝生效，归零后下个动作才可触发。没有旧单机的位置恢复；冷却、无敌与位移以快照为准。

MOVE 不含 `action`，ACTION/DASH 不含 `axisX/axisY`。B06-D 已严格解析 payload 并单独映射网络 DTO；战斗恢复已由下节 B09 接入。

### 内部 FIFO、outbox 与终止顺序

单一 Spring 事件消费者读取容量 256 的内部 FIFO，锁外转换 DTO，再进入每连接统一 outbox；游戏线程不发送网络。开局保存原双方 Binding 的投递上下文（最多 256 份），结束事件处理后回收。原房间索引删除后仍可向有效参与者投递，不能转投新房间；R3 在原会话的握手恢复提交中更新本局收件人。

每连接先发送 GAME_STARTED，再发送同局严格递增 tick 的 SNAPSHOT。内部结束立即封闭已出队/已排队快照的后续准入；结束事件进入 outbox 时清除尚未发送的本局普通快照；B09 恢复三帧中的全量基线保留在紧随其后的自然结束之前。已经准入的单次发送返回后，才能发送 GAME_ENDED。所有消息在同一个串行发送路径生成全连接 seq，快照可能跳 tick，但已发送的 seq 连续递增。关键消息不能安全排队或发送时关闭连接，不无限重试。投递转换异常关闭受影响连接、终止相应局并继续消费其他事件；不可恢复的消费者故障停止战斗服务并清理投递上下文，记录有限日志。

## 下行消息

- IDLE 表示当前有效连接没有可恢复的房间或自然结果，roomId 和 tick 均为 null，payload 为空对象。

- ROOM_STATE、ERROR：原契约不变。START_GAME 成功以 GAME_STARTED 表示进入 RUNNING。
- GAME_STARTED：payload 仍为 matchId、worldWidth=512、worldHeight=768、tickMs=40；信封 tick=null。
- SNAPSHOT：tick 为真实逻辑步，普通实时广播从 1 递增；B09 恢复可返回初始 tick=0 或当前已接纳 tick，之后实时快照严格增加，允许反压跳步。players 保留 playerId/entityId/x/y/width/height/hp/maxHp/valid，新增 score、bossDamage、dashTicks、invincibleTicks、cooldownTicks、invincible。valid=false 表示死亡；出生位置仍为 (170,685)、(341,685)，EASY/MEDIUM/HARD 初始 HP 分别 1200/1000/800。
- enemies：普通和精英敌机，不重复包含 Boss。bullets：玩家弹与敌弹共用数组，以 kind 区分 HERO_BULLET / ENEMY_BULLET。boss：没有则 null，存在则为单个 Boss 对象。
- enemies/bullets/boss 的实体字段统一为 entityId、ownerPlayerId、kind、x/y、width/height、hp/maxHp、power、valid。玩家弹 ownerPlayerId 为账号 UUID，敌机/敌弹/Boss 为 null。飞机 power=null，子弹 hp/maxHp=null。kind 使用 Core 的稳定枚举名。用 matchId+entityId 识别实体；实体编号从玩家 1/2 开始，之后单调递增且局内不复用。
- props 仍为 []；B07 没有道具、升级和 GAME_EVENT 音画系统，不把空数组描述成已经完成的功能。
- GAME_ENDED：保留 matchId、reason、ranked、results；results 现在含双方各一项 `{playerId,score,bossDamage}`。新增 difficulty、outcome、leaderboardEligible、finalTick、endedAtMs、bossKillerPlayerId。信封 tick=finalTick，表示最后被生命周期接纳的逻辑步，可大于最后排队/接收的快照步。endedAtMs 是服务端结束时间。双方结果内容完全相同，各自的连接 seq 可以不同。

`ranked=false` 在当前 B07/B09 实现始终成立，表示未确认持久化为在线榜成绩。`leaderboardEligible=true` 仅表示未来 B10 的业务资格，绝不表示已经写入 MySQL。B10 接管同一不可变 MatchResult 后还须验证事务、幂等和发布状态，不得把资格直接当成写库成功。

<a id="战场与结算提案"></a>
## B07 已实现的共享战斗与结算规则

1. 一个 matchId 一个 SharedWorld，两架 HeroAircraft 和一批敌机/子弹。玩家不互相伤害，死者停止移动和新射击，既已发出的子弹继续飞行并保留归属。双方全部死亡才失败。
2. 每步：授权/运行资格 → FIFO 输入与 DASH 方向捕获 → 玩家移动/冲刺 → 生成并推进敌机/Boss → 按周期射击 → 子弹移动 → 玩家弹、敌弹、机身碰撞 → 清理 → 终局 → 不可变快照。玩家弹按生成 ID 顺序，目标按敌机生成顺序后 Boss；玩家顺序为开局成员顺序。无效目标立即跳过，因此一次击毁只得分一次。
3. 最后一次有效伤害使目标 HP=0 的玩家获得奖励：普通/精英 10、Boss 100，无升级奖励。bossDamage 只累计实际扣除的 HP，不含过量伤害；最终击毁者另在 bossKillerPlayerId 中给出。冲刺期间及冲刺后无敌计数 >4 的窗口可撞毁普通敌机并得 10 分；普通机身撞击致死但不给分。Boss 机身碰撞沿用致死规则，且保留 Boss 让队友继续战斗。
4. EASY 无 Boss，在 1500 步（60 个逻辑秒）存活结束。MEDIUM/HARD 团队分数达到 100/120，或到第 500 步（20 个逻辑秒），生成唯一 Boss；HP 分别 180/250，横移与环射复用旧实体。首个 Boss 被击败即结束，不循环生成下一只。HARD 保留更高敌机 HP、数量、速度递进及更快敌方射击；不宣称完整复刻单机种类、道具与成长。
5. 自然终局：BOSS_DEFEATED → VICTORY，ALL_PLAYERS_DOWN → DEFEAT，TIME_LIMIT → COMPLETED；这三种 leaderboardEligible=true。同一步 Boss 击败与全部阵亡时，以已完成 Boss 目标的 VICTORY 优先。
6. 主动退出继续用 CANCELLED → ABORTED；PARTICIPANT_INELIGIBLE、RECONNECT_TIMEOUT、STEP_FAILED、RESULT_FAILED、SCHEDULER_FAILED、SHUTDOWN 也为 ABORTED、资格 false。旧内部 COMPLETED 是手动生命周期结束，仍归 ABORTED，不能伪装为自然胜利。同一会话内的临时断网可恢复，凭据到期按 PARTICIPANT_INELIGIBLE 中止原局。
7. 步结果与结束在同一个 RoomManager Monitor 内竞争。退出先取得结束权，则在途步全部丢弃，结果使用此前已接纳状态；自然步先接纳并结束，则之后退出不能改变结果。内部快照队列满可以丢帧，但仍接纳最新权威状态，结束使用预留槽位，不丢最终分数。世界计算继续只受原 CAS 保护，不在共享锁内碰撞、查库或发网络。

<a id="战斗重连和去重提案未实现"></a>
<a id="b09-running-recovery"></a>
<a id="r3-auto-recovery"></a>
<a id="b09-已实现的心跳运行中恢复与安全续战"></a>
## R3 自动恢复与首帧

原有效 Token 放在 `Authorization: Bearer <accessToken>`，重新连接 `/ws/v1/battle`。在第一条上行消息前，服务端按可信登录会话决定首帧。房间码、玩家 ID 和比赛 ID 均无需作为恢复参数。

- **IDLE**　没有原房间、保留期已满或自然结果已淘汰。回大厅，可立即创建或加入房间。离线满 30 秒的席位按普通离开规则释放。
- **ROOM_STATE / WAITING**　显示原房间码、成员与房主。真实断线后重新准备，在线接管直接沿用服务端给的 ready。Logout、重登或应用内禁用即时释放成员，若为房主则队友收到 CLOSED。
- **ROOM_STATE / RUNNING**　接收同局 GAME_STARTED 和全量 SNAPSHOT。基线可为 tick=0。之后只应用同一连接、同一 matchId 下更大的 tick。世界已采纳的方向、DASH、无敌及冷却继续。离线飞机继续移动和碰撞，在途子弹继续，暂停新自动射击。客户端在基线后发送当前摇杆意图。
- **GAME_ENDED**　原比赛已自然结束，上来直接显示同一份结果。若在三帧入队后才结束，则三帧之后交付结束。按 matchId 幂等展示。每次合法握手均可领取到截止，创建或加入其他房间、撤销或过期后清除。自然结果最多保留 512 个玩家条目，满时先淘汰最早条目，截止取结束后 30 秒与尚存的首次断线截止的较早者。
- **授权失效**　HTTP 握手拒绝无效 Token；升级与登记之间发生撤销或到期时关闭 1008。重登得到独立会话。运行中撤销或到期结束为 PARTICIPANT_INELIGIBLE，恢复超时为 RECONNECT_TIMEOUT，二者均为 ABORTED。

建议每 10 秒发送 PING。扫描每秒检查合法活动，满 30 秒触发离线。从服务端首次识别真实离线开始另计 30 秒。在线替换沿用上次活动时间。已恢复但尚无合法上行期间再次掉线，沿用第一次断线截止。世界计算中的握手读取最近已接纳快照，客户端无需发送恢复请求或重试。

### 新连接上的完整消息顺序

以下为四种独立握手。登录、建房、双方 READY 和房主 START_GAME 可直接采用下节命令。运行中示例选择第一个逻辑步之前重连，便于核对飞机初始值。联调时用服务器返回的房间码和 matchId 替换示例值。

空闲时服务端发送一帧。

```json
{"version":1,"type":"IDLE","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{}}
```

等待中的房主真实断线后重连时，服务端发送一帧。

```json
{"version":1,"type":"ROOM_STATE","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{"state":"WAITING","difficulty":"MEDIUM","hostPlayerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","matchId":null,"members":[{"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","nickname":"房主","ready":false,"connected":true},{"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","nickname":"队友","ready":false,"connected":true}],"heartbeatIntervalMs":10000,"heartbeatTimeoutMs":30000,"reconnectGraceMs":30000}}
```

运行中的房主重连时，以下三条分别为服务器在新连接上的第 1、2、3 条下行消息。

```json
{"version":1,"type":"ROOM_STATE","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{"state":"RUNNING","difficulty":"MEDIUM","hostPlayerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","members":[{"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","nickname":"房主","ready":false,"connected":true},{"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","nickname":"队友","ready":false,"connected":true}],"heartbeatIntervalMs":10000,"heartbeatTimeoutMs":30000,"reconnectGraceMs":30000}}
```

```json
{"version":1,"type":"GAME_STARTED","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":2,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","worldWidth":512,"worldHeight":768,"tickMs":40}}
```

```json
{"version":1,"type":"SNAPSHOT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":3,"tick":0,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","players":[{"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","entityId":1,"x":170.0,"y":685.0,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":0,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":0,"invincible":false},{"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","entityId":2,"x":341.0,"y":685.0,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":0,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":0,"invincible":false}],"enemies":[],"bullets":[],"props":[],"boss":null}}
```

如果玩家现在已松杆，Android 的第一条上行是 CENTER，对应同一场比赛。

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","axisX":0,"axisY":0}}
```

若队友在房主离线时已击败 Boss，原登录重连后，服务器的第一条下行直接给出结算。此时进入结果页。

```json
{"version":1,"type":"GAME_ENDED","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":620,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","reason":"BOSS_DEFEATED","ranked":false,"results":[{"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","score":0,"bossDamage":100},{"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","score":100,"bossDamage":80}],"difficulty":"MEDIUM","outcome":"VICTORY","leaderboardEligible":true,"finalTick":620,"endedAtMs":1794800000000,"bossKillerPlayerId":"8b9d705e-9211-4791-9372-df476e0a0144"}}
```

## JSON 示例

以下为 R3 使用的 v1 消息，房间码、玩家 UUID、matchId、seq 和 tick 以真实响应为准。两个账号分别登录，以各自 Bearer 建立连接，上行 seq 各自从 1 开始。

A 创建、B 加入；各自发送 READY（seq=2）：

```json
{"version":1,"type":"CREATE_ROOM","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"difficulty":"MEDIUM"}}
```

```json
{"version":1,"type":"JOIN_ROOM","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{}}
```

```json
{"version":1,"type":"READY","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":2,"tick":null,"payload":{"ready":true}}
```

每段 JSON 分别作为一条文本消息发送。双方 READY 后由 A 发起开局请求。

```json
{"version":1,"type":"START_GAME","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":3,"tick":null,"payload":{}}
```

A 收到的下行示例（B 的下行 seq 独立）：

```json
{"version":1,"type":"GAME_STARTED","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":6,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","worldWidth":512,"worldHeight":768,"tickMs":40}}
```

A 转向后可持续持杆。观察到多个移动步后松杆发送第二帧，普通移动在游戏步采纳回中后停下。第三帧请求回中时向上冲刺。每行是一次独立发送。

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":4,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","axisX":0.6,"axisY":-0.8}}
```

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":5,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","axisX":0,"axisY":0}}
```

```json
{"version":1,"type":"ACTION_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":6,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","action":"DASH"}}
```

首步尚无移动输入时的真实模型投影示例：

```json
{"version":1,"type":"SNAPSHOT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":7,"tick":1,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","players":[{"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","entityId":1,"x":170.0,"y":685.0,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":0,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":0,"invincible":false},{"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","entityId":2,"x":341.0,"y":685.0,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":0,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":0,"invincible":false}],"enemies":[],"bullets":[],"props":[],"boss":null}}
```

B 使用自己下一条 seq 主动退出；双方显示真实分数并标识中止，不显示已上榜：

```json
{"version":1,"type":"LEAVE_ROOM","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":3,"tick":null,"payload":{}}
```

```json
{"version":1,"type":"GAME_ENDED","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":14,"tick":8,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","reason":"CANCELLED","ranked":false,"results":[{"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","score":0,"bossDamage":0},{"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","score":0,"bossDamage":0}],"difficulty":"MEDIUM","outcome":"ABORTED","leaderboardEligible":false,"finalTick":8,"endedAtMs":1794800000000,"bossKillerPlayerId":null}}
```

结束后双方可重新 CREATE_ROOM/JOIN_ROOM。旧 matchId 输入必须拒绝。握手后按首帧进入大厅、战斗或结算。自动化真实 Boss、失败和时限路径见 `CoopBattleNetworkIntegrationTest`，原网络回归见 `BattleNetworkIntegrationTest`；慢连接门闩测试见 `BattleNetworkConcurrencyTest`，两类证据分别记录。


### B07 非空战场字段示例

以下是 MEDIUM、seed=2、默认生产规则第 280 步，由真实 Core 经过生产 `BattleNetworkDto` 导出的字段摘录。玩家、敌机和 Boss 值完整；`bullets` 只展示一发英雄弹和一发敌弹，完整 DTO 有 26 发弹，正式 SNAPSHOT 包含全部当前子弹。`seq` 在此只演示信封格式；这不是网络抓包。双方已各对同一 Boss 造成 60 点伤害，Boss 剩余 HP=60。导出脚本及完整 JSON 保存在 B07 本地证据目录，真实双 WebSocket 验证见 [B07 指南](server/B07_SHARED_COOP_BATTLE_GUIDE.md#验证失败记录与原始证据)。

```json
{
  "version": 1,
  "type": "SNAPSHOT",
  "roomId": "K7P2XZ4gT9_q",
  "playerId": null,
  "seq": 285,
  "tick": 280,
  "payload": {
    "matchId": "0b44a8df-b723-4802-8724-ef23b6517bde",
    "players": [
      {
        "playerId": "705badfc-99b7-4bdb-a477-151bc1e7cb26",
        "entityId": 1,
        "x": 320.0,
        "y": 444.99999999999943,
        "width": 100,
        "height": 83,
        "hp": 970,
        "maxHp": 1000,
        "valid": true,
        "score": 40,
        "bossDamage": 60,
        "dashTicks": 0,
        "invincibleTicks": 0,
        "cooldownTicks": 0,
        "invincible": false
      },
      {
        "playerId": "8b9d705e-9211-4791-9372-df476e0a0144",
        "entityId": 2,
        "x": 191.0,
        "y": 444.99999999999943,
        "width": 100,
        "height": 83,
        "hp": 980,
        "maxHp": 1000,
        "valid": true,
        "score": 60,
        "bossDamage": 60,
        "dashTicks": 0,
        "invincibleTicks": 0,
        "cooldownTicks": 0,
        "invincible": false
      }
    ],
    "enemies": [
      {
        "entityId": 51,
        "ownerPlayerId": null,
        "kind": "MOB_ENEMY",
        "x": 391,
        "y": 47,
        "width": 75,
        "height": 50,
        "hp": 30,
        "maxHp": 30,
        "power": null,
        "valid": true
      }
    ],
    "bullets": [
      {
        "entityId": 44,
        "ownerPlayerId": "705badfc-99b7-4bdb-a477-151bc1e7cb26",
        "kind": "HERO_BULLET",
        "x": 320,
        "y": 238,
        "width": 10,
        "height": 25,
        "hp": null,
        "maxHp": null,
        "power": 30,
        "valid": true
      },
      {
        "entityId": 54,
        "ownerPlayerId": null,
        "kind": "ENEMY_BULLET",
        "x": 300,
        "y": 103,
        "width": 10,
        "height": 18,
        "hp": null,
        "maxHp": null,
        "power": 4,
        "valid": true
      }
    ],
    "props": [],
    "boss": {
      "entityId": 50,
      "ownerPlayerId": null,
      "kind": "BOSS_ENEMY",
      "x": 296,
      "y": 100,
      "width": 300,
      "height": 200,
      "hp": 60,
      "maxHp": 180,
      "power": null,
      "valid": true
    }
  }
}
```

<a id="b10-scores"></a>
## 在线成绩 REST 边界（未实现）

- `GET /api/v1/leaderboards?mode=COOP&difficulty=MEDIUM&page=0&size=20` 查询榜单。模式取 `SOLO` 或 `COOP`，按得分降序、完成时间升序和记录 ID 稳定排序，仅包含可排名记录。
- `GET /api/v1/me/matches?page=0&size=20` 查询已鉴权玩家的历史战绩。记录含对局 ID、难度、模式、得分、完成时间及成绩来源。跨设备比较通过共同榜单完成。
- `POST /api/v1/scores/solo` 接收单机 `clientMatchId`、`difficulty`、`score` 和 `finishedAtMs`。Android 首次保存时生成对局标识，断网或提交失败重试仍使用相同标识和内容。服务端按 `playerId + clientMatchId` 幂等写入，校验字段范围并拒绝同键异内容。补传前须恢复原提交身份。
- `COOP` 成绩由服务端内部按 `matchId + playerId` 写入，两名成员的记录在同一数据库事务提交。战场循环外用同一份不可变结算重试；单机上报接口只接受 `SOLO` 来源。对局结束、榜单记录及本地成绩的重试互相独立。

单机补传请求体示例。同一玩家重试时复用这份请求体。

```json
{"clientMatchId":"solo-local-42","difficulty":"MEDIUM","score":240,"finishedAtMs":1794224000000}
```

## 授权准入与客户端处理

连接登记与开局均在提交时复核资格。`now >= expiresAt` 即拒绝。断网后原 Token 仍有效时，重新握手并处理首帧。401 提示重新登录，1008 也可能表示同一玩家的连接已被替换。主动退出成功后清除本地凭据。离线退出只能先清本机凭据，服务器是否收到退出请求须另行确认。

在线授权拒绝可以在关闭前返回下面的 v1 消息。

```json
{"version":1,"type":"ERROR","roomId":null,"playerId":null,"seq":3,"tick":null,"payload":{"code":"UNAUTHENTICATED","message":"请重新认证并建立连接","requestSeq":2}}
```

## 版本记录

- `v1 / R3`（2026-11-19）服务端在握手后主动交付状态。新增 IDLE，退役上行 RESUME、RESUME_EXPIRED 及恢复专用 SERVER_BUSY 重试。开局容量不足仍可返回 SERVER_BUSY。历史 B09/R1/R2 的显式恢复仅适用于对应提交。

- `HTTP R2 / 战斗 v1`（2026-11-19）登录返回单 Token，Logout 改用 Bearer 空请求体，删除 Refresh 接口，服务重启后重新登录。WebSocket 继续使用七字段和显式 RESUME。以下记录为各分支当时的契约。

- `v1 / R1`（2026-11-19）调整已采纳 MOVE 的持续时间和离线位移。客户端改用松杆回中和重连后发送当前方向。协议继续使用 v1 七字段和双令牌，单 Token 与 v2 协议留待后续轮次。

- `v1 / B09`（2026-11-16，Draft #29，后端完成、Android 待确认）：新增真实 30 秒合法活动超时，heartbeatTimeoutMs 从 null 改为 30000；RESUME 增加原会话 RUNNING 的三帧全量基线与自然结果领取，允许初始 tick=0；增加 RECONNECT_TIMEOUT → ABORTED。正常 HTTP Refresh 轮换后新 WS 显式恢复，撤销不允许继承原局。七字段信封、REST 路径和既有字段名称保持，Android 须适配数值超时、tick=0/重复基线、新结束枚举和恢复状态机。下述旧版本记录按当时范围保留。

- `v1 / B07`（2026-11-16，后端增量，Android 待确认）：真实共享战斗、FIFO 方向 DASH、三档难度及一次权威结算。玩家新增分数/贡献/技能状态，enemies/bullets/boss 填入真实实体，results 填入双方成绩；新增自然结束原因、outcome/资格/finalTick/endedAtMs。保留七字段和既有字段类型，ranked 仍 false。Android 必须适配新增字段、非空数组和枚举；若组员已有严格旧解析器，双方先完成兼容审核再集成。

- `v1 / B06-D`（2026-11-16，后端最小网络契约，Android 待确认）：接入网络开局、MOVE/ACTION、显式两玩家 DTO、非排名结束与最小主动退出；统一有界异步 outbox、全连接 seq、原 Binding 投递及结束围栏。新增容量/内部异常错误语义，DASH 仅消费，不含冲刺、Boss、成绩或 RUNNING 恢复。

- `v1 / B06-C`（2026-11-15，内部实现）：补充内部授权、调度、终止的实际范围及 B06-D 顺序约束。该阶段当时的三种战斗请求继续返回 INVALID_INPUT；B06-D 现已按上文接线。

- `v1 / B06-B`（2026-11-14，内部实现，Draft PR）：完成双玩家权威摇杆与安全停止。v1 网络契约未变，原 MOVE JSON 仍是接线样例。

- `v1 / G03-S1/S2`（2026-11-14，已合入 main，Android 联调待验收）：统一 WAITING 在线授权门禁、认证失效 `UNAUTHENTICATED` / 1008、认证查询故障 `AUTH_SERVICE_UNAVAILABLE` / 1011，立即清 ready 并保留恢复窗口。S2 补强 cleanup 后的到期准入，#15～#20 顺序回归集成完成；未开放网络游戏输入。

- `v1 / G03 审查补录`（2026-11-14，修复前历史，现已由 S1/S2 更新）：记录在线授权缺口、旧授权拒绝目标、重认证/WAITING 恢复约束和待验证场景；未实现安全修复，未改变网络字段或新增错误/关闭码。#15～#20 继续受安全门禁阻塞，最终修复须同步实现、协议、Android 指南及真实测试证据。

- `v1 / B05.1`（2026-11-14，阶段记录，已合并）：用户在源码学习中发现旧目标坐标输入不符合 Android 360° 虚拟摇杆玩法。尚未对外开放的 MOVE 草案由 `targetX/targetY` 改为 `axisX/axisY`；旧坐标字段已被取代，不作为兼容别名。保留 v1 七字段信封、身份与 seq 规则、ACTION/DASH 语义。包内模型校验有限分量及 `[-1, 1]`，保留原始小数；明确 B06 的径向死区 0.1、单位方向、固定基础速度、方向保持/安全停止、同一步输入评审及两类有效期。真实移动、网络接线和 Android UI 均未在本次实现。

- `v1 / B04`（2026-11-12，阶段记录，已合并）：补充内部生命周期与未接线边界、START_GAME 仍拒绝的联调样例。公开信封/字段/错误码与 B03-A 一致；状态机规则不代表真实双人开局，仍待双方协议审核。

- `v1 / G03-S1`（2026-11-14，阶段记录，已合并）：增加在线房间命令授权复核、UNAUTHENTICATED/1008 与 AUTH_SERVICE_UNAVAILABLE/1011、认证拒绝时的 WAITING 生命周期和客户端重新认证规则；信封与房间操作字段不变。没有实现后台撤销扫描、心跳检测、高频输入授权或多实例支持。

- `v1 / B03-A`（2026-11-12，阶段记录，已合并）：实现 CREATE_ROOM/JOIN_ROOM/READY/LEAVE_ROOM/RESUME 和 ROOM_STATE；细化 12 位随机房间码、离开确认、CLOSED 销毁通知、30 秒恢复及错误码。heartbeatTimeoutMs 明确为 null（未实现检测），heartbeatIntervalMs=10000 只作建议。补充双客户端样例；保持七字段信封，尚待 Android 评审，未实现战场。

- `v1 / B02.2-A`（2026-11-12，阶段记录，已合并）：实现原生 WebSocket 安全握手、单玩家连接登记/替换及 PING/PONG；补充 4096 字节上限、序号与错误细则、关闭码和可执行联调样例。未实现房间、在线认证撤销推送或战场恢复，不宣称完成整个 B02.2。

- `v1 / B02-A2-A3`（2026-11-11，阶段记录，已合并）：正式账号替代未冻结的访客提案，五个 HTTP 入口及安全/轮换语义已实现。协议仍须 Android 审核；没有发布或实现后续 WebSocket/房间能力。

- `v1` 初始草案定义身份、房间、输入、快照、事件、重连和榜单边界。开始实现前双方确认坐标、节奏、长度限制和错误语义。协议变更与 JSON 样例同 PR 审核；冻结后的不兼容变更递增协议版本。
- `v1` 任务书同步草案（2026-11-09）拟新增输入 `matchId`、玩家实体 `entityId`、房间 `matchId`、事件对局标识和结算 `ranked`，并明确重连接管及成绩归属。变更会影响旧草案的模拟客户端。双方须评审字段、示例和结算规则后再冻结首版。
