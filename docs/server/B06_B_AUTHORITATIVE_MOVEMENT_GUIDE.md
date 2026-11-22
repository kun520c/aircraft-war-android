# B06-B｜双玩家权威摇杆移动与安全停止

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](R2_单Token认证.md)。


> **历史阶段记录：** 本文反映 B06-B 交付时的实现范围、当时尚未开发项和原测试结果，不代表项目最新进度。当前请看[中文文档导航](../文档导航.md)和[长期进度表](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。B06-B/C/D、B07、B09 已在未合并 Draft 链交付后端能力；main 仍以 B06-A 与 G03 为边界。

截至 2026-11-15，状态为 `DONE_DRAFT`：[PR #23](https://github.com/kun520c/aircraft-war-android/pull/23) Open / Draft，head `ca0db13790b38617896d9a4e8b08ef8600f6f43d`，base main，尚未合并。下述历史测试证据与本轮核查见 [D01 收据](DOCUMENTATION_ALIGNMENT_20261115.md)。

2026-11-14。基线是远端 main `10fafc1a225640cb13aeb2120b543ec740f7479f`，已包含 G03-S1/S2 及 #15～#20。生产及测试提交为 [25e7a6e](https://github.com/kun520c/aircraft-war-android/commit/25e7a6e9888020610b0d166fa07c35c33a17bb4c)，分支 `feature/b06-b-authoritative-movement`。范围是内部世界、输入步进与安全停止，网络入口继续按[现行协议](../PROTOCOL.md)处理。

> R1 已取消下文的 250 ms 时限与断线停车。对照现行实现请读[方向归属](../ARCHITECTURE.md#r1-movement)。

## Before / After 源码

**输入执行权。** B05 在锁内筛选 FIFO、提交步号，再由 `finally` 释放 CAS。继续使用旧结果在外部推进会让下一次 tick 与世界修改重叠。[Before 固定源码](https://github.com/kun520c/aircraft-war-android/blob/10fafc1a225640cb13aeb2120b543ec740f7479f/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java)

```java
tick++;
lastTickNanos = now;
return new TickResult(Status.ADVANCED, tick, List.copyOf(consumed), discarded, delay);
```

B06-B 在 `ConnectionRegistry → RoomManager` 内完成批次和持续方向的复核，复制最多两项有效控制后释放共享锁。在同一次 CAS 持有期间按成员顺序推进，复制快照并发布步号。[After 固定源码](https://github.com/kun520c/aircraft-war-android/blob/25e7a6e9888020610b0d166fa07c35c33a17bb4c/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java)

```java
for (UUID playerId : playerIds) {
    Control control = stepControls.get(playerId);
    if (control != null) {
        world.movePlayer(playerId, control.direction());
    }
}
SharedWorldView snapshot = world.snapshot();
tick++;
return new TickResult(Status.ADVANCED, tick, List.copyOf(consumed), discarded, delay, snapshot);
```

**位置与快照。** B06-A 的 `PlayerAircraft.view()` 仅复制实体的整数状态。[Before 固定源码](https://github.com/kun520c/aircraft-war-android/blob/10fafc1a225640cb13aeb2120b543ec740f7479f/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java)

```java
return new PlayerAircraftView(playerId, entityId, EntityView.of(hero));
```

B06-B 用双精度保存共享世界权威中心，只在兼容实体视图使用场内整数投影。飞机逻辑尺寸为 100 × 83，中心允许范围为 X [50,462]、Y [41.5,726.5]。横纵轴独立钳制，撞边后可以立刻反向，也能沿边移动。[After 固定源码](https://github.com/kun520c/aircraft-war-android/blob/25e7a6e9888020610b0d166fa07c35c33a17bb4c/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java)

```java
player.x = clamp(player.x + direction.getX() * DISTANCE_PER_STEP, halfWidth, LogicField.WIDTH - halfWidth);
player.y = clamp(player.y + direction.getY() * DISTANCE_PER_STEP, halfHeight, LogicField.HEIGHT - halfHeight);
player.hero.setLocation(projectCenter(player.x, halfWidth, LogicField.WIDTH),
        projectCenter(player.y, halfHeight, LogicField.HEIGHT));
```

**授权代际。** G03 的登记只保存连接，消费时也只校验连接和成员。当前握手将复核过的 Access/Session 最早截止时间和连接一起登记。排队输入和已采纳方向持有该登记对象，提交、消费及方向延续都核对对象身份、截止时间、连接与成员。传输关闭前进入 Handler 的 closing 路径即撤销战斗授权；内部 RUNNING 断线回调撤销成员的控制资格并保留原成员挂载与生命周期。结束清空队列、准入和方向。[Before 固定源码](https://github.com/kun520c/aircraft-war-android/blob/10fafc1a225640cb13aeb2120b543ec740f7479f/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionRegistry.java) · [After 固定源码](https://github.com/kun520c/aircraft-war-android/blob/25e7a6e9888020610b0d166fa07c35c33a17bb4c/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionRegistry.java)

```java
return binding != null && binding.session() == session && binding.accessDeadline() != null
        && now.isBefore(binding.accessDeadline()) ? binding : null;
```

登录替换、Refresh 轮换、退出、重放撤销和应用内禁用在现有 G03 玩家协调锁下，注册 `beforeCommit` 回调并撤销内存战斗授权。已批准的步允许完成。先撤销资格再提交 SQL 消除了“SQL 已提交，游戏仍可采纳旧绑定”的窗口；若之后提交失败或结果不明，战斗仍要求重新验证并握手。WAITING 命令仍按 G03 复核真实数据库。本路径没有新增 SQL，也不持 Registry 锁等待提交或网络。直接 SQL、其它 JVM 及数据库故障由后续低频校验策略处理，当前内存授权本身只能在登记的最早截止时间前使用。[AuthTransactions 固定差异](https://github.com/kun520c/aircraft-war-android/commit/25e7a6e9888020610b0d166fa07c35c33a17bb4c)

## 输入与控制的不同职责

`inputs` 是每房间最多 128 条的 FIFO 队列，`tickOnce()` 每步最多取出并检查 32 条；其 `TickResult.inputs()` 是本步成功消费的不可变输入列表，含 MOVE 和 DASH，仅供诊断，不能再逐条执行。`controls` 是按玩家保存的当前有效方向及其 Binding/入队时间；每条有效 MOVE 按 FIFO 更新或清除它，同一步最后一条有效 MOVE 决定本步普通位移。队列为空时，有效控制仍可持续到入队后 250 ms，未消费输入的通用 TTL 则是 1000 ms。DASH 当前只被消费和返回，不产生世界动作。

`tickOnce()` 在 `connections → rooms` 短临界区复核、复制方向，再在同一次 CAS 执行权内于锁外移动并复制不可变快照，`finally` 释放执行权。Binding 是连接登记对象及其截止时间的代际；到期、换代或成员失效影响下一次准入，已批准的步可完成，后续发布仍须由 B06-C 按 room/match/loop 复核。详见 [V-002](ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#v002-g03)。

## 本轮取舍

- 径向死区 0.1，外部单位化。采用 240 逻辑单位/秒，40 ms 步进每步 9.6 单位。速度是当前服务端取值，50 ms 持杆刷新只是未来调参起点。Android 手感待联调。
- 1000 ms 通用队列 TTL 与 250 ms MOVE 控制期限使用各自的比较。MOVE 从成功入队起算，排队 249 ms 后采纳也只剩 1 ms 控制有效期。控制超期前采纳的方向继续到截止点；到期、回中或资格失效后需要有效新 MOVE。等待或调度延迟不会补算多个 40 ms 步。
- 每步检查最多 32 条 FIFO，方向与 DASH 都保留顺序。只把最后有效 MOVE 作为该步的普通方向，回中能覆盖先前有效方向。中间方向不产生子步轨迹，DASH 不执行。未来 DASH 应在动作出现位置读取前序方向，以步首权威坐标为起点，明确冲刺与普通积分的优先级、碰撞与冷却，再接入世界。
- 精确中心独占积分，整数投影供 B06-A 的实体视图兼容。后续多人碰撞、弹道和冲刺必须以受同房执行权控制的共享位置规则为准，不能直接用实体的整数投影反向覆盖权威中心。

## B06-C 执行权交接

以下三项是 B06-B 交付时的设计门禁。

1. **初始化与登记。** 在共享锁外准备私有 `SharedWorld` 候选和对应 loop，保持成员顺序。B06-C 需要复核同一 WAITING 房间、房主、两名成员/连接/准备/难度、当前授权代际与截止时间，单次提交 world/loop/matchId/RUNNING。对已校验候选要比较最终成员和授权代际，避免初始化期间凭据或参与者换代。保留 G03 的低频数据库授权和锁序。失败或竞争失败在锁外回收候选。当前 `commitStart → openLoop` 仅用于夹具；不能用作生产开局的两段式发布。
2. **运行与结束。** 成功交接后只有 loop 可以读取或修改可变 world。共享调度只调用该房间的 `tickOnce()`。`TickResult.snapshot()` 与返回步号来自同一次受保护的执行，`inputs()` 供诊断，严禁重放。FINISHED 和断线可在已提交步计算期间发生；B06-C 必须在发布结果前按当前 room/match/loop 再验，屏蔽已结束或已被替换的循环结果。B06-C 还需提供调度注册失败、世界异常、活动任务回收与停止闭环。
3. **授权与快照。** 两名参与者获可信准入后才可接受高频网络输入，使用登记对象和房间成员绑定；定时复核或外部撤销的容忍窗口需独立验收。RUNNING 恢复需新成员绑定、清理旧代际并等待新方向。快照序列化和发送在执行权与共享锁外处理，并保证结束顺序及慢连接隔离。

后续 B06-C 已移除两段式开局，接入双方共同授权、候选版本、共享调度和同锁结果接纳。任一原 Binding 丧失资格时，新输入拒绝，下一次步准入终止本局并回收资源。回中和 250 ms 超时仍只影响普通移动方向。原失效控制用例继续验证失效后位置不会推进，并增加终止、取消和索引释放断言。见 [B06-C 源码与证据](B06_C_MATCH_LIFECYCLE_GUIDE.md)。

三种战斗请求继续返回 INVALID_INPUT。B06-D 接网络结果与主动退出等最小关闭，完整 RUNNING 恢复留给 B09。协作 Boss、伤害归属、完整冲刺和结算仍待战斗阶段。
