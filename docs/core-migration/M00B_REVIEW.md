# M00B｜评审决策

> **历史记录说明（2026-11-15）**：本文的“当前”“Draft”“尚未合并”及实现范围保留撰写时点。PR #7/#8 后续已合入 main；多人增量与最新 Git、验证边界见 [D01 文档对齐收据](../server/DOCUMENTATION_ALIGNMENT_20261115.md)。本文不代表 Android 设备或多人功能已验收。

配套设计见 [M00B_CONTRACT.md](M00B_CONTRACT.md)。基线 `95ab5846d45ebc17f1d29594de0ad3caad023f45`。已经确认的项目按确认结果执行。仍标为待确认或未批准的玩法，不能由 M01 自行实现或改写。

PR #1（`eafd9a0c1664648a80ca3664c4f5cad1900c0a4f`）仍未合并。它的最后一击得分、协作 Boss 结束和 `ranked` 不是已批准规则。

课程页码来自 `上学期的软件构造实验.zip` 内层的正式指导书 PDF，按 PDF 物理页计算。课件中的饿汉式、银行流程、智能家居和计算器是示例，不是必须照搬的类名。

## 已确认

1. 新核心取消 `HeroAircraft` 的进程内静态单例，改为每局、每玩家独立实例。`legacy-desktop` 的原单例保留。
2. 保留 M00A 的逻辑坐标、尺寸、移动和碰撞语义。
3. 后续迁移保留工厂方法、简单工厂、策略模式、道具观察者和模板方法的可追踪实现。
4. 火力道具保持真实经过时间 8 秒。暂停保存剩余时间，恢复后继续计时。时间源可注入，异步线程不直接修改共享战场。
5. 困难模式的英雄机射击周期随难度递进而延长，不沿用 `HardGame` 的缩短实现。敌机射击周期的方向和全部数值公式尚未批准。
6. Android 继续使用项目自选的 `minSdk 26`、`compileSdk 36`、`targetSdk 36`。快照列表默认使用 `Collections.unmodifiableList(new ArrayList<>(views))`，视图元素自身不可变。

多人友伤、击毁归属和 Boss 胜利条件仍未批准，不得自行定义。

## 决策表

| 编号 | 决策 | 结论 | 依据 | 状态 |
| --- | --- | --- | --- | --- |
| G1 | 逻辑场、原点和轴向 | 512×768，左上原点，x 向右，y 向下 | M00A 与 `Main` 窗口常量 | 已确认 |
| G2 | 坐标锚点 | 实体位置是中心点 | `AbstractFlyingObject` 与 `paintCenteredSprites` | 已确认 |
| G3 | 小数坐标 | `(int)` 向零截断 | `setLocation` 与 M00A 截断用例 | 已确认 |
| G4 | 碰撞 | 先相加再除，飞机纵向先各自除 2，严格不等号 | 5×7 人工飞机：横向阈值 6，纵向阈值 2 | 已确认 |
| G5 | 命中盒来源 | 13 行 CSV 是逻辑尺寸 | M00A 尺寸表。Android Bitmap 只负责绘制 | 已确认 |
| G6 | 速度单位 | 每个逻辑步累加一次整数速度，小数进余量 | `move()` 一次调用只积分一步 | 已确认 |
| G8 | 英雄出生点 | 保持 `(256,685)` | `HeroAircraft` 用 768 减英雄图全高 83 | 已确认 |
| I5 | 状态所有权 | 每局、每玩家独立英雄，禁止核心内静态英雄 | 实验一的单局唯一，加上本学期多房间要求 | 已确认 |
| P1 | 课程模式 | 工厂方法、简单工厂、策略、道具观察者、模板方法都要能在新核心中对上 | 实验二、三、六的正式清单 | 已确认 |
| F1 | 火力计时 | 单调时间满 8 秒恢复直射；暂停保存剩余时间 | 实验五要求指定时长；8 秒来自当前代码 | 已确认 |
| H1 | 困难模式英雄射击周期 | 随难度递进而延长 | 实验一第 6 页。不复制 `HardGame.getShootCycle()` | 方向已确认，公式未批准 |
| A1 | Android API | 维持 minSdk 26、compileSdk 36、targetSdk 36 | 老师未指定 Android API；这是当前工程配置 | 已确认 |
| S2 | 深不可变 | 复制视图后用 `Collections.unmodifiableList(new ArrayList<>(views))` | Java 11 能编译 `List.copyOf`，API 26 运行时不一定有该方法 | 已确认 |
| O1 | 两种观察者 | `PropObserver` 在步内同步生效；`WorldEvent` 只在结算后交给消费端 | 实验六第 4、13 页与现有 `GameObserver` | 已确认 |
| G7 | 移动输入越界 | 闭区间之外整次丢弃，不夹紧 | `HeroController` 越界时直接返回 | 待确认 |
| I1 | `matchId` | 一局一个，由创建者传入；重连不变，新局用新值 | 核心不查数据库 | 待确认 |
| I2 | `playerId` 与 `entityId` | 两者分离，玩家视图同时携带 | 静态英雄无法表示两名玩家 | 待确认 |
| I3 | `entityId` 重用 | 同一局内唯一，消失后不复用 | 迟到事件不能指向新对象 | 待确认 |
| I4 | 子弹所有者 | 创建时复制 `ownerEntityId`；敌弹没有 `ownerPlayerId` | 旧代码用 `heroBullets` 与 `enemyBullets` 区分 | 待确认 |
| N1 | 输入形态 | 核心只接收带 `playerId` 的移动目标和冲刺请求 | 射击由周期自动完成 | 待确认 |
| N2 | 进入逻辑步的时机 | 在 `step` 开头按到达顺序应用 | 旧鼠标事件发生在两次 Timer 回调之间 | 待确认 |
| N3 | 重复和过期 | 序号不大于已接受值就丢弃，允许空洞 | 桌面没有序号；联机草案要求拒绝过期消息 | 待确认 |
| N4 | 暂停 | 不推进 tick。已送达序号记为见过，恢复后不补放 | 旧监听器在暂停时返回 | 待确认 |
| T1 | 步进所有权 | 调用一次只走一步，核心不持有 Timer 或 Handler | `Game.action()` 目前负责启动 Swing Timer | 待确认 |
| T2 | 并发边界 | 单机一个调度者；服务端每房间一个执行者 | 房间之间不共享英雄和 `Random` | 待确认 |
| T3 | 随机隔离 | 新规则只使用本局 `Random` | 精锐、王牌、Boss 仍调用 `Math.random()` | 待确认 |
| S1 | 步号 | tick 0 是初始状态，第一次成功步进发布 tick 1 | 与 `elapsedTicks` 先加 1 的代码一致 | 待确认 |
| S4 | Boss 的核心表示 | 统一实体列表另加 `bossEntityId` | 旧列表包含 Boss，`activeBoss` 是额外引用 | 待确认 |

## 课程要求对照

| 要求 | PDF | 性质 | 当前实现 | 新核心 | 偏差与批准 |
| --- | --- | --- | --- | --- | --- |
| 五类敌机、五类道具和抽象父类 | 实验一第 3–5、18 页 | 实验一必做类定义 | `AbstractAircraft`、`AbstractProp` 及子类 | 保留类型职责，去掉 AWT | 无，尚未到实现阶段 |
| 每局一架英雄，并用单例提供全局访问 | 实验一第 15–17 页 | 桌面实验必做；三种单例写法是示例 | `HeroAircraft` 饿汉式单例 | 保留每局一架；取消进程内静态字段 | 已确认。旧源码不改 |
| 道具简单工厂，敌机工厂方法 | 实验二第 3、9–10 页 | 实验二必做 | `PropSimpleFactory.createProp`，`AircraftFactory.createAircraft` | 后续保留两种创建结构 | 无 |
| 精锐双排直射，王牌 3 发扇形，Boss 20 发环射 | 实验二第 10 页，实验三第 7 页 | 对应实验必做 | `StraightShootStrategy`、`ScatterShootStrategy`、`CircleShootStrategy` | 后续保留策略和弹数 | 无 |
| Boss 左右悬浮，达到分数出现，掉落 3 件道具 | 实验三第 7 页 | 实验三必做 | `BossEnemy.forward`，`getPropDropCount` | 延后。具体血量和分差不是 PDF 数字 | 无 |
| 火力切换弹道，并在指定时长后恢复直射 | 实验五第 3、18 页；实验三第 7 页明确当时不恢复 | 实验五必做。时长数字不是 PDF 原文 | `FireSupply`、`SuperFireSupply` 和 `Game` 的 8 秒调度 | 保留 8 秒单调时间，暂停后续计 | 8 秒来自代码，语义已确认 |
| 炸弹和冰冻按类型生效 | 实验六第 4、13 页 | 实验六必做，含 4 秒、3 秒、5 秒 | `MobEnemy`、`EliteEnemy`、`EliteEnemyPLUS`、`SuperEliteEnemy`、`BossEnemy`、`EnemyBullet` 的 `onBomb` 与 `onFreeze` | 后续按效果表实现 | 王牌 `min(60, hp-1)` 不是 PDF 数字，未批准修改 |
| 道具观察者 | 实验六第 4、13 页 | 模式必做；智能家居是示例 | `PropObserver`，`AbstractProp.notifyObservers` | 步内同步通知，不能换成事件或整段 `instanceof` | 已确认 |
| 三档难度模板方法 | 实验六第 8–9、13 页 | 模式必做；银行示例不必照搬 | `Game.step` 固定顺序，`EasyGame`、`MediumGame`、`HardGame` 覆盖钩子。`action()` 只启动 Timer | 抽象基类提供 `final` 骨架，三个子类覆盖钩子 | 已确认结构。不把组合策略称作模板方法 |
| 射击周期随时间变化 | 实验一第 6 页；实验六第 8–9 页 | 实验一写明普通和困难都延长英雄周期并缩短敌机生成与射击周期。实验六只把双方射击周期列在困难模式的变化项中，且没有方向 | `HardGame.getShootCycle` 使用 `Math.max(8, 14 - step)`，敌机默认共用该周期 | 困难模式英雄周期改为延长 | 英雄方向已确认。敌机方向、普通模式是否改变射击周期、全部公式均未批准 |
| 简单无 Boss，普通 Boss 血量不变，困难 Boss 血量提高 | 实验六第 9、13 页 | 实验六必做 | `Difficulty` 与两个有 Boss 的子类 | 延后，保留这个方向 | 180、250 和 30% 是项目数值 |
| 分难度保存名次、姓名、分数、时间，并可删除 | 实验四第 22 页要求文件；实验五第 18 页要求界面 | 实验四必做 DAO；文件介质是该次实验要求 | `ScoreDaoImpl` 写入 `leaderboard_<难度>.txt` | 字段和增删查保留。本地用 Room，在线用 MySQL | 已由本学期任务书改存储介质 |
| JUnit 5 | 实验四第 22 页 | 该次实验要求至少测英雄机三个方法 | 桌面已有 `HeroAircraftTest`；核心使用 JUnit Jupiter | 新测试继续用 JUnit 5 | 不把那三个方法当成迁移测试的全部范围 |
| Swing、鼠标和音频线程 | 实验五第 3、17–18 页 | 桌面实验必做 | `HeroController`、`AudioManager` | 改为触摸、MediaPlayer 和 SoundPool，不进入核心 | 与本学期任务书一致 |
| 冲刺、经验升级、局内暂停 | 上学期正式清单没有这些条目 | 原项目创新。本学期任务书要求保留 | `HeroAircraft` 的冲刺和经验，`Game.setPaused` | 单机规则保留，实现晚于 M01 | 不是 Lab 必做，也不是本轮新规则 |

## 尚未批准

1. **敌机射击周期。** 实验一第 6 页写的是缩短敌机生成周期和敌机射击周期。实验六第 8–9 页只要求困难模式改变敌机射击周期，没有方向。最终公式未定，M01 不实现。
2. **普通模式的射击周期。** 实验一把它和困难模式写在同一句。实验六的普通模式随时间只列产生周期、速度和血量。不能把实验一的普通模式直接当成实验六已经重申的规则。
3. **王牌炸弹的 60 点。** 指导书只要求掉血且 Boss 不受影响。当前 `min(60, hp - 1)` 不在 M01 中实现或修改。
4. **双人战斗。** 不定义友伤、击毁归属、团队分触发 Boss 或 Boss 胜利条件。PR #1 的相应提案不进入 M01。
5. **卡顿补步。** 仍建议一次唤醒最多调用一次 `step()`。仓库没有调用 `setCoalesce`，补步上限未定。
6. **掉线后的自动射击、快照降频和协议 JSON 键名。** 核心每次成功步进都产出快照。传输频率和信封仍待 C05。

## 对 Android 和 Java 服务端的影响

Android 负责触点反算、Bitmap 缩放、生命周期暂停、音频和 Room。老师没有指定 Android API 级别。项目暂时保持 `minSdk 26`、`compileSdk 36`、`targetSdk 36`，不提高最低版本。`game-core` 同时满足 Java 11 编译和 API 26 运行。没有经过配置和实测的 Core Library Desugaring，不能用来证明 `List.copyOf` 可用。

服务端每个房间由一个执行者调用核心。多个房间可以并发，因为它们不共享静态英雄。火力到期必须回到这个执行者后才能改弹道。WebSocket 线程和 MySQL 留在步进之外。

## 进入 M01 的准入条件

1. 已确认项作为 M01 的边界。待确认的输入、标识细节和补步，若 M01 的几何测试用不到，可以继续保持未实现。
2. M01 不实现未批准的射击公式、炸弹数值、双人结算、Boss 胜利条件和 200 步火力。
3. M01 从 `setLocation`、`crash`、`move`、512×768、已测出界行为和 13 行尺寸开始，并用两个普通对象代替静态英雄。
4. 测试直接断言现有 CSV，不把 `legacy-desktop` 放进核心依赖。
5. 新增代码保持 Java 11，且能在 API 26 上运行。快照使用 `Collections.unmodifiableList(new ArrayList<>(views))`。不使用 `record`、`sealed`、模式匹配 `instanceof`、`switch` 表达式或 `Stream.toList()`。
6. M01 不创建 `GameSession`，不实现完整模板类、道具观察者、Boss、WebSocket 和排行榜。
