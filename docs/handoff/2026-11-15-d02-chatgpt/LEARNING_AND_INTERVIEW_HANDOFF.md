# 源码学习与实习面试交接

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](../../server/R2_单Token认证.md)。


> **历史快照（2026-11-15）：** 本文保留当时进度、下一步和测试证据；其中 B06-C/D、B07/B09 的计划描述不代表今天仍未实现。最新状态请看[中文文档导航](../../文档导航.md)和[长期进度表](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。

维护入口：[交接总入口](HANDOFF_INDEX.md) · [工程档案 V-016 / R-006](../../server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#chapter-6) · [G03 P-019](../../server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03-s1) · [B06-B 指南](../../server/B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。本页记学习事实，不代替本人独立能力验收；学习状态以后以 V-016 和对应 H/R 原条目持续更新。

## 用户希望如何学

先解释原理和问题，再到真实 Java 方法逐行讲；每次只聚焦一个核心知识点，结合具体时间线、反例、边界和可运行验证。让用户先尝试解释，不清楚就继续拆解；发现错误直说并给依据，不为了附和肯定错误结论。完成开发后及时推进当阶段学习，记录已经讲过、口述反馈及待练内容；不要把一口气抛出的全套知识当成已掌握。兼顾实习面试，训练“背景/触发 → 不变量 → 实现 → 证据 → 边界”的表达。

## 目前已完成与未完成

- **B05**：主要生产方法已第一轮讲解，部分场景口头复核；用户主动询问共享 Monitor 竞争和输入语义。独立编码、调试、修改仍未验收。见 H-012/H-013、V-016。
- **G03**：已做多轮分项问答，涉及 `ReentrantLock` 可重入与分段、`ThreadLocal` 拒绝嵌套、`TransactionTemplate` 真正提交时点、Access hash 与 refresh/logout/revoked_at、在线授权和 TOCTOU、`CountDownLatch` 红绿并发测试。综合口述曾获得反馈并修正；没有证据证明用户已独立编码、调试或修改完成该机制。
- **B06-B**：已完成向量/归一化、固定步和速度、FIFO 与持续方向、CAS/finally、快照及防御性复制、double 中心和 clamp、两个超时、Binding 代际等分项问答。最终完整项目口述尚未进行；独立编码/调试/修改尚未验收。
- 用户曾指出目标坐标不符合 Android 360° 摇杆，推动方向模型评审；也质疑同一步末条 MOVE 覆盖中间转向是否损失精度。当前暂接受每步一次位移、无中间路径段，未来碰撞和 DASH 阶段必须复评并用数据/测试佐证。

生产代码和自动化测试**主要由 Codex 完成**；用户参与问题提出、方案讨论和分项学习。不将项目代码、测试、红绿证据写成用户独立手写或生产事故处理；R-006 是可追溯候选表述，最终简历随真实贡献与本人能力更新。

## G03 面试案例一：握手认证不等于持续授权

触发例：握手成功，旧连接保留身份；之后 HTTP logout 或 refresh 提交，旧 WS 仍然存在，若只看缓存身份就可能执行 READY。即便操作前先查库，如果查完后 logout 提交、再改房间，也存在 TOCTOU。正常说法是项目内**发现并构造验证的安全缺口**，不是线上事故。

方案：受协调的同一玩家认证变更与 WAITING 受保护操作共用玩家段锁，低频操作按 Access hash 查询账号、会话、撤销、版本、期限，再在连接/房间短临界区最终准入；refresh 可能保留 sessionId/version，必须用 hash 识别旧 Access。失效或查库故障拒绝，按现有 WAITING 规则离线/清 ready。区分握手、在线授权、物理连接关闭和主动通知。

证据：S1 红灯 10 项中 9 项安全断言失败、修复后专项 21 项；S2 到期专项和集成回归见 P-019/V-002。边界：单 JVM 协调入口；空闲连接/PING 无主动复查，直接 SQL/其他进程不受该锁排序，Android 和多实例未验收。继续教学：一次只讲 TOCTOU 时间线，再逐行读 `withActiveAccess` 与 Handler 最终准入；让用户画两个线程并解释“查询和提交中间夹了什么”。

## G03 面试案例二：玩家锁必须覆盖事务真实提交

触发例：在 `@Transactional` 方法体内 `lock → 写库 → unlock → return`，Spring 代理可能在方法返回后才 commit；另一线程能在解锁后、数据库提交前进入并按旧状态修改内存。仅将检查写成 AOP 前置也不能自动解决整个执行期及提交边界。

当前做法：`coordinator.forPlayer(..., () -> transaction.execute(...))`，取得 256 段公平锁后进入 `TransactionTemplate`，直到提交/回滚及清理完成才解锁；拒绝外层事务和嵌套玩家边界。单段上的不同玩家可能额外等待，这是可见代价。G03 用真实 MySQL 与受控 latch 交错作证；不把一次确定回滚外推到所有提交结果不明。

继续教学：先画代理事务“方法体返回 → 提交”的时间线，再逐行读固定 [PlayerAuthorizationCoordinator](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/PlayerAuthorizationCoordinator.java) 和 [AuthTransactions](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java)，再做可控交错小实验；让用户解释 ambient transaction 为何破坏保证。

## B06-B 需要保持的知识链

1. `inputs` 是有限 FIFO 的待处理操作/已消费诊断；`controls` 是每玩家已采纳且持续生效的方向与 Binding。每步最多处理 32，最终有效 MOVE 决定本步普通位移；DASH 只保序出队，不实际冲刺。
2. `JoystickDirection` 做有限值、范围、径向死区与单位化；世界按 40 ms、240 单位/秒计算 9.6 逻辑单位，double 权威中心按飞机完整矩形钳制。客户端表达意图，服务器决定坐标；单机旧鼠标坐标语义另存。
3. CAS 是每房单次执行权，`finally` 释放；输入/方向在 `connections → rooms` 复核并复制，世界推进与不可变快照复制在同一 CAS 内、共享锁外，不能把 `TickResult.inputs()` 重放或释放 CAS 后补复制可变世界。
4. 已认证连接的 Binding 对象是代际：应用内认证变更 `beforeCommit` 先撤销内存资格；入队、消费、已采纳控制均复核，换代/到期/断线使旧方向在下一准入停止。已准入步可完成，失败或提交不明确时保守失效并重新握手。
5. **队列 TTL 1000 ms** 判断未消费消息年龄；**MOVE 控制时限 250 ms** 从成功入队起约束方向，即使消息只在 249 ms 才消费也只剩约 1 ms。回中也会清除方向；PING 和 DASH 不刷新它。

下一轮先做 B06-B 最终完整口述，再每次挑一项读真实方法，安排用户在不依赖生成代码下独立写最小队列/控制例子、受控 CAS 竞争及超时边界测试；让用户自行调试一个注入错误、解释反例并保存命令和输出。只有这些有真实记录后才能更新 V-016/R-006 的个人能力状态。B06-C 完成后同样先讲原子发布及在途快照/结束竞态，再进入源码，不提前宣称本人独立实现。
