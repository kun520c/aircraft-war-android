# B02-A2/A3：正式玩家认证实现、测试与源码学习导航

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](R2_单Token认证.md)。


> **历史阶段记录：** 本文反映 B02-A2/A3 交付时的实现范围、当时尚未开发项和原测试结果，不代表项目最新进度。当前请看[中文文档导航](../文档导航.md)和[长期进度表](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。B06-B/C/D、B07、B09 已在未合并 Draft 链交付后端能力；main 仍以 B06-A 与 G03 为边界。

日期：2026-11-11（Asia/Shanghai）。开发目录：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android`。分支：`feature/server-account-auth`。本轮停在 HTTP 账号认证，不进入 B02.2、B03，不改 Android/Core 源码。

## 1. 交付与基线

A1 为 `24b847fb5a9303e6d6956e2b167b274e956a3abf`，设计依据为 [PR #11 / 6110961](https://github.com/kun520c/aircraft-war-android/blob/61109615164f256e704b1f301e6326425ca68134/docs/server/ACCOUNT_AUTH_REDESIGN.md)。本功能在用户正在使用的 Local checkout 建立独立分支，实施时 Draft PR 的 base 为 `feature/server-account-persistence`。#13 后续合入 main。旧 PR、其他 Worktree、未跟踪 Core 学习文档和课程资料原样保留；没有 reset、clean、stash、强推或自动合并。

完成五个入口：注册、登录、刷新、退出、GET me。稳定 playerId、真实 Argon2id 密码、单账号单会话、服务端不透明 token、完整 SecurityFilterChain 和持久化撤销均已实现。注册不登录；A1 的 NULL 密码/DISABLED 记录不激活。完整字段与错误码见 [当前账号设计](ACCOUNT_AUTH_REDESIGN.md)，公共协议仍待 Android 联合验收。

## 2. 注册调用链

从 [AuthController](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthController.java) 的 `register` 开始：先按真实远端 IP 限流，再由 AuthRequestReader 有界读入 4097 字节、检查媒体类型、UTF-8 和 JSON 结构。输入只能有 username/password/nickname 三个字符串字段。

随后 [AuthService](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthService.java) 规范化 username、校验密码及 nickname，用 PasswordEncoder 产生真实 Argon2id 哈希。密码运算发生在数据库事务之外，避免占住行锁。`AuthTransactions.register` 通过 Spring 事务代理生成 UUID 与 UTC 微秒时间，Mapper INSERT 一个带哈希的 ACTIVE 账号。

数据库唯一键裁决 username 竞争；重复请求返回 409，不改变旧账号。返回 PlayerView 四字段，没有会话或 token。A1 的 `AccountRepository.createWithoutCredentials` 保留原语义，不是正式注册的实现路径。

## 3. 登录与密码验证调用链

`AuthController.login → AuthService.login → AuthenticationManager(ProviderManager) → PasswordLoginProvider`。Provider 通过 UserDetailsService 查询 CredentialUser，仅这个临时对象携带密码哈希。BoundedPasswordEncoder 包装只支持 `{argon2id-v1}` 的 DelegatingPasswordEncoder，使用 Argon2id 的显式参数，限制同时 2 次运算与 8 个等待者。

未知账号和 A1 无凭据账号也执行假哈希校验；禁用账号先做密码匹配再拒绝。三者与错误密码统一 401 INVALID_CREDENTIALS，不暴露账号状态。这里采用自定义 AuthenticationProvider，便于把“真实密码校验 → 事务内哈希/状态复核 → 会话提交”作为一个认证结果；没有把哈希带进 HTTP principal。

`AuthTransactions.login` 锁玩家行，确认状态和哈希仍与刚验证的快照一致，然后更新 lastLoginAt/authVersion，删除旧会话及其 refresh 历史，插入新会话和 refresh。只有事务提交成功，Provider 才返回结果；finally 清除 CredentialUser 和 Authentication 的密码引用。新登录使用原 playerId，但原会话所有凭据失效。

## 4. Spring Security Filter Chain

重点阅读 [SecurityConfiguration](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/SecurityConfiguration.java)。公开放行的路径按 HTTP 方法列出，GET me 要求认证，其他请求默认 denyAll。旧 sessions 路由只返回 404。表单登录、Basic 和默认 Logout 禁用；STATELESS 与 NullSecurityContextRepository 禁止 Servlet Session，数据库 auth_session 是另一种独立的业务会话。

请求进入链后，SecurityContextHolderFilter 管理上下文生命周期；自定义 OpaqueTokenAuthenticationFilter 在 AnonymousAuthenticationFilter 之前认证 Bearer；之后 ExceptionTranslationFilter 和 AuthorizationFilter 负责未认证与无权限分支。过滤器显式清理上下文，框架也会在请求结束清理。Controller 不应自行把客户端 playerId 写入安全上下文。

401/403 由 [AuthErrors](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthErrors.java) 实现的 AuthenticationEntryPoint/AccessDeniedHandler 统一写出；过滤器中的数据库失败显式写 503。Controller 的业务/事务错误由 Advice 捕获。Controller Advice 捕不到已经发生在安全过滤器中的异常，这是必须分开处理的边界。

## 5. Access Token 认证流程

[OpaqueTokenAuthenticationFilter](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/OpaqueTokenAuthenticationFilter.java) 只接受一个 Authorization Header，格式为 Bearer + Access Token。Query、Cookie、Basic、多个凭据及 refresh 类型均不能认证。公开 refresh/logout 不使用附带的旧 access。

TokenCodec 校验类型、长度和规范 Base64URL，然后对完整 token 做 SHA-256。`AuthTransactions.authenticateAccess` 的单条 JOIN SQL 同时验证账号 ACTIVE、密码非空、版本一致及会话未撤销；Java 使用 Clock 判断 `now < accessExpiresAt` 且 `now < sessionExpiresAt`。严格到期时刻无效。

成功后建立新的 AuthenticatedPlayer，仅含稳定身份、会话信息及时间，不含密码或 token。GET me 从该 principal 返回 PlayerView；即使 Query 中携带另一 playerId，也仍只返回调用者本人。一次请求成功不代表后续匿名请求会继承其身份。

## 6. Refresh 轮换与撤销事务

最值得逐行阅读 [AuthTransactions](https://github.com/kun520c/aircraft-war-android/blob/5bc30c7d8783ab41dcf1f1d517812bfa333ddcfb/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java) 和 [AuthMapper.xml](../../game-server/src/main/resources/mapper/auth/AuthMapper.xml)。所有认证写入统一先锁玩家，然后锁会话与 refresh；定位查询不证明会话仍然有效，持锁后要用当前读重新检查。

正常刷新把旧 refresh 标记为 used，插入新 refresh 并替换 access 哈希/到期时间，三次写入同一事务。session 的 7 天绝对期限不改变；刷新不增加账号版本或修改 lastLoginAt。检查、随机冲突重试与响应都围绕事务提交边界组织，Mapper 与事务管理器共享 DataSource。

重放时返回 `RefreshResult.rejected()`，不在事务内抛 401 异常。代理提交 revoked_at 与版本递增后，AuthService 才把 rejected 转成 AuthFailure。否则 RuntimeException 会把刚写的撤销一起回滚，攻击者仍能使用凭据。

并发相同 refresh 的预期结果是一个 200、一个 401，最后整个会话撤销，赢家刚得到的 token 也失效。客户端必须 single-flight。若刷新响应丢失，就重新密码登录；服务端不保存明文响应、不提供旧 token 宽限。退出允许当前会话的已消费/到期 refresh，重复退出 204 且不重复增加版本。旧设备的延迟退出不能撤销后来登录的新 sessionId。

## 7. 优先阅读的八个文件

1. [AuthController.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthController.java)：五个 HTTP 入口及可信身份来源。
2. [AuthService.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthService.java)：输入规则、密码运算、事务外重试及错误转换。
3. [PasswordLoginProvider.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/PasswordLoginProvider.java)：Spring AuthenticationManager 的密码认证分支、统一拒绝与凭据清理。
4. [SecurityConfiguration.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/SecurityConfiguration.java)：PasswordEncoder、UserDetailsService、Provider/Manager 与完整安全链的装配。
5. [OpaqueTokenAuthenticationFilter.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/OpaqueTokenAuthenticationFilter.java)：Bearer、SecurityContext 及 Filter 错误边界。
6. [AuthTransactions.java](https://github.com/kun520c/aircraft-war-android/blob/5bc30c7d8783ab41dcf1f1d517812bfa333ddcfb/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java)：登录替换、原子刷新、重放提交与幂等退出。
7. [AuthMapper.xml](../../game-server/src/main/resources/mapper/auth/AuthMapper.xml)：参数绑定、构造器 resultMap、当前读和统一锁顺序。
8. [AuthTransactionIntegrationTest.java](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthTransactionIntegrationTest.java)：用真实 MySQL 故障和 HTTP 并发证明事务行为。

随后补读 V2、AuthRequestReader、AuthErrors、AuthRateLimiter 和 BoundedPasswordEncoder。不要一开始就从所有配置项读起；先跟踪一次注册与登录，再逐个加入拒绝和并发分支。

## 8. 实际测试结果

执行目录：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-server`。

```sh
./gradlew clean test build --no-daemon --console=plain
```

结果：**BUILD SUCCESSFUL，202 项测试，失败 0、错误 0、跳过 0，15 个 suite，约 54 秒。** 保留原 A1 的 111 项测试，新增 91 项；AccountMigrationTest 仅把迁移数量/当前版本/表清单更新为 V1+V2，原约束与重启断言保留。V1 文件逐字不变。

实际环境：macOS 26.7.1 / arm64，Temurin JDK 21.0.13+9，Gradle Wrapper 8.14.3，Docker Engine 29.9.2 / aarch64，MySQL 8.4.7 / InnoDB。运行 JVM 使用 Asia/Shanghai，MySQL 全局 +09:00，业务连接 UTC。Spring Security 6.5.11 与 Bouncy Castle 1.86 已实际编译运行。`dependencyInsight` 确认 Security 6.5.11 来自 Boot 3.5.16 BOM 约束；bootJar 包含 AuthMapper XML、V2、Security 与 Bouncy Castle 依赖。

补充静态核对：V1 SHA-256 为 `e9660f343e1af2d9953b535bfa1c4df6dbfe9ac207a11507e03aacaf5cf4921a`，与 A1 一致；生产源码无 JdbcTemplate/JdbcClient/java.sql 业务访问，Mapper 无 `${}` 拼接；文档本地目标、Python/JSON 样例解析及 diff 空白检查通过。所有 suite 的运行日志扫描未发现原始 Token、测试密码或 Argon2 哈希。

报告：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-server/build/reports/tests/test/index.html`；XML：同目录下 `build/test-results/test/`。报告及 jar 属于本地构建产物，不提交 Git。

- 原 A1：Username 23、Nickname 68、Repository 16、Migration 2、健康 200/UP 与停库 503/DOWN 各 1，全部通过。
- AuthHttpIntegrationTest：16 项，五步闭环、Argon2 参数/盐、错误密码/未知/禁用、A1 隔离、稳定身份、单登录替换、Access 边界/伪造/撤销、重放、并发刷新、退出、客户端冒用拒绝、SecurityContext 隔离、凭据擦除与日志脱敏。
- AuthValidationHttpTest：46 项，严格 JSON、媒体类型、UTF-8、码点密码、控制字符/代理项、四路字节上限、chunked、未结束大 chunk 提前 413。
- AuthTransactionIntegrationTest：13 项，共用 DataSource、DDL/外键/时间约束、注册/登录/刷新/退出/重放故障回滚、锁内状态和哈希复核、并发注册/登录/刷新/退出及新登录竞争。
- AuthCommitFailureHttpTest：1 项，真实 SQL 写入后、提交前从独立连接 KILL 当前 MySQL 连接；HTTP 503、不发新凭据、旧 token 仍可用、消费标记与插入均回滚。
- AuthDatabaseUnavailableHttpTest：1 项，实际停止自己的 MySQL 容器，Filter 与所有认证 Controller 均拒绝，健康返回 DOWN，输出不含密码/token/哈希或容器密码。
- AuthRestartHttpTest：1 项，同库重新创建完整 Spring/Tomcat 上下文，旧 access 可认证，新密码登录保持原 playerId，Flyway 历史不重写。
- AuthRateLimitHttpTest：4 项，默认 IP/账号/session 配额、Retry-After、严格冷却边界、伪造代理头无效、限流不消费 refresh。
- AuthTokenCollisionHttpTest：2 项，控制测试随机源制造真实 MySQL 唯一冲突；最多三次重试，旧会话/旧 refresh 保持可用，不覆盖其他账号。
- AuthPrimitiveTest：7 项，规范 token、配置拒绝、有界限流容量和真实 Argon2 运算的并行/排队上限。

所有新增 HTTP 用例使用随机端口真实 Tomcat、完整 Spring Security 链和 MySQL Testcontainers；无 H2、Mock Repository、独立 MockMvc 或 Docker 缺失时跳过。少量资源控制/编码组件测试不代替 HTTP 和数据库验证。触发器由测试容器 root 创建，不降低 binary log 安全配置；应用仍使用普通测试用户。KILL 故障插件只存在于测试配置。

### 值得学习的安全与并发测试

先读 `refreshReplayCommitsRevocationBeforeReturningUnauthorized` 与 `concurrentRefreshHasOneWinnerThenRevokesThatWinnersTokens`，理解为什么“一个刷新成功”不保证该响应里的 token 还能用。再读 `refreshFailureRollsBackConsumptionNewRefreshAndAccess`、`failedReplayRevocationIsReportedUnavailableAndRetryCanCommitIt`，区分业务拒绝与数据库失败。

随后读 `concurrentLogoutAndRefreshCannotLeaveAnActiveCredential`、`concurrentNewLoginAndOldRefreshNeverRevokeTheNewSession`：这两类交错证明锁顺序和 sessionId 复核的意义。`AuthCommitFailureHttpTest` 检查实际提交失败；`AuthRestartHttpTest` 检查持久化而非 Java 对象缓存。最后读 `queryCookieBasicRefreshAndDuplicateHeadersNeverAuthenticateMe` 与 `overLimitChunkedRequestReturnsBeforeClientFinishesBody`，观察 HTTP 入口与 Servlet 细节。

### 开发中发现和修复的问题

1. Boot BOM 不管理 bcprov-jdk18on，首次编译因缺版本失败；核实官方版本后显式固定 1.86，Security 仍交 Boot 管理。
2. 初次故障测试用普通数据库用户创建触发器，被 MySQL binary log 权限拒绝。改为仅测试容器 root 执行故障 DDL，没有关闭安全检查或提高应用权限。
3. MySQL CHECK 错误 3819/HY000 被 Spring 归类为 UncategorizedSQLException；测试改为断言精确数据库错误码、SQLState 和约束名，没有扩大成任意失败即可通过。
4. 大 chunk 尚未结束时 `InputStream.readNBytes(int)` 读满后仍做零长度 read，Tomcat InputBuffer 会等待更多数据。改为显式有界循环并及时 flush 拒绝响应，保留真实 Socket 回归。未通过删除用例或延长超时掩盖问题。

## 9. 修改文件索引

相对于 A1，本次只修改 `game-server` 和仓库文档。以下均相对于第 1 节的固定 Local 根目录：

- 依赖/配置：`game-server/build.gradle`、`src/main/resources/application.properties`（src 路径均位于 game-server）。
- A1 复用：`account/Username.java`、`account/Nickname.java` 仅公开原规范化入口；`account/AccountMigrationTest.java` 更新 V2 预期。
- 认证生产代码：`src/main/java/edu/hitsz/aircraftwar/server/auth/` 下的 AuthController、AuthService、AuthTransactions、AuthMapper、AuthRows、AuthModels、CredentialUser、PasswordLoginProvider、SecurityConfiguration、OpaqueTokenAuthenticationFilter、AuthRequestReader、AuthErrors、AuthFailure、AuthProperties、TokenCodec、AuthRateLimiter、BoundedPasswordEncoder。
- SQL：`src/main/resources/mapper/auth/AuthMapper.xml`、`src/main/resources/db/migration/V2__create_auth_sessions.sql`；V1 未改。
- 测试：`src/test/java/edu/hitsz/aircraftwar/server/auth/` 下的 AuthMySqlConfiguration、AuthHttpTestSupport 及第 8 节九个 suite。
- 文档：`README.md`、`docs/ARCHITECTURE.md`、`docs/PROTOCOL.md`、`docs/WORK_SPLIT.md`、`docs/DEVELOPMENT_GUIDE.md`、`docs/server/ACCOUNT_AUTH_REDESIGN.md` 和本导航。A1 导航作为历史报告保留。

## 10. 尚未验证或未实现

已通过的是当前单进程 HTTP 账号认证闭环和上述隔离测试边界。没有验证生产 MySQL 权限/TLS、校园 NAT 与真实反向代理、部署机 Argon2 容量、公开网络压力、数据库进程崩溃恢复，或所有网络分区下提交结果不明的情形。没有执行 Android 构建、双真机联调或 Core 完整测试；本次服务端构建会编译其 Core 依赖。

没有实现定时清理过期会话、密码找回/修改、WebSocket 撤销事件、连接接管或房间。内存限流重启会丢失且不跨实例共享；到期会话/refresh 历史暂保留到下一次密码登录清理。生产上线前需校准参数和补充部署验收，不能把本地测试等同于生产安全认证。本轮交付后停止。
