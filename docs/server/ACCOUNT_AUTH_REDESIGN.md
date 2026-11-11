# 玩家账号与 Spring Security 认证体系重设计

日期：2026-11-11（Asia/Shanghai）。状态：**账号与认证设计仍待审核，公共协议仍须 Android 审核；业务持久化统一使用 MyBatis + Mapper 的技术路线已由后端负责人正式决定。**

本轮只读审查现有实现并修改 Markdown，不增加生产代码、依赖、SQL 迁移或 Android/Core 改动，不操作真实数据库，不合并或关闭 PR。文中的 DDL、接口、参数和验收用例均是下一阶段的实现依据，不是运行结果。

2026-11-11 补充决定：所有生产业务数据库访问统一采用 **MyBatis + Mapper + MySQL + Flyway + Spring 事务**。使用适配 Spring Boot 3.5 的官方 `mybatis-spring-boot-starter:3.0.5`，不采用 MyBatis-Plus 或 Boot 4 的 Starter。负责人已授权独立 [Draft PR #12](https://github.com/kun520c/aircraft-war-android/pull/12) 先验证 A1，当前在原功能分支迁移 Mapper；#11 仍仅提交文档，两个 PR 不互相合入，也不自动进入 A2。初始 A1 为 `c4f7245ea6611301e125e074f3640d7b8fb844ba`，新实现及测试结果由 #12 单独记录，不视为公共协议审核通过。

## 1. 结论与业务范围

推荐 **MySQL 持久化玩家账号 + Spring Security + 服务端管理的不透明 access token/refresh token**。`playerId` 在注册时生成，此后登录、刷新和设备变化都不改变它；`username` 是唯一登录名，`nickname` 仅显示且允许重复。

迁移选择 **B：替代访客契约、从 main 建立账号模块**，同时选择性复用 A 中经过验证的校验、随机数、时钟及测试方法。按小 PR 实施，不保留双认证入口。现有 PR 尚未合并，也没有已确认的 Android 兼容契约，无需为了过渡长期维护访客身份。

MySQL 基础从 B10 提前到新 B02-A1。B10 继续负责战绩和排行榜业务。账号建设限于注册、登录、刷新、退出、当前玩家和基础安全控制；不引入 OAuth 服务、短信、邮箱、社交关系、RBAC 平台、Redis 或消息队列。

账号不是单机开局前提。未登录、断网、登录失效时仍可本地游玩；访问个人在线历史和提交成绩时才要求有效账号凭据。服务端权威 COOP 排名与客户端上报 SOLO 排名明确分开。

## 2. 已核实的基线与审查证据

2026-11-11 通过 GitHub 连接器读取仓库及 PR，使用仓库已配置的 SSH 443 成功执行 `git fetch origin`，核对本地工作树。终端受限网络中的 `gh pr view` 失败，GitHub 状态以成功的连接器结果为依据，没有把失败命令当作验证。

- `origin/main`：`7124539f094001ff28c4b949549fd6372c4c300c`，PR #8 已合并；服务端只有健康检查，Core 单机迁移已完成。
- [PR #9](https://github.com/kun520c/aircraft-war-android/pull/9)：OPEN、Draft，base `main`，head `feature/server-session-contract`，SHA `779f58534eeeda9295509f368d9dc6577d253ff3`。
- [PR #10](https://github.com/kun520c/aircraft-war-android/pull/10)：OPEN、Draft，base `feature/server-session-contract`，head `feature/server-guest-session`，SHA `ce886b247e2c8ee4e53d697a59eb5a25d71f5430`。其三个增量提交含普通 merge `01125cb`；不能把它当作从 main 独立开始的功能分支。
- 主 checkout 原位于 `feature/core-legacy-completion`，有未跟踪的学习文档、课程压缩包和目录。本设计从最新 `origin/main` 建立 `docs/account-auth-redesign-20261111`，这些文件原样保留，不纳入提交。
- `server-session-contract/aircraft-war-android` 工作树实际在 `feature/server-guest-session`，跟踪文件干净；工作树目录名不能用来推断当前分支。
- `aircraft-war-b02-1` 是 `ce886b2` 的 detached 工作树，`SessionRequestReader.java` 有未提交改动：415 的抛出移入 `catch` 后，合法解析但不受支持的媒体类型可能直接返回。这里只记录只读审查发现，不覆盖这份改动；PR 已提交版本没有该变化，本轮也未测试该脏工作树。
- 实测环境：arm64、macOS 26.7.1、Temurin JDK 21.0.13+9、Git 2.50.1；环境说明中的 macOS 26.6 与实际不同。项目使用 Gradle Wrapper 8.14.3，而不是 Maven Wrapper。

主要证据均固定到审查 SHA，避免分支后续更新改变本报告的含义：

- [C05a 契约及 R/N/H/T/C 矩阵](https://github.com/kun520c/aircraft-war-android/blob/779f58534eeeda9295509f368d9dc6577d253ff3/docs/PROTOCOL.md)。
- [B02.1 生产类目录](https://github.com/kun520c/aircraft-war-android/tree/ce886b247e2c8ee4e53d697a59eb5a25d71f5430/game-server/src/main/java/edu/hitsz/aircraftwar/server/session)、[测试目录](https://github.com/kun520c/aircraft-war-android/tree/ce886b247e2c8ee4e53d697a59eb5a25d71f5430/game-server/src/test/java/edu/hitsz/aircraftwar/server/session)。
- [B02.1 接入说明](https://github.com/kun520c/aircraft-war-android/blob/ce886b247e2c8ee4e53d697a59eb5a25d71f5430/docs/server/B02_1_INTEGRATION.md)、[源码导航与历史验证](https://github.com/kun520c/aircraft-war-android/blob/ce886b247e2c8ee4e53d697a59eb5a25d71f5430/docs/server/B02_1_SOURCE_GUIDE.md)。
- 本分支的[协议](../PROTOCOL.md)、[需求](../REQUIREMENTS.md)、[架构](../ARCHITECTURE.md)、[任务分工](../WORK_SPLIT.md)及[开发指南](../DEVELOPMENT_GUIDE.md)。Android 当前源码仍是启动页，尚无注册、网络客户端或 Room 成绩实现，相关条目是接入规划。

## 3. 现有实现分析

调用链为 `SessionController → SessionRequestReader → SessionService → Nickname / InMemorySessionStore`。服务每次创建 UUID 玩家和随机 token，存储持有 `token → PlayerIdentity + expiresAt`。同一锁覆盖过期回收、判满、ID/token 查重和登记；校验只在 `now < expiresAt` 返回不可变身份。

### 3.1 长期身份问题

1. 访客创建即创建玩家，同名重试、token 过期或丢失都会生成新 `playerId`。没有证明“这是上次那个玩家”的长期凭据，昵称也不能承担证明。
2. 身份与会话同驻进程内 HashMap。服务重启丢失映射，多实例不能共享；持久化战绩即使存在，也无法可靠恢复其所有者。
3. 没有账号唯一约束、密码验证、账号状态、退出撤销或安全续签。单加一个 Security Filter 只能包装现有短期身份，不能解决这些业务缺口。
4. 每进程 10,000 条容量和全表扫描只约束访客存储，不是账号数、连接数、房间数或吞吐保证；不能直接搬成数据库账号限制。
5. C05a 已正确区分“到期不打断进行中对局”和“新连接拒绝过期 token”，但 B02.1 尚未实现 WebSocket，因此没有实际完成这项游戏连续性保证。
6. Android 保存旧 token 只能延长一次访客会话的使用，不会自动产生稳定账号。离线补传若在重新创建访客后进行，会把成绩归到另一身份。

### 3.2 可保留的设计价值

保留不可变玩家值对象、服务端生成身份、密码之外的高熵随机凭据、注入 `Clock`、严格到期边界、JSON/UTF-8 校验、按实际字节有界读取、`no-store`、固定错误码和凭据脱敏。房间串行所有权、同一对局全量恢复、旧连接输入失效、成绩幂等和两人成绩事务也继续成立。

存储实现需要更换，但“检查与写入属于同一原子边界”的原则继续适用；数据库唯一约束和行锁承担持久化并发正确性，不能用 JVM `synchronized` 假装跨事务安全。

### 3.3 测试证据的限度

PR #10 的历史报告记载 194 项测试、8 个 suite、失败/错误/跳过均为 0：Nickname 68、Reader 3、Service 9、Properties 9、Concurrency 4、MockMvc HTTP 87、真实嵌入式 HTTP 13、原健康检查 1。本轮核对测试源码和报告，**未重新运行 Java 测试**，不能把历史结果计为新认证体系已通过。

`SessionHttpTest` 使用 `standaloneSetup`，其 87 项不能证明 Security Filter Chain 正确。真实 HTTP 测试的 chunked、有界读取和日志检查仍有价值，但需要接入完整安全链后重新验证。具体迁移见第 12、13 节。

## 4. 方案比较与明确推荐

### 4.1 Spring Security + JWT

access token 本地验签，可减少查询，适合多个独立资源服务验证同一发行者凭据。代价是签名密钥配置和轮换、固定算法及 issuer/audience 校验、时钟边界和 claim 演进。签名只证明凭据未被篡改，不隐藏载荷，也不使 `nickname` 成为实时数据库值。

要立即退出、禁用账号或发现 refresh 重放，仍需要服务端会话状态、撤销列表或版本检查。若每次请求又查状态，其减少数据库查询的收益有限。续签和一次性 refresh 的并发问题不会因 JWT 消失。

WebSocket 握手可以验 JWT，断线重连仍要有效新凭据；已连接对局的生命周期仍需单独设计。测试除账号、数据库、刷新、撤销外，还需错误算法、签名、发行者、受众、密钥轮换等案例。Android 只需传 Bearer，不能因为能解码 JWT 就自行决定鉴权成功。

### 4.2 Spring Security + 服务端不透明 Token

随机 token 不承载玩家资料；哈希定位数据库会话，关联持久化玩家。有效期、撤销、单设备策略直接由服务端状态表达。刷新仍需要事务和重放检测，不能声称比 JWT 少掉所有认证复杂度。

代价是 HTTP 鉴权和新 WebSocket 握手依赖数据库；数据库故障时拒绝新认证。进行中对局通过已验证的连接身份继续，不在每个 MOVE_INPUT 或 40 ms 逻辑步查库。当前是一个服务进程、两个玩家一房的课程项目，这项取舍更容易实现、解释和测试。

Android 接入成本与 JWT 接近：安全保存 refresh、内存保存 access、到期刷新、握手传 Header。数据库本来就要用于账号和战绩，无需 Redis 或独立认证服务。

**选择不透明 Token 的依据是当前部署边界与撤销需求，而不是为了保留 HashMap。** 将来出现多个独立资源服务及有数据支持的鉴权查询瓶颈时再评估 JWT；此时稳定 `playerId`、账号表和业务授权边界可以继续保留。

## 5. 身份与数据库设计

### 5.1 字段语义

- `playerId`：注册成功时由服务端生成 UUID，外部为不透明字符串；永久不因登录、刷新、昵称或设备变化而修改。UUID 不替代权限校验。
- `username`：输入限 4–32 个 ASCII 字母、数字、下划线，首字符为字母。拒绝首尾空格而非自动去除；统一按 `Locale.ROOT` 转小写保存、查询。`Pilot_01` 和 `pilot_01` 为同一登录名。初版不可改名、不回收旧账号名。
- `nickname`：沿用 C05a 的 Han ∩ Lo / ASCII 字母数字下划线白名单、1–20 Unicode 码点；先拒绝控制字符和未配对代理项，再去除首尾空白，内部空白拒绝。可去除集合为 U+0020、U+00A0、U+1680、U+2000–U+200A、U+2028–U+2029、U+202F、U+205F、U+3000，共 19 种；不做 Unicode 规范化。允许重复，不用作登录或查找所有者。初版不增加修改昵称接口。
- `passwordHash`：只存带算法标识和参数的密码哈希，任何 API、principal、日志都不包含它。密码规则与哈希见第 7 节。
- `createdAt`、`lastLoginAt`：UTC；后者仅在成功密码登录的会话事务中更新，刷新不更新它。`status` 初版只有 `ACTIVE` / `DISABLED`；不构建管理员 UI。
- `sessionId`：内部登录会话标识，每次密码登录重新生成。它不是业务玩家 ID，也不是客户端可使用的认证凭据。
- `authVersion`：账号上的单调递增凭据版本，在新密码登录、有效会话退出/重放撤销、禁用时增加；自然到期、refresh 轮换和过期清理不增加。session 和连接保存验证时的版本，用来区分“自然到期行已清理”和“曾被显式撤销”，不承担业务身份作用。

### 5.2 三张最小表的 DDL 草案

目标为 MySQL 8.4 LTS / InnoDB；实际安装版本、时区配置和驱动兼容在 B02-A1 核实。本轮不安装、启动数据库或执行以下 SQL。使用可读的 `CHAR(36)` UUID，当前规模不为二进制 UUID 增加转换代码。

```sql
CREATE TABLE player_account (
    player_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    nickname VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    password_hash VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    auth_version BIGINT UNSIGNED NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    last_login_at DATETIME(6) NULL,
    PRIMARY KEY (player_id),
    UNIQUE KEY uk_player_username (username),
    CONSTRAINT ck_player_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_player_username CHECK (
        REGEXP_LIKE(username, '^[a-z][a-z0-9_]{3,31}$', 'c')
    ),
    CONSTRAINT ck_player_nickname_length CHECK (CHAR_LENGTH(nickname) BETWEEN 1 AND 20)
) ENGINE=InnoDB;

CREATE TABLE auth_session (
    session_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    player_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    auth_version BIGINT UNSIGNED NOT NULL,
    access_token_hash BINARY(32) NOT NULL,
    access_expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    PRIMARY KEY (session_id),
    UNIQUE KEY uk_session_player (player_id),
    UNIQUE KEY uk_session_access_hash (access_token_hash),
    KEY ix_session_expiry (expires_at),
    CONSTRAINT fk_session_player FOREIGN KEY (player_id)
        REFERENCES player_account(player_id) ON DELETE RESTRICT,
    CONSTRAINT ck_session_dates CHECK (
        created_at < access_expires_at AND access_expires_at <= expires_at
    )
) ENGINE=InnoDB;

CREATE TABLE auth_refresh_token (
    token_hash BINARY(32) NOT NULL,
    session_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    issued_at DATETIME(6) NOT NULL,
    used_at DATETIME(6) NULL,
    PRIMARY KEY (token_hash),
    KEY ix_refresh_session (session_id),
    CONSTRAINT fk_refresh_session FOREIGN KEY (session_id)
        REFERENCES auth_session(session_id) ON DELETE CASCADE,
    CONSTRAINT ck_refresh_used CHECK (used_at IS NULL OR used_at >= issued_at)
) ENGINE=InnoDB;
```

`uk_session_player` 明确表达“一账号一个当前登录会话”，不是多个设备共享一个可变 token。每次重新密码登录，在事务中锁玩家行、递增 auth_version，删除旧 session（级联删除其 refresh 哈希），插入携带新版本的 session 及首个 refresh；旧会话的连接另走撤销通知。对当前 session 刷新时，保留已消费 refresh 哈希直到 session 到期，用于识别重放，因此需要第三张表。

应用层维护“一个 session 恰好一个未消费 refresh”的不变量：初次插入与每次轮换均在同一个玩家行锁下完成。MySQL 没有这里所需的通用部分唯一索引，不把 `UNIQUE(session_id, used_at)` 当作该不变量的证明；测试必须直接断言未消费行数量为 1。

所有时间从注入的 UTC `Clock` 取得，写入前统一截到微秒，并用同一精度输出到期时间。JDBC 时区固定 UTC；禁止一部分用数据库 `NOW()`、一部分用本地系统时区。`now == expires_at` 无效，配置时长必须为正且 access TTL 不大于 session TTL。

随机 token 的 SHA-256 哈希用于索引，数据库不保存原始 token；这只适用于 256 位随机凭据，**绝不用于替代密码哈希**。密码哈希自带独立盐。唯一约束负责 username、玩家 ID、token 哈希冲突；随机冲突最多重试 3 次后安全失败，不能覆盖已有行或无限循环。

### 5.3 事务、持久化与清理

采用 **MyBatis + Mapper + MySQL + Flyway + Spring 事务**。业务 SQL 放在按业务组织的 Mapper XML 中，接口使用 `@Mapper`，参数使用 `#{...}` 绑定，不使用 `${...}` 拼接外部输入。Repository 保留输入规范化、服务端 ID、时间处理及事务边界，数据库访问委托给 Mapper；生产业务不得直接使用 `JdbcTemplate`/`JdbcClient` 编写 SQL，不增加 JPA 或 MyBatis-Plus。

结果使用明确的 `resultMap` 与数据库行 DTO：A1 的 `AccountRow` 逐字段映射 UUID 文本、username、nickname、状态枚举、long 类型 authVersion 和 LocalDateTime；Repository 显式进行 UUID 解析及 UTC Instant 转换。DATETIME(6) 通过 LocalDateTime 类型处理器读取，不能因默认时区或隐式自动映射丢失字段、偏移时间。MyBatis-Spring 的 SqlSession 与 Spring 事务管理器使用同一 DataSource，`@Transactional` 统一控制提交/回滚，不手工提交 Mapper 会话。MyBatis 底层仍使用 JDBC 驱动和 HikariCP，这不代表继续以 Spring JDBC 作为业务编程方案。[官方 Starter 兼容说明](https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/)与[事务说明](https://mybatis.org/spring/transactions.html)。

数据库运行账户只授权业务 DML，迁移账户单独授权 DDL；真实凭据从受控外部配置读取，不放入 Git。测试使用专用临时 MySQL/Testcontainers，不对用户现有库运行迁移。测试可使用 JDBC/JdbcTemplate 独立验证原始约束、时间值、事务可见性和隔离清理，不能借此保留生产业务直连 SQL。

A1 的阶段性实现只创建 `password_hash=NULL`、`DISABLED` 记录，数据库约束禁止无凭据的 ACTIVE 账号；没有密码输入或可认证的测试账号。第 5.2 节的密码非空 DDL 仍是后续认证闭环目标，A1 的可空预留和已实测约束以 #12 迁移为准。本次 Mapper 调整不改变该迁移、唯一性或身份语义。

注册在完成限流、输入校验、密码哈希后插入玩家。预先查重只能改善提示，最终由唯一约束裁决并发注册，冲突映射 409。密码哈希不放在持行锁的临界区中。

登录先通过 Spring Security 验证密码，随后事务锁玩家行并复核账号状态及哈希版本是否仍与刚验证的记录一致，再替换 session。刷新、退出和禁用也遵循同一顺序：先定位 playerId，再锁玩家行，重新查询 session/token，复核后写入；不以锁外查询结果直接修改。并发登录按成功提交顺序决定最后一个有效会话；返回后被后续登录替换的 token 可立即失效，客户端处理 401。

行锁的用途和事务要求参考 [MySQL 锁定读](https://dev.mysql.com/doc/refman/8.4/en/innodb-locking-reads.html)。不使用 `SELECT` 后无锁更新、也不把 HashMap 容量测试当作数据库事务验证。

session 过期后可按索引分批清理并级联删除 refresh 行；清理也按玩家行锁顺序复核并按原 sessionId/到期条件删除，不能根据过时查询仅按 playerId 删除新登录。仍有 RUNNING 连接使用到期继续权时，延迟清理该 session 及 refresh 哈希，直到连接/当前对局结束，以便到期后仍能明确退出该连接；过期行保留不等于凭据可用于刷新或新认证。已消费 refresh 在 session 仍有效时不能提前删除，否则失去重放识别。每次刷新消耗一条历史行，按第 7 节限制刷新频率。密码、完整请求、原始 token 不进入审计表；仅记录必要的事件码、时间、内部 sessionId 和 playerId。删除账号、改名、密码找回与历史匿名化不在初版范围，不能手工级联抹除战绩。

## 6. HTTP API 契约提案

### 6.1 通用规则与错误顺序

所有新接口仍位于 `/api/v1`；它们是尚未冻结 v1 草案的替代提案，不代表已发布 v1 可任意破坏兼容。上线前双方确认后冻结；若已有未发现的消费方，先协调切换窗口。`POST /api/v1/sessions` 不作为新账号接口的兼容别名，新模块不注册该路由，返回 404。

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

### 6.2 注册

`POST /api/v1/auth/register` 公开访问，请求字段恰为 username/password/nickname。服务端规范化 username、校验 nickname、编码密码、事务插入账号。重复 nickname 合法；重复规范化 username 返回 409。注册成功 **不自动登录**，避免把账号创建和会话替换耦合。

```json
{"username":"Pilot_01","password":"ExampleOnly_password_2026","nickname":"飞行员_A01"}
```

HTTP 201；以下 ID/时间仅为样例，不保证 ID 文本可解释。

```json
{"playerId":"57a4cd4c-a218-4b32-9bdd-465d8f7288ef","username":"pilot_01","nickname":"飞行员_A01","createdAt":"2026-11-12T08:00:00Z"}
```

注册响应丢失后重试可能得到 409；客户端用原 username/password 登录确认，不生成另一玩家、不使用相同昵称认领身份。重复注册不修改既有账号。

### 6.3 登录与当前玩家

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

`GET /api/v1/me` 需要有效 access Bearer，HTTP 200 返回与注册响应相同的四个字段（createdAt 仍为账号创建时间）。`GET /api/v1/me/matches` 同样从 principal 推导 playerId；不接受客户端用查询参数切换历史所有者。

```json
{"code":"INVALID_CREDENTIALS","message":"账号或密码无效"}
```

```json
{"code":"USERNAME_TAKEN","message":"该登录名不可用"}
```

注册的 409 会暴露登录名是否已占用，这是当前无邮箱体系的可用性取舍，通过限流减轻枚举；登录不得额外返回“用户不存在”。

### 6.4 刷新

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

### 6.5 退出

`POST /api/v1/auth/logout` 的请求与 refresh 相同，仅以 refresh 证明要退出的会话，不要求尚有效的 access。匹配当前 session 的有效或已消费 refresh 哈希时撤销整个 session；到期但仍匹配保留 session 的 refresh 只允许撤销，绝不能刷新/认证。未知、过期或已撤销凭据对外统一 **204 No Content**，便于安全重复退出，也不泄露是否存在。缺字段或非字符串仍为 400。

退出成功意味着该会话的 access/refresh 都不能再次使用；该 session 的 WebSocket 按主动退出处理。不会删除玩家或战绩。离线点击退出时 Android 先清除本机凭据，但须提示“本机已退出，服务器撤销未完成”；不得声称已撤销服务器会话。重新登录会替换旧 session。

## 7. Spring Security 结构与安全控制

### 7.1 安全链与业务身份

维持 Java 21 / Spring Boot 3.5.16；Security 由现有 Boot BOM 管理，不自行拼接 7.x 依赖。核查时 [Boot 3.5 依赖表](https://docs.spring.io/spring-boot/3.5/appendix/dependency-versions/coordinates.html)列出 Security 6.5.11；正式实现再以 Gradle dependencyInsight 确认解析版本。

持久化采用官方 `org.mybatis.spring.boot:mybatis-spring-boot-starter:3.0.5`，由其接入 MyBatis-Spring 与 JDBC/Hikari 基础设施，保留 Boot 管理的 MySQL 驱动和 Flyway（含 MySQL 支持）。后续认证阶段再新增 `spring-boot-starter-security`、`spring-security-test` 与 Argon2 所需 Bouncy Castle；A1 不提前集成密码业务。B02.2 再引入原生 WebSocket starter；不同时引入 STOMP、Spring Session、OAuth Authorization Server 或 JWT 库。

1. `SecurityFilterChain` 匹配 HTTP API 与 `/ws/v1/battle`，只放行明确方法的注册、登录、刷新、退出及现有健康检查；其余未列出的路径默认拒绝。旧 `/api/v1/sessions` 专门定义为不受支持的 404，不能落回访客创建逻辑。
2. 登录 Controller 严格解析 DTO，再调用 `AuthenticationManager`。`DaoAuthenticationProvider` 经 `UserDetailsService` 加载账号，用 `PasswordEncoder` 匹配密码。成功凭据在返回前擦除，不将密码带入响应或业务 principal。
3. `OpaqueTokenAuthenticationFilter` 只提取一个 Authorization Bearer Header，拒绝重复 Header、多个凭据及错误 token 类型；委托 `AuthenticationProvider`/TokenService 查 token 哈希、有效期、撤销、账号状态和 authVersion 一致性。禁止 query 参数、Cookie 或 payload 认证回退。
4. 验证成功创建新的 `SecurityContext`，principal 为不含秘密的 `AuthenticatedPlayer(playerId, username, nickname, sessionId, authVersion, accessExpiresAt)`。业务服务接收 `PlayerIdentity(playerId, nickname)` 或明确 playerId；不把 `Authentication.getName()` 当作数据库玩家主键。
5. 使用 `SessionCreationPolicy.STATELESS`、无 HTTP Session 的 SecurityContextRepository，禁用表单登录、HTTP Basic 和默认登出页面；每个请求重新验证 Bearer。STATELESS 指不使用 Servlet 会话，不表示没有 MySQL 登录会话。
6. Filter 内的失败由 `AuthenticationEntryPoint`/专用安全错误写出器生成统一 JSON；授权失败由 `AccessDeniedHandler`，MVC 校验由 Advice。三者使用同一错误 DTO，不能只写 Controller Advice 就假定能捕获所有 Filter 异常。异常分支和请求结束必须清理线程上下文。

这些职责与 [Spring Security 认证架构](https://docs.spring.io/spring-security/reference/6.5/servlet/authentication/architecture.html)对应。后台线程和房间执行者不依赖请求线程的 ThreadLocal；显式传递已验证的不可变身份与连接代次。只用普通玩家权限，不提前建角色/权限表。

### 7.2 密码

推荐 Argon2id，经 `DelegatingPasswordEncoder` 保存明确的 `{argon2id-v1}` 标识，参数初值为内存 19456 KiB、迭代 2、并行度 1、盐 16 字节、哈希 32 字节；显式配置，不把 Spring 的某个 defaults 方法名当作满足当前安全基线的证明。该参数基于 [OWASP 密码存储建议](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)，上线前在目标部署机测量耗时及内存并记录。

密码为 15–64 个 Unicode 码点、UTF-8 不超过 256 字节，允许空格和各类可用字符；拒绝控制字符和未配对代理项。不 trim、不改大小写、不做静默 Unicode 规范化，不截断。前端不强制“必须混合四类字符”，不把中文字符按一个字节计数。不保存或上传密码提示。这里选择 15 位下限是无 MFA 的项目策略，需在设计审核时确认。

编码和匹配交给 PasswordEncoder，禁止明文、可逆加密、MD5 或单次 SHA-256 存储密码；禁止 fallback 到 `{noop}`。保留参数升级的算法标识，成功密码登录后才可升级哈希，不能批量“重新哈希已有哈希”。[Spring 密码存储说明](https://docs.spring.io/spring-security/reference/6.5/features/authentication/password-storage.html)解释了自适应哈希与算法标识。

初始密码运算并发上限 2、等待队列上限 8，超出返回 503/AUTH_BUSY；目标机需校准，不能仅按 24GB 开发机内存推断服务器吞吐。当前不实现找回密码；忘记密码不能凭昵称恢复或绕过认证，课程测试可另建账号，真实账号恢复流程留待单独审核。

### 7.3 限流、CSRF/CORS 与日志

单进程初版使用容量有界、带到期淘汰的内存限流器，不为此部署 Redis。建议起点：注册每 IP 5 次/10 分钟；登录每 IP 30 次/分钟，同时对规范化 username 的失败计数在 10 分钟 10 次后冷却 60 秒；refresh 每 session 最多 6 次/分钟并有 IP 配额；其他认证入口每 IP 60 次/分钟。429 带 Retry-After，不采用永久锁号，也不无限 `sleep` 占住请求线程。

以上数字是待调优策略，不是压测成果。对不存在 username 使用相同计数和冷却；失败 key 可用进程密钥 HMAC 后索引，避免存储完整用户名；不得记录密码。限流状态重启丢失、校园 NAT 误伤及分布式绕过是已知限制，公开部署前必须压测并复核代理限额。只信任配置的反向代理，不能直接相信任意 X-Forwarded-For。[OWASP 认证建议](https://cheatsheetseries.owasp.org/cheatsheets/Authentication_Cheat_Sheet.html)是统一失败提示和防暴力尝试的参考。

当前是原生 Android 显式 Header Bearer、无 Cookie/Basic 自动认证；仅对这条 API 安全链关闭 CSRF。不能因设置 STATELESS 就推出所有应用都免 CSRF；以后改为浏览器 Cookie 登录必须重新启用并设计 CSRF 防护。[Spring CSRF 文档](https://docs.spring.io/spring-security/reference/6.5/servlet/exploits/csrf.html)说明默认防护边界。

Android 不受浏览器 CORS 机制约束；默认不开放浏览器跨源 API。若后续确有网页调试器，逐一列出允许 Origin、方法与 Header，不能使用带凭据的通配来源。WebSocket 另校验 Origin：允许原生客户端不带 Origin，有 Origin 时必须在明确白名单；Origin 不是认证凭据，不能替代 Bearer。

共享环境 HTTPS/WSS，Android 不允许信任所有证书/跳过主机名验证。访问日志、反向代理、异常处理、SQL 参数日志、HTTP 调试拦截器与崩溃上报都过滤 Authorization、password、refreshToken、accessToken；响应 DTO 的 toString 隐去两个 token。不要把完整认证请求存到测试失败快照或 PR。日志只记录稳定错误码、请求 ID 和必要的内部身份，不打印原始解析异常内容。

## 8. Token 生命周期与竞态

access 和 refresh 分别独立生成 32 个随机字节，URL-safe Base64 不补 `=`。类型前缀分别 `aw_at_`、`aw_rt_`，总长度各 49 个 ASCII 字符；前缀不增加随机熵。哈希覆盖完整带前缀 token，并在入口校验类型，防止 refresh 被当成 access。

access TTL 初值 15 分钟；登录 session/refresh 绝对期限为成功密码登录后 7 天，不滑动延长。每次刷新得到新的 access 和 refresh，`expiresAt = min(now + 15 分钟, session.expiresAt)`，`refreshExpiresAt` 始终等于 session 到期时刻。最后几分钟刷新仍可获得更短 access；到期必须重新密码登录，playerId 不变。客户端尊重返回时间，不能硬编码 TTL。

刷新事务：按哈希定位 session/player → 锁玩家行 → 重读并复核 ACTIVE、authVersion 一致、未撤销、严格未到期及 refresh 未消费 → 将旧 refresh 标为 used → 写入新 refresh 并替换 access 哈希/到期 → 提交 → 返回原始新 token。只有提交成功才返回凭据。刷新后旧 access 对新 HTTP 请求与新 WS 握手立即无效；已建立的对局连接按第 9 节继续。

若命中已消费 refresh，撤销该 session 并递增账号 authVersion，提交撤销，再返回统一 401；特别注意不能在同一事务中直接抛回滚异常而把撤销撤回。两个并发刷新中第一个可成功，第二个视为重放并撤销整个 session，包括第一个刚获得的 token。Android 必须 single-flight 串行刷新，等待中的请求共享同一次结果。

本方案不缓存明文刷新响应、不设旧 refresh 宽限窗口。刷新成功但响应丢失，或客户端未持久化新 refresh 即崩溃，都要求重新密码登录；不盲目重复旧 refresh。这牺牲少量便利，换取明确的重放语义。网络歧义不会产生新 playerId；重新登录后仍可在房间保留期内恢复原身份。

退出/禁用与刷新使用同一锁顺序。对当前未撤销会话的显式撤销同步递增账号 authVersion；重复退出不反复增加版本。先退出则刷新失败，先刷新则退出通过旧 refresh 哈希仍可撤销同一 session；旧设备的延迟退出最多作用于其旧 sessionId，不能撤销后来密码登录的新 session。未知随机 token 的失败不能撤销其他会话。

数据库重启但数据仍在时，未到期凭据继续可验证；应用重启不会丢玩家身份。房间仍是进程内状态，应用重启后不能承诺恢复原进行中战场，这和账号持久化是两个能力。

## 9. WebSocket、房间与身份生命周期

### 9.1 握手与成员绑定

原生 Android WebSocket 在 `GET /ws/v1/battle` 的 HTTP Upgrade 请求中发送 access Bearer。Security 在升级前认证，失败返回 HTTP 401/503，尚未建立连接时没有 WebSocket ERROR 包。成功的 HTTP Principal 交给 WebSocket；这与 [Spring WebSocket 认证说明](https://docs.spring.io/spring-security/reference/6.5/servlet/integrations/websocket.html)一致。该文档中的 STOMP 消息授权不能直接替代本项目原生 JSON Handler 的逐消息业务校验。

连接保存可信 `playerId + sessionId + authVersion + accessExpiresAt + connectionId + generation`。握手先登记不可接收业务的 pending 连接槽，再于游戏循环外重核会话状态/凭据版本，只有槽未被撤销事件标记时才原子激活；失败清理 pending 槽。不能做“最后查库 → 无保护登记”的 check-then-act，避免期间发生的退出/新登录事件漏掉连接。客户端上行信封 playerId 必须为 null；非 null 直接 INVALID_INPUT，payload 中的伪造身份字段也拒绝。任何房间成员、角色、战绩归属都来自连接身份。

`CREATE_ROOM` / `JOIN_ROOM` 由房间执行者检查状态与容量，再把可信玩家加入成员表；一个 playerId 同时只能占一个活动房间成员位。相同账号不能当两个人占满同一房间；昵称相同但 playerId 不同的两个账号可以联机。

### 9.2 到期与撤销是不同事件

- 自然到期时，若已绑定 RUNNING 对局，连接获得仅针对该 `matchId` 的继续权：允许移动、冲刺、PING、LEAVE 和接收当前结果；不允许新建、加入另一房间或开始另一局。输入仍检查连接代次、matchId、频率、范围与玩家状态。
- 等待房间或房间外连接到期时，发送 `ERROR/AUTH_EXPIRED` 后以应用关闭码 4001 关闭；进入普通掉线保留流程。HTTP 刷新不会远程修改旧连接 principal，客户端用新 access 重新建立连接。
- RUNNING 结束后先发送 GAME_ENDED；已过认证期限的连接发送 AUTH_EXPIRED 并关闭，发送等待最多 5 秒，慢客户端按恢复/结果查询处理。不能把当前对局继续权无限扩展到大厅或下一局。
- 主动退出、账号禁用、refresh 重放和新密码登录替换会话属于显式撤销，不适用自然到期豁免。发送 `AUTH_REVOKED` / `SESSION_REPLACED`，关闭码 4003 / 4002；旧连接输入失效。
- 主动退出登录等同该成员主动离开，按现有 PLAYER_LEFT 结算政策处理。新登录替换只把旧连接置为掉线，保留恢复窗口，让新设备有机会 RESUME。禁用/重放按安全撤销断线处理，后续只有新有效认证且业务资格允许时才能恢复。

会话自然过期或清理数据库行本身不能触发进行中对局强制关闭。房间保存的可信身份不依赖 token 哈希条目继续存在。自然到期是否允许当前操作由房间执行者串行判断，不能在网络线程先检查“已开局”后绕过后续状态变化。

### 9.3 断线恢复与连接替换

建议初值：心跳 5 秒、超时 15 秒、检测掉线后保留 30 秒、FINISHED 结果保留 60 秒；由 ROOM_STATE 下发前三项，须跨端审核。保留时间从服务端确认掉线算起，不从客户端声称的时刻算起。

1. 断线后若 access 已过期/被刷新替换，先用 refresh 获取新 access；refresh 不可用则密码登录。过期 access、playerId、昵称、房间码都不是恢复凭据。
2. 新连接通过握手后发送原信封 `RESUME`，携带 roomId，上行 playerId 仍 null，payload 为 `{}`。服务器从 principal 查找原成员；房间码仅是定位符。不同玩家即使知道 roomId 也不能接管成员。
3. 房间执行者在保留期内原子替换成员连接，递增 generation。旧连接关闭回调只有携带仍匹配的旧 generation 才能影响成员；旧连接已排队的输入同样因代次失配而丢弃。
4. 新连接 seq 从 1 开始，依次收 ROOM_STATE、RUNNING 时的 GAME_STARTED + 全量 SNAPSHOT，或 FINISHED 时的 GAME_ENDED。客户端清空旧插值缓存，不重放旧操作和效果事件。
5. 超出恢复窗口或房间已回收返回 RESUME_EXPIRED；可以登录同一账号查询已持久化历史，但不能凭 playerId 复活旧战场。服务重启造成的房间丢失也属于此边界。

两个同时通过认证的新连接争用成员位，由同一执行者决定最后接管者；每次接管使上一代失效，不并行控制同一飞机。连接限流、roomId 合法性与入队容量仍单独检查。

### 9.4 多设备及撤销传递

初版采用“最后一次成功密码登录有效”，新登录替换旧 session；旧设备不能通过 refresh 抢回。需要同时控制两架飞机时使用两个账号。客户端应提示已有设备可能被替换，不做密码自动重试造成设备互踢。将来开放多设备需移除唯一约束并重新设计会话列表与撤销范围，不在本轮增加复杂度。

数据库撤销提交后，发布进程内事件给连接注册表，立即标记匹配 sessionId 为不可接收输入并交房间执行者处理；队列满时关闭传输并使代次无效，不能静默丢弃撤销事件。握手登记和撤销通知要有竞态测试。以每 5 秒一次、在游戏循环外批量复核玩家 status/authVersion 补偿漏通知；版本变化使旧连接失效，即使旧 session 已删除也能识别显式撤销。版本未变且只是自然过期清理时，当前对局继续权保留。正常通知立即生效，漏通知的降级传播窗口最多一个复核周期加查询耗时，不能宣称跨组件绝对瞬时撤销。

数据库暂不可用时，新登录、刷新、受保护 HTTP 与新握手失败关闭；已认证进行中对局继续，暂停新开局并告警。显式撤销在数据库提交前不能声称成功；故障期无法得知外部禁用是可接受但须记录的限制。当前只支持单服务实例，跨实例撤销广播、房间迁移和崩溃恢复均延期。

## 10. Android 接入与离线玩法

### 10.1 凭据保存

access token 只保存在进程内存；refresh token 加密存储在应用私有空间，AES-GCM 密钥由 Android Keystore 持有，每次加密使用唯一随机 IV，保存版本/IV/密文，不能把 token 字符串直接当成 Keystore 条目。参考 [Android Keystore](https://developer.android.com/privacy-and-security/keystore)。解密失败、密钥失效或重装后重新登录，不回退明文存储。

凭据文件排除云备份与设备迁移，按 API 26–30 与 31+ 分别验证备份规则；参见 [Android 备份控制](https://developer.android.com/identity/data/autobackup)。[EncryptedSharedPreferences](https://developer.android.com/reference/androidx/security/crypto/EncryptedSharedPreferences)已标为 deprecated，不把它直接写成新接入的默认依赖。Android 负责人在 A08-AUTH 验证具体封装与设备行为。

不保存密码到 SharedPreferences、Room、日志或 BuildConfig；可允许系统密码管理器按平台能力填充。非秘密的 playerId/username/nickname 可作为本地显示缓存，但只有当前认证响应能确认在线身份。

App 重启后读取 refresh，联网刷新并调用 me 核对身份；没有网络则显示“离线/未验证登录状态”，照常单机。成功刷新后原子保存新 refresh 再向等待请求发布新 access，不能分别异步写入而留下混合凭据。

一个认证协调器负责 single-flight 刷新。access 接近到期（例如提前 60 秒）或受保护请求收到 401 时最多刷新一次；失败再进入登录，不无限递归。非幂等写请求不自动重发；成绩请求因有固定幂等键可以重试。登录、刷新和切换账号期间冻结联网发送，防止旧账号数据用新账号凭据发出。

WebSocket 通过 Header 传 access，URL 不放 token。原生库支持自定义握手头；浏览器 WebSocket 的头部限制不在本轮解决。上线必须验证 API 26、真机重启、进程回收、备份/恢复、断网退出和并发 401。

### 10.2 单机与离线归属

本地成绩至少记录 `localMatchId/clientMatchId`、难度、分数、完成时间、`ownerPlayerId`（可空）和同步状态。开局时捕获本地账号归属，结束时不因当前 UI 切换账号而改变；同一局的内容一经入队不得修改。

- 已登录过账号 A 后断网：该局 ownerPlayerId=A。重连后只有再次认证为 A 才能补传；B 登录时只显示 B 的待同步项，不能自动把 A 的成绩归给 B。
- 从未登录或主动退出后开局：ownerPlayerId=null，保留为本地游客成绩，初版不自动认领/上传到随后登录的账号。允许继续游玩和查看本地记录。
- 中途登录/退出/切换账号：继续当前单机玩法，当前局仍遵守开局时固定的归属；后续新局才使用新状态。退出时不删除旧账号的本地历史。

这使离线单机不受账号服务可用性影响。游客成绩认领若未来确有需要，单独设计明确确认和不可二次认领规则，不能把本地 UUID 当作服务端认证证据。

## 11. 历史战绩、排行榜与幂等

历史行外键关联 `player_account.player_id`，昵称不是连接键。可保存结算时 nickname 快照用于展示历史，当前昵称从账号读取；username 不在公共榜单暴露。多次登录均得到同一 playerId，因此 me/matches 可查回原记录。

B10 设计 `match_result`：record_id 主键、player_id 外键、mode、difficulty、score、finished_at、source、ranked、可空 server_match_id/client_match_id 和规范化内容摘要。约束 COOP 必须有 server_match_id 且 client_match_id 为空，SOLO 反之；唯一键分别为 `(player_id, server_match_id)`、`(player_id, client_match_id)`。ID 命名空间与 mode 校验同时使用，不能仅依赖 MySQL 的 NULL 唯一键行为。

索引起点：个人历史 `(player_id, finished_at DESC, record_id DESC)`；榜单 `(mode, difficulty, ranked, score DESC, finished_at ASC, record_id ASC)`。分页 size 初值 20、上限 100，page 非负；正式 DDL/EXPLAIN 留在 B10，账号阶段不预建全部战绩表。

`POST /api/v1/scores/solo` 需要有效 access，playerId 从认证上下文取得；请求不得包含 playerId、mode、source 或 ranked。暂定 `clientMatchId` 为本地生成的不透明 1–64 位 ASCII 标识，`difficulty` 为三档枚举，`score` 为 0–2147483647 的整数，`finishedAtMs` 为非负 JSON 安全整数且不超过服务器当前时间 5 分钟。时钟错误应提示修正，不由服务器悄悄改写原幂等内容。

```json
{"clientMatchId":"solo-local-42","difficulty":"MEDIUM","score":240,"finishedAtMs":1794470400000}
```

首次写入返回 201，完全相同的重试返回 200 且同一 recordId；相同 playerId/clientMatchId 但内容变化返回 409/IDEMPOTENCY_CONFLICT。判断规范化后的业务字段，不比较 JSON 空白或字段顺序。此写接口的成功响应草案统一为：

```json
{"recordId":"result-example-42","playerId":"57a4cd4c-a218-4b32-9bdd-465d8f7288ef","clientMatchId":"solo-local-42","source":"CLIENT_REPORTED","ranked":true}
```

SOLO 来源固定 CLIENT_REPORTED，仅进入明确标注“客户端上报、未经权威验证”的 SOLO 榜；COOP 来源 SERVER_AUTHORITATIVE，由服务端内部结算决定 ranked，禁止客户端提交联机结果。登录只能证明谁提交，不能证明离线分数真实。当前不承诺反作弊、跨账号识别同一份本地文件或全设备唯一对局；幂等范围是**已认证玩家 + 本地对局标识**。

COOP 两人的 `(matchId, playerId)` 在同一事务写入，用同一份不可变结算在循环外重试；同键异内容告警并拒绝覆盖。数据库故障时有界待写队列重试，结果提交后才在榜单可见。进程崩溃前尚未提交的结果可能丢失，初版不保证端到端 exactly-once；持久化待写日志/outbox 若被列为课程必须，再替换其他增强排期，不能隐瞒这个边界。

## 12. 文件迁移清单与 PR 安全处理

### 12.1 三条路径的比较

- **A：原 B02.1 上重构。** 初期复制少、测试 fixture 易取得；但 Controller/Service/存储的业务语义几乎全部改变，仍需重写多数身份测试。若沿 #10 直接改，会把 #9 访客契约和实现祖先一起带入审查，stacked PR 冲突和错误合并风险高。适合已上线且确需兼容的场景，当前没有该依据。
- **B：新账号模块替代，选择性复用。** 新增文件较多，但只承载稳定账号语义；有价值的测试输入和方法按清单移植。新分支直接基于 main，差异清楚，没有访客路径长期兼容负担。对草案客户端有短期不兼容，需同步模拟样例。当前推荐此路径。
- **C：双路径分阶段过渡。** 可维持旧客户端，但需定义访客到账号的安全绑定、两套 principal、成绩迁移及两个入口的撤销边界；测试组合最多，开发成本最高。当前没有生产访客用户或冻结契约的证据，不值得引入。

实施按小 PR 分阶段推进不等于 C 的双身份并存：A1 是表和约束，A2 是账号接口，A3 是完整安全链；任何被合并的账号入口都不能绕过已规定的安全控制。

### 12.2 逐文件决定

下述旧文件基准均为 #10 的 `game-server/src/main/java/edu/hitsz/aircraftwar/server/session/`。它们尚不在 main；“保留/重构”指将来从固定提交有选择地迁入，并非本轮修改。

- **保留业务形状**：`PlayerIdentity.java` 的不可变 `playerId/nickname`，迁入账号/身份包，从数据库身份创建；`Nickname.java` 的白名单、空白和码点规则保留，异常类型改为账号输入错误。`GameServerApplication.java`、原 `GameServerApplicationTest.java` 保留。
- **重构**：`IssuedSession.java` 改为 `AuthTokensResponse.java`，包含第 6 节八个字段，两个 token 均脱敏；时间字符串沿用 UTC，精度改为数据库微秒边界。
- **重构**：`SessionRequestReader.java` 的严格 UTF-8/JSON 与有界读取机制移入 `AuthRequestReader.java`，按接口应用字段集合和上限；不继续使用唯一 nickname 假设，不修改全局 ObjectMapper 以意外影响战斗消息。
- **重构职责后替代**：`SessionService.java` 拆为 `AccountService.java`（注册、加载账号）与 `TokenService.java`（登录会话签发、验证、轮换、撤销）。密码验证通过 AuthenticationManager，不自行在服务里比较字符串。
- **重构配置**：`SessionProperties.java` → `AuthProperties.java`，使用 access TTL、session TTL、限流和哈希容量；取消 2 小时/10,000 访客条目的默认承诺。`SessionConfiguration.java` 的 Clock/SecureRandom Bean 可复用到认证配置。
- **重构错误**：`SessionException.java` → `AuthException.java`/公共安全错误 DTO；分类覆盖业务冲突、认证、授权、限流、数据库不可用，删除 `SESSION_CAPACITY_EXCEEDED` 访客语义。
- **废弃并不迁入**：`SessionController.java` 的 `/api/v1/sessions` 路由，以及 `InMemorySessionStore.java` 的生产实现。测试可使用小 fake，但不复制成生产 fallback，也不新增与它并行的“账号 HashMap”。仓库当前并没有名为 `SessionStore` 的接口，只有具体 `InMemorySessionStore`。
- **新增**：`AuthController`、`PlayerController`、`PlayerAccount`、`AuthenticatedPlayer`、`AccountUserDetailsService`、`AccountRepository`、`AuthSessionRepository`、`RefreshTokenRepository`、`SecurityConfiguration`、`OpaqueTokenAuthenticationFilter`、`OpaqueTokenAuthenticationProvider`、认证入口/拒绝处理器，以及必要的请求/响应 DTO。仅在职责确有需要时独立成类，避免每条 SQL 一个 Service。
- **A1 持久化**：`AccountMapper`、按账号业务组织的 Mapper XML、明确结果映射的 `AccountRow`、MyBatis Starter/Flyway 依赖、迁移与隔离测试配置，在独立 #12 验证；本设计分支不包含这些源码。
- **后续新增**：B02.2 的握手/连接注册表与 B09 的连接代次、撤销通知。后续认证及业务存储同样通过 Mapper 访问数据库；以上后续文件名为职责建议，不伪造本地源码链接。

### 12.3 测试如何迁移

- `NicknameTest`：保留 N01–N05 内容与参数化数据，适配异常和包；不得以可读性优化为由删掉扩展汉字、19 种空白和代理项边界。
- `SessionRequestReaderTest`：保留计数流、伪造 Content-Length 和安全异常思路；按 4096/2048/512 多上限重写，保留 limit−1/limit/limit+1 与真实 UTF-8 字节差异。
- `SessionServiceTest`：随机 token、严格到期、不可变身份、碰撞重试和不泄露凭据仍有价值；“每次同名创建不同 playerId”改为“不同 username 可同昵称，同账号多次登录保持 playerId”；“新存储必然丢身份”改为“应用/数据库重连后身份与有效会话仍存在”。
- `SessionPropertiesTest`：保留配置绑定、无效值启动失败方法，重写 TTL 默认值、字段和环境变量断言。
- `SessionConcurrencyTest`：CyclicBarrier/Future、收集每个竞争者结果、避免 sleep 的方法保留；原 JVM 容量四项不作为新功能验收，替换为数据库并发注册、登录/刷新/退出、已消费 refresh 重放及不覆盖其他玩家。
- `SessionHttpTest`：迁移非法 JSON、错误映射、缓存头、凭据脱敏检查；改为带实际 Filter Chain 的 Spring 测试，重写旧三字段响应、201 登录语义和所有 1024 固定边界。
- `SessionEmbeddedHttpTest`：迁移 Socket/chunked、字节读取、日志和健康检查方法；在新端点/安全链下复验，不把 MockMvc 当作流式验收。
- `MutableClock`：保留可控时钟，增加 DATETIME(6) 往返与微秒边界 fixture。原健康检查不降低断言；接入数据库后健康/就绪检查明确依赖状态，不能掩盖数据库不可用。

### 12.4 PR 处置顺序

1. 本设计分支从 `7124539` 的 main 开始，只提交本次 Markdown。设计 PR 以 main 为 base，**不以 #9/#10 为 base、不 merge/cherry-pick 它们的整批提交**。
2. 设计 PR 在内容上讨论替代 #9/#10，在 Git 上没有依赖。与它们共同修改 PROTOCOL/ARCHITECTURE/WORK_SPLIT/DEVELOPMENT_GUIDE，存在语义及文本冲突，不能按“#9 → #10 → 设计 PR”顺序合并。
3. 本轮让 #9/#10 保持原状。设计审核通过后，负责人可先在 #10 记录“被账号方案替代”并关闭，保留 head 分支，再关闭 #9 并保留引用；不先改 #10 base 为 main，避免它突然展开全部待废弃契约。
4. 如果负责人坚持保留 #9 的其他文档价值，必须先逐段剥离访客作为未来入口的内容，再单独评审；默认采用新设计 PR 替代，不强推覆写已审历史。
5. 2026-11-11 后端负责人已授权 A1 从当前 main 独立验证，并创建 Draft #12；现继续在其 `feature/server-account-persistence` 原分支追加 Mapper 调整，#11 在 `docs/account-auth-redesign-20261111` 原分支追加文档提交。该授权只覆盖 A1，不等于设计或公共协议已冻结。仅移植第 12.2/12.3 节选定内容并记录来源 SHA；#10 旧访客 Controller/Store 不得进入 main。两分支不互相 merge/cherry-pick，不创建重复 PR、不强推、不自动合并。
6. 原 C05a、B02.1 接入说明、学习导航和测试历史通过固定 SHA/PR 留存；不修改历史迁移与验收报告。若后续需要把旧文档归档到 main，单独提交带历史标签的副本，并重新校验其中源码链接。

合并前检查 `git diff origin/main...HEAD --name-only` 必须只有预期 Markdown；`game-server/`、`game-core/`、`android-app/`、构建文件、迁移历史目录没有增量。PR 审查同时看提交祖先，不能只看最后一个提交的 diff。

## 13. 测试与安全验收计划

以下全部为待执行要求。最低验收不以“所有接口能返回 200”代替身份、事务或撤销证明。

- **AUTH-01 注册与持久身份**：大小写规范化冲突、同昵称不同账号、并发相同 username 恰好一个创建、响应丢失后登录恢复；账号表从不存明文密码，登录/刷新/应用重启后 playerId 保持。
- **AUTH-02 密码**：15/64/65 码点、UTF-8 256 字节、空格不 trim、控制/代理项拒绝；随机盐导致同密码哈希不同但均可匹配，错误/未知用户名统一结果，哈希升级与禁用账号竞态。
- **AUTH-03 HTTP**：第 6 节各端点大小/媒体类型/严格 JSON，所有错误码、no-store、204 无体；真实容器 fixed-length/chunked 和慢请求超时；拒绝后账号/session 数量及旧凭据不被意外改变。
- **AUTH-04 安全链**：不带/伪造/重复 Header、access/refresh 混用、Cookie/query fallback、匿名 me、未知路径、旧 sessions 404、认证与授权的 401/403、过滤器异常格式和请求线程身份隔离。测试注入 principal 的捷径不能替代真实 token 端到端测试。
- **AUTH-05 时间**：写库再读的 −1 微秒/到期/＋1 微秒，整秒及小数 UTC；access 被 session 上限裁剪、刷新不滑动续期、自然过期清理不删除玩家或战绩。
- **AUTH-06 轮换竞态**：同一 refresh 同时使用、已消费重放、响应丢失、失败事务回滚、撤销不被异常回滚、登录/退出/刷新竞争、一个未消费 refresh 不变量、旧设备延迟退出不能撤销新登录。用真实 MySQL 行锁与独立事务连接，不能用 H2 结果代替。
- **AUTH-07 多设备/撤销**：最后登录生效、未知随机 token 不撤销合法用户、显式退出旧 access/refresh/WS 都失效；握手认证与撤销之间插入屏障，验证连接不能漏过撤销。丢弃一次撤销事件并删除旧 session 后，凭据版本复核仍须关闭旧连接；单纯自然到期清理不得误踢。
- **WS-01 连续性**：RUNNING 中推进 Clock 至 access/session 到期仍可完成当前局，不能开始新局；WAITING 到期关闭；到期继续权持有期间延迟清理且旧 refresh 只能退出不能刷新；自然到期清理不误踢；显式撤销不享受继续权。
- **WS-02 恢复**：过期 access 新连接拒绝，refresh 后原 playerId 恢复；保留期前后、FINISHED、服务重启、伪造 playerId/roomId、两个接管者、旧消息/旧 close 回调、matchId/seq/generation 不串局。
- **DATA-01 成绩**：账号 A 不能读取 B 历史；重新登录查回原记录；离线队列不跨账号提交，游客仍可游玩；同键同内容无重复、异内容409、两人成绩同时提交/回滚、SOLO 不能写 COOP。
- **SEC-01 资源与泄露**：限流计数有界、并发密码运算与慢流控制、错误和日志不含凭据、SQL 参数化、TLS/Origin/备份规则；所有测试结果标明环境与未覆盖项。
- **PERF-01 项目级验收**：至少两个同时运行的双人房间，另设慢接收方和重连方持续 30 分钟；记录 40 ms 步进超时数、p50/p95/p99、CPU/内存/GC、发送积压与数据库延迟。初步目标 p99 步进低于 40 ms、无长期队列增长，属于待验证目标，不是已证明容量。

本轮只运行 Markdown/JSON/链接/范围检查。未运行 Java 构建、MySQL DDL、认证测试、Android 真机、WebSocket 或性能测试；SQL 和密码参数在正式实现时必须实测。

本轮文档检查实际结果：6 份 Markdown 的 19 个 JSON 样例可解析（本设计 11 个），31 个本地链接/锚点有效，5 段 shell 示例语法通过；2 份凭据响应的字段、类型前缀、32 字节编码与到期时间一致。最长输入全部使用 Unicode 转义（包含键名）时，注册 1363 字节、登录 1069 字节、refresh/logout 373 字节，分别低于 4096/2048/512 上限。8 段排期合计 29 天/174 小时。`git diff --check` 及源码/构建/历史报告无增量检查通过；以上不验证实际运行行为。

## 14. 开发阶段与截止时间

目标在 **2026-12-10 晚完成主要工程交付，12-11 用于提交/演示**。从 11-12 到 12-10 共 29 天，按每天 6 小时计 **174 小时**；这是假设每天均可投入的上限。11-11 本设计不重复计入未来容量。

通常每日 4 小时实现、1 小时源码学习/审查、1 小时验证；阶段总工时已包含学习与测试，不再在计划外另加。前 26 天 156 小时，最后 3 天 18 小时为修复缓冲。Android 队友的时间不计入这 174 小时，后端替身客户端不能代替双机验收。

1. **11-12～11-15，24 小时：B02-A1/A2/A3。** 设计确认 → MySQL/Flyway/账号约束 → 注册/密码登录 → 不透明凭据、刷新退出及完整 Security Chain。先做 A1 独立小 PR；账号闭环必须验证同身份重登、并发刷新/撤销。限时完成，不增加个人资料、角色平台或邮箱。
2. **11-16～11-18，18 小时：B02.2 + B04 → B03。** 原生 WS 握手/心跳/信封，随后房间状态机与创建加入准备开局；连接代次和到期策略从此阶段预留。可用两个后端测试客户端先验。
3. **11-19～11-21，18 小时：C03/C04 多人增量 + B05/B06。** 复用已验收单机 Core，实现两玩家独立状态、串行指令队列、共享移动/快照/结束。不得把单机完成误报为多人已完成。
4. **11-22～11-26，30 小时：B07。** 接入共享敌机、弹道、伤害归属和一个基础协作 Boss，校验同一击毁只结算一次及两端结果一致。不做 B08 多阶段/联合技能。
5. **11-27～11-29，18 小时：B09。** 集成刷新后重连、成员保留、连接替换、全量恢复、超期结算；回归 token 自然到期不中断当前对局与显式撤销区别。
6. **11-30～12-02，18 小时：B10。** 在既有 MySQL 基础上增加战绩表、事务结算、个人历史、按模式难度的基础榜单及 SOLO 幂等补传。前面战斗阶段可先准备 DTO/样例，权威结果接入依赖 B07。
7. **12-03～12-07，30 小时：B11/C06/C07。** 自动化全链路回归、双机联调、慢连接/双房间/故障验证、性能数据和演示脚本；补充 Android 生命周期及登录凭据联调。
8. **12-08～12-10，18 小时：修复和交付缓冲。** 修正阻塞问题、复验、整理必要报告和学习验收，不再启动新功能。

关键路径是 A1 → A2/A3 → B02.2 → B04/B03 → B05/B06 → B07 → B09/B10 → B11。B04 的纯状态转换测试可在账号阶段独立准备；身份代码和数据库不得进入 Core，Java 11 约束继续保持。

**必须保住**：课程单机玩法、注册登录与稳定身份、基本安全/撤销、双人共享战场与基础 Boss、基础恢复、历史及榜单、可重复验证。**可延期**：Redis ZSet、JWT/SSO、多设备会话管理、昵称编辑、游客成绩认领、改密/找回 UI、B08、跨实例、持久化战场和高可用架构。

检查点：11-15 账号未闭环时，最迟 11-17 结束安全修复并使用部分交付缓冲，不把账号扩展成长期前置；11-21 必须能共享移动；11-26 必须能共同击毁 Boss；12-02 必须能查历史。任一检查点失守，先删除增强和界面细节，评估剩余核心工时。若基本安全、两机联调或核心玩法仍不足，明确报告延期/未验收，不通过放行过期 token 或跳过测试赶进度。

## 15. 可读性规范与学习导航

新增/实质修改 Java 文件按[开发指南中的可读性规范](../DEVELOPMENT_GUIDE.md#java-可读性与测试规范)执行：输入校验、查询、判断、创建、写入、返回之间按逻辑阶段留空行；名称体现职责；只拆分真正独立的职责，不制造一两行一个工具类。优先清晰局部变量和显式业务步骤，避免深层 Stream/Lambda 或为缩短行数塞进链式调用。

所有新增 Java 注释使用中文，解释规则原因、安全边界、事务/锁保护哪些操作、微秒时间与凭据策略、异常为何不能回滚撤销。简单赋值/getter 不逐行注释，不写“面试时要讲”等源码外话题。测试方法名体现目标，准备/执行/断言分区；并发测试说明竞争点、屏障位置、允许结果，不要求读者反复跳转多个 helper 才能理解。

本轮没有格式化旧 Java。后续在触及的文件内同步改善可读性并保留有效断言，不为调整空行开启跨模块重构。

以下仅是后续学习导航，**本轮不开始授课或学习验收**。设计审核后，每阶段按“原理 → 核心源码 → 测试 → 理解验收”进行：

1. **A1：Mapper、数据库事务与稳定身份。** 阅读 AccountRepository → AccountMapper → Mapper XML/resultMap → AccountRow → PlayerAccount，以及 Flyway 迁移；理解参数绑定、UUID/UTC 微秒转换、唯一约束、Spring 事务与 ID 生命周期。通过同事务提交/回滚、并发插入及重建应用测试解释“身份为什么不变”，不把 JDBC 底层机制误认为业务仍直接使用 JdbcTemplate。
2. **A2：PasswordEncoder 与用户加载。** 理解盐、自适应哈希、UserDetailsService、DaoAuthenticationProvider；阅读登录链；用错误密码/未知用户/禁用测试说明认证结果如何形成。
3. **A3：Filter Chain、Authentication、SecurityContext。** 理解 Filter 与 Controller 边界、认证/授权差异、ThreadLocal 清理；沿一次 Bearer 请求定位 principal 到 playerId 的转换；解释为什么 username 不应充当业务主键。
4. **A3：Token 签发、校验、轮换、撤销。** 阅读 TokenService 与事务方法；用 Clock 和并发测试解释到期边界、重放、响应丢失及退出/刷新竞态。
5. **B02.2/B09：HTTP 与 WebSocket。** 区分握手认证和连接身份、自然到期和显式撤销；阅读连接注册表与房间执行者；解释旧 close 回调为何不能踢掉新连接。
6. **B10/B11：账号安全与数据归属。** 阅读历史查询、SOLO 幂等、COOP 事务、限流与日志过滤；用跨账号和故障测试说明系统的保证与不能保证的部分。

## 16. 风险、待确认事项与下一步

本提案已给出可执行默认值，不用“待确认”隐藏关键设计空白。正式实现前需要负责人审核下列业务取舍：

- 单账号单登录、后登录替换旧设备；同时两人游戏使用两个账号。
- 15–64 码点密码、Argon2id 参数、access 15 分钟/session 7 天，以及 refresh 重放导致重新登录的体验。
- nickname 沿用当前白名单；游客本地成绩初版不认领；SOLO 上报榜明确不具备权威反作弊保证。
- 心跳/保留期与 FINISHED 结果窗口，账号禁用/主动退出时的结算资格，以及原协议 B07 的结算规则仍须双方确认。
- 实际部署 MySQL 版本/权限、TLS、哈希耗时、校园 NAT 限流和账号遗失后无找回路径；这些属于实现验收前提，不是本轮已验证能力。
- 服务崩溃不能恢复内存房间，未落库结算可能丢失；Android 人力和双真机可用性决定能否在 12-10 达到完整跨端验收。

**当前 A1 调整（已授权，仍为 Draft）**：更新已有 #12 的 `feature/server-account-persistence`，使用官方 MyBatis Starter 3.0.5、Mapper 接口/XML、MySQL、Flyway 和 Spring 事务。保留已验证的 player_account 迁移、username 规范化、唯一约束、NULL 密码哈希及 DISABLED 状态；完整重跑原有 108 项测试并增加 XML 加载、完整字段映射、参数绑定和事务参与的实际验证。只使用隔离 MySQL，不操作已有业务库，不开发 WS/Core/Android，不新增 auth_session/refresh 或注册登录入口。更新实现与学习导航，停在 A1 的理解验收点；#11 单独同步设计文档，两份 PR 都保持 Draft。

后续 A2/A3 完成密码编码与认证闭环时再创建 session/refresh 表及入口；A1 不提供任何可用的注册/登录 HTTP 功能，不用明文密码占位。设计提交只证明方案和文档得到整理，不能作为账号体系已实现或安全验收通过的证据。
