# Core 迁移与源码指南

从当前检出的 Core 跟踪一局游戏。单机 Core 以 Java 11 为编译目标。[模块架构](项目架构与模块边界.md) · [迁移证据](历史记录与验收索引.md)

## 原包、桌面快照和当前源码

上学期提交的 `AircraftWar-base1.3.zip` 包含桌面工程、实验报告及运行数据，有 50 个 Java 源文件。包内 `Game.action()` 创建 `java.util.TimerTask`，在 `run()` 中计算一帧。`GameObserver` 通知声音，`Game.applyPropEffect` 负责道具效果，`generateProp` 分支选择道具工厂。可从 `src/edu/hitsz/application/Game.java` 直接核对。课程原包由团队在本地保存。

仓库 `legacy-desktop/` 是整理后的桌面基线，有 54 个 Java 源文件。它把一帧抽为 `Game.step()`，使用 Swing Timer，增加 `PropSimpleFactory`、`PropObserver` 及两份回归测试。两个目录中 50 个同名 Java 文件按统一换行比较有 27 个相同。下表的桌面链接均指这个可复算快照。当前游戏实际执行 `game-core/` 的代码，Gradle 复合构建将它接入 Android 与服务端。[桌面源码](../legacy-desktop/src/edu/hitsz) · [Core 源码](../game-core/src/main/java/edu/hitsz/aircraftwar/core)

## 桌面快照的代码迁到哪里

中期检查可以用同一次“拖动 → 子弹命中 → 结算”解释下表。左列是仓库中整理后的桌面快照，右列是 Android 和服务端实际引用的纯 Java 工程。Android 操作示例在[单机接入指南](Android开发与接入指南.md#单机世界与输入)。

| Windows 源码 | 现行入口、保留和替换的原因 |
| --- | --- |
| [Game / EasyGame、MediumGame、HardGame](../legacy-desktop/src/edu/hitsz/application) | 桌面 `Game.action` 启动 Swing Timer，回调 `step` 串起生成、射击、移动、碰撞、清理和终局。现在由 [CoreWorld](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java) 持有一局状态并在 `step()` 中直接沿用熟悉的 Action 流程（不再经过额外跨包桥接层）；三档难度通过 [AbstractDifficultyRules](../game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java) 的 `final apply / install / refresh` 模板方法安装并动态刷新参数，单机与双人共享战场共用同一套三档数值，普通和困难的双方射击周期按课程原页校正。 |
| [AbstractFlyingObject](../legacy-desktop/src/edu/hitsz/basic/AbstractFlyingObject.java)、[HeroAircraft](../legacy-desktop/src/edu/hitsz/aircraft/HeroAircraft.java) | 几何判定、HP、经验、弹道、冲刺沿用玩法。[EntityKind](../game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/EntityKind.java) 给出逻辑尺寸，计算碰撞无需加载桌面图片。英雄从桌面全局单例改成单机每局一个、联机每席一个，避免第二局或另一名玩家重置前者。 |
| [实体工厂](../legacy-desktop/src/edu/hitsz/factory)、[射击策略](../legacy-desktop/src/edu/hitsz/strategy)、[道具观察者](../legacy-desktop/src/edu/hitsz/observer/PropObserver.java) | 继续用工厂方法创建敌机、简单工厂创建道具，策略决定直射、散射、环射。炸弹与冰冻通知本次登记的敌机和敌弹，Boss 免疫这两种道具。可从下文各模式的源码和行为测试逐一追踪。 |
| [HeroController](../legacy-desktop/src/edu/hitsz/application/HeroController.java)、[ImageManager](../legacy-desktop/src/edu/hitsz/application/ImageManager.java)、[SoundEffectObserver](../legacy-desktop/src/edu/hitsz/observer/SoundEffectObserver.java) | 鼠标、Swing 绘图和 Java Sound 留在桌面。Android 层负责触点坐标反变换、SurfaceView + Canvas 和音频资源。Core 每步交出不可变实体、HUD 和带局内序号的事件，设备可以重画同一帧而不重复播放音效。 |
| [ScoreDao / ScoreDaoImpl](../legacy-desktop/src/edu/hitsz/dao) | 复用 DAO 分工与成绩字段，文本实现留作原版基线。Android 组员用 SQLite 完成本地榜，后端用 [ScoreMapper](../game-server/src/main/resources/mapper/score/ScoreMapper.xml) 读写在线榜和历史。单机世界只交出最终分数，由客户端记录 UTC 时间、难度和稳定对局键。 |

### 原版 `Game.java` 与现行 `CoreWorld.java` 方法对照

| 上学期 `Game.java` 方法 | 现行 `CoreWorld.java` / `AbstractDifficultyRules.java` 对应方法 | 说明 |
| --- | --- | --- |
| `Game.action()` + `step()` | `CoreWorld.step()` | 取消内置定时器，改为由 Android 游戏线程或 JUnit 每 40 ms 主动推进一帧并返回 `WorldView` |
| `EasyGame / MediumGame / HardGame` 覆写钩子 | `AbstractDifficultyRules`（`final apply / install / refresh`）+ `Easy/Medium/HardDifficultyRules` | 保留模板方法，同时可供单机 `CoreWorld` 和联机 `SharedBattleRules` 共用 |
| `spawnBoss()` / `spawnEnemy()` | `CoreWorld.spawnBoss()` / `CoreWorld.spawnEnemy()` | 沿用抽样顺序与工厂创建，使用 `EntityKind` 逻辑宽度与本局 `Random` |
| `shootAction()` | `CoreWorld.shootAction()` | 先判英雄射击再判有效未冻结敌机射击；拆开英雄与敌机周期计数 |
| `bulletsMoveAction()` / `aircraftsMoveAction()` | `CoreWorld.bulletsMoveAction()` / `CoreWorld.aircraftsMoveAction()` | 新弹当步移动一次，再推进英雄、敌机与掉落道具 |
| `crashCheckAction()` | `CoreWorld.crashCheckAction()`（调用 `resolveEnemyBulletHits` → `resolveHeroBulletHits` → `resolveAircraftCollisions` → `collectOverlappingProps`） | 保持致命敌弹与致命机身碰撞的当步短路，防止死亡同帧得分或回血 |
| `applyPropEffect()` / `handleBossDefeat()` | `CoreWorld.applyPropEffect()` / `CoreWorld.handleBossDefeat()` | 炸弹/冰冻注册 `PropObserver` 同步通知；火力强化改用 `expireFireIfDue()` 单调时钟 |
| `postProcessAction()` / `checkResultAction()` | `CoreWorld.postProcessAction()` / `CoreWorld.checkResultAction()` | 清理失效对象并同步 `activeBoss`；血量 ≤ 0 标记终局并发 `GAME_OVER` |

## 从选难度跟到第一张快照

1. 新建 `CoreWorld(seed)`，将菜单的 `Difficulty` 交给 `world.useDifficulty(AbstractDifficultyRules.create(selected))`。在 `CoreWorld.useDifficulty` 和 `AbstractDifficultyRules.install` 打断点。开局先读英雄 HP、生成配置、Boss 准入与掉率，再读本步的周期与倍率。全部校验成功后一次性写入世界，规则记录所属世界。首次调用 `rules.apply(world)` 也会到达这个入口。每局创建新规则，同一个实例只能绑定一个世界。[CoreWorld](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java) · [难度模板](../game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java)
2. 单步进入 `CoreWorld.step()`。暂停或终局时直接复制快照并返回空事件。活动帧先递增 `elapsedTicks`，若已绑定难度则调用 `difficulty.refresh(this)` 刷新动态周期和倍率（普通档在第 750 步从英雄/敌机 20/20 变为 21/19；刷新保留已损失 HP 和已累计射击计数，刷新抛异常时撤回本步 tick）。
3. 随后在同一方法内按上学期熟悉的顺序依次执行：`expireFireIfDue()` → `spawnBoss(events)` → `spawnEnemy()` → `shootAction()` → `bulletsMoveAction()` → `aircraftsMoveAction()` → `crashCheckAction(events)` → `postProcessAction()` → `checkResultAction(events)` → `snapshot(events)`。致命敌弹会跳过英雄弹结算、机身碰撞和拾取，致命机身碰撞会跳过拾取，两条路径均保留清理、终局判断与快照复制。单机击败 Boss 后还能再召唤，多人胜利由 `SharedWorld` 单独结算。[实际帧与短路测试](../game-core/src/test/java/edu/hitsz/aircraftwar/core/world/GameFlowIntegrationTest.java)

Android 页面创建并安装难度后，通过 `moveHero/startDash` 输入、`setPaused` 暂停或恢复、`step/view` 读取帧。`add* / place* / setHeroHitPoints` 提供测试布景，数值钩子供难度模板安装，客户端无需逐个配置。WorldView 的列表按步复制，单机没有实体 ID。事件由 `step()` 返回，`view()` 只取状态。与原版相比，敌弹命中英雄也生成 BULLET_HIT，致命命中先交付命中再交付 GAME_OVER。PROP_COLLECTED 附带具体道具类型以选择音效。手工构造期望事件做值比较时，使用 `WorldEvent.propCollected(id, tick, kind)`。[事件与拾取类型](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldEvent.java)

普通 SOLO 和 COOP 都从 `MediumDifficultyRules` 取值。静止单机英雄在第 740 步发射，第 749、750、760 步分别累计 9、10、20，第 761 步发射一轮并在当步由 y=683 移至 678。共享战场两席各自计数。共享测试用场外静止敌机占满生成名额，在第 500 步观察默认 Boss 出场，再错开两席的射击资格，观察到 A 在第 740、761 步发射，B 在第 751 步发射。这是直接推进 `SharedWorld.step` 的领域测试。真实双 WebSocket 自然终局由 Server 测试另行验证。[单机时序](../game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DynamicShootCycleIntegrationTest.java) · [共享两席时序](../game-core/src/test/java/edu/hitsz/aircraftwar/core/world/SharedBattleTest.java)

在 `game-core/` 运行以下命令，可调试首次安装失败重试、逐帧射击与真实碰撞。

```sh
./gradlew test --tests '*DifficultyAtomicityTest' --tests '*DynamicShootCycleIntegrationTest' --tests '*SharedBattleTest' --tests '*GameFlowIntegrationTest'
```

## 玩法里的四种模式

- **模板方法**由 `AbstractDifficultyRules` 的 `final apply / install / refresh` 固定难度安装与动态刷新骨架，Easy、Medium、Hard 子类通过覆写钩子改变 HP、敌机上限、生成与射击周期、Boss 规则和倍率；单机主循环 `CoreWorld.step()` 按固定顺序在活动帧调用 `difficulty.refresh(this)`。
- **工厂**由 `CoreWorld.spawnEnemy` 选敌机工厂后调用 `createAircraft`。Boss 工厂直接返回 `BossEnemy`。击毁后的道具由 `PropSimpleFactory` 创建。[工厂](../game-core/src/main/java/edu/hitsz/aircraftwar/core/factory)
- **策略**由飞机的当前 `ShootStrategy` 决定弹道。拾取火力切换策略，火力到期后在 `expireFireIfDue` 恢复直射。[射击策略](../game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy)
- **观察者**在 `CoreWorld.applyPropEffect` 登记本次作用的敌机和敌弹，炸弹与冰冻道具在 `activate` 时通知接收者。[道具](../game-core/src/main/java/edu/hitsz/aircraftwar/core/prop) · [效果测试](../game-core/src/test/java/edu/hitsz/aircraftwar/core/prop/PropEffectTest.java)

实体的宽高和类别从 `EntityKind` 取得。`FlyingObject.sizedAircraft` 已退役，桌面类名映射移到测试。原 CSV 的 24 条实体配对双向调用 `crash`，6 条人工奇数尺寸直接检验 `Geometry.overlaps`。单机冲刺状态由 `dashTicks > 0` 得出。联机的两个玩家各有位置、生命和分数，共享 Boss HP，玩家子弹保留 ownerPlayerId。[碰撞对照](../game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/CollisionRulesTest.java) · [共享战场](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java) · [双人战斗测试](../game-core/src/test/java/edu/hitsz/aircraftwar/core/world/SharedBattleTest.java)


## 判断一个行为是否迁移正确

先给出相同输入和预期，再看哪一层能证明它。尺寸按 13 类素材核对，碰撞按 CSV 的中心、方向、相切与重叠样本核对。保存一个旧 `WorldView` 后再移动并推进，旧帧的位置与列表应保持原值。在同一 JVM 推进两个有不同输入的世界，英雄、得分和随机序列应相互独立。[尺寸数据](core-migration/M00A_SPRITES.csv) · [碰撞样本](core-migration/M00A_COLLISIONS.csv) · [快照测试](../game-core/src/test/java/edu/hitsz/aircraftwar/core/world/CoreWorldViewTest.java)

`Game.action` 原包普通档双方固定 20 步射击，困难档双方周期随时间缩短。现行普通和困难档均拆开英雄与敌机周期，依据春季实验一指导书第 6 页的递进方向。火力强化按 扣除暂停的 8 个实际秒到期，暂停时间扣除。敌弹致命时先发命中、再发终局，随后重复步进保持相同 tick 与得分。课件要求、团队选定数值和测试证据分别可查。[课程要求与团队分工](课程要求与团队分工.md) · [迁移与回归记录](历史记录与验收索引.md)
