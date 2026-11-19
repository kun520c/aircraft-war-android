# 玩家账号与 Spring Security 认证设计及实现状态

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](R2_单Token认证.md)。


> **范围说明（2026-11-15）**：以下“没有 WebSocket、房间”描述 B02-A2/A3 阶段，不是全项目现状。后续 B02.2-A、B03-A 与 G03-S1/S2 已合入 main；见 [D01 状态入口](DOCUMENTATION_ALIGNMENT_20261115.md)。

日期：2026-11-11（Asia/Shanghai）。本文件以 [PR #11 设计提交 6110961](https://github.com/kun520c/aircraft-war-android/blob/61109615164f256e704b1f301e6326425ca68134/docs/server/ACCOUNT_AUTH_REDESIGN.md) 为依据，记录 B02-A2/A3 的实际实现。用户已授权单账号单会话、严格 refresh 重放撤销和正式账号 HTTP 闭环；公共协议仍待双方审核，#13 实现已合入 main。当时的实现分支基于 A1 `24b847f`，没有合并设计分支或改动旧 PR。

## 1. 范围与身份

已实现注册、密码登录、刷新、退出和当前玩家查询。Java 21 / Boot 3.5.16 / Security 6.5.11 / MyBatis Starter 3.0.5 / MySQL 8.4.7 / Flyway；Security 版本由 Boot 管理。没有 JWT、Redis、JPA、MyBatis-Plus、WebSocket、房间或成绩接口。

- `playerId` 只在注册时生成，永久业务身份使用 UUID；登录、刷新和退出都不改变它。
- `username` 先校验 4–32 个 ASCII 字母、数字、下划线且首位字母，再按 `Locale.ROOT` 转小写；拒绝首尾空格。唯一键裁决并发注册冲突。
- `nickname` 沿用 A1 的 1–20 码点 Han ∩ Lo / ASCII 字母数字下划线规则，允许不同账号同名。昵称不能证明身份。
- 注册不自动登录。A1 的 `password_hash=NULL / DISABLED` 记录保持原样；正式注册只 INSERT 新账号，不提供激活或覆盖旧记录的入口。
- 每次密码登录重新生成 sessionId，替换同一 playerId 的旧会话。退出保留玩家账号。

## 2. 密码、安全链与持久化

密码为 15–64 Unicode 码点、UTF-8 最多 256 字节；允许空格与正常 Unicode 字符，拒绝控制字符和孤立代理项，不 trim 或规范化。`DelegatingPasswordEncoder` 仅注册 `{argon2id-v1}`，Argon2id 参数为盐 16 字节、输出 32 字节、内存 19456 KiB、迭代 2、并行度 1。无明文或 `{noop}` 回退。Bouncy Castle 显式固定 1.86，因为当前 Boot BOM 不管理此依赖。

`AuthenticationManager → PasswordLoginProvider → UserDetailsService / PasswordEncoder` 完成密码验证。选择自定义 AuthenticationProvider，而非直接使用 DaoAuthenticationProvider：未知账号和 NULL 凭据使用真实 Argon2id 假哈希，禁用账号也先验证密码；验证后在玩家行锁内再次核对状态和密码哈希，再提交会话。这样密码哈希只在短暂 CredentialUser 内流转，不进入 HTTP principal。Provider 和管理器清除凭据引用；这不承诺 JVM 中不可变 String 的物理内存擦除，也不承诺网络层绝对恒时。

HTTP 通过完整 SecurityFilterChain。只放行明确方法的四个认证 POST、GET 健康检查和退役会话错误路由；GET `/api/v1/me` 要求有效 Access Bearer，其他路径默认拒绝。公开 refresh/logout 忽略附带的旧 Authorization，凭请求体 refresh 证明会话。受保护请求只接受一个 Authorization Header，不接受 Query、Cookie、Basic、refresh 类型或多个 Bearer。

有效 access 对应 `AuthenticatedPlayer(playerId, username, nickname, sessionId, authVersion, accessExpiresAt, createdAt)`，无密码哈希或 token。Controller 从该 principal 取得身份，客户端传入 playerId 不能替换它。STATELESS 与 NullSecurityContextRepository 禁止 Servlet 会话；每次请求重新查库，结束时清理 SecurityContext。Form Login、HTTP Basic、默认 Logout 均关闭。仅 `/api/v1/**` 免 CSRF，前提是没有 Cookie 自动认证；默认不开放浏览器 CORS。

过滤器通过统一错误写出器处理认证及数据库异常，ExceptionTranslationFilter 使用同一 AuthenticationEntryPoint/AccessDeniedHandler；Controller 通过 Advice 处理业务/事务异常。401 与 403 不依赖 MVC Advice 捕获过滤器异常。SQL 参数日志关闭，敏感 DTO 的 toString 隐去凭据，错误仅输出固定 code/message，不记录请求体、原始异常或 SQL 参数。

V1 逐字保留。新增 [V2](../../game-server/src/main/resources/db/migration/V2__create_auth_sessions.sql) 创建 InnoDB `auth_session` 和 `auth_refresh_token`：玩家唯一会话、Access 哈希唯一、Refresh 哈希主键、玩家 RESTRICT 外键及会话到 refresh 的 CASCADE 外键、到期索引、DATETIME(6) 与时间 CHECK。比 #11 草案补充 `revoked_at >= created_at` CHECK。所有时间取注入 Clock 并截到 UTC 微秒；`now == expiresAt` 无效。

业务 SQL 均在 Mapper XML，使用 `#{}` 绑定、显式构造器 resultMap、UUID 文本与 LocalDateTime/UTC 转换。AuthTransactions 是带 `@Transactional` 的 Repository，Mapper、SqlSessionFactory、事务管理器使用同一 DataSource。没有生产 JdbcTemplate/JdbcClient 业务 SQL。每个会话恰有一个未消费 refresh，由玩家行锁下的事务保证，未伪造部分唯一索引。

## 3. 已实现 HTTP 契约

### 3.1 通用规则与错误顺序

所有接口位于 `/api/v1`；HTTP 实现已进入 main，v1 契约仍待跨端审核。`POST /api/v1/sessions` 不作为新账号接口的兼容别名，仅保留固定 404 错误处理，不创建访客账号或会话。

JSON 使用 UTF-8 `application/json`，允许 `charset=UTF-8`；不接受压缩请求体或其他 Content-Encoding。必填字段只接受字符串，拒绝 null、未知字段、重复字段、多个根对象、畸形 UTF-8/JSON 和类型强转。JSON 深度初值 4。结构与内容限制分开：

- `POST /auth/register`：4096 字节；三个字段，给最长密码、昵称的 Unicode 转义及 JSON 留余量。
- `POST /auth/login`：2048 字节；两个字段，64 个补充平面码点即使全写为代理对转义也能容纳。
- `POST /auth/refresh`、`POST /auth/logout`：各 512 字节；只带一个固定格式的 refresh token，包含全部字符转义的表示仍可容纳。
- 未来 `POST /scores/solo`：2048 字节；是独立业务请求，不复用账号接口限制。

上述路径均省略共同 `/api/v1` 前缀。上限包含空白和转义，按实际字节读到 `limit + 1` 即拒绝；chunked 与无声明长度的有效请求同样处理。限制不是对昵称或密码解码后的字符计数。

入口连接/速率配额可以先返回 429/503；HTTP 解析层畸形报文按容器规则处理，不保证 JSON 错误体。进入应用后，公开认证接口依次为：有界读取 413 → 媒体类型/编码 415 → JSON 结构 400 → 字段内容 400 → 账号认证或冲突检查。受保护接口先做安全链认证/授权，再由业务接口处理请求体；没有身份时先返回 401，不沿用旧访客接口“所有错误均 413 优先”的全局承诺。

应用层错误 JSON 只有字符串 `code`、`message`，不回显用户名、密码、token、SQL 或堆栈。所有账号成功和错误响应均 `Cache-Control: no-store`；有实体时为 `application/json`。客户端按 code 分支，不依赖 message 文本。204 没有响应体，也不强制 JSON Content-Type。

- 400：`INVALID_REQUEST`、`INVALID_USERNAME`、`INVALID_PASSWORD`、`INVALID_NICKNAME`。
- 401：密码登录统一 `INVALID_CREDENTIALS`；refresh 的无效、过期、撤销、已消费均 `INVALID_REFRESH_TOKEN`；受保护 HTTP/WS 握手统一 `UNAUTHENTICATED`，并带 `WWW-Authenticate: Bearer`。
- 403：已确认有效身份但无权访问业务资源时 `FORBIDDEN`。禁用账号在登录时与密码错误同为 401；旧 token 在禁用后变为无效凭据，也返回 401，避免额外暴露账号状态。
- 404：明确退役的 `/api/v1/sessions` 返回 `NOT_FOUND`；安全链为这条兼容错误路径留出 404 处理，但没有访客创建 Handler。
- 409：注册 `USERNAME_TAKEN`；未来成绩同键异内容 `IDEMPOTENCY_CONFLICT`。
- 413 `REQUEST_TOO_LARGE`；415 `UNSUPPORTED_MEDIA_TYPE`；429 `RATE_LIMITED` 并带整数秒 `Retry-After`。
- 503 `AUTH_SERVICE_UNAVAILABLE`（数据库不可用或事务未能提交）、`AUTH_BUSY`（密码运算容量耗尽）；不返回凭据，Android 保留本地成绩。普通业务存储失败使用 `SERVICE_UNAVAILABLE`，不伪装为密码错误。

### 3.2 注册

`POST /api/v1/auth/register` 公开访问，请求字段恰为 username/password/nickname。服务端规范化 username、校验 nickname、编码密码、事务插入账号。重复 nickname 合法；重复规范化 username 返回 409。注册成功 **不自动登录**，避免把账号创建和会话替换耦合。

```json
{"username":"Pilot_01","password":"ExampleOnly_password_2026","nickname":"飞行员_A01"}
```

HTTP 201；以下 ID/时间仅为样例，不保证 ID 文本可解释。

```json
{"playerId":"57a4cd4c-a218-4b32-9bdd-465d8f7288ef","username":"pilot_01","nickname":"飞行员_A01","createdAt":"2026-11-12T08:00:00Z"}
```

注册响应丢失后重试可能得到 409；客户端用原 username/password 登录确认，不生成另一玩家、不使用相同昵称认领身份。重复注册不修改既有账号。

### 3.3 登录与当前玩家

`POST /api/v1/auth/login` 公开访问，只接受 username/password，昵称不是登录条件。不存在用户名、错误密码和禁用账号返回完全一致的 401 code/message；未知用户也执行相同参数的假哈希校验，限制时间差泄露，不承诺网络层绝对恒时。

```json
{"username":"pilot_01","password":"ExampleOnly_password_2026"}
```

HTTP 200。以下 A/B/C/D token 是固定的无效示例，格式用于联调，不能用于实际登录。密码登录时刻为 `2026-11-12T08:01:00Z`。

```json
{
  "playerId":"57a4cd4c-a218-4b32-9bdd-465d8f7288ef",
  "username":"pilot_01",
  "nickname":"飞行员_A01",
  "tokenType":"Bearer",
  "accessToken":"aw_at_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
  "expiresAt":"2026-11-12T08:16:00Z",
  "refreshToken":"aw_rt_BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBA",
  "refreshExpiresAt":"2026-11-19T08:01:00Z"
}
```

`GET /api/v1/me` 需要有效 access Bearer，HTTP 200 返回与注册响应相同的四个字段（createdAt 仍为账号创建时间）。未来的历史接口也必须从 principal 推导 playerId；本轮未实现 `/api/v1/me/matches`。

```json
{"code":"INVALID_CREDENTIALS","message":"账号或密码无效"}
```

```json
{"code":"USERNAME_TAKEN","message":"该登录名不可用"}
```

注册的 409 会暴露登录名是否已占用，这是当前无邮箱体系的可用性取舍，通过限流减轻枚举；登录不得额外返回“用户不存在”。

### 3.4 刷新

`POST /api/v1/auth/refresh` 只接受 refreshToken，不需要 access Bearer（access 可能已经过期）。认证过滤器不把附带的旧 access 作为这条路由的认证来源；Android 不附带 Authorization。

```json
{"refreshToken":"aw_rt_BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBA"}
```

HTTP 200，与登录相同的八个字段。假设在 08:15 刷新，账号和 refresh 的绝对到期时间不变，两个 token 都轮换。

```json
{
  "playerId":"57a4cd4c-a218-4b32-9bdd-465d8f7288ef",
  "username":"pilot_01",
  "nickname":"飞行员_A01",
  "tokenType":"Bearer",
  "accessToken":"aw_at_CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCA",
  "expiresAt":"2026-11-12T08:30:00Z",
  "refreshToken":"aw_rt_DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDA",
  "refreshExpiresAt":"2026-11-19T08:01:00Z"
}
```

格式为字符串但不是合法 refresh 格式时返回 401；缺字段/类型错误等结构问题返回 400。过期、撤销和重放对外统一：

```json
{"code":"INVALID_REFRESH_TOKEN","message":"登录凭据已失效，请重新登录"}
```

### 3.5 退出

`POST /api/v1/auth/logout` 的请求与 refresh 相同，仅以 refresh 证明要退出的会话，不要求尚有效的 access。匹配当前 session 的有效或已消费 refresh 哈希时撤销整个 session；到期但仍匹配保留 session 的 refresh 只允许撤销，绝不能刷新/认证。未知、过期或已撤销凭据对外统一 **204 No Content**，便于安全重复退出，也不泄露是否存在。缺字段或非字符串仍为 400。

退出成功意味着该会话的 access/refresh 都不能再次使用；WebSocket 撤销通知留待 B02.2，不属于本轮已实现能力。不会删除玩家或战绩。离线点击退出时 Android 先清除本机凭据，但须提示“本机已退出，服务器撤销未完成”；不得声称已撤销服务器会话。重新登录会替换旧 session。

## 4. Token 轮换、撤销与故障

SecureRandom 分别产生 32 随机字节，Base64URL 无 padding，前缀 `aw_at_` / `aw_rt_`，共 49 个 ASCII 字符。入口校验规范编码，包括末尾 padding bits。数据库只保存完整带前缀 token 的 SHA-256 哈希（BINARY(32)）；随机 token 哈希不是密码哈希算法。

Access 默认 15 分钟；session/refresh 绝对有效期默认 7 天，不滑动延长。刷新时 `accessExpiresAt = min(now + accessTtl, session.expiresAt)`，末尾不足 15 分钟可签发较短 access。时间在获得行锁之后读取，避免排队时已过期却被放行。旧 access 在轮换提交后立即失效。

登录先验证密码，再在事务内锁玩家、复核哈希/状态、递增 authVersion 与 lastLoginAt、删除旧 session、插入新 session/refresh。删除旧 session 级联清理其 refresh 历史。只有成功提交才返回原始凭据；自然到期、普通刷新不增加 authVersion，刷新不修改 lastLoginAt。

刷新先按哈希定位 playerId，再锁玩家、以 `FOR UPDATE` 当前读重查 session/refresh，避免 MySQL REPEATABLE READ 中沿用定位时的旧快照。正常轮换同时写 used_at、新 refresh 和新 access；任一步失败则全部回滚。随机唯一冲突最多尝试三次，每次是独立回滚后的新事务，耗尽返回 503，不覆盖其他凭据。

命中当前有效会话的已消费 refresh 时，事务标记 revoked_at、递增账号版本，返回 rejected 结果。事务外 AuthService 在代理提交后才抛 401，防止撤销随异常回滚。两个并发相同 refresh 中，一个可以得到 200，另一个 401 并撤销赢家刚得到的凭据。Android 必须 single-flight，不重复发送旧 refresh。

无明文刷新响应缓存、旧 refresh 宽限或自动重发。提交成功但响应丢失、客户端未保存新 refresh，均需密码重新登录。提交确认失败返回 503 且不返回新凭据；若网络中断使提交结果未知，客户端仍以重新登录恢复，不能依据 503 假定服务端一定回滚。真实测试覆盖提交前 KILL 连接的确定回滚，不能据此声称已穷尽所有网络分区下的提交歧义。

退出与刷新使用同一锁顺序。当前保留会话的已消费或到期 refresh 可撤销；重复退出不重复增加版本。旧设备延迟退出最多影响匹配的旧 sessionId，不能撤销新密码登录。未知 refresh 不改变其他会话。

## 5. 容量、配置与实现差异

初始限额：注册每 IP 5 次/10 分钟；登录每 IP 30 次/分钟；规范化 username 失败 10 次/10 分钟后冷却 60 秒；refresh 每 session 6 次/分钟，refresh/logout 入口每 IP 各 60 次/分钟。429 有整数 Retry-After。username key 使用进程密钥 HMAC；限流表最多 10000 项并清除过期项，满时拒绝新 key，不驱逐有效限制。不信任 X-Forwarded-For/Forwarded，真实代理接入须单独配置和验证。

密码运算同时最多 2 个、等待最多 8 个、等待超过 5 秒或容量满返回 503/AUTH_BUSY。属性位于 `auth.*`，默认值及合法性校验见 AuthProperties；有效期须为正微秒且 access 不大于 session。不要把本地开发机参数当作部署容量验收。

原 #11 对 WebSocket、房间、Android 保存凭据和成绩归属的后续设计仍参考[固定设计稿第 9–16 节](https://github.com/kun520c/aircraft-war-android/blob/61109615164f256e704b1f301e6326425ca68134/docs/server/ACCOUNT_AUTH_REDESIGN.md#9-websocket房间与身份生命周期)。本次没有实现撤销推送、过期会话定时清理、密码找回或修改密码。会话重登录时清理旧历史；暂不运行定时删除，避免先行引入 WebSocket 生命周期假设。

实现与可重复验证见 [B02-A2/A3 学习导航](B02_A2_A3_AUTH_GUIDE.md)。公共协议仍待 Android 审核，跨端联调和公开部署不在本轮验收范围；本轮停止于 A2/A3。

参考：[Spring Security 认证架构](https://docs.spring.io/spring-security/reference/6.5/servlet/authentication/architecture.html)、[MyBatis-Spring 事务](https://mybatis.org/spring/transactions.html)、[Bouncy Castle 官方版本](https://www.bouncycastle.org/download/bouncy-castle-java/)。
