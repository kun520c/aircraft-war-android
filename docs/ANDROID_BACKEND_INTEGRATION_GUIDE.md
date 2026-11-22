# Android 与 Java 后端交接指南

更新：2026-11-15。读者是 Android 负责人及其编程工具。网络字段、错误优先级与版本以 [PROTOCOL.md](PROTOCOL.md) 为权威；本文用于开发导航。v1 是**后端暂定基线，Android 联调待验收**；本仓库目前只有 Android 初始化骨架，队友仓库外的实际进度与协议确认尚未核实。示例中的 token、ID 和时间均为占位值。

## 先确认交付状态

- #22 安全修复及 #15～#21 已合并；截至 2026-11-15，main 为 `10fafc1a225640cb13aeb2120b543ec740f7479f`（业务集成提交 `902403f`）。账号 HTTP、Bearer 握手、PING/PONG、两人 WAITING 大厅和恢复可进行后端联调；B04 状态机、B05/B05.1 输入循环与 B06-A 双玩家世界仍是内部基础。
- B06-B 在 [Draft PR #23](https://github.com/kun520c/aircraft-war-android/pull/23) 实现内部移动和按步快照，尚未进入 main。B06-C 分支已通过真实 Java 客户端和隔离 MySQL 建立 WAITING 房间，由可信内部入口开局、共享调度并回收整局。网络 START_GAME/MOVE_INPUT/ACTION_INPUT 仍返回 INVALID_INPUT，战斗下行待 B06-D。Android 双机、WSS、部署和负载未验收。
- 旧授权下一条受保护房间命令会复核数据库并拒绝失效身份，查询失败安全拒绝；没有空闲撤销推送或 PING 数据库检查。当前仅单 JVM 协调保证，不能逐 40ms 查 MySQL。见 [最终集成记录](server/GIT_INTEGRATION_TRACKER.md#g03-s2-integration)。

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
9. **A09** 房间：后端已具备实测前提，验证两人创建、加入、准备、离开、认证拒绝与 WAITING 恢复；本仓库无对应 Android 实现，队友仓库外进度未核实，联合验收尚无记录。真实开局另依赖后续阶段。
10. **A10** 联机渲染：先回放示例；B06 后以同局快照展示两人，B07 后加入共享敌机、Boss 和结算。
11. **A11** 插值与恢复：B09 完成后验证掉线提示、全量状态重建和旧缓存清除；WAITING 恢复不等于战斗恢复。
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
- **刷新**：成功轮换后旧 Access 的房间命令会拒绝，即使 sessionId/authVersion 不变。客户端停止发送、主动关闭旧 WS，原子保存凭据后用新 Access 重建；服务端不承诺在空闲时主动关闭旧 WS。
- **退出**：停止发送、关闭本机连接并清凭据；HTTP logout 成功表示撤销事务已提交。请求未确认成功时提示“本机已退出，服务器撤销未确认”，不能把失败当成肯定未提交。准备状态在服务端检测旧命令失效、替换或断线时清除，HTTP logout 本身不主动遍历连接。
- **拒绝与生命周期**：旧房间命令返回 ERROR `UNAUTHENTICATED` / 1008；数据库查询故障为 `AUTH_SERVICE_UNAVAILABLE` / 1011。服务端立即阻止该连接新命令、标记离线并清 ready，WAITING 保留 30 秒；不等待物理关闭回调。ERROR 可能无法送达，1008 还可能是连接替换，不可仅凭关闭码确定认证原因。
- **恢复**：有效身份新握手后，新连接 seq 从 1 开始，显式 RESUME，应用 ROOM_STATE 后重新准备。保留窗口从服务端识别断线起算，刷新不会重新承诺完整 30 秒；RESUME_EXPIRED 回大厅。旧连接迟到回调不能删除已恢复新连接。
- **过期时点**：服务器在 cleanup/payload 处理后、受保护房间方法调用前做最终到期判断，`now >= deadline` 拒绝；已准入的短操作允许在截止后完成。不要按客户端收包时间推断授权绕过。B06-C 最终开局取双方的最早期限，运行中失去绑定或到期由内部调度中止。本阶段 Android 仍只使用已开放的大厅与认证接口。

最终服务端 376、Core 425 项通过，包含真实 MySQL/HTTP/WebSocket；Android 真机、WSS 与多实例未验证。PING 仍可响应不代表旧授权仍有效，不把它当成令牌续期或账号状态探测。

## 握手、信封、序号与心跳

使用支持自定义 Header 的原生客户端连接 `ws://<服务端>:8080/ws/v1/battle`，握手只带一个 `Authorization: Bearer <accessToken>`；跨设备共享网络使用 HTTPS/WSS。失效凭据握手返回 401，数据库不可用为 503，不能用 playerId、URL 参数或 refresh 代替认证。当前连接被同账号新连接替换时关闭码 1008。连接登记还会重新检查授权；升级后若此时失效则关闭。客户端退出或刷新时仍应主动停用旧连接。

JSON v1 信封固定七字段：`version`、`type`、`roomId`、`playerId`、`seq`、`tick`、`payload`。上行 playerId/tick 必须为 null；每条连接每方向分别从 1 递增，新连接重置，合法信封即使业务失败也消耗上行 seq。非法结构 `INVALID_INPUT`，重复或倒退 `STALE_SEQ`；版本错误返回 `UNSUPPORTED_VERSION` 后 1008，过大消息 1009，二进制 1003，传输错误 1011。完整上限、优先级和关闭语义见协议。

```json
{"version":1,"type":"PING","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{}}
```

```json
{"version":1,"type":"PONG","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"requestSeq":1,"serverTimeMs":1794441600000}}
```

`ERROR.payload` 含 code、message、requestSeq；无法可靠提取时 requestSeq 为 null。PING 是 JSON 应用消息，不能等同 WebSocket 控制帧。当前没有心跳超时检测，不可将 PING 间隔误当作掉线判定。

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

`ROOM_STATE` 是完整状态，按下行 seq 应用；成员含 playerId、nickname、ready、connected，房间含 state、difficulty、hostPlayerId、matchId、心跳与恢复参数。两人容量包含断线保留成员，服务端识别断线后 WAITING 保留 30 秒，恢复后需重新准备；新连接必须 RESUME，旧回调不能使新连接离线。房主离开或超时广播 CLOSED，普通成员离开或超时释放位置并重置房主准备。静默网络黑洞当前无法自动识别。按 `ROOM_FULL`、`NOT_IN_ROOM`、`INVALID_STATE`、`RESUME_EXPIRED` 处理；全部以实际服务器返回为准。

## 方向输入、共享世界和未来消息

B05.1 的内部模型使用 `axisX/axisY`，各分量有限且位于 [-1,1]，X 正向右、Y 正向下；零向量为回中。以下是 **未来的网络样例，B06-C 分支仍拒绝 MOVE_INPUT**：

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":4,"tick":null,"payload":{"matchId":"match-42","axisX":0.6,"axisY":-0.8}}
```

B06-B 内部按 40 ms、240 逻辑单位/秒推进。径向长度 ≤ 0.1 停止，死区外归一化。新连接要重新发送方向；MOVE 以服务端入队时刻起算，250 ms 到期，回中发送 (0,0)。50 ms 持杆刷新是未来联调起点，设备手感和网络抖动仍待验证。当前内部循环可生成含小数中心的不可变视图。`playerId` 是账号身份，`matchId` 标识一局，`entityId` 只在局内识别实体；Java 领域快照与未来网络 JSON 使用独立表示。B06-D 需在实际 outbox/发送层保证 GAME_STARTED 先于快照、同局 tick 递增、结束后无迟到快照，补齐主动退出、断线、替换或异常下的最小关闭。客户端按 matchId 封闭已结束对局。详情见 [B06-C 指南](server/B06_C_MATCH_LIFECYCLE_GUIDE.md)。

未来 `GAME_STARTED` 发布局标识和世界参数；`SNAPSHOT` 按 matchId/tick 应用服务器权威完整状态；`GAME_EVENT` 以 matchId/eventId 去重音画；`GAME_ENDED` 按 matchId 幂等展示统一结算。共享 Boss 血量、最后有效伤害、个人得分和排名资格均由服务端权威规则决定，具体规则仍待双方确认。网络字段与提案示例见 [协议](PROTOCOL.md#json-示例)，不是已实现承诺。

本地单机成绩可先离线保存；在线榜、个人历史及 `POST /api/v1/scores/solo` 均未实现。未来补传保留同一账号、clientMatchId 和内容，失败重试不能生成新 ID；联机成绩由服务器结算，不由客户端自行上报。联机与单机的本地记录及同步状态分别管理。

## 真机联调与后续通知

1. 确认服务端与测试数据库运行、迁移成功，配置设备可达的地址；手机不能把自己的 `127.0.0.1` 当作电脑。先验证健康检查、网络隔离和防火墙。生产及共享环境使用 HTTPS/WSS。
2. 两个独立账号注册、登录、查询、刷新及退出；核对 single-flight、丢响应、禁用和旧会话，绝不记录真实凭据。
3. 双设备用各自 Access 握手、独立 seq 测 PING/PONG、错误与连接替换。同时验证建房、满员、准备、断线/恢复、认证失效清 ready、房主退出及旧回调。
4. B06/B07/B09 合并后再验证相同 matchId/tick、独立移动、共享 Boss、结束、战斗恢复；B10 后验证同身份离线补传和榜单。记录设备、版本、提交 SHA、步骤、实际结果和未测项。

Android AI 应先读取本指南、协议、分工和实际目标分支源码；不要把 Draft、设计示例或测试夹具当作 main 功能，不虚构设备结果，不更改协议或共享规则来让假数据通过。双方确认 API、错误、生命周期和兼容性后再修改共享代码。后端每次改变 Android 可见行为，须在同一 PR 检查并更新 [PROTOCOL.md](PROTOCOL.md)、本指南和 [开发进度](server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)，在 PR 写明版本、影响、样例、迁移方式、已测与未测内容，再通知 Android 负责人开展联合验收。
