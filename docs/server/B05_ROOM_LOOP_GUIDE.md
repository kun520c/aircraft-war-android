# B05 / B05.1 房间输入队列与 360° 摇杆方向｜生产源码学习指南

> **历史阶段记录：** 本文反映 B05/B05.1 交付时的实现范围、当时尚未开发项和原测试结果，不代表项目最新进度。当前请看[中文文档导航](../文档导航.md)和[长期进度表](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。B06-B/C/D、B07、B09 已在未合并 Draft 链交付后端能力；main 仍以 B06-A 与 G03 为边界。

本篇从 B04 的房间与连接规则出发，说明怎样把玩家操作交给房间按固定逻辑步处理。客户端可用消息以[协议](../PROTOCOL.md)为准。B05 的测试结果和 B06 接线条件见[开发进度与路线图](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b05-room-loop)。

B05.1 阶段源码基线为 [36665a8](https://github.com/kun520c/aircraft-war-android/commit/36665a860a1cc9ee7eab90156692aca48df0577d)，输入重构见 [2e46e85](https://github.com/kun520c/aircraft-war-android/commit/2e46e8529ee48c89bbf5fb6ea30238e77ab9c0c4) / [PR #19](https://github.com/kun520c/aircraft-war-android/pull/19)。第一轮生产源码讲解完成，部分关键场景已口头复核；独立编码、调试与修改能力尚待验收。

本文对应 2026-11-12 的实现提交 [f20d24f](https://github.com/kun520c/aircraft-war-android/commit/f20d24fe959d11066127c07c5af8441a6bb55558)及 [PR #18](https://github.com/kun520c/aircraft-war-android/pull/18)。

#18/#19 已随 G03-S2 合入 main。以下以 B05/B05.1 阶段固定源码为学习对象，文中“当前”“尚未”限于当时；相对源码链接会显示检出分支的最新文件。B06-B Draft 已接入内部步进、控制状态与安全停止，生产网络和调度仍未接通；见 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

## 输入怎样进入房间

当前 `BattleWebSocketHandler` 接通认证、PING/PONG 和大厅消息。`START_GAME`、`MOVE_INPUT`、`ACTION_INPUT` 仍返回 `INVALID_INPUT`。B05 的生产类提供包内入口，可由内部 RUNNING 夹具调用。下面是接线后的完整调用顺序。

```text
Android 玩家操作 → WebSocket 握手身份与 seq 检查 → PlayerInput
  → RoomGameLoop.submit → 房间 FIFO → tickOnce 复核并消费
  → B06 共享权威世界处理
```

`PlayerInput` 用一个 Java record 保存 `roomId`、`matchId`、`playerId`、当时的 `WebSocketSession`、原始 `seq`、类型和参数。B05.1 的 `move()` 保存 `axisX/axisY`：各分量有限且在 `[-1, 1]`，X 正向右、Y 正向下，零向量表示回中。任意小数方向都合法，不限四方向或八方向；`dash()` 仍只构造不带方向参数的 `DASH`。紧凑构造器拒绝缺少分量、非有限值、越界及混合 MOVE/DASH 参数。B06 接线时必须从可信握手对象取玩家 ID 和实际会话。见 [PlayerInput](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/PlayerInput.java)和 [BattleWebSocketHandler](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java)。

Manager 只允许当前 `RUNNING` 且 `matchId` 匹配的房间通过 `openLoop()` 登记一次循环。`submit()` 会检查循环仍归该房间、玩家有成员资格、成员绑定的是提交会话且会话打开、注册表仍承认该会话。现有 Handler 对整个连接的消息统一检查原始 `seq`，新连接首条从 1 开始，之后允许跳号。房间只记该玩家在当前连接上最后一次提交的输入 `seq`，避免内部重复提交。比如中间有一条 PING，房间里的输入序号可以从 3 跳到 5。

## B05.1 为什么改为方向输入

用户学习源码时指出：Android 使用可旋转任意角度的虚拟摇杆，玩家表达“向哪里移动”，并不挑选下一步的绝对坐标。旧 `targetX/targetY` 把桌面鼠标的定位方式带进了联机草案，无法直接表达持续推动、转向和回中，且容易混淆控制意图与权威位置。旧字段已被 `axisX/axisY` 取代；服务器计算并用于碰撞的坐标只能属于世界状态。

例如 `move(..., 0.2, 0.7)` 保存一个向右下方的任意角度，`move(..., 0, 0)` 保存停止普通移动的意图。B05.1 只保存原始分量，所以 `(1, 1)` 不会在构造时变成单位向量，小幅输入也不会被构造器抹掉。当前生产行为仅修改 `PlayerInput` 紧凑构造器与 `move()`，record 访问器变为 `axisX()/axisY()`；`dash()` 行为不变。`RoomGameLoop` 不读取具体分量，只补充语义注释，队列与步进算法不变。

B06 的移动契约见[协议](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/docs/PROTOCOL.md#b06-joystick-movement)。B05.1 当时提出如下实现要求：

- 维护每位玩家当前有效方向，后续每个 40 ms 逻辑步持续计算位移。首版使用服务端固定基础速度；小数输入用于任意角度，死区外的幅度不改变首版速度，未来再评审模拟量速度。
- 用 `r = hypot(axisX, axisY)` 判断径向死区：`r <= 0.1` 将方向置零，`r > 0.1` 归一化为 `(axisX/r, axisY/r)`。有效移动向量始终在单位圆内，长度大于 1 的对角输入也不能加速。该算法和速度数值没有在 B05.1 实现。
- 用服务端位置处理位移、边界和碰撞，遵守冻结、减速及冲刺规则。回中停止普通移动，不改变 DASH。玩家不能发送权威坐标或最大移动速度。
- 断线、连接失效或控制状态长时间没有更新时安全停止；控制超时阈值、计时刷新点和客户端刷新频率在 B06 确认。拒绝旧输入不能代替清除旧会话已经留下的方向。
- 同一步内的转向不是必达路径点。评估方向合并前，须分析轨迹、碰撞、DASH 起点和执行顺序；可能影响结果的转向不能任意丢弃，DASH 等离散动作不能随 MOVE 合并。B05.1 保留全部 FIFO 顺序。
- 排队消息的 1 秒 TTL 与已采纳方向的有效期分开设计，队列变空不等于方向已停止。

`CoreWorld.moveHero(x, y)` 同步写入鼠标目标中心，是单机迁移基线。B05.1 没有修改该方法，也没有新建多人世界、增加后台调度、接通游戏消息或实现 Android 摇杆 UI。

## ArrayBlockingQueue 如何限制积压

每个循环持有容量 128 的 `ArrayBlockingQueue`。进入队尾用 `offer()`，队满拒绝新输入、不等待空位；`submit()` 仍会等待共享 Monitor 或队列内部锁，不能称为无锁或完全不阻塞。保留已有 FIFO 顺序。离散的 DASH 和连续的 MOVE 都按同一规则排队，当前未定义移动合并语义。队满拒绝在内部记为 `INPUT_QUEUE_FULL`。

`submit()` 还对每位玩家的当前会话设置每个固定 1 秒窗口最多 100 次有效序号尝试的保护。超额记为 `RATE_LIMITED`。队满尝试计入配额，限频或队满后同一 `seq` 也不能再提交，即使等待窗口重置也不会重置序号。符合既有协议中“业务失败仍占用合法序号”的规则。这些是内部返回码，线上游戏输入如何反馈仍待协议评审。

B03 的 `outbox` 是**每条连接**的服务器 → Android 待发送消息，慢连接时保护出站积压。B05 的队列是**每个运行房间**的 Android → 服务器待处理操作，内部当前由可信入口填入。两者使用的都是 JDK 进程内集合，各自有独立容量。见 [RoomGameLoop](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java)。

## 固定逻辑步为什么是 40 ms

旧桌面 `Game` 的 `TICK_MILLIS` 为 40。共享 Core 的 `AbstractDifficultyRules.elapsedSeconds()` 用 `elapsedTicks * 40L / 1000L` 换算规则时间，活跃世界每调用一次 `CoreWorld.step()` 推进一帧。B05 沿用 40 ms 的逻辑时间单位，名义上每秒 25 步；40 ms 是成功逻辑步之间的时间门控，不是每条消息必须等待的时间，也不是已经稳定运行 25 TPS 的证据。多人版的输入频率和广播节奏仍由双方评审。见[桌面 Game](../../legacy-desktop/src/edu/hitsz/application/Game.java)、[难度规则](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java)和[战场协议提案](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/docs/PROTOCOL.md#战场与结算提案)。

客户端可以在一逻辑步内发送多次移动，也可能整步无操作。逻辑步由服务端的运行入口推进，未来权威世界每步仍需更新自动射击、移动和碰撞等规则。快照发送有独立节奏，可以每隔几步发送一次。实际调度耗时与逻辑时间属于不同概念，迟到的一步仍只代表一个 40 ms 逻辑单位。

当前 `CoreWorld` 每实例只有一个 `HeroAircraft`，并持有本实例的敌机、子弹、Boss 和分数。创建两个实例会得到两个各自独立的单机世界。B06 需要在同一世界内分别跟踪两位玩家，同时推进共享实体。见[CoreWorld](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java)。

## 同一房间如何串行消费

`tickOnce()` 先用房间自己的 `AtomicBoolean` 争取执行权。已有调用在运行时立即返回 `BUSY`，执行权总在 `finally` 释放。每个循环持有独立的队列、序号、时钟基准和执行权。`rooms` 与 `connections` 是所有房间共用的实例，在成员、连接和队列交接的短临界区仍有跨房间竞争。独立队列和 CAS 不表示整个过程无共享锁；当前先保留简单同步，再按压力测量决定是否细化锁。

取得执行权后，`tickOnce()` 先在共享锁外检查是否到期。距登记或上次提交不足 40 ms 时返回 `NOT_DUE`。到期时按 `ConnectionRegistry → RoomManager` 顺序持锁，再检查循环归属和停止状态，最多从队首取 32 条，每条只取一次。队列为空也提交一个新逻辑步。返回的延迟是开始消费的时间减去到期点，包含等待共享锁的时间。晚到只推进一步，并从本次开始消费的时间计算下次到期。即使间隔已经过去几百毫秒，也不会把缺失的步补齐，过载时逻辑时间可能落后于墙钟。

这两把共享锁内只复核身份和转移有界批次，再更新逻辑步号。B06 要把共享世界推进安排在全局锁外、同一房间的执行权内。当前 `TickResult` 只供内部观察该步已消费的输入，返回后执行权已释放，不能把结果留到另一线程重放。B06 还需在锁外初始化候选战场，复核成员、连接和难度后，在同一次提交中发布真实世界与 RUNNING 运行态。当前 `commitStart()` 与 `openLoop()` 可供内部夹具分开调用，尚未形成真实开局的原子提交。当前没有后台游戏定时任务、共享调度器或快照发送。

## 为什么旧连接的输入会失效

玩家 A 用旧会话提交了移动，等待被消费时又建立新会话。注册表切换后，旧输入中的玩家 ID 仍是 A，但会话对象已不是注册表里的当前会话。如果只看入队时的检查，旧移动可能改变新连接看到的状态。

消费时在同一锁顺序下重新核对当前 RUNNING 对局、玩家房间索引、成员会话、会话打开状态和连接注册表。旧连接被替换或移除、会话关闭、对局不符的输入无法进入该步。服务器还按单调时钟丢弃排队满 1 秒的操作，过期或失效项出队后占用本步检查预算，不留待重试。`discarded` 是本次出队检查丢弃数，不是累计指标，也不包括未成功入队的请求。连接变更与 B05 逻辑步的输入提交有明确先后，已经提交的步不会回滚。

`GameRoom` 的 phase、matchId 和成员依然只按 B04 约定由 Manager Monitor 保护。`finishMatch()` 在核对对局后停止循环，`closeFinishedRoom()` 清理房间和玩家索引。`stop()` 清空队列与准入记录，已取得执行权但尚未提交的调用看到停止标记后退出。`openLoop()` 防止同局重复登记；`new RoomGameLoop` 本身不启动线程。`submit()` 和 `stop()` 共同持 Manager Monitor：先提交则随后清队列，先停止则后续拒绝提交。现阶段没有循环线程可取消。断线后的旧输入会失效，是否结束、保留或恢复整个运行中战场由 B06/B09 决定。见 [RoomManager](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java)和 [B04 锁边界](B04_ROOM_STATE_MACHINE_GUIDE.md#4-synchronized-如何保护转换)。

## 在 IDEA 中重点读这五个生产方法

1. `PlayerInput` 的紧凑构造器与 `move()`。对照 MOVE 和 DASH 分支，观察有限数值、`[-1, 1]` 分量范围、参数互斥，以及为什么任意角度与 `(1, 1)` 原样保留。
2. `RoomManager.openLoop()`。从登记条件看为什么 WAITING 房间没有输入队列，同一个运行对局也不能重复登记。
3. `RoomGameLoop.submit()`。跟踪连接与成员校验、原始序号、限频和 `offer()`，说明队满时为什么保留已有输入。
4. `RoomGameLoop.tickOnce()`。跟踪同房执行权、到期判断、FIFO 出队和消费时复核，找出当前逻辑步的提交点。
5. `RoomGameLoop.stop()`。结合 `RoomManager.finishMatch()` 和 `closeFinishedRoom()`，说明为何尚未提交的调用会退出，队列和索引各在何时清理。

## 本轮 Java 与 JUC API

- `record` 为输入和单步结果生成构造器、字段访问方法及值类型基础方法。紧凑构造器可集中校验输入字段。record 的字段引用不可重新赋值，里面的会话仍是可能断开的连接对象。见 [Java 21 语言规范](https://docs.oracle.com/javase/specs/jls/se21/html/jls-8.html#jls-8.10)。
- `ArrayBlockingQueue.offer(e)` 无可用队列槽位时返回 false，`poll()` 取走队首、空队列时返回 null，`clear()` 清理尚未消费的内容。它们不等待生产者或消费者腾出空间或填入数据。见 [Java 21 ArrayBlockingQueue](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/concurrent/ArrayBlockingQueue.html)。
- `AtomicBoolean.compareAndSet(false, true)` 把判断与写入合成一次原子操作，可在并发调用间选出当前房间的唯一执行者。见 [Java 21 AtomicBoolean](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/concurrent/atomic/AtomicBoolean.html)。
- `synchronized (connections)` 和 `synchronized (rooms)` 分别取得两个对象的 Monitor，退出块时自动释放。固定取锁顺序与现有 Handler 一致，B04 的 `Thread.holdsLock(owner)` 检查生命周期调用是否遵守约定。见 [Java 21 同步语句](https://docs.oracle.com/javase/specs/jls/se21/html/jls-14.html#jls-14.19)与 [Thread.holdsLock](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/Thread.html#holdsLock(java.lang.Object))。
- `System.nanoTime()` 的值用相减计算经过时间，用于到期、限频和 TTL。`LongSupplier` 用 `getAsLong()` 提供同一取时入口，内部验证可传入可控时间。见 [Java 21 System.nanoTime](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/System.html#nanoTime())与 [LongSupplier](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/function/LongSupplier.html)。
- `Double.isFinite(x)` 排除 NaN 和正负无穷，再做方向分量上下界检查。见 [Java 21 Double.isFinite](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/Double.html#isFinite(double))。

## 当前参数与未验证范围

128 容量、32 项预算、100 次配额和 1000 ms TTL 是设计参数，不是性能测试结果。固定窗口允许边界突发，队列没有完全公平的玩家配额隔离；拒绝最新输入可能丢掉最新转向或回中。当前尚未实际移动飞机，没有高负载、生产持续调度或 Android 双设备验收。`TickResult` 不是世界快照，B06 不能在返回后（CAS 已释放）随意更新共享世界。
