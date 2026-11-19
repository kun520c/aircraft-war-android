# B06-C｜双玩家授权、原子开局与内部调度

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](R2_单Token认证.md)。


> **历史阶段记录：** 本文反映 B06-C 交付时的实现范围、当时尚未开发项和原测试结果，不代表项目最新进度。当前请看[中文文档导航](../文档导航.md)和[长期进度表](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。B06-B/C/D、B07、B09 已在未合并 Draft 链交付后端能力；main 仍以 B06-A 与 G03 为边界。

本页保留 B06-C 交付时点及历史测试。B06-D 分支现已接入真实战斗网络、统一异步发送与最小终止；当前契约和新证据见 [B06-D 指南](B06_D_BATTLE_NETWORK_GUIDE.md)，下文“待接线”属于当时范围。

状态为 `DONE_DRAFT`。开发基线为 [D02 #25](https://github.com/kun520c/aircraft-war-android/pull/25) 的 `5d3c7444d8846b248d2b6c114680ca9e9f237178`，包含 G03 与 B06-B。开工时核实依赖链为 main `10fafc1` → #23 `ca0db13` → #24 `fe0907f` → #25 `5d3c744`。B06-C 以 [Draft PR #26](https://github.com/kun520c/aircraft-war-android/pull/26) 供审查。长期状态和实际验收见 [Git 收口记录](GIT_INTEGRATION_TRACKER.md#b06-c-integration) 和 [后端进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b06-c-match-lifecycle)。

## 从 WAITING 到对局结束

`BattleWebSocketHandler.afterConnectionEstablished` 从 Spring `Authentication` 提取 `AuthenticatedPlayer`，按 G03 在登记前查库。登记记录 `Binding` 保存服务端 Session、认证主体及 Access/会话的最早期限。主体保留防御性复制的 Access 哈希，序列化与 `toString` 隐藏哈希。两名玩家仍使用 CREATE_ROOM、JOIN_ROOM 和 READY 建立 WAITING 房间。

1. 可信应用调用者传入房间码和请求连接，调用 `RoomMatchService.start`。`RoomManager.captureStart` 在 `connections → rooms` 内从原房间取房主、难度、成员顺序、READY 和当前 Binding。请求连接必须是原房主的当前连接，客人身份来自原房间成员对应的服务端登记。
2. 释放 Monitor 后生成 matchId，按成员顺序构造 `SharedWorld` 和独占它的 `RoomGameLoop`。初始 HP 沿用 B06-A 的显式 900 参数，房间 difficulty 只用于候选复核和内部开始元数据。初始化与调度注册期间，候选持有这些资源。
3. `MatchScheduler.register` 预登记周期回调。提前触发时，`RoomMatchService.step` 看到 PREPARED 直接返回，世界步号、输入与快照均未触碰。
4. `AuthTransactions.withActiveMatchAccess` 在同一个双玩家边界内读两次 `AuthMapper.access` 并执行最终发布回调。`RoomManager.publishMatch` 在 `connections → rooms` 内复核后发布 matchId、唯一 loop、RUNNING、开始事件和有效调度。发布成功，房间取得运行时及任务所有权。
5. 共享线程池运行 `RoomMatchService.step → RoomGameLoop.tickOnce → RoomManager.publishSnapshot`。可信调用方可 `finish(match)` 或 `cancel(match)`。参与资格失效、执行异常和应用关闭共用 `RoomManager.endMatch`，回收运行时并提交内部结束事件。

[应用服务](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomMatchService.java) · [RoomManager](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java) · [调度器](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchScheduler.java)

## 双玩家授权与提交边界

锁顺序为实际授权段号升序 → 两次数据库查询 → `ConnectionRegistry → RoomManager`。原有 256 个公平段锁同时服务单人与双人入口。两人落在同段时取锁一次，释放逆序。显式拒绝嵌套、外层事务和外层事务同步。构造阶段的应用入口也检查调用者已退出授权和 Monitor 边界。

两个 Access 查询使用各自主体的哈希，SQL 同时约束账号启用、密码状态、会话撤销和认证版本。Java 校验玩家、sessionId、authVersion，取数据库 Access、会话和原主体截止时间的最小值。普通 Refresh 可保留 sessionId/authVersion，旧哈希仍无法命中。进入最终短临界区后又核对登记的两个期限，最后重新读墙钟。到达双方最早期限即拒绝。

登录、刷新、退出、重放撤销和应用内禁用继续在单玩家段锁内用 `TransactionTemplate` 完成实际 commit/rollback 和清理。段锁仍持有时，`beforeCommit` 先失效对应 Binding。回调前失败可保留原绑定。回调已经失效绑定后即使回滚、旧 Access 仍可查到，开局仍须用有效 Access 重新握手。该顺序保证适用于单 JVM 的受协调入口。

[段锁](https://github.com/kun520c/aircraft-war-android/blob/5bc30c7d8783ab41dcf1f1d517812bfa333ddcfb/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/PlayerAuthorizationCoordinator.java) · [认证事务](https://github.com/kun520c/aircraft-war-android/blob/5bc30c7d8783ab41dcf1f1d517812bfa333ddcfb/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java) · [授权 SQL](../../game-server/src/main/resources/mapper/auth/AuthMapper.xml)

## 候选版本与原子发布

房主、roomId、难度固定在原房间对象上。成员加入、离开、WAITING 断开或恢复、READY 实际改变都会推进 `lobbyRevision`。READY 先取消再恢复、成员离开后重新加入都使旧候选失效。同值 READY、已绑定会话的重复 RESUME 和 PING 不推进版本。相同 Session 对象上登记新的 Binding 也会拒绝旧候选，最终检查比较对象身份。

`publishMatch` 再验原房间实例、版本、WAITING、请求连接、双方在线/READY、双索引、成员顺序、两个 Binding 及期限。生成 loop 时核验其 matchId 与世界一致，发布时核验房间码及世界中的成员顺序。难度与房主由房间实例身份固定。最后一次时间检查通过后，RoomManager 同锁完成状态写入、开始事件入队、预留终结位置，最后将运行时设为 ACTIVE。房间读者和结果读取共用这把锁。两个候选只能有一个发布成功，失败路径只停止并取消自己的候选。对象或世界构造失败时仍无任务占用。

旧 `commitStart → openLoop` 可运行测试只验证了分离规则，两个调用之间存在无 loop 的 RUNNING。直接在 Monitor 内构造或登记会把初始化与执行器操作引入大厅临界区。本阶段采用预登记和内存激活，将资源失败留在发布之前。已经发布的异常走结束，不执行 RUNNING → WAITING。

## 调度与结束

- 应用服务拥有一个 `ScheduledThreadPoolExecutor`，默认两个共享工作线程。信号量限制 64 个候选与运行中的登记。任务拒绝直接失败并回收配额，取消会移除等待的任务。已准入的取消任务可占用原工作线程直到当前步完成。
- 每项任务用 `scheduleWithFixedDelay`，每次回调完成后间隔 40 ms。时间门控从发布时的单调时钟起算，至少间隔一个 40 ms 逻辑步才推进。每次晚到最多推进一步，逻辑时间可落后于墙钟。未做持续 25 TPS 或容量压测。
- 每房间原 CAS 覆盖世界计算和快照复制。步准入在 `connections → rooms` 下复核双方固定 Binding、成员、在线状态与期限，连空输入步也检查。两个 Monitor 之外移动和复制，调度不查库、不发送网络消息或调用消费者。`TickResult.inputs()` 仅供诊断。
- B06-B 在失效时停止对应控制。B06-C 在发现绑定移除、换代、控制解绑、会话关闭、撤销或期限到达时，终止整个对局。失效后的提交被拒绝，下一次到步准入时触发中止。回中或 250 ms 方向超时本身只清方向。失效前已完成准入的世界步可完成。
- 正常 `finish`、显式 `cancel`、步失败和结果接纳异常都按原房间、matchId 和 loop 所属运行时条件结束。FINISHED 与 CLOSED 在同一 Monitor 内连续执行，停止 loop、清队列/准入/方向、接纳结束事件并清两个索引，无 FINISHED 保留窗口。重复结束或迟到任务返回无变更。中止原因属于生命周期，正式胜负、积分与成绩留给后续规则。
- 共享任务取消在业务锁外。应用关闭先在同一 RoomManager 边界禁止发布、结束并收集当前运行时，随后取消任务并关闭调度器。候选尚未发布时仍由开局调用者回收。关停不等待在途世界计算，世界也不由结束线程改写。

[循环与输入](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java) · [B06-B 摇杆细节](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)

## 内部结果出口

`RoomManager.nextMatchEvent` 提供单个逻辑消费者的拉取接口。等待会释放 Monitor，消费和 I/O 由调用者在锁外执行。事件只持房间码、对局标识、步号及必要的不可变数据。全局 FIFO 容量 256。每次开局同时占用一个开始事件位置和一个结束保留位。队满丢弃新快照，步仍按正常逻辑推进，结束有可用位置。无法同时容纳开始和结束的候选开局失败并保持 WAITING。消费者出错可独立处理，已出队的事件无自动重放。步结果接纳抛异常时，条件终止对应对局。

快照接纳在 RoomManager 锁内同时校验原房间对象、房间码、当前 matchId、运行时与 loop 身份、RUNNING、快照 matchId 和递增 tick。检查和入队共用临界区。当前任务的周期回调串行执行，接纳层也拒绝 tick 2 已入队后迟到的 tick 1。结束先持锁会封闭入口，在途的 ADVANCED 返回后被丢弃。快照先持锁则排在结束之前。开始事件在激活任务前入队。

B06-D 需要把以上顺序映射到每连接 outbox、JSON 与实际发送，验证慢连接、发送失败、真实网络断线及主动退出的最小关闭。客户端按同一 matchId 的递增 tick 应用战斗快照，终结后拒绝该局新输入和迟到快照。当前三种战斗请求仍走 `INVALID_INPUT`。完整 RUNNING 恢复、外部 SQL/多 JVM 跨进程撤销、Android 双机、WSS、部署和负载尚待验收。

## 验证与证据

代码与测试固定在 [`dee230a4e29b2f57feb0bb1f5e248f340c906266`](https://github.com/kun520c/aircraft-war-android/commit/dee230a4e29b2f57feb0bb1f5e248f340c906266)。实测环境为 macOS 26.7.1 ARM64、Temurin JDK 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2。测试使用 Testcontainers 每个测试上下文的新建 MySQL 8.4.7 容器，测试数据源和目录经过隔离检查。使用已缓存依赖，先在 `game-core` 再在 `game-server` 执行同一命令。

```sh
./gradlew clean test build --offline --no-daemon --console=plain
```

- **Core** 40 suites / 439 tests。**Server** 35 suites / 439 tests。两次构建均成功，失败、错误、跳过均为 0。JUnit XML 的 suite 属性与 testcase 实数一致。
- **Server 新增 47 项**。共享段锁 4 项、候选/登记 10 项、调度/结果/回收 16 项、实际 MySQL、HTTP、WebSocket 17 项。后者从 HTTP 注册/登录、两条连接和 WAITING 房间调用内部开局服务，验证定时快照、完整结束、连接替换及实际关闭、认证事务交错、第二查询失败和精确截止。三种战斗网络请求仍以 v1 错误返回。专项执行入口为 `./gradlew test --tests '*RoomMatch*Test' --tests '*PlayerAuthorizationCoordinatorTest' --tests '*BattleAccessIntegrationTest' --offline --no-daemon --console=plain`。
- **回归演进**。对比 D01 的 392 条 server XML 用例，389 条名称直接对应，3 条按新入口或生命周期重命名。旧缺失/空 matchId 规则测试升级为房间、运行时和调度登记验证，Core 的空 matchId 拒绝仍有覆盖。原先用 `commitStart/openLoop` 准备的循环测试走内部应用服务，旧断线/认证失效仅停止控制的场景改为验证无额外世界步、终止及释放索引。G03 事务提交、旧连接和 WAITING 回归原断言继续通过。
- **退化红灯**。临时导出固定提交，仅移除候选 revision、最后一次到期核验、快照当前身份和单调 tick 检查。构建可运行，9 项中 5 项按预期断言失败，分别是 READY 往返、成员离开重入、最终截止、结束后迟到结果和逆序结果。原提交以同一筛选条件复跑 9 项全部通过。实际失败来自行为断言，补丁未纳入交付。
- **原始收据**。`/Users/kun/Documents/University/实验课/软件构造实验/2026-11-15-B06-C-测试证据.bCC65F/` 保存两次完整构建、此前专项、退化和原实现对照的日志、原始 XML、退化补丁与 SHA-256 清单。收据存于本机课程目录。部署、双机、WSS、稳定 TPS、实际网络慢接收者和结果发送顺序待对应阶段验收。

## 源码学习顺序

每次读一个核心点，先沿方法调用解释不变量，再用对应测试复现反例。以下四节是学习入口，个人独立编码、调试和面试表达继续按 [V-016](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#chapter-6) 验收。

1. **双玩家共同准入。** 读 `forMatchPlayers → withStripes → withActiveMatchAccess → requireActiveAccess`。在 `PlayerAuthorizationCoordinatorTest` 中计算四个 UUID 的两段索引，解释仅按 UUID 排序为何可能反序。结合真实 commit gate 解释为什么必须让最终回调留在锁内。
2. **候选世界与原子发布。** 读 `captureStart → RoomMatchService.start → publishMatch`。用 `RoomMatchStartTest` 的 READY 往返和两个候选竞争，解释原房间、版本、Binding 分别排除的交错。
3. **调度与停止。** 读 `MatchScheduler.register → step → tickOnce → endMatch`。沿 `RoomMatchLifecycleTest` 找到早回调、停机、任务容量、单房异常和第二房仍推进的断言。
4. **在途快照与结束顺序。** 读 `publishSnapshot → endMatch → nextMatchEvent`。执行在途快照和 tick 逆序测试，解释为何只保护世界 CAS 仍需在结果入队时复核，以及终结保留位如何防止慢消费者挤占结束事件。
