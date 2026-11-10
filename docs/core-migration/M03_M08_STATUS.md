# M03–M08 单机规则迁移状态

本文件记录 `feature/core-legacy-completion` 相对 PR #7（`feature/core-02b2-shoot-factory`）补上的单机规则。服务端、Android 界面和 `docs/PROTOCOL.md` 没有改。

## 设计模式

- 工厂方法：`AircraftFactory`，以及 `MobEnemyFactory`、`EliteEnemyFactory`、`EliteEnemyPLUSFactory`、`SuperEliteEnemyFactory`、`BossEnemyFactory` 的 `createAircraft`。
- 简单工厂：`PropSimpleFactory.createProp`。Boss 掉落和本局生成都走这个入口。
- 策略：`ShootStrategy`，`StraightShootStrategy`、`ScatterShootStrategy`、`CircleShootStrategy`。英雄用 `setShootStrategy` 替换弹道。
- 观察者：`PropObserver`。`BombSupply` / `FrozenSupply` 在 `activate` 里同步通知并清空订阅。普通、精英、精锐、王牌、Boss 和敌弹各自实现 `onBomb` / `onFreeze`。
- 模板方法：`AbstractDifficultyRules.apply` 是 `final` 骨架。`EasyDifficultyRules`、`MediumDifficultyRules`、`HardDifficultyRules` 只覆盖钩子。状态仍在 `CoreWorld`。

## 已按旧代码迁入

- 五类敌机的生命、速度、出生和互不相同的移动。精锐、王牌钳制，精英反弹，Boss 不走 `forward()`。
- 敌机生成顺序：王牌、精锐、精英、普通。中心点出生，`(int)` 向零截断。
- Boss 按分数间隔出场、子弹击毁记分并掉三件道具、机身相撞不记分。
- 三档难度的生成周期、敌机上限、基础生命、阈值、掉率、Boss 资格和随活跃时间变化的生命/速度倍率。30 秒等于 750 个 40 毫秒活跃步。暂停不加步。
- 五种道具、回血上限、炸弹和冰冻的差异效果。王牌炸弹为 `min(60, hp - 1)`。
- 普通火力散射、超级火力环射，持续时间 `8_000_000_000` 纳秒。暂停保存剩余时间。
- 冲刺、无敌、冷却、经验、升级和单机掉落。冲刺或炸弹击毁不加掉落。

## 尚未批准，没有写成最终规则

- 困难模式英雄射击周期的延长公式。无参 `HardDifficultyRules` 把英雄和敌机周期都固定为 14。14 只是旧缩短公式在递进 0 的值，不是新规则。调用方可以传入 `ShootCycleRule`，测试探针也不算课程批准。
- 普通模式英雄射击周期是否随时间变化。这里保持旧常量 20。
- 敌机射击周期的动态公式。这里保持与该档英雄周期相同的正数，不随时间缩短。
- 友军伤害、多人击毁归属、团队得分、断线射击、服务端输入序号。本次没有进入 Core。

火力到期和射击落在同一时刻时，桌面实现是异步回调，没有规定先后。Core 在每个活跃步射击前读时钟。这是可复现的实现选择，测试锁定了这个边界，但不能把它写成已批准规则。

## 有意沿用的旧结算

Boss 或普通敌机被英雄弹击毁时，先加击毁分和经验，升级再加 `等级数 * 200`，然后才记录下一次 Boss 的分数间隔。因此从 0 级击毁 Boss 的得分是 300，不是单独的 100。

## 验证范围

`game-core` 的 Gradle 测试、`javap` 主版本和 `jdeps` 输出放在仓库外的 `aircraft-war-core-migration-evidence/m08`。没有做 Android API 26 真机验证。`legacy-desktop` 的 Swing 回归没有在本轮重新执行。
