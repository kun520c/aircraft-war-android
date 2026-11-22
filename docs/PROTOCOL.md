# 联机协议与成绩 REST

`main` 提供账号和成绩 HTTP v1，以及 `/ws/v2/battle` 战斗 WebSocket。Android 使用本页现行字段与 v2 示例。页末按日期保留协议演变记录。[v2 完整消息](server/R4-C_WebSocket_v2_STATE与Android接入.md) · [主线验收](server/最终main集成与后端交付报告.md)

<a id="r2-auth"></a>
## 正式账号 HTTP

| 请求 | 身份与结果 |
| --- | --- |
| `POST /api/v1/auth/register` | UTF-8 JSON，最多 4096 字节。成功 201，重名 409。 |
| `POST /api/v1/auth/login` | UTF-8 JSON，最多 2048 字节。成功 200。账号不存在、已禁用或密码错误均为 401 `INVALID_CREDENTIALS`。 |
| `GET /api/v1/me` | 当前 Bearer，200 返回注册时相同的四个玩家字段。 |
| `POST /api/v1/auth/logout` | 当前 Bearer，空请求体。成功 204，响应无实体。凭据过期、已退出或已替换时返回 401 `UNAUTHENTICATED`。 |

注册和登录保留严格字段、编码及大小校验。429 带 `Retry-After`，密码计算繁忙为 503 `AUTH_BUSY`，账号库或会话容量不可用为 503 `AUTH_SERVICE_UNAVAILABLE`。受保护接口的 401 带 `WWW-Authenticate: Bearer`，账号响应使用 `Cache-Control: no-store`。

一个账号同时只有一个有效会话。Token 由 32 个安全随机字节生成，前缀 `aw_at_`，后接 43 个规范 Base64URL 字符。固定期限默认两小时，以响应中的 UTC `expiresAt` 为准。到期需重新登录。`/api/v1/auth/refresh` 已退役。Java 服务进程重启后，内存会话失效，客户端须重新登录。账号及密码散列保留在 MySQL。[会话边界与测试](server/R2_单Token认证.md)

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

<a id="r4-state"></a>
## WebSocket v2 战斗

握手路径为 `/ws/v2/battle`。请求头为 `Authorization: Bearer <accessToken>`。每条新连接的第一个有效上行序号为 1，以后严格递增，可跳号，上限 9007199254740991。上行 JSON 每条最多 4096 个 UTF-8 字节，拒绝重复键、尾随 JSON、非对象、未知字段及不适用于该操作的字段。合法 type 和 seq 在业务校验前占用序号。非法 JSON 或不合法的 seq 无法建立该序号。

| 上行操作 | 除 type、seq 外允许的字段 | 准入和效果 |
| --- | --- | --- |
| PING | 无 | 返回 PONG，建议每 10 秒发送 |
| CREATE | difficulty | EASY、MEDIUM、HARD，玩家须未入房 |
| JOIN | roomId | 12 位房间码，最多两名成员，离线保留席位 |
| READY | roomId、ready | 当前 WAITING 成员，ready 为布尔值 |
| START | roomId | 房主且双方在线、已准备，双方获得 tick 0 完整状态 |
| MOVE | matchId、axisX、axisY | 两轴为有限数值，范围 [-1,1]，零向量回中停车 |
| DASH | matchId | 当前玩家和比赛，冲刺由服务端判定 |
| LEAVE | roomId 或 matchId | 二选一，前者仅离开 WAITING，后者取消所属 RUNNING 比赛 |

下行只有 STATE、ERROR、PONG。正常响应不附带通用 seq。等待名单、战场及结算各自都是完整的本阶段投影。ERROR 提供 code、message，有合法请求序号时另有 requestSeq；PONG 提供 requestSeq、serverTimeMs。业务拒绝包括 INVALID_INPUT、STALE_SEQ、INVALID_STATE、NOT_IN_ROOM、ROOM_FULL、RATE_LIMITED、INPUT_QUEUE_FULL 和 SERVER_BUSY。v2 握手缺失或无效 Bearer 时返回 HTTP 401，携带有效 Bearer 访问退役 v1 路径返回 403；资格丧失也可能表现为关闭码 1008。1009 表示超出字节上限，1013 表示连接或出站容量不足。

<a id="r1-movement"></a>
## 移动、共享战斗与结算

单局权威世界按 40 ms 推进。服务端采纳 MOVE 后持续沿该方向移动，回中后停车。断线清除待处理操作，飞机保留已采纳的方向，离线停止新自动射击，原有子弹继续参与碰撞、计分。DASH、无敌与冷却继续按游戏步推进。简单模式限时，普通和困难模式击败共享 Boss 可取得自然胜利。两人同时失去战斗能力时获得失败结果。自然成绩由 B10 在循环外写库。联机道具、成长留待双方评审。

<a id="r4-recovery"></a>
## 原登录自动接回

服务端在有效握手后主动发送首条 STATE。IDLE 可建房；WAITING 替换整份成员列表；RUNNING 直接替换当前画面；ENDED 渲染一次结算。30 秒心跳静默触发离线，离线座位通常再保留 30 秒。自然结果按原登录保留，最长 30 秒且受原离线期限和 512 项容量限制。退出账号、重登、过期或进入新房会改变领取资格。原连接已排队的消息只可能写回原 socket。[接管、抢先结束与客户端幂等规则](server/R4-C_WebSocket_v2_STATE与Android接入.md)

<a id="b10-scores"></a>
## 在线成绩 REST

三个接口使用当前账号的 Bearer。响应体为 UTF-8 JSON。客户端保存 UTC Unix 毫秒，展示时转换为设备时区。

- `POST /api/v1/scores/solo` 的正文最多 2048 字节，恰有下例四个字段。标识长 1–64，首字符为 ASCII 字母或数字，后续还可用点、下划线、短横线。难度为 `EASY`、`MEDIUM`、`HARD`。分数为 0–2147483647 的 JSON 整数，时间为正的毫秒整数，最多容许快于服务器五分钟。首次事务提交返回 201，原账号原内容重试返回 200，两次的 `recordId` 相同。同键改分、难度或时间返回 409 `SCORE_CONFLICT`。
- `GET /api/v1/leaderboards?mode=COOP&difficulty=MEDIUM&page=0&size=20` 要求 mode 和 difficulty，按成绩记录逐条排名。同一玩家可有多条记录。只收录有资格的成绩，按 score 降序、finishedAtMs 升序、id 升序。
- `GET /api/v1/me/matches?page=0&size=20` 按 Bearer 取当前玩家，支持可选 mode、difficulty，按 finishedAtMs 降序、id 降序。两个 GET 均返回 JSON 数组，空页为 `[]`。page 从 0 到 10000，默认 0。size 从 1 到 100，默认 20。每个查询字段最多出现一次。mode 取 `SOLO` 或 `COOP`。
- `matchId` 在 SOLO 记录中等于上传的 clientMatchId，在 COOP 记录中等于 ENDED 的服务端 matchId。`source` 的取值分别为 `CLIENT_SOLO`、`SERVER_COOP`。昵称来自当前账号资料。SOLO 的 outcome、reason、finalTick、bossDamage、bossKiller 为 null。COOP 从同一个服务端 MatchResult 保存两条记录。bossKiller 表示该玩家是否击杀 Boss。

单机补传请求与首次提交回执的样例。

```json
{"clientMatchId":"solo-local-42","difficulty":"MEDIUM","score":240,"finishedAtMs":1794224000000}
```

```json
{"recordId":17,"created":true}
```

同一请求重试返回 200，示例如下。

```json
{"recordId":17,"created":false}
```

个人历史的单机记录样例。

```json
[{"id":17,"playerId":"b2b766fc-0caa-4d4c-bec6-b8b8be952db2","nickname":"飞行员甲","matchId":"solo-local-42","mode":"SOLO","difficulty":"MEDIUM","score":240,"finishedAtMs":1794224000000,"leaderboardEligible":true,"outcome":null,"reason":null,"finalTick":null,"bossDamage":null,"bossKiller":null,"source":"CLIENT_SOLO"}]
```

同场 COOP 榜单样例。胜负属于全队，score、bossDamage 和 bossKiller 属于各自玩家。

```json
[
  {"id":24,"playerId":"1b334dee-8741-451b-b4b6-084b8083e126","nickname":"飞行员乙","matchId":"62db79cf-e7f9-42a7-ad82-2b75a7ccb616","mode":"COOP","difficulty":"MEDIUM","score":110,"finishedAtMs":1794224010000,"leaderboardEligible":true,"outcome":"VICTORY","reason":"BOSS_DEFEATED","finalTick":158,"bossDamage":120,"bossKiller":true,"source":"SERVER_COOP"},
  {"id":23,"playerId":"b2b766fc-0caa-4d4c-bec6-b8b8be952db2","nickname":"飞行员甲","matchId":"62db79cf-e7f9-42a7-ad82-2b75a7ccb616","mode":"COOP","difficulty":"MEDIUM","score":40,"finishedAtMs":1794224010000,"leaderboardEligible":true,"outcome":"VICTORY","reason":"BOSS_DEFEATED","finalTick":158,"bossDamage":60,"bossKiller":false,"source":"SERVER_COOP"}
]
```

失败沿用 `code` 和 `message`。400 INVALID_REQUEST 表示字段、类型、范围或查询无效。401 UNAUTHENTICATED 要求原账号重新登录。413 REQUEST_TOO_LARGE 和 415 UNSUPPORTED_MEDIA_TYPE 分别提示正文过大和媒体类型错误。成绩存储暂不可用时返回 503 SCORE_SERVICE_UNAVAILABLE。网络超时或 503 后保留原始标识与内容。409 应交由玩家核对本地记录。

```json
{"code":"SCORE_CONFLICT","message":"该对局已保存不同的成绩"}
```

ENDED 的 `leaderboardEligible` 表示自然结算资格。COOP 成绩由一个后台线程写入，最多 64 场等待，每场最多尝试三次。两名玩家的成绩同一事务提交。JVM 崩溃、队满或重试耗尽时，尚未提交的成绩可能丢失。Android 可通过个人历史中同一个 matchId 确认联机成绩已经提交。暂未查到时显示待确认，客户端只补传 SOLO。[可执行请求和本地重试流程](ANDROID_BACKEND_INTEGRATION_GUIDE.md#b10-android)

## 协议版本

- `HTTP v1 / B10`（2026-11-22）实现单机补传、按记录排名和个人历史，联机自然结束后由后台事务保存双方成绩。战斗继续使用 v2 的 RUNNING 和 ENDED。

R4-B 回退点 `a5551b2` 保留战斗 v1。R4-C 切换到 `/ws/v2/battle`，RUNNING 恢复从三帧改为一帧，额外恢复请求始终为零。下面记录各历史提交当时的能力。原文与旧 JSON 可在[固定的 R4-A 协议版本](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/docs/PROTOCOL.md)查阅。

## 历史版本记录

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
