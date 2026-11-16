# B03-A 双人房间大厅生产源码学习指南

> **历史阶段记录：** 本文反映 B03-A 交付时的实现范围、当时尚未开发项和原测试结果，不代表项目最新进度。当前请看[中文文档导航](../文档导航.md)和[长期进度表](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。B06-B/C/D、B07、B09 已在未合并 Draft 链交付后端能力；main 仍以 B06-A 与 G03 为边界。

记录日期：2026-11-12。#15 已随 G03-S2 合入 main。下文说明 B03-A 阶段实现，基于 B02.2-A 的 `7f92120`，只完成 WAITING 大厅；不启动战斗，不修改 game-core。相对源码链接指向当前检出版本，后来 G03 已增加在线授权，B04 已将生命周期规则放入 GameRoom；勿把阶段描述当作当前类的完整结构。完整消息契约和联调样例见 [协议](../PROTOCOL.md)。

## 1. 阅读顺序与生产类清单

1. 修改 [BattleWebSocketHandler](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java)：把已认证连接的请求交给房间业务，再发送状态。重点读 `processBusiness()`、`afterConnectionEstablished()`、`afterConnectionClosed()`，最后读 `broadcast()` / `flush()`。它保留原有严格 JSON 校验、4096 字节上限和上下行序号。
2. 新增 [RoomManager](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java)：保存 `roomId → GameRoom` 与 `playerId → roomId`，集中完成成员增删、准备、恢复及超时清理，避免两份索引各自修改。重点读 `create()`、`join()`、`ready()`、`leave()`、`resume()`、`expireDisconnected()`。
3. 新增 [GameRoom](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java)：保存房间码、房主、难度和至多两名成员。内部 `Member` 保存 ready、绑定的连接与恢复截止时间；`MemberView` / `State` 是发送用的快照，避免解锁后序列化到已变化的数据。它没有业务方法，业务统一在 RoomManager。
4. 修改 [ConnectionRegistry](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionRegistry.java)：维护每名玩家当前连接。重点看 `replace()` 与条件删除 `remove()`；增加同步边界，让 Handler 能把连接归属检查与房间操作放在同一临界区。原 `register()` 保留“替换映射后在锁外关闭旧连接”的能力。
5. 修改 [WebSocketConfig](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/WebSocketConfig.java)：仍由 `registerWebSocketHandlers()` 绑定原地址，仅增加 `@EnableScheduling`，启用 Handler 的简单到期扫描。

认证继续复用已有 SecurityConfiguration 和 AuthModels.AuthenticatedPlayer，这两个类未修改。新增业务只有两个顶层类，没有 Repository、数据库表或事件总线。

## 2. 沿业务方法走一遍

**创建、加入、准备：** `processMessage()` 验证信封和 seq → `processBusiness()` 验证该类型的 roomId/payload → RoomManager 修改状态并返回快照 → `broadcast()` 排入在线成员的发送队列 → 释放业务锁 → `flush()` 分配各自的下行 seq 并发送 ROOM_STATE。

- `create()`：先检查难度与玩家没有房间，再生成随机房间码；同时写入房间与玩家索引。房主初始 ready=false、connected=true。碰撞时重新生成房间码。
- `join()`：先检查玩家没有归属，再检查房间存在且人数小于 2；两份索引一起更新。离线保留成员也计入两人容量，重复加入返回错误。
- `ready()`：检查房间归属和当前成员绑定的连接，再修改发送者的布尔状态。双方都 true 仍只生成 WAITING 快照，matchId 为 null。
- `leave()` / `removeMember()`：普通成员离开时移除其索引并重置房主 ready；房主离开时删除整间房和全部索引。离开者也收到确认，房主关闭时是 CLOSED + 空 members，其他情况根据自己不在 members 中识别离开。

**断线与恢复：** 关闭或错误回调 → 条件删除当前连接 → `disconnected()` 只解绑对应成员连接，ready=false、保留到期时间 → 队友收到离线快照 → 同账号重新认证连接 → RESUME → 成员绑定新连接 → 双方收到最新 ROOM_STATE。

- `afterConnectionEstablished()`：在注册表锁内替换连接并把旧绑定标离线，锁外关闭旧连接。建立连接不会自动恢复房间；新连接先发 RESUME。
- `resume()`：核对 playerId 所属房间和截止时间，绑定新 session 并清除截止时间。恢复后保持未准备，重复 RESUME 当前绑定可重新取得状态。
- `expireDisconnected()`：遍历房间副本，发现 `now >= deadline` 就复用离开规则。房主过期后立即停止遍历该房间，避免已经删除的成员再次清理。
- `cleanExpiredRooms()`：Spring 每轮完成后等 1 秒再扫描；新连接和请求处理前也清理，防止刚过 30 秒却抢在扫描前恢复。调度通知时间仍可能受运行与网络延迟影响。

## 3. 本阶段需要认识的 API

- Java `synchronized`：同一时刻只有一个线程进入相同对象的临界区。RoomManager 的同步方法保护两个 Map 的整体业务不变量；并不是换成 ConcurrentHashMap 就自动解决跨 Map 一致性。
- Java `HashMap` / `LinkedHashMap`：前者建立房间和玩家索引，后者固定成员顺序（房主在前），让快照容易阅读。
- Java `SecureRandom.nextBytes()` + `Base64.getUrlEncoder().withoutPadding()`：生成 72 位随机、12 个 URL 安全字符的房间码，避免直接递增编号。
- Java `Clock` / `Instant`：取得时间、计算 30 秒截止点。Clock 从已有 Spring Bean 注入，不直接散落调用系统时间。
- Java `record` + `List.copyOf()`：把状态复制为不会被业务继续修改的数据；只含 UUID、字符串、布尔值和不可变成员列表的 State 可安全在锁外发送。
- Java `ArrayBlockingQueue`：容量固定的线程安全 FIFO，每连接最多 256 条待发送消息；`offer()` 满时返回 false，安排关闭 1013，避免慢连接无限积压。`ConcurrentLinkedQueue` 保存待处理连接通知。Java `AtomicBoolean.compareAndSet(false, true)`：原子领取单连接发送权，已有发送者时直接返回，无需等待另一条连接的锁；发送者释放后再次检查队列，避免遗漏刚入队的消息。
- Spring `@EnableScheduling` / `@Scheduled(fixedDelay = 1000)`：启用并执行简单定时扫描，无需额外线程池或任务系统。参见 [Spring 6.2 调度说明](https://docs.spring.io/spring-framework/reference/6.2/integration/scheduling.html)。

## 4. 最值得掌握的边界

**容量与单一归属必须一起检查、一起更新。** 两人抢最后一个位置时，检查和插入同处 RoomManager 的 synchronized 方法，只有一个成功；同一玩家并发创建也只有一个成功。所有活跃对象都是 WAITING，CLOSED 只用于最终通知，关闭后对象立即删除。

**身份和连接是两层检查。** 身份来自握手的 AuthenticatedPlayer，上行 playerId 固定为 null。Handler 在 `synchronized (connections)` 内检查当前连接再操作房间，替换连接也使用同一把锁，旧连接无法在检查之后被替换、再继续修改状态。房间方法还检查目标 roomId 与成员绑定 session。

**旧回调不能误伤新连接。** `remove(playerId, session)` 只有映射仍等于旧 session 时才成功；只有成功删除才调用 disconnected。RoomManager 也比较成员绑定的 session，恢复完成后旧回调不能重置 connected 或延长窗口。未恢复的连续新连接不会重置原截止时间。

**状态顺序和发送序号分别处理。** Handler 在注册表锁内按状态变更顺序排队，释放全部业务锁后发送；每条连接只有一个发送者，PONG、ERROR、ROOM_STATE 共用该连接的 serverSeq。没有 A 锁内等待 B 锁的广播路径。RoomManager 不回调 Handler、不访问注册表，锁方向始终是注册表 → 房间管理器；所有 send/close 都在这两把锁外。

**断线不等于主动离开。** 断线保留成员 30 秒，断线者准备状态清零；主动离开立即释放归属。房主离开/超时会关闭等待房间，但不关闭队友的 WebSocket。

**明确尚未完成的能力。** 心跳超时检测未实现，heartbeatTimeoutMs=null；heartbeatIntervalMs=10000 只是客户端 PING 建议。静默断网要等传输层发现后才开始恢复窗口。房间只在内存，重启丢失；没有战斗、战场恢复、排行榜、在线账号撤销推送、跨实例同步或压力容量验收。
