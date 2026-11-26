# B07｜双人共享战斗、协作 Boss 与权威结算

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/B07_双人协作Boss战与权威结算.md) · [游客版源码入口](README.md)

**阶段记录**　供学习多人玩法的组员追溯 B07。先看共享世界如何处理两名玩家的攻击，再看一次 Boss 击毁怎样产生队伍结果与个人得分。成绩入库在 B10 接入。 [源码入口 · MatchResult](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchResult.java) · [现行协议](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md)

**页内导读**　[交付内容与明确边界](#交付内容与明确边界) · [编码前核对与复用](#编码前核对与复用) · [伤害、击毁归属和难度](#伤害击毁归属和难度) · [性能与后续条件](#性能与后续条件) · [IDEA 中优先读的四个方法](#idea-中优先读的四个方法)

更新：2026-11-16（北京时间）。状态：`DONE_DRAFT`（[Draft PR #28](https://github.com/kun520c/aircraft-war-android/pull/28)，完整验收通过，未合并）。分支 `feature/b07-shared-coop-battle`，直接 base 为 [B06-D Draft #27](https://github.com/kun520c/aircraft-war-android/pull/27) / `02622ed659fda628c853c20e663bb1d02fa84107`。实现与测试提交为 `ccde81fe3ccce590b0382e00a4b133f8addbfb54`。文档提交 `11423ccb07766210c787c8d876418e19f1383ac2`；回填 PR 后最终 HEAD 以 PR 与证据目录 `final-git-receipt.json` 为准，避免提交内自引用。

本页是本阶段唯一源码学习与验收指南，不把 Draft 等同于 main 或 Android 已完成。

## 交付内容与明确边界

两个账号可以通过 HTTP 注册/登录和两条真实 WebSocket 建房、准备、开局、移动、自动射击、攻击同一个 Boss、获得个人分数、接收相同的权威结果并重新开局。普通/困难首个 Boss 被击败为胜利；双方死亡为失败；简单模式按逻辑时限正常结束。主动退出、断线、授权失效与服务故障沿用原安全中止。

本阶段只采用普通敌机、可射击的精英敌机和 Boss。多人五类道具、精锐/王牌、经验升级、火力强化、冻结/减速、GAME_EVENT 音画事件暂缓，`props=[]`。单机 CoreWorld 及其原规则没有改动。Android UI、真机、WSS、真实慢 socket、生产部署和持续负载未验收。B09 的运行中恢复、静默网络检测和正常 Refresh 续战，B10 的成绩库和在线榜仍未实现。

生产代码和测试主要由 Codex 完成。用户的独立阅读、修改、调试和面试解释能力保持 `NEEDS_LEARNING`；通过自动化不自动提高个人能力状态。

## 编码前核对与复用

原 `CoreWorld` 是单英雄世界；把两份 CoreWorld 的画面拼起来无法共享敌机 HP、子弹归属和击毁奖励。本次直接扩展已有 `SharedWorld`，没有创建第二套世界、线程池或生命周期管理器。

- 原样复用 `HeroAircraft` 的独立实体、HP、默认 30 威力直射；`Bullet.forward` 的移动/出界；`FlyingObject.crash` 的原命中盒；`MobEnemyFactory`、`EliteEnemyFactory`、`BossEnemyFactory`；`StraightShootStrategy`、`CircleShootStrategy`。
- `SharedBattleRules` 是一个数值适配类，读取原 EASY/MEDIUM/HARD 的 protected 参数钩子，不创建 CoreWorld，不绑定单机模板。复用 `EnemySpawnProfile` 和原周期/倍率；各局独占规则实例及 Random。
- 必须适配的部分：两个英雄共享一批目标；每发弹的 ownerPlayerId；稳定实体 ID；最后一击和个人 Boss 贡献；独立射击计数、DASH/冷却；整个合作目标的胜负。
- 最少新增生产类共 3 个：Core 的 `SharedBattleRules`、`SharedEntityView`，Server 的 `MatchResult`。其余均扩展现有类；追踪实体和玩家状态为 SharedWorld 的私有小类，不建通用实体框架。

主要源码：[SharedWorld](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java)、[SharedBattleRules](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/SharedBattleRules.java)、[原单机 CoreWorld](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java)。

## 一个 SharedWorld 如何保存战场

`players` 是按成员顺序的 LinkedHashMap，每名玩家有自己的 HeroAircraft、double 中心、射击计数、score、bossDamage、DASH 方向及计数。两个玩家互不友伤；任意玩家死亡只停止其移动及新射击，队友继续。死亡前已经发出的子弹仍保留原归属并可得分。

`enemies` 保存普通/精英；`boss` 是唯一单独引用，快照不重复放入 enemies；`bullets` 同时保存英雄弹和敌弹。私有 `TrackedEntity` 给实体附加局内编号、玩家归属和生成步。编号 1/2 属于两名玩家，此后只增不减。不同 matchId 可以复用数字，客户端使用 `(matchId, entityId)`。

Random 由本局 seed 创建，工厂和 Boss 只使用它，不共享可变随机状态。敌机数量沿用 4/5/7，子弹总量最多 512；超额丢弃新弹，现有弹不被替换。所有出界/命中/失效实体每步清理，子弹额外有 500 步寿命。Boss 死亡保留 HP=0 的终局值，但世界已停止，不能再射击或计分。

## 一步实际执行顺序

1. `RoomGameLoop.tickOnce` 取得原单房 CAS。没到 40ms、已停止或正在执行则不推进，不补算多个历史步。
2. 在 `connections → rooms` 短临界区复核原 RUNNING、两名玩家的固定 Binding、期限和连接资格；清理超时控制；从原 FIFO 最多检查 32 项，保留原始 seq、TTL、限频和容量语义。
3. MOVE 更新持续方向；DASH 在其 FIFO 位置捕获前序方向，回中时交给世界使用向上默认值。每玩家本步只保留首个 DASH 方向；重复动作不会增加位移。最终 MOVE 决定普通移动方向。
4. 释放共享 Monitor，在同一个 CAS 下调用 `SharedWorld.step(moves,dashes)`。先处理玩家冲刺/冷却和位置；冲刺步覆盖普通位移。
5. 按团队分数/逻辑步生成 Boss，按难度生成普通/精英；推进敌机和 Boss。到各自射击周期时，存活英雄和敌机调用旧 shoot 策略产生真实子弹，然后推进所有子弹。
6. `resolvePlayerBullets` 按子弹生成顺序处理玩家弹；目标按敌机生成顺序，最后 Boss。随后 `resolveEnemyBullets` 按成员顺序寻找第一个有效目标，最后做机身碰撞。
7. 清理无效敌机/子弹，判断 Boss 胜利、全部死亡、EASY 时限。Boss 击败与全部死亡同一步发生时，已完成的 Boss 目标优先。
8. `snapshot()` 复制所有不可变值，形成 TickResult，再释放 CAS。世界步骤不查 MySQL、不发送 WebSocket。
9. `RoomMatchService.step → RoomManager.completeStep` 同锁接纳快照并判断自然结束；有终局就复用 `endMatch`。任务取消在锁外，原消费者和 outbox 负责网络。

这里与单机模板的顺序不同：共享玩家先移动、敌机先推进后射击；玩家弹先于敌弹处理。原因是 FIFO 输入只积分一次、双方攻击使用同一移动后的场景，并明确同一步目标完成优先。该规则属于 B07 多人增量，不能宣称完整保留单机致命短路顺序，需 Android 组员审核。

## 伤害、击毁归属和难度

`hit` 只命中仍有效的目标，实际贡献为 `min(剩余HP,子弹威力)`；子弹随后失效。只有目标在这次伤害后变成无效，`awardKill` 才执行。下一颗弹再次遍历时会跳过该目标，因此同一步两人的最后一击不会重复计分。生成时成员顺序先房主后客人；同周期的新弹 ID 顺序相同，不按 UUID 排序。既有在途弹仍按其生成时间优先。

普通/精英奖励 10，Boss 奖励 100，不含升级奖励。Boss 个人累计贡献保存在 bossDamage，最终一击玩家保存在 bossKillerPlayerId。机身规则保留普通撞击致死、冲刺及冲刺后计数 >4 的窗口撞毁普通敌机得分；Boss 机身碰撞始终致死，但不会因撞击销毁整个 Boss。

- EASY：初始 HP=1200，敌机基础 HP=25、上限 4，生成/双方射击周期 28/24，不能生成 Boss；1500 步即 60 个逻辑秒存活结算。
- MEDIUM：HP=1000，普通/精英基础 HP=30，上限 5；英雄射击周期 20，敌方从 20 递减、最低 14，生成从 20 递减、最低 10；每 30 秒按旧倍率递进。团队 100 分或第 500 步生成 180 HP Boss。
- HARD：HP=800，普通/精英基础 HP=45/50，上限 7；生成周期从 12 递减至 6，英雄从 14 递增至 24，敌方从 14 递减至 8；每 30 秒增加敌机 HP/速度倍率。团队 120 分或第 500 步生成 250 HP Boss。

普通/困难只打首个 Boss，不引入多阶段 AI。旧 Boss 的横移、随机转向、20 发环射和伤害 4 均复用。20 秒出场兜底保证低分也有 Boss；不会用测试直接扣 Boss HP 制造胜利。普通机身撞击仍致死，玩家需要避让或利用 DASH，数值手感仍待 Android 实机验收。

## DASH 与精确坐标

旧 HeroAircraft.startDash/forward 保存整数原点，上冲后在无敌计数降至 4 时回原点。SharedWorld 不能让这段逻辑覆盖自己的 double 中心，因此只复用数值含义，在私有玩家状态里实现冲刺：6 步，每步沿捕获方向 25 单位；回中时向上。完整矩形被钳在场内，精确中心从不从整数投影重新积分，也不恢复旧位置。

第 6 步结束设置无敌计数 6；接下来每步先递减再碰撞，减到 0 当步可受伤并开始 125 步冷却。检查动作在递减之前，因此步首冷却=1 的请求不会在本步归零后补触发，下一步新动作才可开始。普通移动在冲刺结束后恢复，沿用本步最新且未超时的方向；持续 DASH 不刷新 MOVE 的 250ms 控制期限。

单步 `MOVE右 → DASH → MOVE左 → DASH` 的冲刺方向仍为右，只有一次 25 单位；6 步期间不被后续方向改写。死亡、正在冲刺、无敌或冷却状态都不会开启新冲刺。后端不信任客户端的技能计时或动画。

## 快照、网络与结算所有权

`SharedWorldView` 包含 matchId、difficulty、tick、玩家、敌机、所有子弹、Boss、自然结束原因及最终击毁者。每个 `SharedEntityView` 复制 ID/归属和不可变 EntityView；PlayerAircraftView 复制小数坐标、HP/有效状态、分数和技能计数。集合使用只读副本，不把实体引用交给网络线程。

`BattleNetworkDto.from` 显式映射协议，未直接序列化领域对象。SNAPSHOT 玩家新增 score/bossDamage/dashTicks/invincibleTicks/cooldownTicks/invincible；实体新增 kind、power 和 ownerPlayerId。字段全表与 JSON 见 [PROTOCOL](https://github.com/kun520c/aircraft-war-android/blob/4de13ade736888c506dd02159f7c08b39eaf9043/docs/PROTOCOL.md#下行消息)；七字段信封、原 seq、tick 和错误顺序保留。

`RoomMatch.settledWorld` 保存最后被生命周期接纳的值，即使内部快照 FIFO 已满也更新。`lastPublishedTick` 只记录实际排队的快照步，不能拿它代替结算步。`completeStep` 把接纳与自然结束放在同一个 RoomManager Monitor 内：

- 自然胜利先结束，之后主动退出/关闭不能覆盖结果或再次取消资源。
- 退出先结束，在途世界步可以返回，但整个迟到结果不被接纳；结束使用此前已接纳分数，不读仍在写的可变世界。
- 步计算/复制失败时，未接纳的部分变更不进入成绩；结果标记 ABORTED、无排名资格。

`endMatch` 在清 RUNNING 资源前生成一次不可变 `MatchResult`，包含 matchId、难度、reason/outcome、双方真实 score/bossDamage、finalTick、endedAt、leaderboardEligible 和 bossKillerPlayerId。无已完成步时初始分数确为 0。结果与 Ended 共用同一份值；随后沿既有停止、结束预留槽、FINISHED/CLOSED、索引回收和取消调度流程走完。

GAME_ENDED 的 results 是双方成绩。BOSS_DEFEATED/ALL_PLAYERS_DOWN/TIME_LIMIT 有业务资格，其余为 ABORTED；`ranked` 始终 false，因为 B07 没有 MySQL 成绩写入。B10 可在游戏循环外消费 MatchResult，但还必须实现同事务双人成绩、幂等、同键异内容拒绝和可靠提交，不得凭资格值宣布已上榜。

## 验证、失败记录与原始证据

在源码 `ccde81fe3ccce590b0382e00a4b133f8addbfb54` 上，按 Core → Server 顺序分别执行：

```sh
./gradlew clean test build --offline --no-daemon --console=plain
```

Core：**41 suites / 460 tests**；Server：**39 suites / 491 tests**。两次 BUILD SUCCESSFUL，失败/错误/跳过均为 0，XML suite 属性与实际 testcase 数一致。相对 B06-D 分别新增 21 和 7 项，旧安全/生命周期回归保留。Core 全部主类字节码 major 55；没有声称在 Java 11 JVM 或 Android ART 上实测。

实测环境：macOS 26.7.1 ARM64（以 `sw_vers` 为准）、Temurin 21.0.13、Gradle 8.14.3、Docker Desktop 4.96.3 / Engine 29.9.2，独立 Testcontainers MySQL 8.4.7。首次受限 shell 的 Docker socket 访问被拒，随后授权命令访问成功，完整测试没有跳过容器或使用用户数据库。

本轮完整构建中的真实网络摘要：MEDIUM 比对 157 个共同 tick，第 158 步胜利，双方 Boss 实际伤害合计 180、团队最终分数 150；HARD 比对 211 个共同 tick，第 212 步胜利，Boss 伤害 250、团队最终分数 150。各人贡献为正、两端结果一致由测试逐项断言；这些是局部缩时配置的测试结果，不是生产固定通关时间。

已完成的真实网络测试不调用内部 start/finish 来制造主链，不注入假伤害、分数或 Ended；只固定 seed、将 Boss 兜底缩为 60 步，EASY 测试时限缩为 80 步，HP/射击/命中/得分完全使用生产规则。

- `SharedBattleTest`：真实子弹双方归属、同一目标共同伤害与最后一击、Boss 贡献/胜利、机身与敌弹伤害、死者停火、双方失败、DASH 精度/边界/无敌/冷却、历史快照、ID 不复用及随机隔离。局部碰撞用例只用测试反射放入真实实体或策略产出的子弹；生产流程用例仅靠真实生成和操作通关，两类证据区分。
- `CoopBattleNetworkIntegrationTest`：HTTP 两账号 → 真 WS CREATE/JOIN/READY/START → 双方移动/射击 → 同 tick 全量 payload 比对 → 两人 Boss 贡献为正且总伤害等于 Boss 初始 HP → 同结果 → PING 屏障证明结果后无旧快照 → 同连接重开和旧 matchId 拒绝。另验证真实机身阵亡、双方失败、EASY 时限、主动退出。
- `CoopMatchLifecycleTest`：真实 Boss 击败步复制时挂门闩，让主动退出和自然结束分别获胜；确认同局 CAS、只一次 Ended/取消和双方索引释放。真实战斗推进到快照 FIFO 饱和，再击败 Boss，确认最终步/分数不会退回最后排队快照。
- B06 原输入、授权、真实关闭、双房隔离、队列、outbox 和迟到快照回归继续保留。旧“DASH 无效果/空战场/空结果”断言按新契约更新，移动停止测试只比较位置，不再要求动态战场的整个 payload 静止。

中间失败如实保留：首轮 Core 编译因旧快照构造用例未同步失败；首轮 Server DTO 多写括号导致编译失败，均已修正。自然通关/冷却/竞态夹具一开始把飞机停在会撞机的航线，失败/超时由真实阵亡导致；改为固定种子的可存活轨迹或按快照操作，没有降低碰撞伤害。两个旧压力测试默认战场不会结束，实际提前在第 222 步等位置阵亡；改为固定 EASY 轨迹后仍保留 265/301 步容量、顺序与结束断言。所有原始日志及保留下来的 XML 见本地证据目录；早期被覆盖的 XML 不冒充已保留。首轮失败发生于 base `02622ed` 上尚未提交的增量，没有对应独立提交 SHA；最终全量源码固定于上述 `ccde81f`。

证据目录：`~/Documents/University/实验课/软件构造实验/2026-11-16-B07-测试证据.qjImws/`。完整构建、环境、源码 SHA、真实网络摘要和 SHA-256 清单统一保存在此处；不提交构建产物、数据库、真实账号或凭据。

## 性能与后续条件

世界敌机有界、子弹有界，朴素碰撞上界约为 512 发弹乘以最多 8 个敌机/Boss，再检查两名玩家；没有给单颗实体加锁。共享临界区只做准入、值引用更新及最多两项成绩复制，碰撞/JSON/发送在锁外。40ms 是逻辑步配置，定延迟调度在慢机上会落后于墙钟，不能仅凭本机用例宣称持续 25 TPS 或 64 房容量。

B09 的正式设计与验收待办：正常 Refresh 轮换后当前对局安全继续；稳定 playerId、世界、matchId 和所属关系不丢失；旧 Token 必须失效；Logout/禁用/Refresh 重放撤销仍拒绝旧授权；测试换代与连接/世界步/结束并发。本阶段没有删除 Binding 校验、延长旧令牌或忽略撤销。B09 同时负责 RUNNING 恢复与静默断网。

B10 的前置是本页 MatchResult 及资格语义；先冻结成绩字段，再实现事务/幂等/在线榜和历史查询。Android 组员需审核上述字段、原因枚举、多人规则和 DASH 无回跳的行为，在双设备上比对 matchId/tick/Boss HP/结果；当前后端自动化不替代这项验收。

## IDEA 中优先读的四个方法

1. [SharedWorld.step](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java)：沿 `advancePlayer → spawnEnemiesAndBoss → shoot → resolvePlayerBullets/hit/awardKill` 解释共同战场和最后一击。先运行同敌机、最后一滴 Boss 测试。
2. [RoomGameLoop.tickOnce](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java)：在纸上画 FIFO 的 MOVE/DASH，说明方向捕获、一次位移、CAS 和释放 Monitor 的位置；运行 FIFO 与冷却边界用例。
3. [RoomManager.completeStep](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java)：继续读 `publishSnapshot → endMatch → MatchResult.from`，解释队满为什么仍能可靠结算，门闩处退出为什么不会接纳迟到胜利。
4. [BattleNetworkDto.from](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkDto.java)：反向读 `SharedWorld.snapshot`，解释为何网络不持有实体；再顺着 Dispatcher/原 outbox 找到 GAME_ENDED 清理积压的位置。

能独立修改一个规则、复现对应反例并解释这四段后，再更新个人学习记录；目前仍是 NEEDS_LEARNING。
