# B06-D｜战斗 WebSocket 与网络生命周期

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/B06-D_战斗WebSocket与异步投递.md) · [游客版源码入口](README.md)

**阶段记录**　供后端同学追溯战斗首次接入真实 WebSocket 的过程。先了解开局与调度，再看出站队列、旧连接隔离和双客户端测试。 [源码入口 · ConnectionOutbox](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionOutbox.java) · [现行协议](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md)

**页内导读**　[编码前设计核对](#编码前设计核对) · [实际请求调用链与锁边界](#实际请求调用链与锁边界) · [可执行 JSON](#可执行-json) · [Android 交接与后续阶段](#android-交接与后续阶段) · [四个源码学习入口](#四个源码学习入口)

状态：`DONE_DRAFT`，[Draft PR #27](https://github.com/kun520c/aircraft-war-android/pull/27) 为 Open / Draft，尚未合并。基线核实于 2026-11-16：#26 仍 Open / Draft，HEAD `0ff91a1f8f437f882946a11fb96dc8b76211b895`，base `docs/d02-chat-handoff-20261115`；main 仍为 `10fafc1a225640cb13aeb2120b543ec740f7479f`。独立分支 `feature/b06-d-battle-websocket` 以 #26 分支为直接 base，复用干净的 B06-C checkout，原始含用户改动的 checkout 不变。

## 编码前设计核对

现有接收链是 Handler → 单玩家授权查询（WAITING）→ ConnectionRegistry → RoomManager。Handler 在锁内消费全连接 seq，`flushPending` 在调用线程同步发送。内部开局入口要求退出业务 Monitor 和授权边界，再构造候选、双玩家物理 stripe 升序授权、最终原子发布。调度线程只执行内存资格复核和世界步，不查询数据库。结束同锁完成 FINISHED → CLOSED，原房间和玩家索引立即删除。

实施约束：START_GAME 先保留认证拒绝优先级，再在短临界区认领原始 seq 和请求；退出全部边界后调用既有 start，最终双人授权不可替代。RUNNING LEAVE_ROOM 同样锁外执行，服务内以原 Binding、roomId、matchId、loop 身份重新核验后结束并在锁外取消任务。MOVE/ACTION 在短临界区按当前会话构造 PlayerInput，保持原始 seq 和既有队列/时限。

结果链将是 RoomManager 的有界 FIFO → 单一 Spring 生命周期消费者 → 显式网络 DTO → 每连接统一 outbox → 有界异步串行发送。开局原子保存最小投递上下文（原 matchId、roomId、双方 Binding），结束事件投递后回收；不得在结束时查询已经消失的房间或解析新连接。所有消息共用实际发送路径生成的 seq。结束封闭快照入口并丢弃尚未发送的旧快照；已经准入的发送只能排在结束之前。每次网络发送前复核原 Binding；撤销和替换后的连接没有补发业务数据的特权。

SharedWorldView 当前只能证明两架飞机的精确中心、实体编号、尺寸、HP 和有效状态。网络 DTO 与领域视图分离；不存在的敌机/子弹/道具为空数组，boss 为 null，未产生的成绩不伪造。GAME_ENDED 只表示非排名生命周期结束，ranked=false、results=[]。DASH 仅按 FIFO 消费，无冲刺位移或冷却。B07 负责玩法和权威结算，B09 负责 RUNNING 恢复与静默黑洞，B10 负责持久化和榜单。Android 协议审核、双机及个人源码学习继续待验收。

编码前的验证计划是在真实 Testcontainers MySQL、HTTP、两条 Java WebSocket 上完成主链，可控 Session 和门闩单独验证发送顺序、反压及异常。下文已补实际执行结果、完整构建与原始证据，没有沿用 B06-C 的测试数量。

## 实际请求调用链与锁边界

`BattleWebSocketHandler.handleTextMessage` 保留严格七字段、4096 字节、重复 JSON 字段/深度/类型/版本和原 seq 规则。START_GAME 与 LEAVE_ROOM 先经过低频 `AuthTransactions.withActiveAccess`，认证拒绝仍优先于业务和序号错误。在 `processCurrent → processMessage → processBusiness` 的短连接临界区内认领 seq，并保存不可变 Deferred：原 Binding、roomId、原请求 seq，退出时还保存原 RoomMatch。

`executeDeferred` 已退出连接/房间 Monitor 及单人授权。START 调用 `RoomMatchService.start(roomId, session, claimedBinding)`，先复核认领代际，再沿既有 `captureStart → 候选 SharedWorld/loop → scheduler.register → withActiveMatchAccess → publishMatch`。双人物理 stripe 升序、两次 Access 查询、最后最早期限检查和原子发布仍保留。没有删除 requireOutsideMonitors 或嵌套授权检测。并发候选只允许一个发布，失败候选只回收自身任务。

RUNNING LEAVE 调用 `cancelParticipant`，在 `connections → rooms` 内再次核对原 RoomMatch/loop/matchId、原 Binding、成员和期限，同锁结束，锁外取消任务。检查和结束之间没有无保护窗口。同 Session 对象换成新 Binding 也拒绝旧请求。WAITING LEAVE 仍走原大厅业务，RESUME 仍是原来的 30 秒窗口。

MOVE/ACTION 在 Handler 已认领原始连接 seq 后构造 `PlayerInput.move/dash(roomId, matchId, state.player.playerId(), session, requestSeq, ...)`，不接收客户端身份。分量用 JsonNode.isNumber 检查，再由 PlayerInput 检查有限值和 [-1,1]；ACTION 严格为 DASH。提交 `currentMatch.loop.submit` 时再次按原房间/loop/matchId、双方 Binding/成员/期限复核，消费和持续方向继续复核。没有第二套网络序号，也没有 MOVE/40 ms 查库路径。容量 128、每步最多 32、固定秒 100 次、TTL 1000 ms、方向 250 ms、死区 0.1 和归一化均沿用 B05/B06-B。

## 事件、DTO 和发送所有权

`RoomManager.publishMatch` 与开始事件同时登记 `MatchDelivery`，仅保存原 roomId/matchId/双方 Binding。上下文不保存可变世界，最多 256 份；达到上限的候选返回 SERVER_BUSY。结束设置 `context.ended`，随后原房间与玩家索引立即清除。上下文留到 Ended 分发完成，即使房间已经消失也只指向原会话。

Spring `MatchEventDispatcher` 是唯一生产消费者：`nextMatchEvent → BattleNetworkDto.from → handler.deliver → outbox → drain → sendMessage`。内部 FIFO 容量 256、结束保留位沿用 B06-C；消费者只持有一个出队事件，没有第二个无界队列。JSON DTO 映射在 RoomManager/ConnectionRegistry Monitor 外。游戏线程只生成不可变内部结果，不能调用网络发送。

网络 DTO 是服务端独立 records，game-core 未改，保持 Java 11。GAME_STARTED 只公开真实 matchId、场宽高和步长；SNAPSHOT 公开两架飞机的真实中心、局内整数实体 ID、尺寸、HP 和 valid。enemies/bullets/props=[]、boss=null，score 不存在。GAME_ENDED 公开真实内部 reason、ranked=false、results=[]，信封 tick 是最后内部发布步号；没有虚构 endedAtMs、分数、Boss 击败或排行榜。

每连接仍使用容量 256 的 ArrayBlockingQueue 和 sending CAS。8 个工作线程、待执行队列 128、最多 128 条保留发送状态的连接；退休连接在其最后发送退出前仍占配额，所以不断替换阻塞连接不能无限积压任务。不存在 pendingSends 重复通知队列。空队列检查、释放发送权及入队通知使用同一短 Monitor；正常释放不再把任务重新提交到可能已关闭的执行器。所有 PONG/ERROR/ROOM_STATE/战斗消息都由实际串行发送者生成统一 seq。

快照只在剩余至少两格时接纳，容量不足可以丢弃新快照，输入 FIFO 不受此合并或丢弃影响。关键消息无法入队时清积压、标记 closing、撤销 Binding/成员控制并排入 1013 关闭；不承诺 ERROR 或结束必达。发送/序列化失败同样先条件删除映射，再尝试关闭 1011。当前 Tomcat 阻塞写超时为 2000 ms，已用本机 10.1.55 源码核对 user property 与 Long 参数；这是写超时，不是静默心跳探测。单慢连接隔离和容量上限有受控实验；所有发送线程同时被慢传输占用时仍需等写超时释放，未承诺任意负载下无排队延迟。

`Flight` 将每条连接的本局发送资格绑定到原 MatchDelivery/Binding。开始先入队；快照必须已有开始、tick 增大且未结束。内部结束即阻止已经出队的旧快照进入 outbox，发送前还检查 context.ended。Ended 入队清本局尚未发送的快照，保留开始和结束顺序。已经通过发送准入的单次 I/O 无法撤回，但它持有该连接唯一发送权，必先于结束完成。原 Binding 失效时不发送旧业务数据，过期/撤销的当前原连接关闭 1008；新 Binding 或新 session 不继承旧资格。

## 错误与关闭顺序

- 单个事件映射/投递 RuntimeException：记录异常类型（不记录凭据或原报文），关闭原有效收件人，按当前原局身份终止 RESULT_FAILED，继续消费其他事件；不重放可能已经部分投递的关键事件。
- 消费者不可恢复异常：记录明确错误，禁止开局、终止现局、关闭发送器并清理投递状态；禁止停机后重新 start 形成空队列忙轮询。
- 服务器正常关闭：先由 RoomMatchService 禁止发布并生成保留的 SHUTDOWN 事件、取消共享任务；消费者排空内部队列，最多等 5 秒；发送排空最多等 2500 ms；再排队连接关闭，发送器 shutdown 最多等 5 秒，必要时 shutdownNow 再等 1 秒并记录未返回的传输。底层传输或进程故障不保证终止送达。
- 原 B06-C 允许已准入世界计算结束，迟到结果不能重新发布。发送关闭也不重新获取授权以补发旧局。WAITING 回收和条件删除继续兼容；RUNNING 不沿用大厅恢复窗口。

## 可执行 JSON

每个 JSON 块是一条独立消息。先由两账号完成 HTTP 登录、CREATE/JOIN/READY，再替换示例房间码及真实 matchId。

```json
{"version":1,"type":"START_GAME","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":3,"tick":null,"payload":{}}
```

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":4,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","axisX":0.6,"axisY":-0.8}}
```

```json
{"version":1,"type":"ACTION_INPUT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":5,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","action":"DASH"}}
```

DASH 无冲刺效果。主动退出继续用当前 roomId、空 payload 的 LEAVE_ROOM。下行实际 seq 由该连接所有消息共同决定，示例不是固定响应序号：

```json
{"version":1,"type":"GAME_STARTED","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":5,"tick":null,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","worldWidth":512,"worldHeight":768,"tickMs":40}}
```

```json
{"version":1,"type":"SNAPSHOT","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":6,"tick":1,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","players":[{"playerId":"705badfc-99b7-4bdb-a477-151bc1e7cb26","entityId":1,"x":170.0,"y":685.0,"width":100,"height":83,"hp":900,"maxHp":900,"valid":true},{"playerId":"8b9d705e-9211-4791-9372-df476e0a0144","entityId":2,"x":341.0,"y":685.0,"width":100,"height":83,"hp":900,"maxHp":900,"valid":true}],"enemies":[],"bullets":[],"props":[],"boss":null}}
```

```json
{"version":1,"type":"GAME_ENDED","roomId":"K7P2XZ4gT9_q","playerId":null,"seq":14,"tick":8,"payload":{"matchId":"0b44a8df-b723-4802-8724-ef23b6517bde","reason":"CANCELLED","ranked":false,"results":[]}}
```

## 真实双客户端步骤与结果

`BattleNetworkIntegrationTest.twoRealClientsStartMoveCenterExpireConsumeDashLeaveAndStartANewMatch` 使用两个不同账号，真实 HTTP 注册/登录、Testcontainers MySQL、两个独立 java.net.http.WebSocket；Spring 中的生产 Handler、调度器、事件消费者及发送器全部实际运行。主链不调用内部 start，不伪造 MatchEvent。

1. A CREATE_ROOM，B JOIN_ROOM，两人分别 READY，等待各自完整 ROOM_STATE。
2. A 从网络 START_GAME；双方收到同一个真实 matchId 的 GAME_STARTED，再收到同 tick/同内容的 SNAPSHOT，出生中心分别为 (170,685)、(341,685)。
3. A 发 (0.6,-0.8)，B 发 (-1,0)；实测 A 右上移动、B 向左移动，A 的累计 Δx/(-Δy)=0.75，B 的 y 不变，身份和实体各自独立。
4. 双方回中后连续快照稳定；DASH 后位置仍不变，未伪造位移或冷却。
5. A 再发一次向右方向，不刷新；超过控制期限后快照位置稳定。输入、空步和 PING 期间授权数据库入口调用计数为 0。
6. B LEAVE_ROOM；双方收到 CANCELLED、ranked=false、results=[]，当前运行时和投递上下文释放。PING 仍按全连接 seq 正常工作。
7. 双方重新建房、READY、网络开下一局，matchId 改变；向新房间发送旧 matchId 被拒绝，健康新局仍下发快照；结束后两个账号分别创建新房间成功。

其余真实网络用例覆盖单人/未准备/非房主/重复开局、非法轴值与额外字段、伪造身份、跨房间/旧局/重放 seq、refresh/logout/新登录/禁用/重放撤销/到期/替换/断线，以及请求已认领后的认证变更和认证拒绝优先级。原 HTTP/WebSocket 信封、大小/版本、WAITING 30 秒 RESUME、G03 真事务提交与 B06-C 双人授权回归同时保留。

`BattleNetworkConcurrencyTest` 的 15 项使用可控 Mock Session、CountDownLatch 和手动时间门控，**不是实际慢 socket 测量**。它们覆盖阻塞快照时继续推进 301 个内部步、健康队友及其他房间继续收取；积压清除/在途发送/出队后结束；开始前快照与逆序 tick 拒绝；新连接/同 Session 新 Binding；关键结束无法入队时关闭；128 条连接对应 8 个活动与120个等待任务，重复入队不增加任务数；输入 FIFO/限流/TTL；世界、投影、发送与消费者异常；正常停机后无活动发送任务或保留投递上下文。

## 验证与原始证据

代码及测试固定于 [`a0c1a6fa370b8f28c173f3785cfa37e3bd7a2c4b`](https://github.com/kun520c/aircraft-war-android/commit/a0c1a6fa370b8f28c173f3785cfa37e3bd7a2c4b)，其后的工程文档提交不改代码。实测 macOS 26.7.1 ARM64、Temurin 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2、隔离 Testcontainers MySQL 8.4.7。初始受限沙箱不能访问 Docker，获得本次常规测试执行权限后已实际运行，不能记成数据库测试被跳过。依赖缓存经编译和专项验证可用，先 Core 后 server 顺序执行：

```sh
./gradlew clean test build --offline --no-daemon --console=plain
```

- **Core**：40 suites / 439 tests / 439 个 testcase 元素；失败 0、错误 0、跳过 0，BUILD SUCCESSFUL。javap major version 55，jdeps 仅 java.base；没有宣称在 Java 11 JVM 或 Android ART 真机运行。
- **Server**：37 suites / 484 tests / 484 个 testcase 元素；失败 0、错误 0、跳过 0，BUILD SUCCESSFUL。相对 B06-C 439 项净增 45 项：真实网络 30、受控并发 15。历史测试名称按网络能力更新，未将内部消费者测试伪装成网络闭环。
- **开发期实测失败**：首轮定向 128 项中 2 项失败（RoomBroadcastTest 的阻塞门和批量收发超时）。原因是异步测试辅助函数默认 100 ms 轮询叠加；改为基于 senderIdle 条件的 1 ms 轮询后，广播原断言通过。没有放宽权限、序号、队列或顺序断言。随后 33 项、42 项专项通过，最终定向 142 项全通过，完整 484 项再次覆盖。
- **退化与对照**：临时导出固定代码，只去掉内部结束后的网络快照准入/发送检查，以及原 Binding 的对象身份比较。3 项筛选中 2 项在行为断言处失败：出队快照越过内部结束、同 Session 新 Binding 收到旧局结束。恢复原固定提交，完全相同的 3 项全部通过。退化补丁只保存在本机证据目录，未进入正式源码或 PR。
- **证据路径**：`~/Documents/University/实验课/软件构造实验/2026-11-16-B06-D-测试证据/`，保留 initial-focused、network-first、concurrency-first、focused-final、core-full、server-full、mutation-red 和 mutation-control-green 的日志/XML，包含 full-build-summary.json、mutation.patch 及 SHA-256 清单。日志及原始 XML 不提交仓库，构建输出目录会被后续 clean 覆盖。
- **未执行**：Android UI/构建/双机、WSS/部署、真实慢 socket/黑洞、持续 TPS/吞吐/容量压测、完整 RUNNING 恢复、Boss/正式结算及排行榜。专用 Security Review 子代理不可用，本轮是 Codex 直接源码复核、自动化测试及故障注入，没有声称独立代理审核或双方正式协议确认。

## Android 交接与后续阶段

当前可操作：真实建房准备、房主网络开局、双方权威方向移动、回中/超时停止、DASH 输入消费、两玩家快照、最小主动退出/安全中止与下一间房。客户端按 matchId 幂等终止，连接关闭也停止操作；不能在结束后继续应用缓存快照。新连接 seq 从1重新开始，不继承旧战斗状态。协议仍须 Android 组员确认，后端没有代替组员签收。

B07 补完整 DASH、共享敌机/子弹/道具/Boss、碰撞/伤害归属及权威结算；B09 补静默网络探测、RUNNING 保留和恢复；B10 补成绩事务、幂等写入和排行榜。协议新增字段和不兼容升级分别审核，不用假积分、假 Boss 或空效果来补齐提案。

## 四个源码学习入口

个人状态仍为 `NEEDS_LEARNING`，生产代码与测试主要由 Codex 完成；以下入口不是个人独立验收通过记录。

1. [BattleWebSocketHandler](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java)：沿 processMessage → processBusiness → Deferred → executeDeferred 解释为什么认领 seq 后必须退出授权/连接锁，又为什么必须最终重验 Binding。
2. [RoomMatchService / RoomManager](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomMatchService.java)：沿 start/publishMatch/cancelParticipant/endMatch 解释双人最终授权、原子上下文保存与 FINISHED→CLOSED；结合 claimedLeave 与 concurrentClaimedStarts 复现旧代际拒绝。
3. [MatchEventDispatcher / BattleNetworkDto](https://github.com/kun520c/aircraft-war-android/blob/a0c1a6fa370b8f28c173f3785cfa37e3bd7a2c4b/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchEventDispatcher.java)：解释单消费者、锁外映射、故障隔离、上下文回收及真实字段边界，演示主链中领域快照没有直接作为正式协议输出。
4. [BattleNetworkConcurrencyTest](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkConcurrencyTest.java)：用门闩复现出队后结束、发送阻塞、积压与同 Session 新 Binding；回到 Handler drain 解释唯一发送者、全连接 seq 和同锁释放，重放退化红绿。
