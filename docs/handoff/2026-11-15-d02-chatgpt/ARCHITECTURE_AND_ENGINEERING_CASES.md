# 架构与工程案例交接

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](../../server/R2_单Token认证.md)。


> **历史快照（2026-11-15）：** 本文保留当时进度、下一步和测试证据；其中 B06-C/D、B07/B09 的计划描述不代表今天仍未实现。最新状态请看[中文文档导航](../../文档导航.md)和[长期进度表](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。

维护入口：[交接总入口](HANDOFF_INDEX.md) · [工程档案 H/P/D/R/V](../../server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md) · [开发进度](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。以下引用固定源码提交；涉及 B06-B 的 `25e7a6e...` 是 #23 Draft，不属于当前 main。P 条目是开发/审查发现及构造测试，**没有证据表明发生过线上事故**。

## G03｜认证状态与 JVM 房间状态协调

**Before**：旧实现用握手时缓存身份与当前连接判断房间命令。握手之后 logout、新登录、refresh、到期或禁用，旧 WebSocket 仍可能修改 WAITING；先查库再独立拿房间锁也存在查完之后、提交房间之前的 TOCTOU。[修复前固定 Handler](https://github.com/kun520c/aircraft-war-android/blob/10a2afffaddb68e39ba0b354fefeed719af8580c/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java)。

**After**：单 JVM 为玩家哈希分配 256 段公平 `ReentrantLock`。login、refresh、logout、应用内 disable 在该锁内执行 `TransactionTemplate`；锁直到 `execute` 完成实际 commit/rollback 和清理才释放。低频连接登记及 CREATE/JOIN/READY/LEAVE/RESUME 在同一玩家协调边界内先完成授权查询，再进入 `ConnectionRegistry → RoomManager` 临界区最终准入与修改。无外层事务及嵌套玩家边界；DB 访问不放在 registry/room Monitor 中，网络发送/关闭放在业务锁外。[锁](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/PlayerAuthorizationCoordinator.java) · [事务和查询](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java) · [最终源码集成](https://github.com/kun520c/aircraft-war-android/blob/10fafc1a225640cb13aeb2120b543ec740f7479f/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java)。

为何不能在 `@Transactional` 方法体里简单加锁：代理事务常在方法返回后提交；若方法体先解锁，另一线程可在实际提交前通过授权并修改内存。`TransactionTemplate` 把真实提交/回滚包进玩家锁；拒绝 ambient transaction 是为了避免执行加入外层事务后提前释放锁。事务中的异常、确认不明也不能简单推断数据库一定回滚。

`AuthenticatedPlayer` 仅保存防御性复制的 Access SHA-256 hash，不在 JSON/toString 暴露。受保护操作按该 hash 查询当前启用账号、会话、版本、撤销状态与期限；普通 refresh 可能保持 sessionId/authVersion 不变，旧 Access hash 仍必须失效。最终临界区在 cleanup/等待锁之后再次判断 `now >= deadline`；已准入短操作允许完成。只在锁外先查询而不协调认证提交，仍会留 TOCTOU。

**红绿证据**：G03-S1 固定红灯 [`10a2afff...`](https://github.com/kun520c/aircraft-war-android/commit/10a2afffaddb68e39ba0b354fefeed719af8580c) 的专项 10 项中 9 项安全断言失败、1 项原连接语义通过；修复 [`73bcf044...`](https://github.com/kun520c/aircraft-war-android/commit/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946) 后专项 21 项及 server 293 项通过。G03-S2 另有到期准入 6 项红灯、7 项绿灯及逐层集成最终 server 376 / Core 425。固定的 23 段真实 Before/After、事务交错和失败证据见 [P-019 S1/S2](../../server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03-s1)，决策与剩余项为 H-015、D-013、V-002；[G03 集成收据](../../server/GIT_INTEGRATION_TRACKER.md#g03-s2-integration)。CountDownLatch 控制顺序，真实 MySQL 提交前物理断连测试不代表所有提交不明故障均已证明。

**安全范围**：受协调应用入口、单 JVM；数据库失败安全拒绝。直接 SQL 和其他 JVM 不参与 Java 锁；查询成功后的外部故障无法瞬时感知；无空闲连接扫描/主动撤销推送，PING 不是授权检查。不能把大厅保证扩展成多实例、真实网络战斗或 Android 已验收。

## B04｜房间锁与状态机

`RoomManager` Monitor 同时保护 rooms、playerRooms、房间成员、phase 及复合校验；`GameRoom` 不另起一把业务锁。连接归属外层按 `connections → rooms`，已授权的低频路径在其外还有玩家段锁；不得反向拿锁或在共享 Monitor 内做 DB/网络 I/O。内部状态规则为 WAITING → RUNNING → FINISHED → CLOSED，WAITING 可直接 CLOSED。内部规则及 WAITING 关闭已验证，真实开局、RUNNING 断线和结果清理未接生产。[固定 RoomManager](https://github.com/kun520c/aircraft-war-android/blob/10fafc1a225640cb13aeb2120b543ec740f7479f/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java) · [B04 指南](../../server/B04_ROOM_STATE_MACHINE_GUIDE.md) · H-008、P-014、D-006/D-009。

## B05｜有界 FIFO 与固定逻辑步

每房间 `ArrayBlockingQueue` 容量 128，`offer` 满时拒绝最新项；每步最多检查 32，单连接固定秒窗口最多 100 次，通用队列 TTL 1000 ms。提交和消费均验证对局、成员、连接及资格；过期项也占本步检查预算。`AtomicBoolean` CAS 保证同房不重入，晚到只走一个 40 ms 步而不追帧。`offer` 不等待空位并不代表整个 `submit` 无锁或完全无阻塞；128/32/100 是配置，不是压测容量。B05 的 `inputs` 是队列或已消费输入诊断结果，不等于持续方向。[固定 B05 代码](https://github.com/kun520c/aircraft-war-android/blob/f20d24fe959d11066127c07c5af8441a6bb55558/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java)；另见 [B05 指南](../../server/B05_ROOM_LOOP_GUIDE.md)及 H-012/H-013、P-024/P-025、D-011、V-017 的固定链接为准。

## B06-A｜世界所有权和快照

[SharedWorld（B06-A 固定提交）](https://github.com/kun520c/aircraft-war-android/blob/f60cc689fb9d5d87b3914722b9a570e0988806bf/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java) 校验 matchId、两个不同 UUID、正数 HP、出生完整矩形后创建一个世界、两架独立私有飞机，按成员顺序指定本局 entityId 1/2。通过组合复用实体，不修改单英雄 `CoreWorld` 语义；初始 HP 是服务端明确参数，不意味着多人难度规则已安装。视图深拷贝且不可变，但复制过程本身必须与世界修改串行；不可变快照不自动提供线程安全或原子开局。`applyDamage` 不等于网络命中处理。见 [B06-A 指南](../../server/B06_A_SHARED_WORLD_GUIDE.md)、H-014、D-012、V-003。

## B06-B｜持续方向、CAS 与安全停止（Draft）

[JoystickDirection](https://github.com/kun520c/aircraft-war-android/blob/25e7a6e9888020610b0d166fa07c35c33a17bb4c/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/JoystickDirection.java) 拒绝非有限或分量越界；`hypot ≤ 0.1` 回中，其余方向归一化；[SharedWorld.movePlayer](https://github.com/kun520c/aircraft-war-android/blob/25e7a6e9888020610b0d166fa07c35c33a17bb4c/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java) 以 240 单位/秒、40 ms 步长计算每步 9.6 单位，用 double 积分权威中心并按整机矩形钳制；整数实体中心只是兼容投影。

[RoomGameLoop.tickOnce](https://github.com/kun520c/aircraft-war-android/blob/25e7a6e9888020610b0d166fa07c35c33a17bb4c/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java) 在同一 CAS 执行权内，短持 `connections → rooms` 复核输入与 `controls`、复制方向，再锁外移动并复制不可变快照、递增步号，最后 `finally` 释放 CAS。每人每步最后一条有效 MOVE 决定普通位移，`inputs()` 仅是不可变诊断记录，严禁重放；DASH 仅按 FIFO 消费，尚无世界效果。空队列仍可使用有效方向；250 ms 从 MOVE 成功入队起算，与 1000 ms 通用队列 TTL 不同。到期、回中、换连接或授权失效会在下一准入清除旧方向。

**与 G03 的衔接**：重新认证的连接登记返回绑定当前 session 与最早授权期限的 `Binding` 对象；入队项和已采纳方向保存该对象并按对象身份比较，防止旧代际复活。应用内登录、刷新、退出、重放撤销、禁用在事务 `beforeCommit` 撤销内存战斗资格；若随后提交失败或结果不明，保守失效，需要新握手。已批准步允许完成，尚需 B06-C 对最终结果发布做对局身份栅栏；40 ms 内部循环只查内存，WAITING 的 G03 查库不能移除。[ConnectionRegistry](https://github.com/kun520c/aircraft-war-android/blob/25e7a6e9888020610b0d166fa07c35c33a17bb4c/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionRegistry.java) · [完整 Before/After](../../server/B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md) · H-012～H-015、D-011/D-013、V-002/V-017。

用户曾质疑末条 MOVE 覆盖中间转向对轨迹的影响：当前接受固定步只有一次普通位移，**没有中间路径段**；发生碰撞及设计 DASH FIFO 位置时必须复评，不能声称已验证那类精度。设备手感、慢连接、外部撤销、多实例和持续调度仍待验证。未来 DASH、碰撞、快照发送应按 [B06-C/D 交接](DEVELOPMENT_ROADMAP_AND_B06C.md)重新审查所有权与顺序。
