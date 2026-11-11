# B02-A1：账号持久化实现与源码学习导航

日期：2026-11-11（Asia/Shanghai）。范围：仅 `game-server` 的账号数据库基础及配套文档。状态：独立 Draft 实现，设计未冻结。

## 1. 基线与待审设计

- 从最新 `origin/main` 的 `7124539f094001ff28c4b949549fd6372c4c300c` 建立 `feature/server-account-persistence`，未合入或整批移植旧访客分支。
- 依据 [Draft PR #11](https://github.com/kun520c/aircraft-war-android/pull/11) 的固定设计 SHA：`aa3b52d93dfd61ff857ede06a447fe68dda3847d`，原文为 [ACCOUNT_AUTH_REDESIGN.md](https://github.com/kun520c/aircraft-war-android/blob/aa3b52d93dfd61ff857ede06a447fe68dda3847d/docs/server/ACCOUNT_AUTH_REDESIGN.md)。本分支没有复制整份待审设计，也不改变公共协议。
- #11 仍为 OPEN/Draft、未合并。本次用户明确授权在独立 Draft 分支先验证 A1 内部数据库实现，覆盖设计文档中“设计审核前仅修订文档”的旧排期限制；不意味着公共协议已批准。
- [PR #9](https://github.com/kun520c/aircraft-war-android/pull/9) 仍为 OPEN/Draft，head `779f58534eeeda9295509f368d9dc6577d253ff3`；[PR #10](https://github.com/kun520c/aircraft-war-android/pull/10) 仍为 OPEN/Draft，head `ce886b247e2c8ee4e53d697a59eb5a25d71f5430`。未合并、关闭或修改它们。
- 原 checkout 的未跟踪学习资料、课程压缩包和目录保留；`aircraft-war-b02-1` 中未提交的 `SessionRequestReader.java` 修改保留。另一个 `server-session-contract` worktree 实际在 `feature/server-guest-session`，未动其分支。
- 仅读取并选择性移植 #10 固定 SHA 的 `Nickname` 校验与 68 项边界测试；调整包名、异常和空行，没有复制访客 Controller、内存 Store 或旧 HTTP 契约。

## 2. A1 的数据与安全边界

`player_account` 使用 InnoDB。`player_id` 为服务端生成的 UUID 主键；Repository 没有修改或回收它的入口。重新查询、重建 Repository、重建连接池或 Spring 应用上下文，都会从数据库取回原 ID。数据库身份存在不等于调用者已经通过认证。

`username` 限 4–32 个 ASCII 字母、数字和下划线，首字符必须是字母。拒绝首尾空格，先校验再按 `Locale.ROOT` 转小写；保存和查询使用同一规范化入口。数据库的 `ascii_bin` 排序规则、格式 CHECK 和唯一键共同约束持久化值。`Pilot_01` 与 `pilot_01` 只能对应一条记录。

`nickname` 用于显示，允许不同账号同名。沿用 1–20 个 Unicode 码点、Han ∩ Lo / ASCII 字母数字下划线白名单，去除约定的首尾 19 种空白，拒绝控制字符、内部空白、Emoji 和未配对代理项。扩展区汉字按一个码点计算，数据库使用 `utf8mb4`。数据库限制昵称非空和长度，完整 Unicode 字符规则由 Java 实施。

相对 #11 的 DDL 草案，本实现有两处明确调整：

1. **A1 的 `password_hash` 允许 NULL。** `createWithoutCredentials` 只有 username/nickname 两个参数，固定插入 `NULL` 哈希及 `DISABLED` 状态。数据库 CHECK 禁止无凭据记录处于 ACTIVE。没有明文密码、占位哈希、种子账号或自动激活逻辑；`PlayerAccount` 和所有查询列都不含哈希。A2 以后必须接入真实安全密码编码与验证后再设计凭据写入及状态转换，不能把 NULL 当作空密码或自动激活这些记录。SQL 不会验证非 NULL 字符串是否真的是安全哈希，因此也不能据此声称密码安全已验收。
2. **补充 username 的非白名单字符检查。** 真实 MySQL 测试证明原正则的 `$` 可匹配末尾换行之前，因此增加 `NOT REGEXP_LIKE(username, '[^a-z0-9_]', 'c')`，防止绕过 Java 后直接写入末尾换行。保留直接 SQL 反例作为回归测试。

`status` 保留 ACTIVE/DISABLED 两种值，A1 生产写入仅为 DISABLED；`auth_version` 初始为 0；`last_login_at` 初始为 NULL。这些字段只为后续阶段预留，不代表已实现登录、撤销或账号管理。迁移文件只建表，不写账号数据。

时间使用注入的 UTC `Clock`，写入前截断到微秒，再显式转为 UTC `LocalDateTime` 写入 `DATETIME(6)`；读取时反向转为 `Instant`。数据库字段本身不携带时区，不能依赖 JVM 或服务器默认时区。Connector/J 的连接时区设为 UTC，连接池初始化也明确设置会话时区 `+00:00`。

## 3. 配置、启动与测试隔离

依赖沿用项目 Spring Boot 3.5.16 BOM，不单独指定 JDBC、驱动或 Flyway 版本。实际解析并运行：Spring JDBC 6.2.19、Flyway Core/MySQL 11.7.2、MySQL Connector/J 9.7.0、Testcontainers 1.21.4；数据库镜像固定为 `mysql:8.4.7`，实际 JDBC 元数据确认为 MySQL 8.4.7 / InnoDB。

普通服务启动需在外部环境或 IDE 运行配置中提供：

- `ACCOUNT_DB_URL`：明确指定本项目专用数据库的 JDBC URL。
- `ACCOUNT_DB_USERNAME`、`ACCOUNT_DB_PASSWORD`：应用 DML 账号，按需授予账号表 SELECT/INSERT 等权限。
- `ACCOUNT_DB_MIGRATION_USERNAME`、`ACCOUNT_DB_MIGRATION_PASSWORD`：同一数据库的迁移账号，具备建表及维护 `flyway_schema_history` 的权限。

没有默认数据库地址和凭据；不要指向已有业务库试运行。真实凭据留在外部配置，不提交 Git。共享环境的 TLS/证书及账号授权由部署环境配置，本次没有实际部署或验证生产权限分离。运行时使用两个配置入口；测试的临时数据库使用容器专用账号，不把它当作部署权限样板。

配置完成后，从仓库根目录启动：

```sh
(cd game-server && ./gradlew bootRun)
```

另一个终端查询：

```sh
curl --fail http://127.0.0.1:8080/actuator/health
```

数据库可用时保持 `200 {"status":"UP"}`；数据库不可用时为 `503 {"status":"DOWN"}`，不公开组件详情和连接信息。迁移或配置失败会阻止服务启动，不提供内存数据库回退。与 main 的原骨架相比，“启动需要数据库”是这次接入的明确变化。

测试只需 JDK 21 和可用的 Docker，不需要填写上述业务数据库变量：

```sh
(cd game-server && ./gradlew clean test build --no-daemon --console=plain)
```

[MySqlTestConfiguration](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/support/MySqlTestConfiguration.java) 由 Spring 管理临时容器生命周期，`@ServiceConnection` 为 DataSource 和 Flyway 提供同一容器的连接信息。使用随机主机端口、随机测试密码、专用库 `account_a1_test`，关闭复用，不挂载已有数据卷。

[MySqlIntegrationTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/support/MySqlIntegrationTest.java) 还用不可用的本机地址覆盖业务环境变量，防止连接配置回落到开发者环境。测试清理前核对实际 JDBC URL 和 catalog。健康故障测试使用独立 Spring 上下文和容器，只停止它自己的临时容器。没有 H2、Mock Repository、Docker 不可用时自动跳过测试或外部数据库备用地址。

## 4. 实际验证结果

最终执行：`./gradlew clean test build --no-daemon --console=plain`，**BUILD SUCCESSFUL**，108 项测试，失败 0、错误 0、跳过 0。报告为 `game-server/build/reports/tests/test/index.html`；构建产物和报告不提交 Git。

实际环境：macOS 26.7.1 / arm64、Temurin JDK 21.0.13+9、Gradle Wrapper 8.14.3、Docker Desktop 4.96.3 / Docker Engine 29.9.2。环境与用户设备说明中的系统版本存在差异，以本次 `sw_vers` 的结果为准。

- `UsernameTest`：23 项，包括大小写、4/32/33 边界、空格、非 ASCII 和土耳其默认 Locale。
- `NicknameTest`：68 项，保留扩展汉字、所有未配对代理项、19 种可去除空白及内部空白拒绝。
- `AccountRepositoryTest`：13 项真实 MySQL 测试，包括插入、两种查询、大小写冲突、同名昵称、8 个线程竞争（1 成功、7 个唯一键冲突、最终仅 1 行）、两类事务回滚、新 Repository/新连接池读取原 ID、Unicode 往返和数据库约束。
- `AccountMigrationTest`：2 项真实 MySQL 测试。全新容器启动创建结构，核对 InnoDB、主键/唯一键和时间精度；同库重新创建完整 Spring 上下文，自动迁移不重复执行，迁移历史行及 checksum 未变化，原 playerId 仍可读取。
- 原 `GameServerApplicationTest`：1 项，保留健康检查 200/UP，并增加详情不泄露断言。
- `DatabaseHealthTest`：1 项，实际停止专用 MySQL 容器后，健康检查返回 503/DOWN。

时间测试使用 `Asia/Shanghai` JVM、MySQL 全局默认 `+09:00`、应用连接 `+00:00`。实测 `2026-11-11T12:34:56.123456789Z` 存为 `2026-11-11 12:34:56.123456` 并读回对应 Instant；跨秒/跨日、整秒及 1 微秒边界均通过。`last_login_at` 的微秒映射仅由测试直接 SQL 验证，未添加生产登录更新逻辑。

首轮失败不是被忽略：修正了一条写成 33 字符的 32 字符测试样例；按真实 `3819 / HY000` 验证 CHECK 约束错误，而非假定 Spring 异常子类；修复了末尾换行的数据库正则漏洞。未知状态可能同时违反两个 CHECK，测试接受对应的任一约束名，不假定 MySQL 的报告顺序，仍要求精确错误码、SQLState 和数据未变。

未验证：数据库进程重启/崩溃恢复、生产 MySQL 其他版本、生产 DDL/DML 权限与 TLS、性能容量、Android 联调。此次 `game-server` 构建会引用/编译 `game-core` 依赖，但没有运行 Core 的完整测试套件或 Android 构建。A2/A3 的密码、HTTP、Security、Token 及之后的 WebSocket、房间、Boss、榜单均未实现或验收。

## 5. 源码阅读顺序

### 第一步：Flyway 怎样执行迁移

先读 [build.gradle](../../game-server/build.gradle) 中 JDBC、`flyway-core`、`flyway-mysql` 和驱动依赖，再读 [application.properties](../../game-server/src/main/resources/application.properties) 和 [V1__create_player_account.sql](../../game-server/src/main/resources/db/migration/V1__create_player_account.sql)。

Spring Boot 启动时自动配置 Flyway，在 `classpath:db/migration` 查找版本化脚本。`V1__` 表示版本 1，双下划线后是说明。Flyway 根据数据库中的 `flyway_schema_history` 判断哪些版本未执行，执行后记录版本、脚本名、checksum 和成功状态。第二次启动会校验已有迁移并执行后续新版本，不会再次执行 V1。[Spring Boot 初始化文档](https://docs.spring.io/spring-boot/3.5/how-to/data-initialization.html)

已应用到共享环境的迁移不要直接改写，应新增 V2 等后续迁移。本次尚未发布的 V1 调整只在可丢弃的新测试库验证。`clean-disabled=true` 禁止 Flyway clean，`baseline-on-migrate=false` 不自动接管已有非空数据库；`spring.sql.init.mode=never` 避免再通过 schema.sql/data.sql 初始化。MySQL DDL 不等同于业务 DML 的可回滚事务，迁移失败不能靠一个业务 `@Transactional` 自动撤销建表。

### 第二步：PlayerAccount 与 AccountRepository 分别负责什么

[PlayerAccount](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/account/PlayerAccount.java) 是不可变数据视图，表达身份、登录名、昵称、状态和时间。它不执行 SQL，也不证明调用者已经登录。它没有 passwordHash 字段，避免凭据随着通用账号对象传播。

[AccountRepository](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/account/AccountRepository.java) 负责校验输入、生成服务端 ID、执行参数化 SQL 和把数据库行转换为模型。按“校验 → 构造 ID/时间 → INSERT → 返回”阅读 `createWithoutCredentials`；再阅读两种查询和 `mapAccount` 的 UTC 转换。这里直接使用一个具体 Repository，没有额外增加无实现差异的接口或每条 SQL 一个 Service。

[Username](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/account/Username.java) 和 [Nickname](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/account/Nickname.java) 各自集中表达不同字段的规则，避免查询与写入的规范化方式发生分叉。

### 第三步：主键、唯一约束与普通索引

`PRIMARY KEY (player_id)` 标识一条账号记录，唯一且非空；InnoDB 以主键组织聚簇索引。稳定的 playerId 供将来的战绩等业务引用，username/nickname 不承担该角色。

`UNIQUE KEY uk_player_username (username)` 是唯一索引，除了加速用户名查询，还会在数据库内拒绝重复值。账号可以有多个不同用途的唯一键，但只有一个主键。

普通 `KEY` 主要加速过滤、排序和关联，允许重复，不保证唯一性。A1 只按主键或 username 查询，没有无依据地给 nickname 再建普通索引。昵称本来允许同名，不能增加 UNIQUE(nickname)；否则两个不同登录账号会被错误地当成同一个人。

### 第四步：为什么“先查询，再插入”不够

线程 A 查询 username 不存在；线程 B 也查询不存在；A 插入；B 随后也插入。如果没有数据库唯一约束，两次检查都正确却会留下两条同名账号。Java 的单对象锁也不能保护另一个进程或另一个服务实例。

本实现直接 INSERT，由 MySQL 唯一键在事务竞争中裁决。失败者得到 `DuplicateKeyException`，不会更新赢家的昵称或 playerId，也不会被当成创建成功。A1 不做 HTTP 409 映射；那属于后续接口阶段。唯一键冲突之外的数据库异常不能一概包装成“用户名重复”。

### 第五步：@Transactional 怎样提交与回滚

调用 Spring 容器注入的 Repository 时，会先经过事务代理。`createWithoutCredentials` 默认 REQUIRED：没有外部事务就创建事务，正常返回后提交；已有事务则加入它，最终由外层提交或回滚。Spring 把当前事务的连接绑定到线程，JdbcTemplate 使用该连接。不同工作线程不会自动共享事务。

默认情况下，运行时异常和 Error 导致回滚；checked exception 需要按业务显式配置 `rollbackFor`。异常不能被吞掉后再当作成功返回。唯一约束抛出的 Spring 数据访问异常属于运行时异常。学习时对照两个回滚测试，分别理解“写入后业务失败”和“第二次 INSERT 冲突导致同事务第一次 INSERT 也回滚”，同时注意更早已提交的其他账号仍然存在。

`new AccountRepository(...)` 和类内部自调用不会经过 Spring 事务代理。重建 Repository 与时钟边界测试直接 new 对象，仅验证单条写入/查询与 JDBC 映射；事务与并发测试使用注入的代理及 `TransactionTemplate`，不能把手工 new 对象的结果当成注解生效的证明。[Spring 声明式事务说明](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html)

### 第六步：最值得读的真实 MySQL 测试

1. [AccountRepositoryTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/account/AccountRepositoryTest.java) 的 `concurrentNormalizedUsernameInsertsHaveExactlyOneWinner`：从屏障位置、独立事务到每个 Future 的结果，解释为什么最终只能有一个成功者。
2. 同文件的 `failureAfterInsertRollsBackTheWholeCallerTransaction` 和 `duplicateFailureRollsBackEarlierInsertButKeepsCommittedAccount`：观察事务内可见的数据怎样在异常后消失，以及事务外数据为何保留。
3. 同文件的 `recreatedRepositoryAndConnectionPoolKeepTheOriginalPlayerId`：新对象和新连接仍查回同一账号，证明身份来自数据库。
4. 同文件的 `storesUtcWithMicrosecondsDespiteNonUtcJvmAndServerDefaults` 与 `truncatesRatherThanRoundsAcrossSecondAndDayBoundaries`：对照原始 SQL 字符串和 Instant，区分时区转换与精度截断。Connector/J 的时区选项可参考[官方时间配置说明](https://dev.mysql.com/doc/connector-j/en/connector-j-connp-props-datetime-types-processing.html)。
5. [AccountMigrationTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/account/AccountMigrationTest.java)：从干净数据库建表，到同库第二次应用启动，验证 Flyway 历史和 playerId 不变。
6. [DatabaseHealthTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/DatabaseHealthTest.java)：实际停库后健康状态改变，理解“应用进程还在”与“数据库可服务”的区别。

读完后应能解释：同名昵称为何合法；没有唯一键时哪些交错会重复创建；外层事务怎样使两次写入一起回滚；为什么 DATETIME(6) 需要显式 UTC 约定；为什么 A1 的数据库账号对象不能拿去直接认证。任务停在 A1，不自动进入 A2。

## 6. 修改文件索引

生产代码与配置：

- [game-server/build.gradle](../../game-server/build.gradle)
- [GameServerApplication.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/GameServerApplication.java)
- [application.properties](../../game-server/src/main/resources/application.properties)
- [V1__create_player_account.sql](../../game-server/src/main/resources/db/migration/V1__create_player_account.sql)
- [PlayerAccount.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/account/PlayerAccount.java)
- [AccountRepository.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/account/AccountRepository.java)
- [Username.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/account/Username.java)
- [Nickname.java](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/account/Nickname.java)

测试：

- [GameServerApplicationTest.java](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/GameServerApplicationTest.java)
- [DatabaseHealthTest.java](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/DatabaseHealthTest.java)
- [AccountMigrationTest.java](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/account/AccountMigrationTest.java)
- [AccountRepositoryTest.java](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/account/AccountRepositoryTest.java)
- [UsernameTest.java](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/account/UsernameTest.java)
- [NicknameTest.java](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/account/NicknameTest.java)
- [MySqlIntegrationTest.java](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/support/MySqlIntegrationTest.java)
- [MySqlTestConfiguration.java](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/support/MySqlTestConfiguration.java)

文档：本导航、[README](../../README.md)、[开发指南](../DEVELOPMENT_GUIDE.md)、[架构说明](../ARCHITECTURE.md)。后三份仅补充启动依赖和导航，没有移植 #11 的公共协议改稿。
