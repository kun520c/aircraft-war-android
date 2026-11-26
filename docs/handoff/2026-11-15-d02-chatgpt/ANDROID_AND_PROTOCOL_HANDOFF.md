# Android 协作与协议交接

**历史快照**　供追溯旧客户端契约的组员阅读。记录 11 月 15 日可调用的账号、大厅和旧消息信封，游客版接入请从 HTTP v2 / WebSocket v3 指南开始。 [源码入口 · BattleNetworkDto](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkDto.java) · [现行接入](../../Android接入与双端联调指南.md)

维护入口：[交接总入口](HANDOFF_INDEX.md) · [协议权威来源 通信协议与成绩接口.md](../../通信协议与成绩接口.md) · [Android 原指南](../../Android接入与双端联调指南.md) · [任务分工](../../团队分工与实验验收.md)。本页只导航和解释当前状态，不另造第二套协议；出现字段或错误顺序差异时以协议和对应生产源码为准。v1 是后端暂定基线，尚无 Android 同学已确认的证据。

## 当前后端可调用范围

- `GET /actuator/health`；`POST /api/v1/auth/register`、`POST /api/v1/auth/login`、`POST /api/v1/auth/refresh`、`POST /api/v1/auth/logout`；`GET /api/v1/me`。注册不自动登录。HTTP 参数、响应、上限和错误按协议/认证设计。
- 原生 WebSocket `GET /ws/v1/battle` Upgrade；可用 JSON 应用消息 `PING` → `PONG`，`CREATE_ROOM`、`JOIN_ROOM`、`READY`、`LEAVE_ROOM`、`RESUME` 和完整 `ROOM_STATE`、`ERROR`。大厅最多两人；两人 ready 仍处于 WAITING。
- `START_GAME`、`MOVE_INPUT`、`ACTION_INPUT` 目前走未实现分支 `INVALID_INPUT`；没有 GAME_STARTED、战斗 SNAPSHOT、GAME_EVENT、GAME_ENDED、RUNNING 恢复、在线成绩或榜单。协议里它们及示例为提案，不是当前可调用接口。#23 Draft 只实现内部移动/快照，不改变此事实。

## 身份、信封和连接语义

- 握手只通过单个 `Authorization: Bearer <accessToken>` 请求头传 Access；无效/过期/撤销为 HTTP 401，认证数据库不可用为 503。不要把凭据放 URL、Query、Cookie、日志或截图，也不能用 Refresh 或客户端 playerId 代替身份。共享环境需要 HTTPS/WSS，但实际证书和部署尚未验收。
- v1 每条消息恰有七字段 `version/type/roomId/playerId/seq/tick/payload`；上行 `playerId`、`tick` 固定 null，身份取服务端认证会话。`roomId` 为服务端房间码；`matchId` 是未来 payload 中一局的身份，不能与稳定账号 `playerId` 或局内 `entityId` 混用。未来战斗客户端按当前 `matchId + tick` 应用快照；当前没有网络战斗 tick。具体细节见协议。
- 每条连接上/下行分别从 1 开始递增；新连接均重置。上行允许跳号，重复/倒退 `STALE_SEQ`；通过信封和序号校验后，即使业务不支持也占用序号。`ERROR.payload.requestSeq` 可关联请求；广播 ROOM_STATE 按下行 seq 应用。大小、JSON、版本与错误优先级以协议为准。
- PING 是 JSON 消息，必须 `roomId/playerId/tick=null`、空 payload。当前 `heartbeatIntervalMs=10000` 仅建议发送间隔，`heartbeatTimeoutMs=null` 表示无静默超时检测；PONG 不代表 Access 仍有房间权限。

## 刷新、旧连接与 WAITING 恢复

1. Access 默认 15 分钟、会话/Refresh 绝对 7 天，以响应与服务端判断为准。Refresh 同时轮换 Access 和 Refresh；Android 必须 single-flight、原子保存新凭据，刷新响应丢失或旧 refresh 被重放时按协议重新密码登录，不能重试旧 refresh：重放可能撤销赢家会话。
2. 刷新/退出/新登录后主动停用旧 WS；服务端不会主动扫描空闲连接。旧连接的下一条受保护房间命令在单 JVM 下重新查库，失效返回 `UNAUTHENTICATED` / 1008，查库故障为 `AUTH_SERVICE_UNAVAILABLE` / 1011，并标离线、清 ready；ERROR/关闭帧可能丢失，1008 也可能是连接替换。离线退出未获服务器成功响应时，不声称撤销已确认。
3. 使用当前有效 Access 新建连接，seq 从 1 开始；新连接不自动入房。服务器**识别断线时**起算 WAITING 30 秒保留期内，以原 roomId 显式 RESUME，应用 ROOM_STATE 后重新 ready。刷新不延长原窗口；过期按 `RESUME_EXPIRED` 回大厅。迟到的旧连接回调不得清除新连接。
4. RUNNING 的接管、全量快照和结束恢复均是 B09 提案；不能把 WAITING 恢复当战斗恢复。G03 的应用内协调仅限单 JVM，外部 SQL/多实例与空闲撤销不作同等即时保证。

## 未来摇杆契约与内部实现的区别

按 [协议的 B06 摇杆条款](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/docs/PROTOCOL.md#b06-joystick-movement)，未来 MOVE payload 以 `matchId`、`axisX`、`axisY` 传方向意图，分量为有限 `[-1,1]`，X 右正、Y 下正，`(0,0)` 回中；客户端不决定权威位置或速度。未来 ACTION/DASH 与 MOVE 的字段互斥。**这些当前均未网络接线，不能据此发送并期待实际移动。**

#23 内部当前取 512×768 逻辑场、40 ms 固定步、240 单位/秒、径向死区 ≤0.1，死区外归一化；同一步每人末条有效 MOVE 决定一次普通位移。250 ms 控制期限从服务端入队算，1000 ms 是排队 TTL；未来 Android 持杆 50 ms 刷新只是联调起点。数值属于当前内部实现或联调提议，手感、网络抖动、快照频率、结束条件及未来契约仍待双方评审；DASH 消费不代表冲刺已实现。用户对中间转向被覆盖的轨迹精度提出过疑问，碰撞和 DASH 实现时应复评。

## Android 工作与联调前置

本仓库当前 `MainActivity` 是初始化展示骨架；2026-11-14 的用户确认是历史事实，队友仓库外最新代码、进度和协议确认未知。需向 Android 负责人核实 A01～A12 的实际分支/SHA、设备和已测结果；不要把任务表当完成表。无证据表明协议已获 Android 同学确认。

1. A01～A07：构建启动、资源与 Canvas 缩放、触控/回中、单机闭环和本地成绩；共享 Core API/规则变化由双方审核。
2. A08/A09：实现可配置地址、受保护的本地凭据、single-flight、Bearer 握手、seq、错误与 WAITING 页面，具备联网前后台生命周期处理。
3. 首轮联调前准备两设备、两个独立账号、可访问的服务端/测试数据库、设备能访问的地址和网络；手机的 `127.0.0.1` 不是服务器电脑。验证认证、连接替换、房间、拒绝、掉线和 WAITING 恢复，记录提交 SHA、设备、版本和结果；目前无此验收记录。
4. B06-C/D、战场协议和安全门禁完成前，A10 可基于提案样例离线回放，不能假设生产消息已存在；之后双机对照相同 matchId/tick、独立移动及结束。B07 后联调共享 Boss，B09 后验证 RUNNING 恢复，B10 后验证成绩与离线补传。
5. 后端每次改变 Android 可见行为，在同一阶段更新协议、版本/示例、Android 指南和进度，说明兼容性、已测/未测，再由双方按三批会话/房间、战场/恢复、成绩联合审核和验收。
