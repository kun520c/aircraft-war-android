# Android 与 Java 后端交接指南

更新：2026-11-14。读者是 Android 负责人及其编程工具。网络字段、错误优先级与版本以 [PROTOCOL.md](PROTOCOL.md) 为权威；本文用于开发导航。v1 是**后端暂定基线，Android 联调待验收**，Android 尚未正式开发或联合验收。示例中的 token、ID 和时间均为占位值。

## 先确认交付状态

- 已合并 main（`af5b00b02c3583f95d582ac5d22646baec62d37c`，此处为核查时基线）：正式账号 HTTP、原生 WebSocket Bearer 握手、单玩家连接替换、PING/PONG。
- [#15](https://github.com/kun520c/aircraft-war-android/pull/15) 是已实现 WAITING 大厅及恢复的 Draft；[#16](https://github.com/kun520c/aircraft-war-android/pull/16)～[#17](https://github.com/kun520c/aircraft-war-android/pull/17) 是内部状态机及锁边界；[#18](https://github.com/kun520c/aircraft-war-android/pull/18)～[#19](https://github.com/kun520c/aircraft-war-android/pull/19) 是内部输入队列与方向模型；[#20](https://github.com/kun520c/aircraft-war-android/pull/20) 是内部双玩家世界。均未合并，安全门禁阻塞 #15～#20。Draft 的测试和代码不代表 main 已有这些能力。
- 尚未实现网络开局、服务器权威移动、战场快照、共享 Boss、战斗恢复或在线成绩。Android 真机和双端联调均未执行。main 的未实现消息返回 `INVALID_INPUT`；房间示例只能用于 #15 隔离测试或模拟数据，不能作为 main 生产能力。
- 现有连接仅在握手时认证：退出、禁用、Access 到期、刷新或新密码登录后，旧连接不自动失效；仅心跳阶段有限接受。房间上线前必须解决授权撤销及竞态，不能逐 40ms 查 MySQL。详见 [Git 收口记录](server/GIT_INTEGRATION_TRACKER.md)。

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
9. **A09** 房间：先用模拟状态开发页面；#15 安全修复、合并后才实测两人创建、加入、准备、离开和 WAITING 恢复。真实开局另依赖后续阶段。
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

### G03：Token 变化与连接处理

以下区分客户端应遵循的约束与服务端尚未完成的修复，不表示 Android 已实现。问题与候选方案见 [P-019](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03)，后续联合验收依照 [V-002](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#v002-g03)。

- **失效与重认证**：Token 失效后停止使用旧凭据。Access 到期按 single-flight 刷新；refresh 失效、重放撤销或刷新响应丢失时重新密码登录。禁用账号不能靠不断重连绕过拒绝。重新握手必须使用有效 Access，已有缓存 playerId 不是凭据。
- **刷新**：HTTP 成功轮换后旧 Access 已不能用于新请求/新握手；当前旧 WS 不会因此自动失效，这是安全缺口。客户端应停用并主动关闭旧连接，保存新凭据后用新 Access 建立新连接。G03 目标要求服务端拒绝旧连接的受保护操作，但关闭时机、错误码与提示须以最终修复契约为准，不能假定现在已提供。
- **退出**：停止业务发送，关闭本机连接并清除凭据；HTTP logout 成功表示数据库会话已撤销，当前服务端在线授权缺口仍须修复。离线或请求未确认成功时明确提示“本机已退出，服务器撤销未完成”。客户端主动关连接不能构成服务端安全保证。
- **断开与恢复**：重建连接不自动恢复房间。#15 WAITING 按既有 RESUME 规则，在保留窗口内用同一账号的有效身份重新握手，发送 RESUME，应用 ROOM_STATE 并重新准备。30 秒从服务端识别断线起算，认证刷新不保证重新获得完整窗口；RESUME_EXPIRED 后按实际状态回到大厅。新连接 seq 从 1 开始。
- **错误与后续战场**：现有 1008 可表示连接替换等策略拒绝，不能仅凭它断言某一种认证原因；握手 401/503 按现有协议处理。G03 不先虚构新的 WS 错误码或自动重连提示。未来 RUNNING 战场恢复、旧排队输入丢弃与已采纳方向安全停止需另行实现和验收。

G03 已重跑 #15 的既有服务端基线：20 suites / 272 tests 全通过，不能证明退出后的旧 WS 已被拒绝；尚无生产修复或专项红灯/绿灯。房间联调继续等待安全门禁解除。

## 握手、信封、序号与心跳

使用支持自定义 Header 的原生客户端连接 `ws://<服务端>:8080/ws/v1/battle`，握手只带一个 `Authorization: Bearer <accessToken>`；跨设备共享网络使用 HTTPS/WSS。失效凭据握手返回 401，数据库不可用为 503，不能用 playerId、URL 参数或 refresh 代替认证。当前连接被同账号新连接替换时关闭码 1008。安全撤销未完成，客户端退出或刷新时应主动关闭自己的旧连接，但这不替代服务端安全修复。

JSON v1 信封固定七字段：`version`、`type`、`roomId`、`playerId`、`seq`、`tick`、`payload`。上行 playerId/tick 必须为 null；每条连接每方向分别从 1 递增，新连接重置，合法信封即使业务失败也消耗上行 seq。非法结构 `INVALID_INPUT`，重复或倒退 `STALE_SEQ`；版本错误返回 `UNSUPPORTED_VERSION` 后 1008，过大消息 1009，二进制 1003，传输错误 1011。完整上限、优先级和关闭语义见协议。

```json
{"version":1,"type":"PING","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{}}
```

```json
{"version":1,"type":"PONG","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"requestSeq":1,"serverTimeMs":1794441600000}}
```

`ERROR.payload` 含 code、message、requestSeq；无法可靠提取时 requestSeq 为 null。PING 是 JSON 应用消息，不能等同 WebSocket 控制帧。当前没有心跳超时检测，不可将 PING 间隔误当作掉线判定。

## 房间与恢复：Draft #15，未在 main 开放

以下结构以 [协议的 B03-A 章节](PROTOCOL.md#b03-a-已实现的-waiting-大厅draft-待跨端审核) 和 #15 为准；示例分别代表不同连接或独立操作，实际每个连接的 seq 须递增。A 创建，B 加入，双方准备：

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

B05.1 的内部模型使用 `axisX/axisY`，各分量有限且位于 [-1,1]，X 正向右、Y 正向下；零向量为回中。以下是 **未来协议草案，当前 main 和 Draft 都不能用于实际网络移动**：

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":4,"tick":null,"payload":{"matchId":"match-42","axisX":0.6,"axisY":-0.8}}
```

客户端只发送意图，服务器在未来固定步决定权威位置、速度、边界和碰撞。B06 计划径向死区 0.1、死区外归一化及失效安全停止；具体实现与手感需验收。#20 的 `SharedWorld` 是纯 Java 内部对象，含两架独立英雄，历史视图不可变，尚未接入房间或网络。`playerId` 是账号身份，`matchId` 标识一局，`entityId` 只在局内识别实体；不要将 Java 领域快照直接当作网络 JSON。

未来 `GAME_STARTED` 发布局标识和世界参数；`SNAPSHOT` 按 matchId/tick 应用服务器权威完整状态；`GAME_EVENT` 以 matchId/eventId 去重音画；`GAME_ENDED` 按 matchId 幂等展示统一结算。共享 Boss 血量、最后有效伤害、个人得分和排名资格均由服务端权威规则决定，具体规则仍待双方确认。网络字段与提案示例见 [协议](PROTOCOL.md#json-示例)，不是已实现承诺。

本地单机成绩可先离线保存；在线榜、个人历史及 `POST /api/v1/scores/solo` 均未实现。未来补传保留同一账号、clientMatchId 和内容，失败重试不能生成新 ID；联机成绩由服务器结算，不由客户端自行上报。联机与单机的本地记录及同步状态分别管理。

## 真机联调与后续通知

1. 确认服务端与测试数据库运行、迁移成功，配置设备可达的地址；手机不能把自己的 `127.0.0.1` 当作电脑。先验证健康检查、网络隔离和防火墙。生产及共享环境使用 HTTPS/WSS。
2. 两个独立账号注册、登录、查询、刷新及退出；核对 single-flight、丢响应、禁用和旧会话，绝不记录真实凭据。
3. 双设备用各自 Access 握手、独立 seq 测 PING/PONG、错误与连接替换。等安全门禁及 #15 合并后再验证建房、满员、准备、断线/恢复、房主退出及旧回调。
4. B06/B07/B09 合并后再验证相同 matchId/tick、独立移动、共享 Boss、结束、战斗恢复；B10 后验证同身份离线补传和榜单。记录设备、版本、提交 SHA、步骤、实际结果和未测项。

Android AI 应先读取本指南、协议、分工和实际目标分支源码；不要把 Draft、设计示例或测试夹具当作 main 功能，不虚构设备结果，不更改协议或共享规则来让假数据通过。双方确认 API、错误、生命周期和兼容性后再修改共享代码。后端每次改变 Android 可见行为，须在同一 PR 检查并更新 [PROTOCOL.md](PROTOCOL.md)、本指南和 [开发进度](server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)，在 PR 写明版本、影响、样例、迁移方式、已测与未测内容，再通知 Android 负责人开展联合验收。
