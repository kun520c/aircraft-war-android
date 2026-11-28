# 游戏核心与桌面迁移

从当前检出的 Core 跟踪一局游戏。单机 Core 以 Java 11 为编译目标。[模块架构](../项目架构与模块边界.md) · [文档导航](../文档导航.md)

## 从选难度跟到第一张快照

1. 新建 `CoreWorld(seed)`，例如选普通档时调用 `world.useDifficulty(new MediumDifficultyRules())`。在 `useDifficulty` 和 `AbstractDifficultyRules.install` 打断点。开局先读英雄 HP、生成配置、Boss 准入与掉率，再读本步的周期与倍率。验证全组成功后写入世界，规则记录所属世界。首次使用原有 `rules.apply(world)` 也会到达这个入口。删除的 `installed` 与绕回 `apply` 的调用都可从这里核对。[CoreWorld](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java) · [难度与帧模板](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java)
2. 单步进入 `CoreWorld.step → advanceFrame`。暂停或终局时直接复制快照。活动帧先加 tick，再由 `WorldFrame.refreshDifficulty → rules.refresh` 更新周期和倍率。普通档在第 750 步从英雄/敌机 20/20 变为 21/19。刷新保留已损失的 HP 和已累计的射击计数。刷新失败会撤回本步 tick。
3. 继续进入火力到期、Boss 和普通敌机生成、双方射击。看 `WorldFrame.moveObjects` 中的英雄弹、敌弹、英雄、敌机和道具依次移动，新弹在本步就改变坐标。接着看 `resolveEnemyBulletHits` 与 `resolveAircraftCollisions` 的返回值。致命敌弹会跳过英雄弹结算、机身碰撞和拾取，致命机身碰撞会跳过拾取。两条路径都会清除失效实体、判断终局，再复制 `WorldView`。单机击败 Boss 后还能再召唤，多人胜利由 `SharedWorld` 单独结算。[实际帧与短路测试](../../game-core/src/test/java/edu/hitsz/aircraftwar/core/world/GameFlowIntegrationTest.java)

普通 SOLO 和 COOP 都从 `MediumDifficultyRules` 取值。静止单机英雄在第 740 步发射，第 749、750、760 步分别累计 9、10、20，第 761 步发射一轮并在当步由 y=683 移至 678。共享战场两席各自计数。共享测试用场外静止敌机占满生成名额，在第 500 步观察默认 Boss 出场，再错开两席的射击资格，观察到 A 在第 740、761 步发射，B 在第 751 步发射。这是直接推进 `SharedWorld.step` 的领域测试。真实双 WebSocket 自然终局由 Server 测试另行验证。[单机时序](../../game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DynamicShootCycleIntegrationTest.java) · [共享两席时序](../../game-core/src/test/java/edu/hitsz/aircraftwar/core/world/SharedBattleTest.java)

在 `game-core/` 运行以下命令，可调试首次安装失败重试、逐帧射击与真实碰撞。

```sh
./gradlew test --tests '*DifficultyAtomicityTest' --tests '*DynamicShootCycleIntegrationTest' --tests '*SharedBattleTest' --tests '*GameFlowIntegrationTest'
```

## 玩法里的四种模式

- **模板方法**由 `final advanceFrame` 固定顺序。Easy、Medium、Hard 的钩子实际改变 HP、生成和射击周期等数值。未安装难度的布景世界复用同一模板。
- **工厂**由 `CoreWorld.spawnEnemies` 选敌机工厂后调用 `createAircraft`。Boss 工厂直接返回 `BossEnemy`。击毁后的道具由 `PropSimpleFactory` 创建。[工厂](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/factory)
- **策略**由飞机的当前 `ShootStrategy` 决定弹道。拾取火力切换策略，火力到期后本步恢复直射。[射击策略](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy)
- **观察者**在 `CoreWorld.applyProp` 登记本次作用的敌机和敌弹，炸弹与冰冻道具在 `activate` 时通知接收者。[道具](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/prop) · [效果测试](../../game-core/src/test/java/edu/hitsz/aircraftwar/core/prop/PropEffectTest.java)

实体的宽高和类别从 `EntityKind` 取得。`FlyingObject.sizedAircraft` 已退役，桌面类名映射移到测试。原 CSV 的 24 条实体配对双向调用 `crash`，6 条人工奇数尺寸直接检验 `Geometry.overlaps`。单机冲刺状态由 `dashTicks > 0` 得出。联机的两个玩家各有位置、生命和分数，共享 Boss HP，玩家子弹保留 ownerPlayerId。[碰撞对照](../../game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/CollisionRulesTest.java) · [共享战场](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java) · [双人战斗测试](../../game-core/src/test/java/edu/hitsz/aircraftwar/core/world/SharedBattleTest.java)

## 按问题查历史迁移证据

M/B/R 报告和验收数量对应各自阶段。M10～M12 记录的普通英雄固定 20 属于旧版，现行数值与原页依据见[课程需求与验收范围](../课程需求与验收范围.md)。早期账号版见[488e92c9 历史源码](https://github.com/kun520c/aircraft-war-android/tree/488e92c973b7c7c43ec701b8ad448bce40e68c53)。

| 阶段 | 阅读入口 | 适合核对 |
| --- | --- | --- |
| M00A | [桌面版行为基线](M00A_桌面版行为基线与特征测试.md) · [素材尺寸 CSV](M00A_SPRITES.csv) · [碰撞样本 CSV](M00A_COLLISIONS.csv) | 逻辑尺寸如何摆脱图片与 Swing 依赖 |
| M00B | [公共契约](M00B_逻辑坐标与共享核心契约.md) · [评审决议](M00B_共享核心契约评审决议.md) | 坐标、实体 ID、固定步、输入、快照的初始约定 |
| M03～M08 | [单机规则迁移进度](M03-M08_单机规则迁移进度.md) · [单机独立审查与修复](2026-11-11_单机Core独立审查与修复.md) | 三档难度、Boss、道具和主要缺陷 |
| M09 | [游戏主流程与英雄 HUD](M09_游戏主流程与英雄HUD状态.md) | 主流程模板、血量、经验和火力计时 |
| M10、M11 | [射击周期验证](M10_射击周期与火力时序验证.md) · [规则冻结与验收准备](M11_单机射击规则冻结与验收准备.md) | 原始参数、课程取舍与射击时序 |
| M12 | [单机游戏核心最终审查](M12_单机游戏核心最终审查.md) | 旧版迁移矩阵、测试证据和人工验收边界 |

多人战场在单机迁移之后实现。继续阅读[B06-A 共享战场与不可变快照](../server/B06-A_双玩家共享战场与不可变快照.md)和[B07 协作 Boss 与权威结算](../server/B07_双人协作Boss战与权威结算.md)，可把 Core 中的规则连到服务端房间。
