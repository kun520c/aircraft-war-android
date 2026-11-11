# B02.1 源码学习导航

日期：2026-11-11。范围：Java 21 服务端访客会话；本地实现和自动化验证已完成，协议仍待 Android 审核，跨端联调未进行。本导航用于独立学习，不替代你的理解验收，也不进入 B02.2。

开发基于 C05a 初稿 `aa752e141eb7fc7083091d77ef69f795f6f2aa9d` 及协作决策提交 `bc5414309937e6a013ab32b8d10f1333693b03ae`。后者允许在待审协议上先行实现；C05a PR #9 保持 Draft，B02.1 PR 暂以 `feature/server-session-contract` 为 base。协议日后合并时再安全同步、调整 base，不强制推送。本次昵称规则由后端决定简化，契约提交 `779f58534eeeda9295509f368d9dc6577d253ff3` 已通过普通 merge 同步到 B02.1，保留既有提交和待审状态。

## 文件与职责

下列链接均是实际源码路径；生产代码只在 `game-server/src/main/java/edu/hitsz/aircraftwar/server/session/`，没有改变 Core、Android、Gradle 构建文件或现有健康检查测试。

- [SessionController](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionController.java)：路由、201 响应和五类错误体，统一 JSON 类型与 `no-store`。
- [SessionRequestReader](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionRequestReader.java)：最多读取 1025 字节，随后检查媒体类型、严格 UTF-8、重复字段、尾随 JSON 和唯一字符串 nickname。私有 Jackson 解析器不改变全局转换器。
- [Nickname](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/Nickname.java)：用语义 API 检查控制字符及去除契约空白，按码点计数，再用 Han 文字/ASCII 白名单拒绝其他字符和未配对代理项。
- [SessionService](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionService.java)：规范化昵称，生成 UUID 身份和 SecureRandom 凭据，提供内部 token 校验入口。
- [InMemorySessionStore](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/InMemorySessionStore.java)：拥有私有 HashMap，在同一同步边界内回收、判满、登记、查询及过期移除。`storedCount()` 只返回整数供包内检查，不暴露集合。
- [PlayerIdentity](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/PlayerIdentity.java)：可信玩家身份的不可变 record，只包含 playerId 和 nickname，不包含 token。
- [IssuedSession](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/IssuedSession.java)：签发响应的不可变 record；显式将 Instant 序列化为字符串，`toString()` 隐去 token。
- [SessionException](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionException.java)：固定错误码、状态及说明，不携带原始请求或解析器异常。
- [SessionProperties](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionProperties.java)：配置 `aircraft.sessions.ttl` 与 `aircraft.sessions.max-sessions`，缺省 2 小时与 10,000，拒绝非正值。
- [SessionConfiguration](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionConfiguration.java)：绑定配置，注入系统 UTC Clock 和 SecureRandom。

新增测试在 `game-server/src/test/java/edu/hitsz/aircraftwar/server/session/`：[NicknameTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/NicknameTest.java)、[SessionRequestReaderTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionRequestReaderTest.java)、[SessionServiceTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionServiceTest.java)、[SessionPropertiesTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionPropertiesTest.java)、[SessionConcurrencyTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionConcurrencyTest.java)、[SessionHttpTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionHttpTest.java)、[SessionEmbeddedHttpTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionEmbeddedHttpTest.java)；[MutableClock](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/MutableClock.java) 是可控时钟辅助类，不是测试 suite。原健康检查仍在 [GameServerApplicationTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/GameServerApplicationTest.java)。

本轮文档为本导航与 [接入说明](B02_1_INTEGRATION.md)，并在 `PROTOCOL.md`、`ARCHITECTURE.md`、`WORK_SPLIT.md`、`DEVELOPMENT_GUIDE.md` 最小更新当前实现状态和入口。迁移历史报告没有改动。

## 成功请求的真实调用链

1. Spring 将 POST 路由到 [SessionController.create](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionController.java#L27)。没有 `consumes` 或 `@RequestBody` 提前拒绝/解析，因此能够保持协议的错误优先级。
2. [SessionRequestReader.readNickname](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionRequestReader.java#L30) 先调用 `readBody`，最多读取 1025 个字节。若未超限，再检查 `Content-Type`、严格解码 UTF-8、读取唯一 JSON 对象，拒绝重复字段、未知字段、错误类型与第二个根对象。
3. [SessionService.create](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionService.java#L19) 调用 [Nickname.normalize](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/Nickname.java#L12)。例如 `  飞行员_A01  ` 被规范化为 `飞行员_A01`。`𠮷` 是一个合法汉字码点、两个 UTF-16 代码单元；Emoji 无论长度都拒绝。
4. [InMemorySessionStore.create](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/InMemorySessionStore.java#L25) 获取存储实例的锁，采样 Clock、回收过期条目并判满。只有存在名额才调用传入的生成函数：UUID 生成 playerId，[SessionService.newToken](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionService.java#L28) 用 SecureRandom 产生 32 字节并作 URL-safe Base64 无填充编码。
5. 存储检查活跃 ID/token 冲突，必要时重新生成；计算到期时间并登记 `token → StoredSession(玩家身份, expiresAt)`。只有登记成功才返回 IssuedSession。
6. Controller 返回 HTTP 201 和三个字段。Jackson 按 record 访问器序列化；`@JsonFormat(shape=STRING)` 保证 expiresAt 是 UTC 字符串，不依赖默认时间戳设置。

对应测试：[SessionHttpTest.returnsExactSuccessFieldsAndIndependentIdentity](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionHttpTest.java#L42)、[SessionServiceTest.createsIndependentIdentityAndCredentialsForSameNickname](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionServiceTest.java#L21)、[SessionEmbeddedHttpTest.enforcesBoundaryForFixedLengthAndChunkedWithoutContentLength](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionEmbeddedHttpTest.java#L58)。

## 非法昵称的真实失败链

请求 `{"nickname":"飞行\n员"}` 的 JSON 结构合法。Controller → `readNickname` 得到含换行的字符串 → `SessionService.create` → `Nickname.normalize` 在去空白之前拒绝控制字符 → 抛出 `SessionException(INVALID_NICKNAME)` → [SessionController.reject](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionController.java#L35) 返回 400 和固定错误体。此路径没有进入存储登记。

数字 nickname、重复字段或畸形 JSON 则在 `readNickname` 阶段失败，使用 `INVALID_REQUEST`。超过 1024 字节时更早返回 413，即使同时存在媒体类型、JSON、昵称或容量问题，也不会调用业务创建。相关断言见 [SessionHttpTest.rejectsStructureAndNicknameWithoutRegisteringSession](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionHttpTest.java#L69)、[SessionHttpTest.appliesSizeMediaJsonNicknameCapacityPriorityAndSafeErrors](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionHttpTest.java#L172)。

## Token 校验与过期回收

后续握手代码可调用 [SessionService.validate](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionService.java#L24)，本轮没有对应 HTTP 校验接口。

`validate(token)` → [InMemorySessionStore.validate](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/session/InMemorySessionStore.java#L46) 在锁内查找条目 → 未找到返回空 Optional；找到后使用注入的 Clock 比较 → 仅 `now < expiresAt` 返回不可变 PlayerIdentity；到期瞬间及之后先移除条目，再返回空 Optional。

有效校验不延长 expiresAt。传入 nickname、playerId 或旧进程 token 都不能恢复身份。调用方拿到的玩家值对象不引用存储结构；回收凭据没有任何连接或战场关闭回调，未来不能把它误用为销毁进行中对局的事件。

重点测试：[SessionServiceTest.usesStrictExpiryBoundaryAndReclaimsExpiredEntry](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionServiceTest.java#L46) 用独立 fixture 覆盖 −1 ns、0、+1 ns；[SessionServiceTest.validationDoesNotExtendExpiryOrMutateReturnedIdentity](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionServiceTest.java#L55) 检查不滑动续期与已返回身份值的稳定性。

## 为什么并发容量不超限

同步对象是唯一 InMemorySessionStore 实例。所有创建、校验移除和计数均使用同一个 `synchronized` 监视器；HashMap 不向外暴露，所以无需把它换成 ConcurrentHashMap。

创建的临界区包含：采样时间 → 遍历删除过期条目 → 比较容量 → 生成并查重 → 登记。当只剩一个名额时，第一个线程完成登记后，下一个线程才可能重新判满；不存在两个线程同时通过检查却分别 put 的空隙。校验时的过期删除也持有此锁，不能重复释放容量。非法昵称在进入临界区前即失败；满容量时不生成新的身份/凭据。

这是为有界进程内会话选择的简单串行方案。创建会扫描存储，随机生成也在锁内；没有声称高吞吐或 10,000 并发连接。空闲时允许过期条目暂留，但条目总量仍有界；创建和命中过期 token 的校验触发回收，没有逐会话线程或定时器。

查看 [SessionConcurrencyTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/session/SessionConcurrencyTest.java)：用固定时钟、CyclicBarrier、Future 结果收集验证全部竞争者。分别测试空存储争用、最后一个名额、全满到期后再创建，以及部分到期条目的校验回收与创建竞争；没有 Thread.sleep。成功数、不同身份/凭据、存储数量和原有效会话均有断言。

## 验收矩阵与实际结果

以下对照 [协议 R/N/H/T/C 矩阵](../PROTOCOL.md#b021-开发验收测试矩阵)。编号是验收要求，不等于 JUnit 用例数量；参数化测试覆盖各项输入。拒绝路径在 HTTP 测试中比较操作前后存储数量，关键案例同时验证原有效 token 仍可用。

- **R01** → `SessionHttpTest.returnsExactSuccessFieldsAndIndependentIdentity`，嵌入式成功路径也验证登记。
- **R02** → `SessionHttpTest.rejectsStructureAndNicknameWithoutRegisteringSession`：缺失、null、数字、布尔、数组、对象。
- **R03** → 同上：未知字段、重复字段及转义后的同名字段；`SessionEmbeddedHttpTest.actualServerRejectsDuplicateFieldsWithoutRegistration` 验证真实服务器。
- **R04** → 同上：空请求、非对象、畸形 JSON、连续两个根对象；另有 `rejectsMalformedUtf8InsteadOfReplacingCharacters`。
- **R05** → `SessionHttpTest.measuresActualPaddedBytes` 与嵌入式 `enforcesBoundaryForFixedLengthAndChunkedWithoutContentLength`：1023/1024/1025 字节。
- **R06** → `SessionHttpTest.countsUtf8AndEscapedJsonBeforeDecoding`，嵌入式 `decodesUtf8SplitAcrossChunksAndRejectsMultibyteOverflow`。
- **R07** → 嵌入式边界测试显式发送无 Content-Length 的 chunked 原始请求，每块一个字节；`postWithoutLengthOrTransferEncodingHasEmptyBodyAndReturns400` 验证完全没有长度/分块声明的空请求。
- **R08** → `SessionRequestReaderTest.readsOnlyLimitPlusOneEvenWhenStreamNeverEnds`：计数无限流在第 1025 字节拒绝；`doesNotTrustDeclaredContentLength` 检验虚假长度声明不能绕过读取上限；嵌入式 R07 验证 HTTP 映射。
- **N01** → `NicknameTest.acceptsOneToTwentyCodePoints`、`rejectsInvalidLengthAndUnpairedSurrogates` 及 HTTP `acceptsAllowedNicknameCharacters` 和参数化失败路径。
- **N02** → `NicknameTest.countsSupplementaryHanByCodePoint`、`rejectsEmojiSymbolsAndOtherScripts`，HTTP `acceptsTwentyHanAndEscapedSurrogatePair` 和参数化拒绝路径；嵌入式 `appliesNicknameWhitelistToActualChunkedRequests` 覆盖扩展汉字与 Emoji/内部空格/符号。
- **N03** → `NicknameTest.trimsProtocolSpacesButRejectsThemInside` 参数化覆盖全部 19 种首尾空白及内部拒绝，`spaceCharExactlyMatchesProtocolSet` 在全部 Unicode 码点上核对集合等价；HTTP `normalizesEdgeSpacesButRejectsInternalSpaces` 验证登记的规范化值及拒绝后不新增会话。
- **N04** → `NicknameTest.rejectsControlsBeforeTrimming` 覆盖控制区间边界和换行/制表符在三个位置，HTTP 参数化案例覆盖实际转义请求。
- **N05** → `NicknameTest.rejectsEveryUnpairedSurrogate` 覆盖全部 2048 个代理代码单元在首/中/尾的非法单独出现，HTTP 转义路径拒绝未配对代理项和 Emoji 代理对；`acceptsTwentyHanAndEscapedSurrogatePair` 接受汉字代理对。
- **H01** → HTTP 成功字段断言、服务测试的 32 字节解码断言；SecureRandom 生成代码需人工阅读，格式测试不能证明不可预测性。
- **H02** → HTTP 与服务的同名独立身份测试；`collisionRetriesDoNotOverwriteExistingSession` 覆盖 ID/token 冲突重试。
- **H03** → `SessionHttpTest` 的统一成功/拒绝检查覆盖 JSON 头、no-store、字段集合与五类错误；嵌入式 `successfulAndRejectedRequestsDoNotLogCredentials` 检查运行日志，IssuedSession 的 toString 另有脱敏断言。
- **H04** → `appliesSizeMediaJsonNicknameCapacityPriorityAndSafeErrors`；真实 HTTP `sizeWinsOverWrongMediaTypeAndMalformedJsonOnActualServer`。
- **H05** → 原 `GameServerApplicationTest.reportsHealthy` 保留；嵌入式 `existingHealthEndpointWorksOverActualHttp`。
- **T01** → `SessionServiceTest` 的初始与覆盖 TTL、`SessionPropertiesTest` 的绑定默认与覆盖值、HTTP `serializesUtcExpiryWithoutAssumingFractionLength` 及真实响应时间解析。
- **T02** → `usesStrictExpiryBoundaryAndReclaimsExpiredEntry` 参数化 −1 ns、0、+1 ns。
- **T03** → `validationDoesNotExtendExpiryOrMutateReturnedIdentity`。
- **T04** → `rejectsMissingUnknownOrIdentityInPlaceOfToken`，包含新存储实例模拟重启。
- **T05** → 到期边界与重复校验断言；`honorsConfiguredTtlAndReclaimsBeforeCapacityDecision` 验证回收后的继续创建。
- **C01** → `SessionConcurrencyTest.simultaneousCreationsNeverExceedConfiguredCapacity`（16 个竞争者，容量 3）。
- **C02** → `exactlyOneContenderWinsLastSlotWithoutEvictingValidPlayers`（12 个竞争者，剩 1 个名额）。
- **C03** → `expiredFullStoreCanBeFilledAgainUnderContention`。
- **C04** → `validationCleanupAndCreationShareTheSameCapacityBoundary`（4 个过期校验与 8 个创建竞争，保留 1 个有效会话）。
- **C05** → `SessionPropertiesTest`：默认值、正覆盖、接入说明中的环境变量绑定、零/负/错误格式启动失败；服务并发测试采用配置容量 3，HTTP 容量错误采用 2。没有进行 10,000 会话压测。

本机实际环境：macOS 26.7.1 / arm64、Temurin JDK 21.0.13+9、Gradle Wrapper 8.14.3、Spring Boot 3.5.16。命令均在 `game-server` 执行。

- 首轮 `./gradlew clean test build --no-daemon --console=plain`：122 项中 3 项失败，原因是独立 MockMvc 的默认序列化将 Instant 输出成数值。真实嵌入式 HTTP 当时 11 项通过。
- 修复方式：在 IssuedSession 的 expiresAt 上显式指定字符串格式，保留原有测试要求；另外补入真实 HTTP 的凭据日志检查。
- 修复后 `./gradlew test build --no-daemon --console=plain`：123 项、8 个 suite，全通过，0 失败/错误/跳过。随后补充环境变量绑定检查，最终 `./gradlew clean test build --no-daemon --console=plain`：124 项、8 个 suite，全通过，0 失败/错误/跳过，构建成功（10 个任务，8 执行、2 up-to-date）。
- 数量分布：Nickname 38、RequestReader 3、Service 9、Properties 9、Concurrency 4、MockMvc HTTP 48、嵌入式 HTTP 12、原健康检查 1。Java 单元/配置/并发测试共 63 项，新增用例共 123 项。

本次昵称简化后的验证：在相同环境执行 `./gradlew clean test build --no-daemon --console=plain`，**194 项、8 个 suite，0 失败/错误/跳过，构建成功**（10 个任务，8 执行、2 up-to-date）。Nickname 68、RequestReader 3、Service 9、Properties 9、Concurrency 4、MockMvc HTTP 87、真实嵌入式 HTTP 13、原健康检查 1。上面的 124 项属于初次实现记录，不是当前数量。

旧 Emoji 成功案例已改为拒绝，并用扩展区汉字继续验证补充平面码点边界；组合重音改为拒绝，19 种空白的内部保留改为拒绝，未删除控制字符、非法代理项或字节上限断言。Service 测试同名昵称改为合法混合昵称，并发测试仅将 `same-name` fixture 改为 `same_name`；其同步、容量与过期断言不变。

真实 HTTP 测试通过 Socket 连接实际嵌入式 Tomcat 的回环随机端口，发送明确的 Content-Length 或 chunked 原始报文并解析响应，不是 MockMvc。HTTP/1.1 不带 Content-Length 也不带 Transfer-Encoding 的请求没有可识别的请求体；有请求体且无 Content-Length 的合法路径由 chunked 测试覆盖，不能把连接关闭当作请求体分界。

未验证：Android 模拟器/真机和跨端联调、WebSocket/房间/重连、代理或 TLS 部署、10,000 会话压力与吞吐、恶意客户端慢速发送性能。服务端保持原有 Composite Build；Core 只作为构建依赖编译，未重跑与本任务无关的桌面/几何回归。

## Nickname.normalize 简化前后

方法从 33 行缩为 22 行（含空行/注释），类从 48 行缩为 34 行。控制字符判断改用 `Character.isISOControl()`；首尾空白改用 `Character.isSpaceChar()`，其集合已在 Java 21 的全部码点上与原 19 种空白逐一核对。不能直接换成 `strip()`，因为它使用不同的空白定义。API 定义见 [Java 21 Character](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/Character.html)。

正则复用一个不可变 Pattern：`[[\p{IsHan}&&\p{Lo}]A-Za-z0-9_]+`。`IsHan` 选择 Han，`Lo` 排除部首/迭代等符号，外层字符集再并入 ASCII 字母、数字、下划线；`matches()` 要求整个昵称匹配。未配对代理项不在白名单中，因此无需再手写代理对状态检查。正则交集/脚本/类别语法见 [Java 21 Pattern](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/regex/Pattern.html)。

简化前（提交 `2849952`；`isTrimSpace` 另有手写的 19 种空白判断）：

```java
static String normalize(String raw) {
    if (raw == null) {
        throw new SessionException(SessionException.Error.INVALID_NICKNAME);
    }
    // 先检查原始内容，避免首尾控制字符被去空白操作悄悄放行。
    for (int i = 0; i < raw.length(); i++) {
        char ch = raw.charAt(i);
        if (ch <= 0x1f || (ch >= 0x7f && ch <= 0x9f)) {
            throw new SessionException(SessionException.Error.INVALID_NICKNAME);
        }
        if (Character.isHighSurrogate(ch)) {
            if (i + 1 >= raw.length() || !Character.isLowSurrogate(raw.charAt(i + 1))) {
                throw new SessionException(SessionException.Error.INVALID_NICKNAME);
            }
            i++;
        } else if (Character.isLowSurrogate(ch)) {
            throw new SessionException(SessionException.Error.INVALID_NICKNAME);
        }
    }
    int start = 0;
    int end = raw.length();
    while (start < end && isTrimSpace(raw.charAt(start))) {
        start++;
    }
    while (end > start && isTrimSpace(raw.charAt(end - 1))) {
        end--;
    }
    int length = raw.codePointCount(start, end);
    if (length < 1 || length > 20) {
        throw new SessionException(SessionException.Error.INVALID_NICKNAME);
    }
    return raw.substring(start, end);
}
```

简化后（`ALLOWED` 为上面的预编译 Pattern）：

```java
static String normalize(String raw) {
    // 先拒绝控制字符；首尾换行和制表符也不能作为空白被忽略。
    if (raw == null || raw.codePoints().anyMatch(Character::isISOControl)) {
        throw new SessionException(SessionException.Error.INVALID_NICKNAME);
    }
    int start = 0;
    int end = raw.length();
    // Java 21 的 isSpaceChar 与协议的 19 种空白相同，包含 strip() 不去除的不换行空格。
    while (start < end && Character.isSpaceChar(raw.charAt(start))) {
        start++;
    }
    while (end > start && Character.isSpaceChar(raw.charAt(end - 1))) {
        end--;
    }
    String nickname = raw.substring(start, end);
    int length = nickname.codePointCount(0, nickname.length());
    // 白名单同时拒绝内部空白、Emoji 和未配对代理项；扩展区汉字按一个码点计数。
    if (length < 1 || length > 20 || !ALLOWED.matcher(nickname).matches()) {
        throw new SessionException(SessionException.Error.INVALID_NICKNAME);
    }
    return nickname;
}
```

## 建议重点理解

先阅读 reader 的有界读取和严格 JSON、Nickname 的白名单与码点/代理项边界、store 的同步临界区和时钟比较，再对照对应的失败与竞争测试。UUID 是身份、token 是秘密凭据；到期判定、容量登记和可信身份返回分别解决不同问题。

Spring 路由/Bean 注解、ResponseEntity 组装、record 访问器及测试的 HTTP 报文辅助函数属于框架或普通样板，理解职责后即可，不需要先逐行背诵。`@JsonFormat` 和异常转换虽然短，却承担协议与信息边界，不能忽略。

独立复盘：只剩一个名额时画出两个线程进入锁的先后；手算 1024/1025 请求体字节和 20/21 个扩展区汉字码点的区别；把 Clock 推到 expiresAt，解释为什么旧 token 被拒绝而已返回的玩家值对象不被改写。测试通过不代表你已经完成这些理解。
