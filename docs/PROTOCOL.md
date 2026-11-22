# 联机与排行榜协议草案

协议版本为 `1`，当前作为后端暂定开发基线；截至 2026-11-15，本仓库 Android 客户端仅有初始化骨架，队友仓库外进度及双方协议确认尚未核实，不能视为已联合验收或双方已批准。客户端开发时按会话与房间、战场与恢复、成绩三批联合验收对应部分。A2/A3 已实现下述正式账号 HTTP 与健康检查；B02.2-A 已实现原生 WebSocket 握手、单玩家连接替换及 PING/PONG。B03-A 已实现双人 WAITING 大厅与 30 秒断线恢复；战场网络、战斗恢复和战绩仍未实现。

安全状态（2026-11-14 G03-S2）：#22 安全修复已随 #15～#20 顺序合入 main，业务基线 `902403ffec472833810899072dc30dae9f237f29`。受保护 WAITING 命令在单 JVM 玩家协调锁下复核数据库授权，认证变更持锁至实际事务提交；数据库查询失败拒绝。具体授权准入、失效、关闭与恢复规则以下述已实现章节为准，见 [P-019 最终证据](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03-s2-integration)。不得把当前低频房间门禁扩展为未来高频游戏输入的已完成保证；40ms 循环不得查 MySQL。本协议仍是**后端暂定基线，Android 联调待验收**。

B06-A 的 Java 双玩家世界和只读视图已进入 main。B06-B 在 [Draft PR #23](https://github.com/kun520c/aircraft-war-android/pull/23) 完成内部权威移动、安全停止与按步复制快照，尚未合并 main。B06-C 分支已验证内部双玩家开局、共享调度和结束清理。当前网络收到 `START_GAME`、`MOVE_INPUT` 或 `ACTION_INPUT` 仍返回 `INVALID_INPUT`，战斗下行待 B06-D，v1 信封、字段与公开错误码沿用现状。[B06-C 实现与接线条件](server/B06_C_MATCH_LIFECYCLE_GUIDE.md)

## 正式账号 HTTP（A2/A3 已合并，待跨端审核）

所有字段、样例与错误顺序以 [认证设计第 3 节](server/ACCOUNT_AUTH_REDESIGN.md#3-已实现-http-契约) 为准，共同前缀 `/api/v1`：

- `POST /auth/register`：username/password/nickname，成功 201 返回 playerId/username/nickname/createdAt，username 冲突 409。
- `POST /auth/login`：username/password，成功 200 返回稳定身份与 tokenType/accessToken/expiresAt/refreshToken/refreshExpiresAt。未知、禁用、错误密码同为 401 INVALID_CREDENTIALS。
- `POST /auth/refresh`：只传 refreshToken，成功 200 同登录响应；access 与 refresh 同时轮换，绝对期限不延长。无效/过期/重放 401 INVALID_REFRESH_TOKEN。
- `POST /auth/logout`：只传 refreshToken，幂等 204，无实体；匹配的已消费或到期 refresh 也可撤销保留会话，不删除账号。
- `GET /me`：只接受有效 Access Bearer，成功 200 同注册四字段；匿名或无效 token 返回 401 UNAUTHENTICATED 并带 WWW-Authenticate: Bearer。

只接受 UTF-8 application/json 字符串字段，拒绝未知/重复字段、null、强制类型转换、多个根对象、畸形编码和压缩。请求上限按实际字节：register 4096、login 2048、refresh/logout 512。全部账号响应 no-store，错误仅 code/message；403 FORBIDDEN、413 REQUEST_TOO_LARGE、415 UNSUPPORTED_MEDIA_TYPE、429 RATE_LIMITED、503 AUTH_SERVICE_UNAVAILABLE/AUTH_BUSY 见设计。限流 429 带 Retry-After。

Token 为 aw_at_/aw_rt_ 加 43 位规范 Base64URL，数据库只留安全哈希。初始 Access 15 分钟、session/refresh 7 天。后登录替换旧会话；旧 refresh 重放撤销整个当前会话，包括并发刷新赢家的新凭据。客户端必须 single-flight 刷新，响应丢失后密码登录，不重复旧 refresh。退出仅清本地凭据时，不能宣称服务端撤销已完成。

### HTTP 联调样例

```json
{"username":"Pilot_01","password":"ExampleOnly_password_2026","nickname":"飞行员_A01"}
```

注册后登录请求：

```json
{"username":"pilot_01","password":"ExampleOnly_password_2026"}
```

刷新和退出的结构示例（此 token 固定且无效）：

```json
{"refreshToken":"aw_rt_BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBA"}
```

完整成功/错误响应样例见设计文件，安全的本机 HTTP 操作示例见开发指南。

## B02.2-A 已实现的通信范围（已合并，待跨端审核）

- 入口为 `GET /ws/v1/battle` 的原生 WebSocket Upgrade；只从一个 `Authorization: Bearer <accessToken>` 请求头认证。复用 HTTP 安全链与数据库 Access 校验，无/无效/过期/撤销凭据返回 HTTP 401、`UNAUTHENTICATED` 和 `WWW-Authenticate: Bearer`，不会升级连接。数据库不可用沿用 HTTP 503。
- 不接受 Query、Cookie、Basic 或 Refresh Token 作为认证来源。客户端不得把 Token 放入 URL；Query 中的 playerId 也不影响身份。握手路径要求 authenticated，保留默认同源检查，未开放跨域浏览器客户端。
- Spring 默认握手把 HTTP `Authentication` 作为 WebSocket principal；Handler 从其内部 `AuthenticatedPlayer` 取得真实 playerId。每个玩家只登记当前连接，新连接替换后关闭旧连接（1008）。旧关闭/错误回调只能条件删除自己的映射，不影响新连接。
- G03-S1 在连接登记前再次复核认证，并在 CREATE_ROOM/JOIN_ROOM/READY/LEAVE_ROOM/RESUME 前校验数据库中的当前 Access 哈希、账号状态、会话、版本及有效期。同玩家认证变更与这些操作在单 JVM 内串行化，认证事务提交完成后才释放协调锁。
- Access 到期、Refresh 轮换、退出、新登录、重放撤销及账号禁用均使旧授权失效。旧连接下一条房间命令返回 `ERROR / UNAUTHENTICATED` 并关闭 1008；认证查询失败返回 `ERROR / AUTH_SERVICE_UNAVAILABLE` 并关闭 1011。ERROR 的 requestSeq 对应来包合法数值序号。认证拒绝优先于该房间命令的业务/序号错误；失效授权绝不以业务校验失败为理由继续存活。
- 拒绝时立即阻止该连接后续命令、标记成员离线并清除 ready；网络发送/关闭在业务锁外。消息因网络故障或队列满可能无法送达，物理关闭没有时限保证，成员离线不等待关闭回调。保持原 WAITING 30 秒保留期、条件删除和 RESUME 规则。
- 空闲连接和 PING 不执行数据库复核，不新增后台认证扫描或撤销推送；已提交的准备状态不会在 HTTP 退出时立即重置，要等房间命令检测失效、连接替换或断线。B06-C 内部开局另外共同复核两个参与者，网络 START_GAME 仍待接线。静默断网心跳检测仍未实现。直接 SQL 禁用只保证下一次查询看到提交后拒绝，不参与应用锁的线性化。
- B02.2-A 基线只实现 `PING`；B03-A 在此基础上增加下节房间消息。`PING` 的 payload 仍必须为 `{}`，roomId/playerId/tick 仍必须为 null（即使玩家已在房间内）；PONG 的这三个字段也为 null，只带 requestSeq/serverTimeMs。

### G03 在线授权与重连约束（WAITING 已实现）

- Token 失效后停止使用旧凭据。Access 到期按 single-flight 刷新；refresh 失效、重放或刷新响应丢失则密码登录，不重复旧 refresh。新 WS 携带有效 Access，登记时再次查库并在 cleanup 后检查到期。
- Refresh 轮换、退出、新登录、重放撤销和禁用后的旧 WS，下一条房间命令以 `UNAUTHENTICATED` / 1008 拒绝；查询故障为 `AUTH_SERVICE_UNAVAILABLE` / 1011。拒绝同时清 ready 并按 WAITING 离线保留，不依赖物理关闭回调。ERROR 可能因传输失败而未送达，1008 也可能是连接替换，不能只凭关闭码区分原因。
- 客户端退出或刷新时主动停用/关闭旧 WS，原子保存新凭据。离线退出提示服务器撤销尚未确认；客户端配合不能代替服务端授权。服务端没有空闲扫描/HTTP 撤销主动通知，PING 不查库，不能用仍收到 PONG 推断授权有效。
- 新连接不自动恢复房间。有效身份重新握手后，新连接 seq 从 1 开始，在原 WAITING 剩余 30 秒窗口发送 RESUME，应用 ROOM_STATE 后重新准备；窗口从服务端识别断线开始，不因刷新重新获得完整窗口。
- 受协调认证变更与整次房间操作排序；到期按最终准入时钟判断，详见文末 G03-S2 规则。外部直接 SQL 只在下一次查询看到提交后拒绝，不享有同等线性化；多实例、未来排队输入/方向停止另行验收。

真实后端专项已覆盖 logout → 旧 READY 拒绝及 WAITING 恢复、refresh → 旧 JOIN 拒绝、延迟登记与旧回调、数据库故障与受控并发，见 [红绿矩阵](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03-s1)。Android 联调仍未执行；客户端应按上述实际行为验证错误展示与恢复流程。

### B02.2-A 输入、序号与错误细则

这些细则补齐原草案未规定的边界，不修改现有 v1 信封及错误码，该变更随 B02.2-A 合入 main，跨端验收待完成。

- 每条完整文本消息上限 **4096 UTF-8 字节**，包含空白与转义；分片合并后同样受限。同时设置容器会话的文本缓冲上限；超限关闭 1009，不保证 ERROR 回包。二进制应用消息不支持，关闭 1003。PING/PONG 是 JSON 消息类型，不是 WebSocket 控制帧。
- JSON 必须恰有信封的七个字段；拒绝缺失/额外/重复字段、多个根值、类型强转及深度超过 4 的输入。畸形 JSON、未知/未实现消息、非法字段或序号返回 ERROR/INVALID_INPUT，连接可继续使用；不回显原始报文。
- 上行 seq 必须为 1 至 9007199254740991 的整数。首个合法信封从 1 开始，之后严格增大，允许跳号；重复或倒退返回 STALE_SEQ。结构或首序号无效不占用序号；通过信封与序号校验后即占用序号，即使业务类型/内容未支持。下行 PONG/ERROR/ROOM_STATE 共用另一组从 1 开始的序号，新连接双方都重新计数。
- ERROR.payload.requestSeq 在可可靠提取合法整数时回传，否则为 null；畸形 JSON 不尝试猜测序号。整数 version 不等于 1 时返回 UNSUPPORTED_VERSION，再关闭 1008；非整数 version 作为 INVALID_INPUT。信封结构校验先于版本检查，版本检查先于连接序号顺序检查。
- 发生传输或发送错误时先条件清理映射，再尝试关闭（1011）；不依赖错误连接一定触发关闭回调。下行序号达到安全整数上限后关闭 1008，避免溢出。

可直接用于当前阶段的第一条消息与对应示例响应（时间仅为示例）：

```json
{"version":1,"type":"PING","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{}}
```

```json
{"version":1,"type":"PONG","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"requestSeq":1,"serverTimeMs":1794441600000}}
```

重复发送 seq=1 的示例响应：

```json
{"version":1,"type":"ERROR","roomId":null,"playerId":null,"seq":2,"tick":null,"payload":{"code":"STALE_SEQ","message":"消息序号已处理或过期","requestSeq":1}}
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
- `RESUME`：信封填原 roomId，payload 为 `{}`。必须是已保留的成员且未超时；恢复绑定当前连接并广播完整 ROOM_STATE。同一当前连接重复 RESUME 可幂等同步状态。
- 所有房间操作成功都使用 ROOM_STATE 同步，信封 roomId 为对应房间码，playerId/tick 为 null，payload 使用下文列出的字段。无需 PLAYER_JOINED/PLAYER_LEFT。离线成员不接收广播；已断开或被替换的连接不继续发送队列中的消息。
- 每条连接最多排队 256 条下行消息。慢连接队列满时停止接受其请求，丢弃积压消息，待当前网络发送返回后关闭 1013；过载时不保证 ERROR 回包。客户端可按正常断线恢复流程取得最新状态。这是队列容量保护，不是网络写超时或心跳检测。
- 房间消息的 ERROR 信封 roomId 统一为 null，不回显未验证的房间；payload.requestSeq 仍关联原请求。广播 ROOM_STATE 不带 requestSeq，客户端依据本连接递增 seq 应用完整状态。

### 断线、替换与到期

传输错误、发送失败、关闭回调或同账号连接替换会把原成员标为 `connected=false`、`ready=false`，从服务器识别离线时开始保留 **30 秒**，不关闭队友连接。新连接建立本身不会恢复成员在线状态，先发 RESUME；恢复前 READY/LEAVE_ROOM 返回 INVALID_STATE，CREATE_ROOM/JOIN_ROOM 也不能绕过保留归属。

恢复成功后 ready 仍为 false，需要重新准备。旧连接迟到关闭或错误回调不会删除当前连接，不会把已恢复成员再次标离线。反复建立新连接但不 RESUME 不延长原截止时间。

`now >= reconnectDeadline` 就不可恢复；处理新请求和建立新连接前会先清理到期成员。另有 Spring 每轮完成后间隔 1 秒的定时扫描，无请求时也清理，通知时间可能受调度和网络发送延迟影响。房主到期关闭房间，普通成员到期释放名额并重置房主准备。

ROOM_STATE 中 `heartbeatIntervalMs=10000` 只是建议客户端发送 JSON PING 的间隔；`heartbeatTimeoutMs=null` 明确表示**未实现心跳超时检测**，`reconnectGraceMs=30000` 是已实现的恢复窗口。无关闭/传输错误回调的静默网络黑洞不会因未收到 PING 自动离线，30 秒也不会从客户端实际掉网时间开始计算。不能把心跳建议值当作故障检测能力。

### 业务错误码

- `ROOM_FULL`：目标 WAITING 房间已占满两个位置。
- `NOT_IN_ROOM`：READY/LEAVE_ROOM 的目标不是发送者所属房间。
- `INVALID_STATE`：已有房间却又创建/加入、重复加入、目标房间不存在/已关闭，或新连接尚未 RESUME 就操作保留成员。
- `RESUME_EXPIRED`：指定房间没有该账号可恢复的成员身份，或窗口已到期；不泄露其他玩家的归属。
- `INVALID_INPUT`：未知或尚未实现消息、无效房间码、错误的 payload 字段/类型。非法身份字段、版本及序号继续遵守前节校验顺序。

未实现 START_GAME、MOVE_INPUT、ACTION_INPUT、SNAPSHOT、GAME_STARTED、PLAYER_JOINED/PLAYER_LEFT、战斗重连、排行榜、持久化房间和多实例共享。重启会丢失全部房间，客户端旧 RESUME 返回 RESUME_EXPIRED。在线授权边界以 G03-S1 条款为准；仅低频房间命令和连接登记复核 MySQL，未来高频输入和 40ms 循环不得调用此查库门禁，必须先完成独立授权代际/失效消费设计。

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

B 主动离开使用 seq=3、type=LEAVE_ROOM、payload={}；A/B 都收到只剩 A 的状态。若改为关闭 B 的网络连接，A 收到 B 离线且仍占位的状态；B 重新认证连接后发送：

```json
{"version":1,"type":"RESUME","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{}}
```

两端得到最新 ROOM_STATE。再由 A 使用尚未用过的 seq 发送 LEAVE_ROOM，可观察 CLOSED 通知。自动化的真实 HTTP/MySQL/WebSocket 样例位于 `BattleWebSocketIntegrationTest`。

## B04 内部生命周期规则（客户端行为不变）

RoomPhase 明确 `WAITING → RUNNING → FINISHED → CLOSED` 和 `WAITING → CLOSED`。B04 初始范围是等待房间关闭、大厅状态门禁和严格转换规则。B06-C 将 RUNNING/FINISHED 接入可信内部应用服务。具体方法、同步范围和验证层次见 [B04 学习指南](server/B04_ROOM_STATE_MACHINE_GUIDE.md)。

START_GAME 继续按未实现消息返回 `INVALID_INPUT`，不会产生 GAME_STARTED、matchId、tick 或快照。可沿前节双客户端样例先让双方准备，再用房主下一条合法 seq 发以下消息（房间码替换为真实值）：

```json
{"version":1,"type":"START_GAME","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":3,"tick":null,"payload":{}}
```

预期为 ERROR/INVALID_INPUT，payload.requestSeq=3，ERROR 信封 roomId=null；房间仍为 WAITING，之后按新 seq 继续 READY/LEAVE_ROOM/PING。下行 seq 取决于该连接已收消息，不固定写死。当前客户端不能主动触发 RUNNING 或 FINISHED。此说明未改变 JSON v1 字段、已有错误码及等待恢复语义，公共协议仍待双方审核。

## 连接与房间（当前大厅与后续战场约定）

1. 客户端先通过 `POST /api/v1/auth/register` 建立长期账号，再通过 `/auth/login` 获取 Access/Refresh Token。注册不自动登录；两名玩家使用不同 username，可同 nickname。playerId 跨登录保持不变；旧 `/api/v1/sessions` 统一 404，不作为兼容入口。
2. 客户端连接 `/ws/v1/battle`，握手带 `Authorization: Bearer <accessToken>`。服务端从会话确定身份，再校验房间成员资格。共享环境使用 HTTPS/WSS，令牌放请求头并从日志脱敏。
3. 房间码 `roomId` 是服务端生成的不透明字符串，容量为 2。创建者是房主。内部已定义 `WAITING → RUNNING → FINISHED → CLOSED` 规则；当前网络仍只提供 WAITING 及其关闭通知。仅 WAITING 接收新成员。双方准备后仍需内部服务实际开局，客户端入口待 B06-D。等待时房主离开则关闭，另一人离开则释放名额并重置房主的准备状态。WAITING 掉线超过保留期按离开处理。
4. 内部对局生成 `matchId`，一房一局。B06-C 对失去资格的对局执行安全中止，FINISHED 后立即 CLOSED。网络主动退出和终结通知由 B06-D 接入，心跳超时及 RUNNING 保留和恢复由 B09 定义。

## WebSocket 消息信封

每条消息是 UTF-8 JSON 对象，下列键均存在。

- `version` 是整数，当前为 `1`。
- `type` 是大写字符串，业务字段放在对象 `payload` 中，无业务字段时为 `{}`。
- `roomId` 是房间码。创建、房间外心跳和未知房间的错误返回 `null`；加入或重连填入目标房间码。
- `playerId` 是服务端分配的字符串。上行固定为 `null`；下行仅在事件指向某个玩家时填写，房间广播为 `null`。
- `seq` 是每条连接按方向分别递增的正整数，从 1 开始。新连接重新计数，重复或过期的上行消息拒绝。单个操作的错误回包可用 `payload.requestSeq` 关联原请求。
- `tick` 是非负整数，从初始战场状态 0 开始，随服务端快照、战斗事件与结束结果下发。上行和房间管理消息为 `null`。序号、步数和毫秒时间戳均限于 JSON 安全整数范围。

## 上行消息

- **已实现：**`CREATE_ROOM` 的 `difficulty` 取 `EASY`、`MEDIUM`、`HARD`。初始难度随房间建立，协作 Boss 联调用 `MEDIUM` 或 `HARD`。
- `JOIN_ROOM` 使用信封中的房间码，`READY` 的 `ready` 为布尔值，`LEAVE_ROOM` 无业务字段；`START_GAME` 无业务字段但尚未实现。
- **网络未接入，内部模型已实现：**`MOVE_INPUT` 的 payload 仅含当前 `matchId` 与 `axisX`、`axisY` 两个数值分量。各分量必须有限且在闭区间 `[-1, 1]`；X 负向左、正向右，Y 负向上、正向下。连续二维向量支持 360° 任意角度，不使用四方向或八方向枚举；`(0, 0)` 表示摇杆回中、停止普通移动。玩家身份取可信 WebSocket 会话，客户端不能指定权威坐标或最大移动速度。射击随共享规则自动推进。
- **未实现：**`ACTION_INPUT` 携带当前 `matchId` 与 `action` 字符串。初版为 `DASH`，服务端按玩家当前状态与冷却决定是否执行。
- `PING` 无业务字段，服务端以 `PONG` 回传 `requestSeq` 和 `serverTimeMs`。`RESUME` 携带信封房间码，无业务字段。

<a id="b06-joystick-movement"></a>
### B06 摇杆移动契约（B06-B 内部实现）

1. **方向与步长。** 原始分量在 `[-1, 1]`，由 `hypot(axisX, axisY)` 求长度。长度 ≤ 0.1 清除普通移动方向，包含精确回中。死区外归一化，任意角度同速。服务端每 40 ms 逻辑步以 240 逻辑单位/秒推进，空旷处走 9.6 单位。消息携带方向，权威中心由世界积分和钳制。晚到只计算一步。
2. **场地与精度。** 两架飞机独立移动，完整逻辑矩形留在 512 × 768 场地内。内部中心与快照保留小数。多人碰撞、冻结、减速和冲刺的整合留待后续战斗规则。
3. **持续方向与两类时限。** 队列 TTL 是 1000 ms。MOVE 控制时限为服务端成功入队起算 250 ms，达到时在步提交前清除。达到控制时限才消费的 MOVE 直接丢弃。空队列可沿用有效方向，DASH、PING 不刷新方向。未来客户端持杆刷新可用 50 ms 作为联调起点，频率与抖动容差待双方测量。
4. **资格检查。** 提交、消费及沿用方向均复核当前 RUNNING 对局、成员、连接和内存授权代际。连接替换、移除、关闭、成员控制解绑、Access 到期或应用内认证变更失效后，B06-C 在下一次步准入中止当前对局，空输入时也执行检查。已准入的计算允许完成，其结果由当前对局边界决定是否接纳。G03 的 WAITING 查库门禁独立保留。
5. **同一步顺序。** 依 FIFO 检查最多 32 项，保留 MOVE 和 DASH 的审计顺序。对每名玩家，最后一条有效 MOVE（含回中）决定该步普通移动。中间方向没有额外路径段。DASH 在 B06-B 只出队，不触发冲刺、位移或冷却。未来接入 DASH 时需按该动作的 FIFO 位置取前序有效方向，并以步首权威位置为起点；同一步的冲刺和普通位移组合规则另行评审。

MOVE 不含 `action`，ACTION/DASH 不含 `axisX/axisY`。网络 payload 解析和快照序列化随 B06-D 验证，战斗恢复待 B09。

### B06-C 内部顺序与 B06-D 接线要求

可信服务内部可以为双方 READY 的 WAITING 房间复核双玩家授权并开局。内部队列先接纳开始，随后接纳同一 `matchId` 的递增 tick 快照。结束封闭本局入口，在途结果随后到达时丢弃。已接纳快照最迟排在结束之前，队满允许丢快照。参与资格丧失后的安全中止释放两名玩家的房间归属。结果仅供服务内部读取。

B06-D 需在每连接 outbox 和实际发送中保证开始先于快照、同局 tick 递增、结束后无旧快照，并落实可信输入、运行中主动退出、断线或替换、认证失效与异常的最小关闭和客户端状态收尾。终止原因和关闭方式须经双方协议审核。Android 双机、WSS、部署、慢连接和负载待验收。

## 下行消息

- `ROOM_STATE` 携带 `state`、`difficulty`、`hostPlayerId`、`matchId`（开局前为 `null`）、`members`、`heartbeatIntervalMs`、`heartbeatTimeoutMs` 和 `reconnectGraceMs`。成员项包含 `playerId`、`nickname`、`ready` 和 `connected`。当前发送范围为 WAITING 大厅的状态变化和关闭通知。
- **以下战斗/辅助下行尚未实现：**`PLAYER_JOINED` / `PLAYER_LEFT` 携带 `nickname`，信封标记成员身份。`GAME_STARTED` 携带 `matchId`、`worldWidth`、`worldHeight` 和 `tickMs`，重连时可作为当前对局的元数据再次发送。
- `SNAPSHOT` 是完整战场状态，携带 `matchId`、`players`、`enemies`、`bullets`、`props` 和 `boss`。每个实体有稳定的 `entityId` 与中心坐标 `x`、`y`，ID 在同一对局内唯一且不复用。玩家项另含 `playerId`、`hp`、`maxHp`、`score`；同一玩家可用 `playerId` 跨连接识别。其余实体含 `kind`，敌机与 Boss 含 `hp`、`maxHp`。子弹携带创建它的 `ownerEntityId`，即使发射者已销毁也保留归属，`ownerPlayerId` 在敌弹上为 `null`。Boss 单独列出，无 Boss 时为 `null`。客户端按当前 `matchId` 及递增的 `tick` 应用快照。
- `GAME_EVENT` 携带 `matchId`、`eventId`、`eventType`、`entityId`，用于命中、Boss 出场或击毁、道具等音画效果。客户端按 `matchId + eventId` 去重；血量、得分与 Boss 状态以快照为准。
- `GAME_ENDED` 携带 `matchId`、`reason`、`ranked`、`results`（每项含 `playerId`、`score`）和 `endedAtMs`。客户端按 `matchId` 幂等展示。结果表示权威结算完成，榜单以数据库提交后的查询结果为准。
- `ERROR` 携带稳定的 `code`、可读的 `message`、`requestSeq`（无关联时为 `null`）。初稿错误码包括 `UNSUPPORTED_VERSION`、`UNAUTHENTICATED`、`NOT_IN_ROOM`、`ROOM_FULL`、`INVALID_STATE`、`INVALID_INPUT`、`STALE_SEQ` 和 `RESUME_EXPIRED`。对局不匹配返回 `INVALID_STATE`，未知消息或畸形 JSON 返回 `INVALID_INPUT`，版本不兼容时终止连接。

## 战场与结算提案

- 逻辑坐标原点在左上，x 向右、y 向下；以桌面 `512 × 768` 和 `40 ms` 固定步作为评审起点。房间每步按确定顺序消费输入、推进共享规则并生成不可变状态。双方按 `matchId + tick` 对照战场。快照频率可低于逻辑步频率，限流和广播节奏在 C04/C05 确认。
- 服务端按造成最后一次有效伤害的玩家归属击毁分数。同一步两人命中按核心定义的稳定处理顺序结算，敌机和 Boss 的死亡仅触发一次；同一玩家的击毁分数、升级分数等按对应规则累加。拟以两人累计分数触发协作 Boss，Android 可实时展示各自的分数与最终结果。团队成败和个人贡献由同一权威对局产生。
- 联机结束条件拟为普通/困难击毁首个 Boss（`BOSS_DEFEATED`）、两人均失去战斗能力（`ALL_PLAYERS_DOWN`）、简单模式达到约定时限（`TIME_LIMIT`）、主动离开（`PLAYER_LEFT`）或掉线超期（`RECONNECT_TIMEOUT`）。前两类与正常时限结束可进入榜单，退出/超期保留历史但不计排名。条件、分数归属、时限及异常场次资格须在 B07 前评审，单机沿用原结算规则。

## 战斗重连和去重提案（未实现）

- 保留期内使用同一玩家身份建立新连接并发送 `RESUME`。Access 过期先刷新，refresh 失效则密码登录原账号；WAITING 恢复已由 B03-A 实现，下述战场恢复待 B09 实现。服务端在房间循环中核验身份、接管成员连接并使旧连接及其待处理输入失效。掉线期间战场继续推进，离线玩家保留飞机与分数，停止采纳其输入及自动射击。
- 恢复方依次收到 `ROOM_STATE`，若在 `RUNNING` 再收到该局的 `GAME_STARTED` 和当前全量 `SNAPSHOT`，若已 `FINISHED` 则收到保留的 `GAME_ENDED`。过期或房间回收返回 `RESUME_EXPIRED`。客户端接管新连接后清除旧快照及插值缓存，以全量快照重建渲染，随后发送新的操作意图；旧连接的输入和音画事件无需重放。
- 房间执行者在应用输入时复核连接归属、当前 `matchId` 和可操作状态。连接 `seq` 只用于同一连接的去重，比分和成绩由对局标识关联。

## JSON 示例

房主创建普通难度房间，上行第一条消息。

```json
{"version":1,"type":"CREATE_ROOM","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"difficulty":"MEDIUM"}}
```

双方准备后服务端广播房间状态，以下为 A 连接的第 4 条下行消息（无其他请求插入）。示例玩家 ID 是占位值，实际为账号 UUID；本阶段双方准备后仍保持 WAITING。

```json
{
  "version": 1,
  "type": "ROOM_STATE",
  "roomId": "K7P2XZ4gT9_q",
  "playerId": null,
  "seq": 4,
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
    "heartbeatIntervalMs": 10000,
    "heartbeatTimeoutMs": null,
    "reconnectGraceMs": 30000
  }
}
```

以下均为未来战场提案样例，本阶段不会产生这些消息。房主开局后拟广播对局元数据。

```json
{"version":1,"type":"GAME_STARTED","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":7,"tick":null,"payload":{"matchId":"match-42","worldWidth":512,"worldHeight":768,"tickMs":40}}
```

开局后发送任意角度的摇杆方向，服务端决定实际位置。以下样例用于 B06 契约评审，当前发送仍返回 INVALID_INPUT。

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":4,"tick":null,"payload":{"matchId":"match-42","axisX":0.6,"axisY":-0.8}}
```

摇杆回中发送零向量，沿用同一连接递增的原始 seq：

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":5,"tick":null,"payload":{"matchId":"match-42","axisX":0,"axisY":0}}
```

服务端广播逻辑步 184 的状态，两名玩家共享同一 Boss。

```json
{
  "version": 1,
  "type": "SNAPSHOT",
  "roomId": "K7P2XZ4gT9_q",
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

以下 RESUME 信封与当前 WAITING 恢复相同，但战斗中恢复当前对局和战场快照尚未实现。

```json
{"version":1,"type":"RESUME","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{}}
```

两端收到同一份结算，以下为其中一条连接的消息。

```json
{
  "version": 1,
  "type": "GAME_ENDED",
  "roomId": "K7P2XZ4gT9_q",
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

## 在线成绩 REST 边界（未实现）

- `GET /api/v1/leaderboards?mode=COOP&difficulty=MEDIUM&page=0&size=20` 查询榜单。模式取 `SOLO` 或 `COOP`，按得分降序、完成时间升序和记录 ID 稳定排序，仅包含可排名记录。
- `GET /api/v1/me/matches?page=0&size=20` 查询已鉴权玩家的历史战绩。记录含对局 ID、难度、模式、得分、完成时间及成绩来源。跨设备比较通过共同榜单完成。
- `POST /api/v1/scores/solo` 接收单机 `clientMatchId`、`difficulty`、`score` 和 `finishedAtMs`。Android 首次保存时生成对局标识，断网或提交失败重试仍使用相同标识和内容。服务端按 `playerId + clientMatchId` 幂等写入，校验字段范围并拒绝同键异内容。补传前须恢复原提交身份。
- `COOP` 成绩由服务端内部按 `matchId + playerId` 写入，两名成员的记录在同一数据库事务提交。战场循环外用同一份不可变结算重试；单机上报接口只接受 `SOLO` 来源。对局结束、榜单记录及本地成绩的重试互相独立。

单机补传请求体示例。同一玩家重试时复用这份请求体。

```json
{"clientMatchId":"solo-local-42","difficulty":"MEDIUM","score":240,"finishedAtMs":1794224000000}
```

## G03-S2 授权准入时点

连接登记在房间清理后、replace 前复核期限；房间命令在清理及 payload 校验后、调用 RoomManager 前作最终到期判断。此处 now >= deadline 即拒绝，已在到期前获准的短操作允许完成；客户端不能以响应到达时间判断是否过期。认证变更与操作的玩家锁仍保持至事务完成或房间操作完成，保证范围仍仅单 JVM、受协调入口。

## G03-S1 Android 重新认证与连接恢复

1. 收到 UNAUTHENTICATED / 1008 时停止发送旧连接房间命令；1008 也可能表示同玩家连接替换，结合 ERROR/关闭原因处理，不能反复用旧 Access 重连。
2. Access 到期且仍持有当前 Refresh 时，客户端以 single-flight 串行刷新，原子替换 Access/Refresh。普通 Refresh 不改变 sessionId，但旧 Access 对应 WS 已失去房间权限，必须用新 Access 建立新连接。
3. HTTP logout、重新登录、Refresh 重放返回 INVALID_REFRESH_TOKEN 后按各自状态处理：主动退出清除凭据；被撤销或 Refresh 无效时重新登录。网络结果不明时不得并发重放已可能消费的 Refresh；严格重放会撤销赢家会话。
4. 新连接序号从 1 开始，在剩余 30 秒窗口内用原 roomId 发送 RESUME；建立连接不会自动恢复，也不会延长窗口。成功后 ready=false，重新准备。RESUME_EXPIRED 后回大厅重新创建/加入，不能静默重放旧 READY/LEAVE_ROOM。
5. AUTH_SERVICE_UNAVAILABLE / 1011 时展示服务暂不可用，退避后重新认证/建立连接；不要绕过错误沿用缓存身份提交操作。认证拒绝和网络关闭帧都可能丢失，客户端应容忍任一信号先到。
6. 未在 Android 真机验收；协议仍待双方审核。当前服务器不对空闲连接主动推送 HTTP 撤销事件，Android 主动退出应自行关闭 WS。

在线失效 ERROR 示例（七字段 v1）：

```json
{"version":1,"type":"ERROR","roomId":null,"playerId":null,"seq":3,"tick":null,"payload":{"code":"UNAUTHENTICATED","message":"请重新认证并建立连接","requestSeq":2}}
```

```json
{"version":1,"type":"ERROR","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"code":"AUTH_SERVICE_UNAVAILABLE","message":"请重新认证并建立连接","requestSeq":1}}
```

## 版本记录

- `v1 / B06-C`（2026-11-15，内部实现）：补充内部授权、调度、终止的实际范围及 B06-D 顺序约束。三种战斗请求继续返回 INVALID_INPUT，战斗下行待接线。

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
