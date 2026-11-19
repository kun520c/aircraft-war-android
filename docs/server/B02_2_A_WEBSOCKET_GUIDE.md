# B02.2-A WebSocket 源码学习指南

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](R2_单Token认证.md)。


> **历史阶段记录：** 本文反映 B02.2-A 交付时的实现范围、当时尚未开发项和原测试结果，不代表项目最新进度。当前请看[中文文档导航](../文档导航.md)和[长期进度表](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。B06-B/C/D、B07、B09 已在未合并 Draft 链交付后端能力；main 仍以 B06-A 与 G03 为边界。

> 本文记录 B02.2-A 提交时的范围和测试结果。B03-A 已扩展房间消息、恢复和发送队列，当前源码请结合 [B03-A 指南](B03_A_ROOM_LOBBY_GUIDE.md) 阅读。

记录日期：2026-11-12。#14 已合入 main。本页源码说明限定在 B02.2-A 阶段，范围只有安全握手、连接管理和 JSON PING/PONG；房间、Boss、排行榜、心跳调度与战场恢复尚未实现。基线为账号认证提交 `590170f`。

## 1. 先沿一条请求阅读

HTTP 注册/登录 → 获得 Access Token → 带 Bearer 请求 `/ws/v1/battle` → 原有安全链查库认证 → Spring 升级连接并传递身份 → 登记 playerId/连接 → PING/PONG → 关闭时条件清理。

按以下顺序打开源码，不必先研究整个 Spring 框架：

1. [WebSocketConfig](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/WebSocketConfig.java)：只把地址绑定到 Handler，未启用 STOMP/SockJS。
2. [SecurityConfiguration](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/SecurityConfiguration.java)：找到 GET `/ws/v1/battle` 的 authenticated 规则。再看已有 [OpaqueTokenAuthenticationFilter](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/OpaqueTokenAuthenticationFilter.java) 和 `AuthTransactions.authenticateAccess()`，了解真实身份从哪里来。
3. [BattleWebSocketHandler](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java)：按建立、收消息、关闭三个生命周期读，最后补读 JSON 校验与发送辅助方法。
4. [ConnectionRegistry](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionRegistry.java)：对照两个连接先后进入的情况，看 put、close、remove 的顺序。
5. [BattleWebSocketIntegrationTest](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/BattleWebSocketIntegrationTest.java)：从 `twoAccountsUseRealLoginTokensAndIndependentConnections()` 开始，观察真实客户端怎样登录、连接、发消息和关闭。

## 2. 最重要的五个方法

- `BattleWebSocketHandler.afterConnectionEstablished()`：检查 principal 是已认证的 Authentication，再取其内部 AuthenticatedPlayer；设置消息上限、初始化连接自己的序号、登记连接。
- `BattleWebSocketHandler.handleTextMessage()`：检查当前连接归属、限制字节大小、串行处理同一连接。内部 `processMessage()` 负责信封/版本/序号校验，以及 PING 转 PONG。
- `ConnectionRegistry.register()`：先原子替换 Map 的值，再关闭旧底层连接；关闭旧连接失败也不能撤销新映射。
- `ConnectionRegistry.remove()`：使用 `remove(playerId, session)`，只有 Map 仍指向该连接才删除。
- `BattleWebSocketHandler.afterConnectionClosed()`：根据建立时保存的身份调用条件删除。`handleTransportError()` 和发送失败还会走 `disconnect()`，主动清理并尝试关闭，不只等待网络回调。

## 3. 新 API 是谁提供的、为什么需要

- **Spring Boot** 提供 `spring-boot-starter-websocket`：加入与当前 Boot 版本一致的原生 WebSocket 依赖，无需手工拼装通信服务器。
- **Spring Framework** 提供 `@EnableWebSocket`、`WebSocketConfigurer` 和 `WebSocketHandlerRegistry.addHandler()`：启用原生支持，把 `/ws/v1/battle` 映射到处理器。
- **Spring Framework** 提供 `TextWebSocketHandler`：基类分派文本消息与连接生命周期，并默认拒绝二进制应用消息。我们只覆盖需要的回调。
- **Spring Framework** 提供 `WebSocketSession`：代表一条连接。`getPrincipal()` 取得握手身份；`getAttributes()` 保存该连接的状态；`setTextMessageSizeLimit()` 限制文本缓冲；`sendMessage()` 发送；`close()` 关闭。
- **Spring Framework** 提供 `TextMessage` 与 `CloseStatus`：分别表示文本帧数据及标准关闭状态。JSON 内的 PING/PONG 与 WebSocket 控制帧不是同一层。
- **Spring Security** 提供 `Authentication`：实现 Principal，内部 principal 才是项目的 AuthenticatedPlayer。框架默认握手把 HTTP principal 带到 WebSocket；不要把 `session.getPrincipal()` 直接强转成 AuthenticatedPlayer，也不要在消息线程依赖握手线程的 SecurityContextHolder。
- **JDK 21** 提供 `HttpClient.newWebSocketBuilder()` 和 `WebSocket.Listener`：测试使用真实网络 Upgrade 与文本收发，不需要增加 Android 页面。`ConcurrentHashMap` 和 `synchronized` 也是 JDK 能力，不是 Spring API。

官方参考：[Spring 原生 WebSocket API](https://docs.spring.io/spring-framework/reference/6.2/web/websocket/server.html)、[默认握手 determineUser](https://docs.spring.io/spring-framework/docs/6.2.x/javadoc-api/org/springframework/web/socket/server/support/AbstractHandshakeHandler.html#determineUser(org.springframework.http.server.ServerHttpRequest,org.springframework.web.socket.WebSocketHandler,java.util.Map))。

## 4. 在 IDEA 中跟踪一次通信

通过现有 `game-server/settings.gradle` 导入或同步 Gradle，项目 JDK 选 21。按两次 Shift 搜索上述类；在类中用 Structure 工具窗口找到方法。对方法名执行“Go to Declaration / Implementation”查看定义，对调用执行“Find Usages”看调用方；快捷键随 IDEA Keymap 而异，可在菜单中查找。

给 `afterConnectionEstablished()`、`processMessage()`、`ConnectionRegistry.remove()` 打断点，运行双账号测试。观察：

- `session.getPrincipal()` 的实际类型，以及内部 playerId 与 HTTP 登录响应是否相同。
- 两个账号的 ConnectionState 各自从 seq=1 开始；同一账号重连后也重新从 1 开始。
- 调试重连测试时，旧连接回调拿到的是旧 session；Map 里的新 session 不会被删除。

IDEA 暂停太久会触发测试的网络超时。单步学习可临时延长本地测试超时，恢复后再运行正常验收；不要提交为了调试而削弱的断言。

## 5. 必须理解的安全和并发问题

**身份只来自服务器。** Header Bearer 由已有过滤器认证，上行 playerId 必须为 null。测试还故意在 URL 传另一个玩家的 playerId，确认不会改变登记身份。Token 不能放 URL 或日志。握手 401 发生在升级之前，Handler 的类型检查只是额外防线。

**删除映射与关闭网络是两步。** 假设旧 A、新 B 属于同一玩家：先 put(B)，再 close(A)，迟到的回调执行 remove(playerId, A)，因为当前值是 B 而不会删除。直接 remove(playerId) 会误删 B。网络关闭放在 Map 操作外，避免一个慢连接阻塞 Map 内部操作；旧连接即使暂时关闭失败，也已经失去当前连接资格。

**Map 线程安全不等于发送线程安全。** 每条连接的 ConnectionState 同时保存上下行序号；`synchronized (state)` 把检查序号、分配响应序号及发送作为一个串行过程。不同连接使用不同锁。注册表仅管理当前连接，不承担房间广播或战斗业务。

**消息边界必须明确。** 只支持 v1 七字段信封、空 payload 的 PING；严格整数、重复序号、无效 JSON 和未知类型都有错误。文本容器上限加 UTF-8 字节检查，防止多字节字符串绕过 4096 字节限制。精确规则与样例见 [协议](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/docs/PROTOCOL.md#b022-a-输入序号与错误细则)。

**B02.2-A 阶段认证止于握手。** 当时已有连接不逐消息查 MySQL；G03 后当前受保护 WAITING 命令会查库复核，详细范围以[现行协议](../PROTOCOL.md)为准。退出、刷新、Token 自然过期或禁用后的在线撤销通知尚未实现。失效 Token 会阻止新的握手，新 WebSocket 会替换同玩家旧连接。不要把这些基础能力理解为房间恢复或完整的在线会话撤销。

## 6. 自己运行验收

先启动 Docker Desktop。测试复用原有 MySQL 8.4.7 Testcontainers，只清理自己创建的隔离测试库；没有 Docker 时失败，不静默跳过。无需提供个人业务库凭据。

在 `game-server/` 运行新增测试：

```sh
./gradlew test --tests '*ConnectionRegistryTest' --tests '*BattleWebSocketHandlerTest' --tests '*BattleWebSocketIntegrationTest' --no-daemon --console=plain
```

本次已执行：47 项通过，失败 0、错误 0、跳过 0。其中真实 HTTP/MySQL/WebSocket 测试 37 项，注册表和 Handler 的并发/故障定向测试各 5 项。双客户端入口就是第 1 节链接的方法；认证、协议与重连覆盖可直接查看同一测试类。

完整后端回归及打包：

```sh
./gradlew clean test build --no-daemon --console=plain
```

本次完整后端回归已实际执行：**249 项通过，失败 0、错误 0、跳过 0**（保留原有 202 项，新增 47 项），`bootJar`/`build` 成功。

共享核心在 `game-core/` 单独运行：

```sh
./gradlew test --rerun-tasks --no-daemon --console=plain
```

结果：**403 项通过，失败 0、错误 0、跳过 0**。本轮没有修改核心源码。测试结果分别输出在两个模块的 `build/reports/tests/test/index.html`，构建产物不提交 Git。

实际验证环境为 macOS 26.7.1 / ARM64、Java 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2、MySQL 8.4.7。未执行 Android 界面联调、外部 HTTPS/WSS 部署或压力容量验收；这些不是本轮双客户端本机通信闭环的已验证能力。
