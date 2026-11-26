# 游戏核心与桌面迁移

想知道“一次按键怎样变成位移、命中与分数”，可先从世界的游戏步读起。当前 `game-core` 与平台无关，JDK 21 以 Java 11 为目标编译。下半页的 M 系列保留提取这些规则时的设计、取证和回归记录。[模块架构](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/项目架构与模块边界.md) · [全部文档](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/文档导航.md)

## 从当前源码读一局游戏

1. **先看单机的一步。** 在 [CoreWorld](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java) 跟踪输入、生成、射击、移动、碰撞与清理，再用[主流程集成测试](../../game-core/src/test/java/edu/hitsz/aircraftwar/core/world/GameFlowIntegrationTest.java)核对事件和结果。
2. **比较单人和双人的状态归属。** [SharedWorld](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java)让两名玩家共享敌机和 Boss，各自保留移动、冲刺、生命与贡献。对照[双人战斗测试](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-core/src/test/java/edu/hitsz/aircraftwar/core/world/SharedBattleTest.java)，看同一步的命中如何只结算一次。
3. **再追规则参数。** [难度规则](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty)、[弹道策略](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy)、[敌机工厂](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/factory)和[道具](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/prop)保留原版设计线索。查原始行为时可打开[只读 Swing 代码](../../legacy-desktop/src/edu/hitsz)和[桌面特征测试](../../tools/migration-baseline/README.md)。

## 按问题查历史迁移证据

| 阶段 | 阅读入口 | 适合核对 |
| --- | --- | --- |
| M00A | [桌面版行为基线](M00A_桌面版行为基线与特征测试.md) · [素材尺寸 CSV](M00A_SPRITES.csv) · [碰撞样本 CSV](M00A_COLLISIONS.csv) | 逻辑尺寸如何摆脱图片与 Swing 依赖 |
| M00B | [公共契约](M00B_逻辑坐标与共享核心契约.md) · [评审决议](M00B_共享核心契约评审决议.md) | 坐标、实体 ID、固定步、输入、快照的初始约定 |
| M03～M08 | [单机规则迁移进度](M03-M08_单机规则迁移进度.md) · [单机独立审查与修复](2026-11-11_单机Core独立审查与修复.md) | 三档难度、Boss、道具和主要缺陷 |
| M09 | [游戏主流程与英雄 HUD](M09_游戏主流程与英雄HUD状态.md) | 主流程模板、血量、经验和火力计时 |
| M10、M11 | [射击周期验证](M10_射击周期与火力时序验证.md) · [规则冻结与验收准备](M11_单机射击规则冻结与验收准备.md) | 原始参数、课程取舍与射击时序 |
| M12 | [单机游戏核心最终审查](M12_单机游戏核心最终审查.md) | 旧版迁移矩阵、测试证据和人工验收边界 |

多人战场在单机迁移之后实现。继续阅读[B06-A 共享战场与不可变快照](../server/B06-A_双玩家共享战场与不可变快照.md)和[B07 协作 Boss 与权威结算](../server/B07_双人协作Boss战与权威结算.md)，可把 Core 中的规则连到服务端房间。
