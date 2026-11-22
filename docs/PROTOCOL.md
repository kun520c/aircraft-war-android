# 联机与排行榜协议草案

协议版本为 `1`，当前作为后端暂定开发基线；截至 2026-11-19，本仓库 Android 客户端仅有初始化骨架，队友仓库外进度及双方协议确认尚未核实，不能视为已联合验收或双方已批准。客户端开发时按会话与房间、战场与恢复、成绩三批联合验收对应部分。A2/A3 已实现下述正式账号 HTTP 与健康检查；B02.2-A 已实现原生 WebSocket 握手、单玩家连接替换及 PING/PONG。B03-A 已实现双人 WAITING 大厅与 30 秒断线恢复；B07 分支已扩展真实共享敌机、子弹、Boss、DASH 和权威结算；B09 已交付 RUNNING 恢复、心跳检测和正常 Refresh 续战（[Draft #29](https://github.com/kun520c/aircraft-war-android/pull/29)）；R1 已调整普通移动与断线行为，战绩持久化仍待 B10。当前入口见[中文文档导航](文档导航.md)。

安全状态（2026-11-14 G03-S2）：#22 安全修复已随 #15～#20 顺序合入 main，业务基线 `902403ffec472833810899072dc30dae9f237f29`。受保护 WAITING 命令在单 JVM 玩家协调锁下复核数据库授权，认证变更持锁至实际事务提交；数据库查询失败拒绝。具体授权准入、失效、关闭与恢复规则以下述已实现章节为准，见 [P-019 最终证据](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03-s2-integration)。低频房间门禁不自动证明高频游戏输入安全；B06-D 另用 Binding 内存复核及终止围栏，40ms 循环不查 MySQL。本协议仍是**后端暂定基线，Android 联调待验收**。

B06-A 已进入 main；B06-B/C/D、B07 和 B09 沿 Draft 依赖交付，尚未合并。B07 在 v1 七字段信封内兼容增加战斗与结果字段，保留现有字段名称/类型和错误处理。客户端需要支持非空实体数组、新增结束原因和结果对象，忽略未知新增字段；只接受 B06-D 精确 payload 字段数的客户端须同步升级。当前不是 Android 组员已确认，C05 审核及双机验收仍待完成。规则见 [B07 指南](server/B07_SHARED_COOP_BATTLE_GUIDE.md)，恢复/事务及实际测试见 [B09 指南](server/B09_运行中断线恢复与安全续战.md)。B09 保留 v1 七字段，heartbeatTimeoutMs 从 null 变为 30000，增加 RECONNECT_TIMEOUT 结束原因和 RUNNING/结果 RESUME 语义；Android 解析与生命周期须联合审核。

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
- G03-S1 在连接登记前再次复核认证，并在 CREATE_ROOM/JOIN_ROOM/READY/LEAVE_ROOM/RESUME/START_GAME 前校验数据库中的当前 Access 哈希、账号状态、会话、版本及有效期。同玩家认证变更与这些操作在单 JVM 内串行化，认证事务提交完成后才释放协调锁。
- Access 到期、Refresh 轮换、退出、新登录、重放撤销及账号禁用均使旧授权失效。旧连接下一条房间命令返回 `ERROR / UNAUTHENTICATED` 并关闭 1008；认证查询失败返回 `ERROR / AUTH_SERVICE_UNAVAILABLE` 并关闭 1011。扫描可能先关闭连接，因此不保证出现 ERROR；未收到错误不能证明命令已接受。ERROR 的 requestSeq 对应来包合法数值序号。认证拒绝优先于该房间命令的业务/序号错误；失效授权绝不以业务校验失败为理由继续存活。
- 拒绝时立即阻止该连接后续命令、标记成员离线并清除 ready；网络发送/关闭在业务锁外。消息因网络故障或队列满可能无法送达，物理关闭没有时限保证，成员离线不等待关闭回调。保持原 WAITING 30 秒保留期、条件删除和 RESUME 规则。
- PING 不执行数据库复核。B09 复用每秒扫描，检查当前 Binding 有效期/失效状态及最近合法活动；应用内认证变更在提交边界失效旧 Binding，扫描尝试关闭空闲旧连接。WAITING 的 ready 在离线清理时重置，RUNNING 按下节区分可恢复轮换与真正撤销。B06-D 网络开局仍退出单人边界后执行双人最终复核。直接 SQL 禁用只保证下次数据库查询看到提交后拒绝，不参与应用锁的线性化。
- B02.2-A 基线只实现 `PING`；B03-A 在此基础上增加下节房间消息。`PING` 的 payload 仍必须为 `{}`，roomId/playerId/tick 仍必须为 null（即使玩家已在房间内）；PONG 的这三个字段也为 null，只带 requestSeq/serverTimeMs。

### G03 在线授权与重连约束（WAITING 已实现）

- Token 失效后停止使用旧凭据。Access 到期按 single-flight 刷新；refresh 失效、重放或刷新响应丢失则密码登录，不重复旧 refresh。新 WS 携带有效 Access，登记时再次查库并在 cleanup 后检查到期。
- Refresh 轮换、退出、新登录、重放撤销和禁用后的旧 WS，下一条房间命令以 `UNAUTHENTICATED` / 1008 拒绝；查询故障为 `AUTH_SERVICE_UNAVAILABLE` / 1011。拒绝同时清 ready 并按 WAITING 离线保留，不依赖物理关闭回调。ERROR 可能因传输失败而未送达，1008 也可能是连接替换，不能只凭关闭码区分原因。
- 客户端退出或刷新时主动停用/关闭旧 WS，原子保存新凭据。离线退出提示服务器撤销尚未确认；客户端配合不能代替服务端授权。B09 已有内存失效/心跳扫描，但没有新增 HTTP 撤销消息类型；PING 不查库，不能用仍收到 PONG 推断授权有效。
- 新连接不自动恢复房间。有效身份重新握手后，新连接 seq 从 1 开始，在原 WAITING 剩余 30 秒窗口发送 RESUME，应用 ROOM_STATE 后重新准备；窗口从服务端识别断线开始，不因刷新重新获得完整窗口。
- 受协调认证变更与整次房间操作排序；到期按最终准入时钟判断，详见文末 G03-S2 规则。外部直接 SQL 只在下一次查询看到提交后拒绝，不享有同等线性化；多实例仍待验收；本 JVM 对排队输入复核 Binding。R1 中已采纳的方向由共享飞机持有。

真实后端专项已覆盖 logout → 旧 READY 拒绝及 WAITING 恢复、refresh → 旧 JOIN 拒绝、延迟登记与旧回调、数据库故障与受控并发，见 [红绿矩阵](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03-s1)。Android 联调仍未执行；客户端应按上述实际行为验证错误展示与恢复流程。

### B02.2-A 输入、序号与错误细则

这些细则补齐原草案未规定的边界，不修改现有 v1 信封及错误码，该变更随 B02.2-A 合入 main，跨端验收待完成。

- 每条完整文本消息上限 **4096 UTF-8 字节**，包含空白与转义；分片合并后同样受限。同时设置容器会话的文本缓冲上限；超限关闭 1009，不保证 ERROR 回包。二进制应用消息不支持，关闭 1003。PING/PONG 是 JSON 消息类型，不是 WebSocket 控制帧。
- JSON 必须恰有信封的七个字段；拒绝缺失/额外/重复字段、多个根值、类型强转及深度超过 4 的输入。畸形 JSON、未知/未实现消息、非法字段或序号返回 ERROR/INVALID_INPUT，连接可继续使用；不回显原始报文。
- 上行 seq 必须为 1 至 9007199254740991 的整数。首个合法信封从 1 开始，之后严格增大，允许跳号；重复或倒退返回 STALE_SEQ。结构或首序号无效不占用序号；通过信封与序号校验后即占用序号，即使业务类型/内容未支持。所有下行（包括 PONG/ERROR/ROOM_STATE/GAME_STARTED/SNAPSHOT/GAME_ENDED）共用另一组从 1 开始的序号，新连接双方都重新计数。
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
- 每条连接最多排队 256 条消息，全部消息由异步发送器处理。快照容量不足允许丢弃新快照；关键消息无法入队则立即撤销资格，清积压并关闭 1013，不保证 ERROR/结束必达。单进程最多保留 128 条连接发送状态（含等待在途发送退出的旧连接），8 个工作线程、最多 128 个待执行任务、每连接最多一个 drain；无重复 pendingSends 队列。Tomcat 阻塞写超时为 2000 ms。WAITING 按原窗口恢复；B09 RUNNING 可恢复传输故障进入 30 秒离线窗口。容量限制与下述心跳检测各自生效。
- 房间消息的 ERROR 信封 roomId 统一为 null，不回显未验证的房间；payload.requestSeq 仍关联原请求。广播 ROOM_STATE 不带 requestSeq，客户端依据本连接递增 seq 应用完整状态。

### 断线、替换与到期

传输错误、发送失败、关闭回调或同账号连接替换会把原成员标为 `connected=false`、`ready=false`，从服务器识别离线时开始保留 **30 秒**，不关闭队友连接。新连接建立本身不会恢复成员在线状态，先发 RESUME；恢复前 READY/LEAVE_ROOM 返回 INVALID_STATE，CREATE_ROOM/JOIN_ROOM 也不能绕过保留归属。

恢复成功后 ready 仍为 false，需要重新准备。旧连接迟到关闭或错误回调不会删除当前连接，不会把已恢复成员再次标离线。反复建立新连接但不 RESUME 不延长原截止时间。

`now >= reconnectDeadline` 就不可恢复；处理新请求和建立新连接前会先清理到期成员。另有 Spring 每轮完成后间隔 1 秒的定时扫描，无请求时也清理，通知时间可能受调度和网络发送延迟影响。房主到期关闭房间，普通成员到期释放名额并重置房主准备。

ROOM_STATE 中 `heartbeatIntervalMs=10000` 是建议 JSON PING 间隔，B09 的 `heartbeatTimeoutMs=30000` 是真实合法活动超时，`reconnectGraceMs=30000` 是识别离线后另起的恢复窗口。连接认证登记时初始化活动时间，只有当前有效内存授权下被接纳的合法应用消息更新；无效 JSON、旧 seq、错误 payload、未知类型和无效授权不能续命。每秒扫描在 `now >= lastActivity + 30000ms` 时立即移除输入资格并尝试关闭物理连接，不依赖 TCP 回调。实际通知会受扫描/网络延迟影响；窗口从服务端首次确认离线起算，不从客户端实际掉网时刻起算。PING/PONG 不是数据库认证或 Token 续期。

### 业务错误码

- `ROOM_FULL`：目标 WAITING 房间已占满两个位置。
- `NOT_IN_ROOM`：READY/LEAVE_ROOM 的目标不是发送者所属房间。
- `INVALID_STATE`：已有房间却又创建/加入、重复加入、目标房间不存在/已关闭，或新连接尚未 RESUME 就操作保留成员。
- `RESUME_EXPIRED`：指定房间没有该账号可恢复的成员身份，或窗口已到期；不泄露其他玩家的归属。
- `INVALID_INPUT`：未知或尚未实现消息、无效房间码、错误的 payload 字段/类型。非法身份字段、版本及序号继续遵守前节校验顺序。

B06-D 已接入下节战斗消息。PLAYER_JOINED/PLAYER_LEFT、GAME_EVENT、排行榜、持久化房间及多实例共享仍未实现；战斗恢复见 B09 章节。重启丢失房间，旧 RESUME 返回 RESUME_EXPIRED。仅低频命令、连接登记与最终双人开局复核 MySQL；高频输入和 40 ms 循环使用当前 Binding、原会话、成员、matchId 和期限进行内存资格复核。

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

## B06-D 网络开局和最小终止（后端实现，跨端待审核）

四态为 `WAITING → RUNNING → FINISHED → CLOSED`。FINISHED 后立即 CLOSED，释放房间和两个玩家索引；B09 只另存短时有界的自然 MatchResult，不保留关闭的房间/loop。READY 不自动开局。房主使用当前可信连接发送有效房间码、`payload={}` 的 START_GAME，只有双方在线、READY 且双人最终授权有效时才能发布唯一对局。非房主、单人、未准备、并发重复请求返回 INVALID_STATE；候选或授权失败不发布世界，也不修改 WAITING 成员准备状态（认证拒绝后的断线清理仍按安全规则发生）。

START_GAME 先维持认证拒绝优先级，在短临界区认领原始连接 seq；退出连接/房间锁和单玩家授权边界后，执行双人认证及原子发布。认证失败返回 UNAUTHENTICATED 并关闭 1008；查询失败返回 AUTH_SERVICE_UNAVAILABLE 并关闭 1011。任一参与者授权失败都可拒绝开局；错误不透露另一人的凭据。容量不足为 SERVER_BUSY，候选资源回收；构造等内部异常为 INTERNAL_ERROR 并关闭 1011。

RUNNING 的 LEAVE_ROOM 沿用同一七字段信封和空 payload，以当前 roomId 表达主动退出。服务内重新核验认领时的原 Binding、原 roomId/matchId/loop 与成员身份后结束；旧请求不能作用于下一局。WAITING 的离开和 30 秒 RESUME 语义保持。

断线、发送失败、连接替换、Access 到期及正常 Refresh 在 B09 中进入可恢复离线；Logout、新登录、重放撤销、禁用和绝对会话到期仍安全中止原局。有效参与者接收 GAME_ENDED；无效原连接没有绕过授权补发的特权，新连接须显式 RESUME 才取得投递资格。已准入的单次发送/游戏步允许完成，恢复提交之后旧输入/Flight 不能重新接管。网络故障不承诺终止消息必达。连接关闭时先停止本地输入并尝试合法恢复；收到 GAME_ENDED 才幂等封闭本局、清缓存并忽略旧快照。具体截止、结果和撤销见 B09 章节。

## WebSocket 消息信封

每条消息是 UTF-8 JSON 对象，下列键均存在。

- `version` 是整数，当前为 `1`。
- `type` 是大写字符串，业务字段放在对象 `payload` 中，无业务字段时为 `{}`。
- `roomId` 是房间码。创建、房间外心跳和未知房间的错误返回 `null`；加入或重连填入目标房间码。
- `playerId` 是服务端分配的字符串。上行固定为 `null`；下行仅在事件指向某个玩家时填写，房间广播为 `null`。
- `seq` 是每条连接按方向分别递增的正整数，从 1 开始。新连接重新计数，重复或过期的上行消息拒绝。单个操作的错误回包可用 `payload.requestSeq` 关联原请求。
- `tick` 是非负整数，从初始战场状态 0 开始，随服务端快照、战斗事件与结束结果下发。上行和房间管理消息为 `null`。序号、步数和毫秒时间戳均限于 JSON 安全整数范围。

## 上行消息

- CREATE_ROOM、JOIN_ROOM、READY、PING、RESUME 的字段沿用上述大厅契约；difficulty 驱动 B07 的 EASY/MEDIUM/HARD 生命、生成、射击和 Boss 参数。
- START_GAME：有效当前 roomId，payload 严格为 `{}`，房主当前连接发起。
- MOVE_INPUT：payload 严格为 `{"matchId":"当前局 UUID","axisX":0.6,"axisY":-0.8}`。分量必须为有限数值且在 [-1,1]，拒绝字符串、NaN、Infinity、未知/多余字段。playerId 仅从已认证会话取得，上行 playerId/tick 必须为 null。不接受坐标、伤害或客户端速度。
- ACTION_INPUT：payload 严格为 `{"matchId":"当前局 UUID","action":"DASH"}`，不接受其他动作或坐标。B07 已实现权威冲刺、独立冷却和无敌窗口，精确顺序见下节。死亡或冷却中的动作不产生额外效果；重放 seq 仍拒绝。
- LEAVE_ROOM：当前 roomId，payload 严格为 `{}`。WAITING 按大厅规则离开，RUNNING 的合法参与者主动结束本局。RESUME 支持 WAITING、原会话 RUNNING 恢复和短时自然结果领取，payload 均为 `{}`，客户端不能指定 playerId、Binding 或 matchId。

MOVE/ACTION 与 PING、房间命令共享原始连接 seq。输入队列每房 128 项、每步最多检查 32 项；每玩家每固定秒最多 100 次输入尝试。限流返回 RATE_LIMITED、队满返回 INPUT_QUEUE_FULL，已消费原始 seq 不能重放。旧 session/Binding、错误 roomId/matchId、非成员、已停止 loop 或过期资格返回 INVALID_STATE，失效后的已排队输入在步准入丢弃。

<a id="b06-joystick-movement"></a>
<a id="r1-movement"></a>
### 摇杆移动与断线（v1，R1）

1. **方向与步长。** 原始分量在 `[-1, 1]`，由 `hypot(axisX, axisY)` 求长度。长度 ≤ 0.1 清除普通移动方向，包含精确回中。死区外归一化，任意角度同速。服务端每 40 ms 逻辑步以 240 逻辑单位/秒推进，空旷处走 9.6 单位。消息携带方向，权威中心由世界积分和钳制。晚到只计算一步。
2. **场地与精度。** 两架飞机独立移动，完整逻辑矩形留在 512 × 768 场地内。内部中心与快照保留小数。B07 碰撞沿用旧整数命中盒投影；小数中心始终是积分来源，不会因投影或冲刺回跳。多人道具、冻结/减速暂缓。
3. **持续方向。** 每步只采纳仍有效的 MOVE。没有新 MOVE 时继续沿上次方向移动，松杆发送 `(0,0)`，被游戏步采纳后停车。MOVE 与 DASH 排队达到 1000 ms 同样丢弃。B06-B 至 B09 的 250 ms 方向期限已成为历史。
4. **资格检查。** 入队和游戏步取出输入时，分别校验当前对局、成员、连接和 Binding。断线后清除旧连接待采纳的输入。已准入的游戏步可以完成，后续步沿已生效的方向移动。即使队列为空，服务端也检查会话资格和恢复截止时间。
5. **同一步顺序。** 依 FIFO 检查最多 32 项，保留 MOVE 和 DASH 的审计顺序。对每名玩家，最后一条有效 MOVE（含回中）决定该步普通移动。中间方向没有额外路径段。B07 在 DASH 的 FIFO 位置捕获前序有效方向，以步首精确坐标为起点。每玩家本步首个有效动作决定冲刺方向，后面的 MOVE 不改变这次冲刺。冲刺覆盖该步普通位移，沿固定方向每步 25 单位、持续 6 步（240ms）；回中时向上。结束当步进入 6 步无敌计数，随后各步先递减再碰撞，减到 0 当步可受伤并置冷却 125 步（5 个逻辑秒）。冷却步首仍大于 0 的请求拒绝生效，归零后下个动作才可触发。没有旧单机的位置恢复；冷却、无敌与位移以快照为准。

MOVE 不含 `action`，ACTION/DASH 不含 `axisX/axisY`。B06-D 已严格解析 payload 并单独映射网络 DTO；战斗恢复已由下节 B09 接入。

### 内部 FIFO、outbox 与终止顺序

单一 Spring 事件消费者读取容量 256 的内部 FIFO，锁外转换 DTO，再进入每连接统一 outbox；游戏线程不发送网络。开局保存原双方 Binding 的投递上下文（最多 256 份），结束事件处理后回收。原房间索引删除后仍可向有效参与者投递，不能转投新房间；B09 只在显式恢复提交中更新本局收件人。

每连接先发送 GAME_STARTED，再发送同局严格递增 tick 的 SNAPSHOT。内部结束立即封闭已出队/已排队快照的后续准入；结束事件进入 outbox 时清除尚未发送的本局普通快照；B09 恢复三帧中的全量基线保留在紧随其后的自然结束之前。已经准入的单次发送返回后，才能发送 GAME_ENDED。所有消息在同一个串行发送路径生成全连接 seq，快照可能跳 tick，但已发送的 seq 连续递增。关键消息不能安全排队或发送时关闭连接，不无限重试。投递转换异常关闭受影响连接、终止相应局并继续消费其他事件；不可恢复的消费者故障停止战斗服务并清理投递上下文，记录有限日志。

## 下行消息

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
6. 主动退出继续用 CANCELLED → ABORTED；PARTICIPANT_INELIGIBLE、RECONNECT_TIMEOUT、STEP_FAILED、RESULT_FAILED、SCHEDULER_FAILED、SHUTDOWN 也为 ABORTED、资格 false。旧内部 COMPLETED 是手动生命周期结束，仍归 ABORTED，不能伪装为自然胜利。正常 Refresh/Access 到期使原 Binding 失效，但 B09 保留原局用于合法续接；绝对会话期限不延长。
7. 步结果与结束在同一个 RoomManager Monitor 内竞争。退出先取得结束权，则在途步全部丢弃，结果使用此前已接纳状态；自然步先接纳并结束，则之后退出不能改变结果。内部快照队列满可以丢帧，但仍接纳最新权威状态，结束使用预留槽位，不丢最终分数。世界计算继续只受原 CAS 保护，不在共享锁内碰撞、查库或发网络。

<a id="战斗重连和去重提案未实现"></a>
<a id="b09-running-recovery"></a>
## B09 已实现的心跳、运行中恢复与安全续战

1. **两个独立时间段。** 最近合法活动满 30 秒由原每秒扫描认定超时；从首次确认可恢复离线起另保留 30 秒。传输关闭、发送失败、同账号有效连接替换及正常轮换也可直接触发离线。`now >= reconnectDeadline` 拒绝恢复；反复新建 WS 不延期。PING 建议每 10 秒，非法消息不能更新活动时间；物理 TCP 仍开着也会被检测。
2. **离线仍是原比赛。** 保留 roomId、matchId、飞机和玩家成绩。离线飞机沿最后采纳的普通方向移动，若该方向是 CENTER 就停在原地。旧连接不能提交 MOVE/DASH，清理待处理输入及准入记录。已经开始的 DASH 按原规则走完，再恢复普通方向。新自动射击暂停，在途子弹继续飞行并按原归属结算。边界、伤害、死亡和队友的战斗继续按步处理。
3. **新连接显式恢复。** 有效 Access 握手并重新数据库复核，新连接 seq 从 1 开始；向原 roomId 发 RESUME、payload={}、playerId/tick=null。RUNNING 必须是原 sessionId/authVersion，且当前 Binding 未替换、原局/成员及期限仍有效；不能仅凭 playerId 恢复。成功原子更新控制、participants、MatchDelivery 和 Flight。正在计算或尚未接纳的游戏步返回 SERVER_BUSY，使用下一 seq 退避重试；不得重发旧 seq 或先发战斗输入。
4. **接收顺序。** 恢复者依次取得完整 ROOM_STATE → 同 matchId 的 GAME_STARTED → 最新已接纳不可变 settledWorld 对应的全量 SNAPSHOT；未产生第一步时 tick=0。之后只接纳更大的实时 tick。清旧插值/实体缓存，以全量状态重建；新连接可用当前摇杆方向或 CENTER 覆盖原方向。重复同一有效连接 RESUME 是幂等状态同步，可能再次收到相同 tick 的基线，不重置世界/控制/期限；旧 Flight 的迟到快照不能覆盖新基线。恢复基线不会被紧随其后的 GAME_ENDED 清掉；替换/撤销仍能阻止尚未发送的恢复帧。
5. **正常 HTTP Refresh。** `/api/v1/auth/refresh` 仍 single-flight 轮换 Access/Refresh，sessionId/authVersion 不变；旧 Access 新鉴权和新操作拒绝。提交前先失效旧 Binding、标 pending 并停止旧控制；提交完成后只有数据库重新确认有效的凭据可建 WS/RESUME。新 WS 仍需显式恢复，不新增 REAUTH。轮换前失败不触碰游戏；围栏后回滚不复活旧 Binding，原凭据须重新查库建连接；提交结果不明也不能凭缓存推断成功。响应丢失不得重放旧 Refresh；密码重登产生新会话，不能继承原 RUNNING。
6. **真正撤销与截止。** Logout、新登录替换、禁用、Refresh 重放在协调事务边界拒绝旧操作，成功撤销后结束原局；绝对会话到期亦不准恢复。恢复窗口到期：RECONNECT_TIMEOUT → ABORTED，leaderboardEligible=false、ranked=false，资源只回收一次。主动退出、自然结束和超时在同一生命周期锁竞争；已准入的步/发送边界不能解释为恢复后允许旧授权操作。
7. **离线期间自然结果。** 队友击败 Boss或双方阵亡等自然结束不等重连；房间与运行时正常回收。服务器最多保留 512 个按账号/原 sessionId/authVersion 隔离的不可变结果条目，期限取结束后 30 秒与该成员原离线截止的较早者，容量满淘汰最早条目。合法 RESUME 直接返回对应 GAME_ENDED，不伪造 RUNNING 三帧。到期/淘汰/不匹配/已进入新房返回 RESUME_EXPIRED；创建/加入新房、撤销及扫描清理旧结果。主动退出、安全中止和恢复超时不生成可领取结果。
8. **边界。** 单 JVM 内存能力，重启丢失；数据库查询在玩家协调锁内、共享 Monitor 外，40 ms 循环不查库。原有有界队列、8 个发送线程、单 drain 和结束预留容量不变。这里只保证后端已测路径，Android UI/双真机、WSS、跨 JVM 和持续压测待验收。源码、事务异常和真实网络证据见 [B09 中文指南](server/B09_运行中断线恢复与安全续战.md)。

## JSON 示例

以下为 B07/B09 可执行结构，房间码、玩家 UUID、matchId、seq 和 tick 以真实响应为准。两个账号分别登录，以各自 Bearer 建立连接，上行 seq 各自从 1 开始。

A 创建、B 加入；各自发送 READY（seq=2）：

```json
{"version":1,"type":"CREATE_ROOM","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"difficulty":"MEDIUM"}}
{"version":1,"type":"JOIN_ROOM","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{}}
{"version":1,"type":"READY","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":2,"tick":null,"payload":{"ready":true}}
```

上述每一行是独立文本消息，不能将多个 JSON 根值一次发送。双方 READY 后由 A 发起：

```json
{"version":1,"type":"START_GAME","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":3,"tick":null,"payload":{}}
```

A 收到的下行示例（B 的下行 seq 独立）：

```json
{"version":1,"type":"GAME_STARTED","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":5,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","worldWidth":512,"worldHeight":768,"tickMs":40}}
```

A 转向后可持续持杆。观察到多个移动步后松杆发送第二帧，普通移动在游戏步采纳回中后停下。第三帧请求回中时向上冲刺。每行是一次独立发送。

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":4,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","axisX":0.6,"axisY":-0.8}}
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":5,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","axisX":0,"axisY":0}}
{"version":1,"type":"ACTION_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":6,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","action":"DASH"}}
```

首步尚无移动输入时的真实模型投影示例：

```json
{"version":1,"type":"SNAPSHOT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":6,"tick":1,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","players":[{"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","entityId":1,"x":170.0,"y":685.0,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":0,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":0,"invincible":false},{"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","entityId":2,"x":341.0,"y":685.0,"width":100,"height":83,"hp":1000,"maxHp":1000,"valid":true,"score":0,"bossDamage":0,"dashTicks":0,"invincibleTicks":0,"cooldownTicks":0,"invincible":false}],"enemies":[],"bullets":[],"props":[],"boss":null}}
```

B 使用自己下一条 seq 主动退出；双方显示真实分数并标识中止，不显示已上榜：

```json
{"version":1,"type":"LEAVE_ROOM","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":3,"tick":null,"payload":{}}
{"version":1,"type":"GAME_ENDED","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":14,"tick":8,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","reason":"CANCELLED","ranked":false,"results":[{"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","score":0,"bossDamage":0},{"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","score":0,"bossDamage":0}],"difficulty":"MEDIUM","outcome":"ABORTED","leaderboardEligible":false,"finalTick":8,"endedAtMs":1794800000000,"bossKillerPlayerId":null}}
```

结束后双方可重新 CREATE_ROOM/JOIN_ROOM。旧 matchId 输入必须拒绝。WAITING 与 RUNNING RESUME 均使用 roomId 和空 payload，RUNNING 的同会话规则及自然结果见 B09 章节。自动化真实 Boss、失败和时限路径见 `CoopBattleNetworkIntegrationTest`，原网络回归见 `BattleNetworkIntegrationTest`；慢连接门闩测试见 `BattleNetworkConcurrencyTest`，两类证据分别记录。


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

## G03-S2 授权准入时点

连接登记在房间清理后、replace 前复核期限；房间命令在清理及 payload 校验后、调用 RoomManager 前作最终到期判断。此处 now >= deadline 即拒绝，已在到期前获准的短操作允许完成；客户端不能以响应到达时间判断是否过期。认证变更与操作的玩家锁仍保持至事务完成或房间操作完成，保证范围仍仅单 JVM、受协调入口。

## G03-S1 Android 重新认证与连接恢复

1. 收到 UNAUTHENTICATED / 1008 时停止发送旧连接房间命令；1008 也可能表示同玩家连接替换，结合 ERROR/关闭原因处理，不能反复用旧 Access 重连。
2. Access 到期且仍持有当前 Refresh 时，客户端以 single-flight 串行刷新，原子替换 Access/Refresh。普通 Refresh 不改变 sessionId，但旧 Access 对应 WS 已失去房间权限，必须用新 Access 建立新连接。
3. HTTP logout、重新登录、Refresh 重放返回 INVALID_REFRESH_TOKEN 后按各自状态处理：主动退出清除凭据；被撤销或 Refresh 无效时重新登录。网络结果不明时不得并发重放已可能消费的 Refresh；严格重放会撤销赢家会话。
4. 新连接序号从 1 开始，在剩余 30 秒窗口内用原 roomId 发送 RESUME；建立连接不会自动恢复，也不会延长窗口。WAITING 恢复后 ready=false，重新准备；RUNNING 按 B09 接收三帧基线后继续原局。RESUME_EXPIRED 后回大厅重新创建/加入，不能静默重放旧 READY/LEAVE_ROOM。
5. AUTH_SERVICE_UNAVAILABLE / 1011 时展示服务暂不可用，退避后重新认证/建立连接；不要绕过错误沿用缓存身份提交操作。认证拒绝和网络关闭帧都可能丢失，客户端应容忍任一信号先到。
6. 未在 Android 真机验收；协议仍待双方审核。B09 扫描会清理失效空闲连接，但没有单独 HTTP 撤销消息类型；Android 主动退出仍应自行关闭 WS。

在线失效 ERROR 示例（七字段 v1）：

```json
{"version":1,"type":"ERROR","roomId":null,"playerId":null,"seq":3,"tick":null,"payload":{"code":"UNAUTHENTICATED","message":"请重新认证并建立连接","requestSeq":2}}
```

```json
{"version":1,"type":"ERROR","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"code":"AUTH_SERVICE_UNAVAILABLE","message":"请重新认证并建立连接","requestSeq":1}}
```

## 版本记录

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
