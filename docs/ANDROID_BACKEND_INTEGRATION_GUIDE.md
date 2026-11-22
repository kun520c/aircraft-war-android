# Android 与 Java 后端交接指南

更新于 2026-11-19。读者是 Android 负责人及其编程工具。网络字段、错误优先级与版本以 [PROTOCOL.md](PROTOCOL.md) 为权威；本文用于开发导航。v1 是**后端暂定基线，Android 联调待验收**；本仓库目前只有 Android 初始化骨架，队友仓库外的实际进度与协议确认尚未核实。示例中的 token、ID 和时间均为占位值。

## 先确认交付状态

- #22 安全修复及 #15～#21 已合并；截至 2026-11-16，main 为 `10fafc1a225640cb13aeb2120b543ec740f7479f`（业务集成提交 `902403f`）。账号 HTTP、Bearer 握手、PING/PONG、两人 WAITING 大厅和恢复可进行后端联调；B04 状态机、B05/B05.1 输入循环与 B06-A 双玩家世界仍是内部基础。
- B06-B 在 [Draft PR #23](https://github.com/kun520c/aircraft-war-android/pull/23) 实现内部移动和按步快照，尚未进入 main。B06-C 分支已通过真实 Java 客户端和隔离 MySQL 建立 WAITING 房间，由可信内部入口开局、共享调度并回收整局。B06-D 分支已开放网络 START_GAME/MOVE_INPUT/ACTION_INPUT 与开始/快照/结束下行，实际范围见下节。Android 双机、WSS、部署和负载未验收。
- B09 [Draft PR #29](https://github.com/kun520c/aircraft-war-android/pull/29) 已通过后端完整验收：真实心跳检测、原会话 RUNNING 恢复、正常 Refresh 续战及撤销边界，见 [B09 指南](server/B09_运行中断线恢复与安全续战.md)。main 尚无 B06-B/C/D、B07、B09 Draft 战斗链；R1 联调用 `refactor/r1-movement-recovery`，以 B09 为直接基线。应用内认证变更失效 Binding，每秒扫描尝试关闭失效连接；PING 不查库，40 ms 循环不查 MySQL。当前仅单 JVM 协调保证。

## 结构、职责与 Android 顺序

`android-app/` 负责界面、触摸、生命周期、音频与本地数据；`game-server/` 负责认证、房间和服务端权威战斗；`game-core/` 为平台无关 Java 11 规则，双方共同维护；`legacy-desktop/` 只读参考。依赖关系及课程验收详见 [WORK_SPLIT.md](WORK_SPLIT.md)。

1. **A01** 构建现有骨架：实际安装 SDK、同步 Gradle，构建并启动 Debug APK；记录设备和版本。
2. **A02** 整理资源：读取图片、背景和声音，验证释放与重建。
3. **A03** Canvas：以逻辑场等比缩放并留边；两种屏幕比例核对触摸反变换。
4. **A04** 触控、冲刺、暂停：验证响应、回中、切后台与恢复；单机既有控制和联机方向输入分别处理。
5. **A05** 单机闭环：从菜单到移动、自动射击、碰撞、死亡与结果，接入共享核心。
6. **A06** 完整单机：按旧规则验收三难度、Boss、道具、升级、冲刺和音效。
7. **A07** 本地成绩：Room 保存、排序、删除、重启与离线状态；与联网成绩分离。
8. **A08** 账号及 WebSocket：配置地址，完成注册/登录/安全存储、刷新、握手、心跳和错误处理；先联调 main 已开放范围。
9. **A09** 房间：后端已具备实测前提，验证两人创建、加入、准备、离开、认证拒绝与 WAITING 恢复；本仓库无对应 Android 实现，队友仓库外进度未核实，联合验收尚无记录。真实开局可使用 B06-D 分支，合并状态以 Git 收口记录为准。
10. **A10** 联机渲染：先回放示例；B06 后以同局快照展示两人，B07 后加入共享敌机、Boss 和结算。
11. **A11** 插值与恢复：对接已交付的 B09 Draft，验证掉线提示、全量状态重建和旧缓存清除；WAITING 恢复不等于战斗恢复。
12. **A12** 成绩与设备回归：B10 就绪后验收榜单、历史、补传及重试；结合单机、网络和生命周期进行双机测试。

各项都是目标和验收条件，当前不是 Android 已完成记录。A07、A08 和网络页面可按依赖并行准备。

## 账号与凭据

所有 HTTP 路径以 `/api/v1` 开头；详细响应、字段校验和错误见 [认证契约](server/ACCOUNT_AUTH_REDESIGN.md#3-已实现-http-契约)。注册 `POST /auth/register` 返回 201，字段为 playerId、username、nickname、createdAt，不自动登录：

```json
{"username":"Pilot_01","password":"ExampleOnly_password_2026","nickname":"飞行员_A01"}
```

`POST /auth/login` 返回 200、账号身份、`tokenType`、`accessToken`、`expiresAt`、`refreshToken`、`refreshExpiresAt`：

```json
{"username":"pilot_01","password":"ExampleOnly_password_2026"}
```

`POST /auth/refresh` 与 `POST /auth/logout` 只接收下列结构，分别返回轮换后的登录结构、204 无实体；`GET /me` 使用 `Authorization: Bearer <accessToken>`，返回注册响应的四字段：

```json
{"refreshToken":"aw_rt_BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBA"}
```

默认 Access 15 分钟，Refresh/会话绝对期限 7 天，以响应到期时间和服务端判断为准。刷新同时轮换两种 token，客户端必须 single-flight 并原子保存新凭据；旧 refresh 重放会撤销整个当前会话。若刷新响应丢失，密码重新登录，不重试旧 refresh。后登录替换旧会话。退出请求未成功时，不能声称服务端已撤销。凭据存受 Android Keystore 保护的私有存储，避免日志、URL、备份和截图泄露；按 code 处理 401、409、429（遵守 Retry-After）和 503，不依赖 message 文本。

### G03-S1/S2：Token 变化与连接处理

以下是已验证的后端行为与 Android 必须落实的配合规则，不表示客户端已经实现。源码与红绿记录见 [P-019](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03-s1)，剩余范围见 [V-002](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#v002-g03)。

- **失效与重认证**：Access 到期按 single-flight 刷新；refresh 失效、重放撤销或刷新响应丢失时重新密码登录。禁用账号不能靠重连绕过。缓存 playerId/sessionId 不是凭据。
- **刷新**：成功轮换后旧 Access 的房间命令会拒绝，即使 sessionId/authVersion 不变。客户端停止发送、主动关闭旧 WS，原子保存凭据后用新 Access 重建；服务端会由内存失效扫描尝试关闭旧 WS，RUNNING 在原会话恢复窗口内继续推进。
- **退出**：停止发送、关闭本机连接并清凭据；HTTP logout 成功表示撤销事务已提交。请求未确认成功时提示“本机已退出，服务器撤销未确认”，不能把失败当成肯定未提交。WAITING 准备状态在检测失效/替换/断线时清除；RUNNING 在协调撤销提交后直接结束，不能等网络关闭才阻止控制。
- **拒绝与生命周期**：旧房间命令返回 ERROR `UNAUTHENTICATED` / 1008；数据库查询故障为 `AUTH_SERVICE_UNAVAILABLE` / 1011。服务端立即阻止该连接新命令、标记离线并清 ready，WAITING 保留 30 秒；不等待物理关闭回调。ERROR 可能无法送达，1008 还可能是连接替换，不可仅凭关闭码确定认证原因。
- **恢复**：有效身份新握手后，新连接 seq 从 1 开始，显式 RESUME；WAITING 应用 ROOM_STATE 后重新准备，RUNNING 等待下述三帧基线后继续。保留窗口从服务端识别断线起算，刷新不会重新承诺完整 30 秒；RESUME_EXPIRED 回大厅。旧连接迟到回调不能删除已恢复新连接。
- **过期时点**：服务器在 cleanup/payload 处理后、受保护房间方法调用前做最终到期判断，`now >= deadline` 拒绝；已准入的短操作允许在截止后完成。不要按客户端收包时间推断授权绕过。开局仍复核双方当前 Access；B09 运行中不再固定开局 Access 截止点，Access 到期或正常轮换进入离线窗口，但原登录会话绝对期限不延长。真正撤销仍结束原局。

G03-S2 当时的服务端 376、Core 425 项通过，包含真实 MySQL/HTTP/WebSocket；B06-D 的新回归数据见下述指南。Android 真机、WSS 与多实例未验证。PING 仍可响应不代表旧授权仍有效，不把它当成令牌续期或账号状态探测。

## 握手、信封、序号与心跳

使用支持自定义 Header 的原生客户端连接 `ws://<服务端>:8080/ws/v1/battle`，握手只带一个 `Authorization: Bearer <accessToken>`；跨设备共享网络使用 HTTPS/WSS。失效凭据握手返回 401，数据库不可用为 503，不能用 playerId、URL 参数或 refresh 代替认证。当前连接被同账号新连接替换时关闭码 1008。连接登记还会重新检查授权；升级后若此时失效则关闭。客户端退出或刷新时仍应主动停用旧连接。

JSON v1 信封固定七字段：`version`、`type`、`roomId`、`playerId`、`seq`、`tick`、`payload`。上行 playerId/tick 必须为 null；每条连接每方向分别从 1 递增，新连接重置，合法信封即使业务失败也消耗上行 seq。非法结构 `INVALID_INPUT`，重复或倒退 `STALE_SEQ`；版本错误返回 `UNSUPPORTED_VERSION` 后 1008，过大消息 1009，二进制 1003，传输错误 1011。完整上限、优先级和关闭语义见协议。

```json
{"version":1,"type":"PING","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{}}
```

```json
{"version":1,"type":"PONG","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"requestSeq":1,"serverTimeMs":1794441600000}}
```

`ERROR.payload` 含 code、message、requestSeq；无法可靠提取时 requestSeq 为 null。PING 是 JSON 应用消息，不能等同 WebSocket 控制帧。B09 建议每 10 秒 PING，连续 30 秒无合法可信活动由每秒扫描检测。ROOM_STATE.heartbeatTimeoutMs=30000；非法 JSON、旧 seq、错误 payload 和无效授权不能续命。心跳检测与确认离线后的 30 秒恢复窗口是两个时间段，均以服务端为准。

## 房间与恢复：已进入 main，Android 联调待验收

以下结构以 [协议的 B03-A 章节](PROTOCOL.md#b03-a-已实现的-waiting-大厅已合并待跨端审核) 和 #15 为准；示例分别代表不同连接或独立操作，实际每个连接的 seq 须递增。A 创建，B 加入，双方准备：

```json
{"version":1,"type":"CREATE_ROOM","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"difficulty":"MEDIUM"}}
```

```json
{"version":1,"type":"JOIN_ROOM","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{}}
```

```json
{"version":1,"type":"READY","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":2,"tick":null,"payload":{"ready":true}}
```

```json
{"version":1,"type":"LEAVE_ROOM","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":3,"tick":null,"payload":{}}
```

重连后重新认证，在新连接上发送：

```json
{"version":1,"type":"RESUME","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{}}
```

`ROOM_STATE` 是完整状态，按下行 seq 应用；成员含 playerId、nickname、ready、connected，房间含 state、difficulty、hostPlayerId、matchId、心跳与恢复参数。两人容量包含断线保留成员，服务端识别断线后 WAITING 保留 30 秒，恢复后需重新准备；新连接必须 RESUME，旧回调不能使新连接离线。房主离开或超时广播 CLOSED，普通成员离开或超时释放位置并重置房主准备。B09 即使物理 TCP 未断开，也会按合法活动超时识别静默连接。按 `ROOM_FULL`、`NOT_IN_ROOM`、`INVALID_STATE`、`RESUME_EXPIRED` 处理；全部以实际服务器返回为准。

## B07 可用的共享战斗网络

在 `refactor/r1-movement-recovery`（包含 B07、B09）上，A/B 使用不同账号和两条独立 WS 建房、加入、READY。A 发送：

```json
{"version":1,"type":"START_GAME","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":3,"tick":null,"payload":{}}
```

双方先收到同一 matchId 的 GAME_STARTED，payload 为 worldWidth=512、worldHeight=768、tickMs=40 及 matchId；之后接收真实 SNAPSHOT。上行继续用各自原始连接 seq，不给战斗另建序号；所有下行同样只维护一套 seq。以真实 GAME_STARTED 返回的 matchId 替换以下占位值：

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":4,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","axisX":0.6,"axisY":-0.8}}
```

分量须为 [-1,1] 内的有限数值，X 向右、Y 向下。长度 ≤0.1 为回中，死区外归一化。持杆不必定时重发相同方向，每 40 ms 游戏步前进 9.6 个逻辑单位。松杆立即发 `MOVE_INPUT`，`axisX`、`axisY` 都填 0。若收到对应请求的 `INPUT_QUEUE_FULL` 或 `RATE_LIMITED`，待可发送时用下一 seq 发送当前摇杆意图。连接空闲时仍须按 B09 发 PING。

ACTION_INPUT 的 payload 仍只能是 `{"matchId":"当前局","action":"DASH"}`。DASH 使用动作前序方向，回中时向上，覆盖普通位移；持续 6 步、每步 25 单位，完整机身钳制，无回跳。独立无敌/冷却状态来自快照，不由客户端计时决定能否命中或冲刺。

SNAPSHOT.players 保留原坐标/尺寸/HP/valid，新增 score、bossDamage、dashTicks、invincibleTicks、cooldownTicks、invincible。EASY/MEDIUM/HARD 出生 HP 为 1200/1000/800。enemies 为普通/精英，bullets 同时包含 HERO_BULLET 与 ENEMY_BULLET；玩家弹含 ownerPlayerId。各实体含 entityId/kind/x/y/width/height/hp/maxHp/power/valid，非玩家弹 ownerPlayerId=null。boss 为唯一共享 Boss 对象或 null，不重复出现在 enemies。按 matchId+entityId 跟踪对象，按递增 tick 应用全量快照，移除快照已不存在的实体。props=[] 表示 B07 暂缓道具，未实现升级和 GAME_EVENT。

GAME_ENDED.results 含双方 playerId/score/bossDamage，新增 difficulty/outcome/leaderboardEligible/finalTick/endedAtMs/bossKillerPlayerId。BOSS_DEFEATED 是胜利，ALL_PLAYERS_DOWN 是失败，TIME_LIMIT 是简单模式存活结算；CANCELLED 和安全/异常原因是中止。`ranked=false` 表示尚未确认写入在线榜，`leaderboardEligible=true` 只是未来 B10 的业务资格。个人分数显示服务端值，不自行计算或上报伤害/分数。

Boss 按团队 100/120 分或最迟 500 步出场，普通/困难 HP 180/250，击败首个即结束；EASY 无 Boss，1500 步结束。客户端以实际结束消息为准，不按墙钟自行宣告结果。收到结束后幂等封闭本局、停发输入、清方向及插值，忽略旧快照；fault/关闭可能代替无法送达的结束通知。

已撤销/过期的原连接尝试关闭 1008，不绕过授权补发消息。暂时断线时停止旧输入，按 B09 尝试原会话恢复；收到 GAME_ENDED 后再封闭本局，恢复过期回大厅。新登录、Logout、重放撤销、禁用不能继承原 RUNNING。1008 同时可能是连接替换，不能仅靠关闭码决定是否重登。旧连接迟到回调不能影响新连接。

后端提供有界异步发送、同局开始/快照/结束顺序和最小关闭。真实 Java 双客户端路径与 Mock 慢连接分别记录在 [B06-D 指南](server/B06_D_BATTLE_NETWORK_GUIDE.md)；它们不是 Android 真机验收。[B07 指南](server/B07_SHARED_COOP_BATTLE_GUIDE.md)给出真实 Boss 主链与竞态证据；B09 已交付恢复和正常 Refresh 安全续战；B10 成绩库和榜单仍未实现。JSON 全例见 [协议](PROTOCOL.md#json-示例)。

本地单机成绩可先离线保存；在线榜、个人历史及 `POST /api/v1/scores/solo` 均未实现。未来补传保留同一账号、clientMatchId 和内容，失败重试不能生成新 ID；联机成绩由服务器结算，不由客户端自行上报。联机与单机的本地记录及同步状态分别管理。

<a id="b09-android-recovery"></a>
## B09 可执行恢复顺序

使用两个真实账号在同一 MEDIUM 房间开局。临时关闭 A 的 WS，或保持 TCP 打开而停止 A 的全部合法上行消息；B 继续正常输入/PING。后一场景从最后合法活动满 30 秒被扫描识别时才开始 A 的 30 秒恢复窗口。若测试正常 Refresh，则在 RUNNING 中停止 A 的旧输入，通过 `POST /api/v1/auth/refresh` 发送当前 refreshToken，成功后原子保存响应的新 Access/Refresh；不要对同一 refreshToken 并发刷新或在丢响应后盲目重放。

A 使用有效的原会话 Access（正常 Refresh 时用新 Access）重建 `ws://<服务端>:8080/ws/v1/battle`，只在 Authorization Header 携带 Bearer，禁止 Token 放 URL。用真实原 roomId 替换示例，在新 WS 上先发送：

```json
{"version":1,"type":"RESUME","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":1,"tick":null,"payload":{}}
```

等待 ROOM_STATE（RUNNING）→ GAME_STARTED（原 matchId）→ 全量 SNAPSHOT（可能 tick=0），校验连接下行 seq 递增、matchId 一致。清除旧连接的实体/快照/插值缓存，以该基线重建，随后只应用更大实时 tick。如果直接收到 GAME_ENDED，则原局已自然结束，显示同一结果，不再发送 MOVE。重复成功 RESUME 可返回同 tick 基线，按同步状态处理，不当作新开局。

取得全量基线后，用真实 matchId 和下一 seq 发送此刻的摇杆方向。下例中，玩家离线时已经松杆，恢复后的第一条输入请求停车。

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":2,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","axisX":0,"axisY":0}}
```

- SERVER_BUSY：游戏步或发送队列暂忙，短暂退避后用下一 seq 重试 RESUME；未拿到基线不发 MOVE/DASH，不回放断线期间旧操作。
- RESUME_EXPIRED：原保留期/结果过期、容量淘汰或身份不匹配，回大厅；反复建立 WS 不延长期限。
- RECONNECT_TIMEOUT：GAME_ENDED 的 reason，outcome=ABORTED、无榜单资格。心跳超时本身只是检测到连接离线，并非马上结算。
- Logout、新登录替换、重放撤销、禁用或绝对会话到期：原局不能恢复。刷新响应丢失后的密码登录是新会话，稳定 playerId 也不能继承原 RUNNING。
- 结果领取：只保留自然结果，最长结束后 30 秒且不晚于原离线截止；缓存有容量上限，不是持久化战绩。断线期间飞机沿最后已生效方向移动，仍可受伤或死亡。原子弹继续，无新自动射击。

后端现成的真实网络复现（Docker 已运行、依赖已缓存，在 `game-server/` 执行）：

```sh
./gradlew test --tests 'edu.hitsz.aircraftwar.server.battle.RecoveryNetworkIntegrationTest' --offline --no-daemon --console=plain
```

该类 9 项参数化执行覆盖四条同局 Boss 胜利链、四类撤销及队友离线自然结果领取。它启动真实 HTTP/MySQL/WebSocket，心跳用可注入 Clock 推进并等待真实扫描；这是 Java 后端测试，Android 仍须实现 UI、凭据 single-flight、网络切换/后台生命周期并完成双真机联调。B08 OPTIONAL 暂缓，B10 PLANNED；个人源码学习仍 NEEDS_LEARNING。

## 真机联调与后续通知

1. 确认服务端与测试数据库运行、迁移成功，配置设备可达的地址；手机不能把自己的 `127.0.0.1` 当作电脑。先验证健康检查、网络隔离和防火墙。生产及共享环境使用 HTTPS/WSS。
2. 两个独立账号注册、登录、查询、刷新及退出；核对 single-flight、丢响应、禁用和旧会话，绝不记录真实凭据。
3. 双设备用各自 Access 握手、独立 seq 测 PING/PONG、错误与连接替换。同时验证建房、满员、准备、断线/恢复、认证失效清 ready、房主退出及旧回调。
4. 在 R1 分支验证单次 MOVE 跨过 250 ms、回中停车、离线位移和恢复后转向。沿用 B07/B09 的检查项核对 matchId/tick、DASH、共享敌机及子弹、Boss HP、双方贡献、同一结果、重开及授权续接。B10 后验补传和榜单。记录设备、版本、提交 SHA、步骤、实际结果和未测项。

Android AI 应先读取本指南、协议、分工和实际目标分支源码；不要把 Draft、设计示例或测试夹具当作 main 功能，不虚构设备结果，不更改协议或共享规则来让假数据通过。双方确认 API、错误、生命周期和兼容性后再修改共享代码。后端每次改变 Android 可见行为，须在同一 PR 检查并更新 [PROTOCOL.md](PROTOCOL.md)、本指南和 [开发进度](server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)，在 PR 写明版本、影响、样例、迁移方式、已测与未测内容，再通知 Android 负责人开展联合验收。
