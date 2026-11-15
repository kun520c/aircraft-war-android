# M12｜全量代码终审与单机 Core 迁移封板

> **历史记录说明（2026-11-15）**：本文的“当前”“Draft”“尚未合并”及实现范围保留撰写时点。PR #7/#8 后续已合入 main；多人增量与最新 Git、验证边界见 [D01 文档对齐收据](../server/DOCUMENTATION_ALIGNMENT_20261115.md)。本文不代表 Android 设备或多人功能已验收。

日期：2026-11-11（Asia/Shanghai）。全量审查47个生产Java文件及38个测试类；修复2项P1和局部边界/维护问题，Core最终403项、桌面29项、几何58项全部通过。单机核心达到本报告限定的封板条件，PR #8继续Draft，最终远端结果见G节证据。

## A. 全量源码与测试审查

以起始提交 `949207006c2d56a6f115f1e1f618c22830c930a1` 枚举并逐个阅读 Core 的 47 个生产 Java 文件和 38 个测试类。旧桌面对照覆盖几何、飞机、子弹、工厂、策略、道具和观察者，以及 Game 的完整玩法链和三档难度。M00A 的 13 种实体尺寸和 30 条碰撞记录均纳入核对。Android、服务端、组合构建和多人协议仅用于确认集成边界。

### 生产源码（47 个）

逐文件条目引用的F编号采用B节的风险等级和处理结论；写明“无须修改”或保留且未引用F的条目，表示未发现需要处置的问题。全部条目均已完成审查，没有未检查文件。

#### 根包

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/Difficulty.java` （已审查）。三档模式枚举，记录简单禁用自动 Boss、普通和困难允许 Boss。与旧版相符，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/LogicField.java` （已审查）。定义 512×768 逻辑战场和左上原点，与旧窗口几何一致，无须修改。

#### difficulty

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java` （已审查）。提供 final 单步流程模板及静态参数安装、动态参数刷新。F01 已修复，首次 apply 与 useDifficulty 汇入同一绑定，保留校验后提交和失败可重试。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/DecreasingShootCycle.java` （已审查）。以 long 计算递减周期并钳至下限，拒绝非法配置或负递进。F06 已更新默认值来源说明，公式维持原样。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/EasyDifficultyRules.java` （已审查）。简单档的生成、生命、掉率和 Boss 资格，默认射击 24/24，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/FixedShootCycle.java` （已审查）。验证正周期并返回固定值，真实模板传入非负递进，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/HardDifficultyRules.java` （已审查）。困难档静态配置及动态生成、生命、速度、Boss 生命和射击。英雄上限 24，敌机下限 8，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/IncreasingShootCycle.java` （已审查）。以 long 计算递增周期并钳至上限，验证初始值、增量和步数，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/MediumDifficultyRules.java` （已审查）。普通档 750 有效步递进，英雄固定 20，敌机下限 14。代码说明保留 Lab1 差异，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/ShootCycleRule.java` （已审查）。约束按非负递进步数返回正周期，策略与每局独占的难度规则职责分明，无须修改。

#### entity

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/AbstractAircraft.java` （已审查）。管理飞机生命与射击委托。开局生命、伤害和倍率先验证，冻结射击门禁由世界执行，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/BossEnemy.java` （已审查）。处理 Boss 横移、随机转向、环射、三件掉落及道具免疫。F06 已明确触及边界即夹回及工厂默认纵速。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/Bullet.java` （已审查）。按归属处理威力、原始纵速出界和敌弹观察者效果。F06 已澄清省略威力的兼容构造。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/EliteEnemy.java` （已审查）。精英走普通反弹和单发直射，底部失效，炸弹清除、冰冻 100 步，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/EliteEnemyPLUS.java` （已审查）。精锐双发、蛇形转向、夹边、炸弹坠毁及 75 步冰冻。F06 已校正夹边条件说明，保留旧类名和随机消费位置。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/EntityCategory.java` （已审查）。区分飞机、子弹、道具，服务构造校验与纵向碰撞折半，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/EntityKind.java` （已审查）。记录 13 类固定逻辑尺寸、旧类名及类别，不在运行时读取图片，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/FlyingObject.java` （已审查）。管理中心、有效性、速度、冻结、减速和余量。F06 已更正横速反向和位移注释。极端手工速度、坐标和倍率风险见 F08。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/HeroAircraft.java` （已审查）。每局独立的英雄，管理冲刺、无敌、复位、冷却、血包上限、经验和升级。冲刺标记与计数写点一致，保留现有状态表示，核对相关边界后无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/MobEnemy.java` （已审查）。普通敌机反弹、底部失效、无弹道、炸弹坠毁及永久冰冻。F06 已区分兼容默认生命和难度生成配置。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/SuperEliteEnemy.java` （已审查）。王牌散射、蛇形、炸弹保底 1 血、125 步半速。与精锐共享规则特征但各自保留观察者及移动实现，无须修改。

#### factory

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/AircraftFactory.java` （已审查）。工厂方法接口，具体工厂根据传入中心创建新飞机，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/BossEnemyFactory.java` （已审查）。创建横速 2、纵速 0 的 Boss，默认生命 180。F06 已明确倍率由世界应用，删除简单档沿用默认血量的误导。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/EliteEnemyFactory.java` （已审查）。创建速度 (0,10) 的精英，验证正基础生命，默认 30，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/EliteEnemyPLUSFactory.java` （已审查）。创建速度 (2,10) 的精锐，转交本局随机源。F06 已说明 30 为默认生命。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/MobEnemyFactory.java` （已审查）。创建速度 (0,10) 的普通敌机，验证正生命。F06 已删除其他工厂尚未迁移的说明。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/PropSimpleFactory.java` （已审查）。集中创建五种道具，固定旧版枚举顺序以保留掉落抽样顺序，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/SuperEliteEnemyFactory.java` （已审查）。创建速度 (1,8) 的王牌，转交本局随机源。F06 已说明 30 为默认生命。

#### geometry

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/geometry/Geometry.java` （已审查）。坐标向零截断和严格重叠。F03 已用 long 保存两轴尺寸和边界的中间值，保留原取整顺序、相切和公开签名。

#### observer

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/observer/PropObserver.java` （已审查）。同步通知目标提供有效性、炸弹和冰冻回调，无须修改。

#### prop

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/prop/AbstractProp.java` （已审查）。统一道具掉落速度、出界失效、同步通知和 finally 清理。通知顺序与订阅关系明确，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/prop/BloodSupply.java` （已审查）。按开局上限最多恢复 30 点生命，失效英雄不可恢复，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/prop/BombSupply.java` （已审查）。触发炸弹观察者，击毁计分由世界统一处理，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/prop/FireSupply.java` （已审查）。将本局英雄弹道改为三发散射，持续时间由世界管理，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/prop/FrozenSupply.java` （已审查）。触发冰冻观察者，冻结和减速由各实体处理，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/prop/SuperFireSupply.java` （已审查）。将本局英雄弹道改为 20 发环射，持续时间由世界管理，无须修改。

#### strategy

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy/CircleShootStrategy.java` （已审查）。以整数截断和方向偏置生成 20 发环射，射手纵速不参与。F06 已更新 Boss 和超级火力实际调用说明。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy/ScatterShootStrategy.java` （已审查）。三发散射按英雄和敌机分别确定偏移，横速 -2/0/2。F06 已更新王牌和普通火力实际调用说明。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy/ShootStrategy.java` （已审查）。统一三种可替换弹道的输入输出。F06 已说明世界按难度和计数选择调用时机。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy/StraightShootStrategy.java` （已审查）。生成单发或左右双发直射，按入参计算出生位置与速度。F06 已说明精锐实际使用非零间隔。

#### world

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java` （已审查）。持有单局英雄、随机数、实体、难度、计时、积分和事件状态。F01 绑定入口已统一，F04 删除重复 Boss 布尔值，F05 提取实体值列表复制，F06 校正流程与结算说明。F08 容量边界留作长期风险，公开 API 和阶段顺序保持原样。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/EnemySpawnProfile.java` （已审查）。不可变的敌机容量、四种基础生命和三条累积阈值，检查阈值顺序、有限值和生命缩放。F06 已说明阈值和默认值归属。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/EntityView.java` （已审查）。复制实体中心、尺寸、有效性、冻结、减速、生命或威力，不保留实体引用。F06 已澄清可空字段和 HUD 归属。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/HeroStatusView.java` （已审查）。不可变英雄 HUD，含等级、经验、威力、冲刺、无敌、复位窗口、冷却和补血上限。升级只改变后续冷却长度，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldEvent.java` （已审查）。不可变事件值，校验正编号、非负 tick 和非空类型。F08 极限容量风险出在世界分配编号，值类无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldEventType.java` （已审查）。定义六种单机事实事件，对应旧观察者的游戏通知语义，无须修改。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldView.java` （已审查）。世界、英雄 HUD 和当步事件的深不可变快照。F02 已修复不可变列表构造兼容，F05 统一实体和事件列表复制，F06 澄清旧入口的缺省值和 Boss 一致性范围。

CoreWorld 的 23 项职责均逐项核对。覆盖世界创建与初始配置、实体所有权、手工创建入口、难度绑定、单局随机、英雄输入、冲刺、自动射击、普通敌机生成、Boss 出场、子弹移动、飞机移动、碰撞、伤害、击毁结算、积分与经验、道具拾取、炸弹与冰冻观察者、火力时长、暂停与终局、失效清理、事件及快照。

### 测试源码（38 个类）

测试均已逐类审查。下列用例数按 M12 最终 XML 实际 `testcase` 节点统计，参数化执行逐项计数。合计 403 项，零失败、零错误、零跳过。

#### 根包

- `game-core/src/test/java/edu/hitsz/aircraftwar/core/DifficultyTest.java` （已审查，3 项）。枚举的三档 Boss 资格，与难度和世界集成覆盖互补。

#### difficulty

- `game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DecreasingShootCycleTest.java` （已审查，19 项）。固定下降值、下限、单调、非法入参与大乘积，断言对应算法边界。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DifficultyAtomicityTest.java` （已审查，8 项）。验证静态/动态非法参数的原子拒绝、失败回退和跨局隔离。F01 新增另一规则拒绝及直接入口失败重试。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DifficultyRulesTest.java` （已审查，8 项）。三档开局数值、生成、射击、暂停、Boss 与难度钩子顺序。少量反射用于门槛准备，真实游戏路径有配套覆盖。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DynamicShootCycleIntegrationTest.java` （已审查，42 项）。真实默认周期在递进、封顶、计数、冻结和暂停边界生效。F01 新增直接 apply 后第 750 步使用困难动态规则的验证。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/FixedShootCycleTest.java` （已审查，8 项）。固定输出在正常及 int 边界一致，拒绝非正初始周期。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/GameFlowTemplateTest.java` （已审查，10 项）。阶段记录器验证 final 骨架、两类致命短路、暂停、终局及失败回退。真实阶段由世界集成测试验证。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/IncreasingShootCycleTest.java` （已审查，20 项）。固定递增值、单调、上限、非法参数及宽整数乘加。

#### entity

- `game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/AircraftShootTest.java` （已审查，5 项）。验证默认/可替换弹道、显式生命不改射击、实例隔离及普通敌机不射击。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/CollisionRulesTest.java` （已审查，37 项）。原 30 条 M00A CSV 的双向严格重叠、坐标截断和合成飞机仍有覆盖。F03 新增 3 项极端中心与尺寸回归。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/EliteAndBossAircraftTest.java` （已审查，11 项）。验证工厂类型、速度、生命、弹道、转向阈值、冻结、炸弹及 Boss 边界。反射只检查工厂字段结构。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/EntityCatalogTest.java` （已审查，15 项）。对照 13 行旧尺寸表，检查尺寸、类别、唯一性及完整性。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/HitPointAndPowerTest.java` （已审查，10 项）。验证开局生命、常规/致命/过量伤害、对象隔离、零威力兼容和非法值拒绝。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/InstanceIsolationTest.java` （已审查，3 项）。实际改动独立英雄与敌机并比较状态。F09 保留静态字段结构扫描，扫描结论与行为验证分别成立。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/MotionRulesTest.java` （已审查，14 项）。覆盖反弹、出界、向上弹经过底部、两轴余量和冻结最后一步。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/NumericBoundaryTest.java` （已审查，7 项）。覆盖生命、经验、倍率、计分和满场计数上限。反射写入仅用于构造难以自然到达的容量边界。

#### factory

- `game-core/src/test/java/edu/hitsz/aircraftwar/core/factory/MobEnemyFactoryTest.java` （已审查，6 项）。验证工厂默认值、显式生命、独立产物、合法性和进入世界后的顺序及位置。

#### prop

- `game-core/src/test/java/edu/hitsz/aircraftwar/core/prop/ApprovedFireExpirationOrderTest.java` （已审查，12 项）。公共路径覆盖两种火力、到期前后各 1 纳秒、暂停、重复拾取、跨局隔离及暂停不读时钟。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/prop/FireClockBoundaryTest.java` （已审查，3 项）。公开步进和暂停覆盖 nanoTime 回绕、回拨和开局后拒绝更换时钟。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/prop/FireDurationTest.java` （已审查，5 项）。公共拾取验证 8 秒、暂停续计、火力种类切换和跨局独立。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/prop/PropEffectTest.java` （已审查，5 项）。真实世界覆盖五种道具拾取、致死不回血、炸弹事件与目标、冰冻及敌弹恢复，单独断言通知后清理订阅。

#### strategy

- `game-core/src/test/java/edu/hitsz/aircraftwar/core/strategy/ShootStrategyTest.java` （已审查，6 项）。固定三种策略的出生、逐发位置、速度、顺序与威力。F09 保留少量对测试速度表的重复断言。

#### world

- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/AuditCombatBoundaryTest.java` （已审查，8 项）。覆盖 Boss 只结算一次、致命短路、无敌边界、炸弹顺序和升级。F07 改用真实道具拾取检验精英第 100 步仍不射击、不移动。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/AuditFullReplayTest.java` （已审查，9 项）。三档各三种子的长回放覆盖升级、冲刺、掉落、Boss、暂停和终局。反射读取隐藏状态及随机指纹，和公开结果同时比较。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/BossLifecycleTest.java` （已审查，5 项）。实际分数触发 Boss，验证受伤、掉落、阈值重置和碰撞终局。白盒覆盖容量、禁用及倍率门槛。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/CoreWorldCombatTest.java` （已审查，9 项）。验证移动后命中、越界失效、首目标、单次结算、致命短路、清理及隔离，反射只读步前边界。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/CoreWorldMovementTest.java` （已审查，40 项）。验证闭区间输入、非法值、每步一次、暂停、清理和隔离。反射仅检查无内部调度字段。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/CoreWorldOwnershipTest.java` （已审查，4 项）。验证初始几何、每局独立和对外签名没有可变实体泄漏。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/CoreWorldShootTest.java` （已审查，9 项）。用公开入口验证周期计数、修改周期、暂停、终局、新弹当步运动和碰撞、跨局隔离。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/CoreWorldViewTest.java` （已审查，10 项）。覆盖历史快照、不可变性和复制顺序。F02 新增 JDK 不可变实体及事件列表回归，F07 改用公共添加实体接口验证隔离。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/DashProgressionTest.java` （已审查，3 项）。覆盖逐步冲刺、复位、无敌和冷却，以及碰撞、升级和血包上限。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/DeterministicReplayTest.java` （已审查，3 项）。公开短回放固定关键检查点。F07 直接读取英雄 HUD，使用手工时钟，补上实际道具和非空历史事件断言。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/EnemySpawnAndShootTest.java` （已审查，9 项）。锁定抽数顺序、容量、计数、生成拒绝、射击顺序和冻结/减速。保留只读计数和隔离小步边界的白盒夹具。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/EnemyWorldRandomTest.java` （已审查，5 项）。公共路径验证工厂位移、拒绝不抽数、同种子回放、跨局随机和 Boss 隔离。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/GameFlowIntegrationTest.java` （已审查，6 项）。对未配难度世界和三档真实世界验证暂停、终局、致命短路及 Boss 事件顺序。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/HeroStatusViewTest.java` （已审查，20 项）。覆盖真实成长、一帧多次升级、威力、冲刺各阶段、暂停、死亡、历史 HUD 和旧构造。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/TerminalWorldTest.java` （已审查，3 项）。公共开局配置、暂停和终局后移动、周期及代表性写入边界。
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/WorldLifecycleBoundaryTest.java` （已审查，3 项）。公共入口验证重复 Boss 拒绝且不消耗随机、开局生命门禁和后续实体写入保护。

## B. 审查发现与分类

按独立问题归并计数，不按涉及文件重复计数：**P0 0 项；P1 2 项，均已修复；P2 6 项，5 项已处理、1 项为已披露长期边界；P3 1 组，保留。** 未留下影响正常单机玩法、已批准规则或既有公共入口的 P0/P1。

| 编号 / 级别 | 证据、影响及位置 | 处理与残余 |
| --- | --- | --- |
| F01 / P1 | `AbstractDifficultyRules.apply` 能绕过 `CoreWorld.useDifficulty`。起始版先绑定困难，再直接 apply 简单，下一步英雄 HP=1200、Boss 关闭，却使用困难生成/射击周期；只直接 apply 困难后连续到 tick750，周期仍14/14。 | 首次 apply 统一经过世界绑定检查，异档在钩子执行前拒绝；直接入口也进入真实动态循环。3个新公开路径用例在原版全部失败、修复后通过。公开签名未变。 |
| F02 / P1 | `WorldView.copy/copyEvents` 对调用方列表执行 `contains(null)`。标准 `List.of/ List.copyOf` 允许合法元素，却拒绝 null 查询，旧构造和完整构造均可抛 NPE。 | 先复制到 ArrayList，再检查空元素、包装只读；保留空列表、元素顺序、非法null拒绝及旧构造HUD缺省。2个新增用例分别在旧实体/事件路径失败，修复后通过。 |
| F03 / P2 | `Geometry.overlaps` 的尺寸求和和中心加减边界以 int 计算，MAX同中心可能不相交，交换左右对象还可得不同结果。属于原A11极端输入边界。 | 只将阈值及比较中间量提升为long，纵向先各自整数除法、横向先加再除、严格不等号均保留；3个新增边界用例红转绿，30条旧碰撞不改。位移累加的其他极端溢出仍见F08。 |
| F04 / P2 | `CoreWorld.bossActive` 与 `activeBoss != null` 在放置、出场、击败和清理处重复维护；手工放置已拒绝重复Boss后又检查null。当前正常链未失配，但后续入口容易漏写。 | 删除私有布尔标记，以引用作为唯一活动事实，移除冗余条件。没有改Boss实体顺序、奖励、事件、阈值、抽数或公共API。 |
| F05 / P2 | `CoreWorld.snapshot` 五段相同实体映射循环，以及WorldView两套等价防御复制，维护同一复制契约需要重复修改。 | 私有entityViews统一按原顺序映射；WorldView的泛型immutableCopy同时解决F02。仍不泄露实体和集合，未引入状态组件或新抽象层。 |
| F06 / P2 | 生产注释仍有“其他工厂未迁入”“难度以后填入”“批准后配置”，另有构造参数个数、当前速度、触边与越界说明不符。 | 按实际使用关系修正中文注释，明确单机快照与旧构造边界。16个生产文件仅注释/空白有变，另4个逻辑文件同步注释；历史阶段报告原文保留。 |
| F07 / P2 | 部分测试绑定JDK包装类，直接写普通敌机私有索引，或名称声称验证道具/事件历史却只检查空列表；HUD已存在仍反射读英雄。最后冻结步靠反射设置1步。 | 保留原测试方法，用公开添加/拾取/HUD路径替换；真实非空历史快照、完整100步精英冻结、固定测试时钟。没有删除用例或放宽玩法断言。 |
| F08 / P2 | 原A11：int tick、事件编号容量有限；极端坐标/巨大速度的位移及独立实体宽松倍率入口未全部防溢出。 | 本轮只修F03，不把公共tick/event API改成long。约994天有效逻辑时间或人工高频调用可能耗尽tick；事件号也有独立上限，异常不保证整帧回滚。属于正常单局之外的容量边界，不声明无界安全。后续应先明确容量合同，再做原子拒绝或版本化扩展。 |
| F09 / P3 | 少量结构测试对私有布局或所有静态成员约束较严；少数名称/自校验断言可更精确；部分敌机代码形似。 | 与本轮修复无关的风格和测试组织不批量改写。保留课程类名、普通循环、包结构及设计模式，不为减少行数扩大重构。 |

全部P0/P1分类均依据可运行复现；F03也有独立红灯证据。`difficulty-baseline-red.log`（3/3失败）、`world-view-baseline-red.log`（21项中新增2项失败）、`geometry-baseline-red.log`（37项中新增3项失败）是**修复前的预期复现**，不是最终未解决失败。

## C. 可读性优化及行为保护

| 实际修改 | 原理解成本 → 新结构 | 等价范围与回归 |
| --- | --- | --- |
| 难度绑定与参数提交分开 | apply同时处理归属和整套参数，调用方还能绕过绑定 → 私有bindThroughWorld处理首次交接，applyParameters保持先读钩子、校验、提交。requireCycle改名requirePositive，准确涵盖HP/阈值/周期。 | F01是明确行为修复：原来可混档或不递进的入口被纠正。首次交接最多一次回调；installed成功后才固定归属，失败清空候选；钩子顺序和调用次数由既有测试固定。默认useDifficulty路径逐步回放不变。 |
| Boss活动状态单一来源 | 每个生命周期点同时维护引用和布尔值 → 只维护activeBoss。 | BossLifecycle、AuditCombatBoundary、WorldLifecycleBoundary和三档回放验证手动/自动出场、击败、撞击、再生成及重复放置不消费Random。 |
| 统一实体与集合复制 | 五段映射与两段容器校验容易不一致 → 两个短私有辅助方法，各只处理一类复制职责。 | 保留调用与列表顺序；F02使合法不可变输入可用，Core自产快照无行为变化。旧快照、只读列表、非空事件和HUD覆盖保留并增强。 |
| 几何中间量与名称 | divisor和int边界混合，极端溢出不直观 → 明确各自collisionHeight，再以long求阈值。 | 仅修极值错误，不改场内判定、整数取整或相切规则；M00A 13种尺寸、30条碰撞及完整58项旧几何回归通过。 |
| 生产说明校正 | 迁移期将来时和错误边界让读者误判已实现范围 → 直接解释当前职责、默认值归属及实际边界。 | 除四个逻辑文件外，Java token比较确认其余16个生产文件只有注释/空白变化。所有既有测试保留。 |
| 测试真实调用链 | 直接改内部索引/冻结值，读取私有英雄，空快照不能验证名称 → 公开创建、拾取、HUD及有内容的历史快照。 | 原方法和395项基线全部保留；新增8项单列统计。剩余白盒测试用于极限数值、结构契约和隐藏随机状态，不为“全黑盒”丢失覆盖。 |

未进行的重构有明确理由：`mobEnemies`保留为普通机兼容索引，所有创建走adoptMob，清理与主表同步，完整回放逐步比较其与主表筛选结果；`maxAircraft`保留开局默认容量及profile镜像，唯一设置入口同步更新；英雄isDashing与dashTicks的当前写点一致，本轮未触及英雄逻辑。射击周期/累计计数、火力余额/采样基准、Boss结算后分数阈值、暂停/终局分别表达不同事实，不能当作冗余删除。没有提取另一套世界状态或游戏循环。

## D. 架构与完整调用链

`CoreWorld`仍是唯一可变战场所有者。英雄、五类敌机、子弹、道具、当前Boss、积分、计数、Random和火力时钟状态均属于本局；外部只传配置/输入并读取值快照。每局创建独立英雄和Random，工厂只是本局创建入口。外部实体不能放入两个世界。Core按串行调用设计，不承诺多线程同时step或恶意难度钩子重入的原子性。

完整流程只有一条：`CoreWorld.step()` → `AbstractDifficultyRules.final advanceFrame()` → 活跃tick加一 → 难度刷新 → 火力到期 → Boss → 普通生成 → 英雄/敌机射击 → 英雄弹/敌弹/英雄/敌机/道具移动 → 敌弹命中 → 英雄弹命中 → 机身碰撞 → 道具拾取 → 无效对象清理 → 终局 → 快照。致命敌弹跳过后续碰撞和拾取，致命机身跳过拾取，仍执行清理和终局。参数拒绝发生在战斗前，只撤回本次tick。私有WorldFrame连接真实世界，外部和难度子类拿不到实际阶段执行上下文。

三档无参构造已接通正式公式，`s=floor(有效逻辑步数/750)`：简单24/24；普通英雄20、敌机`max(14,20-s)`；困难英雄`min(24,14+s)`、敌机`max(8,14-s)`。周期变更保留累计数，达到周期只发一轮；新弹当步移动；冻结最后一步不射击也不移动，下一步恢复。没有重选数值。**普通英雄固定20是已批准工程选择，与Lab1部分表述不完全一致，仍需课程人工确认；不是课程原始要求已被改写。**

| 课程模式 | 实际运行调用链 | 最终结论 |
| --- | --- | --- |
| 工厂方法 | CoreWorld选择AircraftFactory → 五类具体createAircraft → 本局实体列表 | 真正用于手动/周期生成，非空抽象。 |
| 简单工厂 | 放置、普通掉落、Boss三件掉落 → PropSimpleFactory.createProp | 五类道具统一入口，固定枚举顺序保留。 |
| 策略 | 世界射击计数 → AbstractAircraft.shoot → ShootStrategy的直射/散射/环射 | 英雄火力可切换，敌机/Boss使用实际策略；未删除课程模式。 |
| 观察者 | 拾取炸弹/冻结 → 订阅有效敌机/敌弹 → AbstractProp同步通知 → 目标onBomb/onFreeze → finally清订阅 | 效果发生后才结算炸弹击毁；Boss免疫；英雄弹不订阅。 |
| 模板方法 | step → final advanceFrame → 私有WorldFrame执行固定阶段；apply固定参数骨架 | 主循环和参数更新都是真实模板，子类只提供参数钩子，没有第二套循环。 |

逻辑时间由有效40ms步累计，暂停和终局不递进。火力使用本局单调时钟的真实8秒：重新拾取刷新，暂停保存余额，恢复重设采样基准；回拨读数忽略，支持nanoTime有符号回绕的差值契约。同一步射击前先检查到期是已经批准的规则。没有线程、后台计时器或异步世界修改。

WorldView、EntityView、HeroStatusView、WorldEvent只保留不可变值和防御复制的只读列表。HUD包含等级、经验/升级阈值、威力、冲刺、无敌、复位前窗口、冷却和血包上限。Core生成的Boss快照与敌机列表一致；手工旧构造未提供HUD或完整敌机时维持null/空集合兼容语义。step只发布本步事件，view/暂停/后续终局不重放事件。

根目录无统一Gradle工程，Core、服务端、Android分别构建。两外部模块通过includeBuild引用Core；Core生产依赖仅java.base，无旧桌面、AWT/Swing、Android、Spring或网络依赖。当前Android入口只使用Difficulty，尚未消费完整世界；服务端仍需房间/协议适配。本轮仅只读检查这些边界，未修改或完整验收其业务。

## E. 旧版迁移矩阵

旧文件根为`legacy-desktop/src/edu/hitsz/`；来源区分沿用M00A、M00B与M10/M11已核验结论，本轮再对照实际旧Java源码，不把工程规则冒充课程原文。

| 领域 | 旧 → Core映射及核对内容 | 分类 / 结论 |
| --- | --- | --- |
| 几何 | basic/AbstractFlyingObject、ImageManager → Geometry、EntityKind；512×768中心坐标、13尺寸、纵向按类别先折半、严格相切不命中 | 忠实迁移正常范围；F03补极值保护，旧CSV不改。 |
| 基础移动 | AbstractFlyingObject → FlyingObject；向零截断、小数余量、普通触边反向、冻结最后步和减速余额 | 忠实迁移；无浮点碰撞替换。 |
| 英雄与五类敌机 | aircraft/* → entity/*：英雄固定中心输入；普通/精英底边失效，精锐/王牌30步/.4转向并夹边，Boss40步/.15转向、横移且无余量 | 保留速度及移动差异；五工厂速度依次(0,10)/(0,10)/(2,10)/(1,8)/(2,0)。精锐类名保留课程映射。 |
| 生命与生成 | Game.spawnEnemy及三档子类 → EnemySpawnProfile、工厂和难度；类型骰→x→y→方向骰，阈值按王牌/精锐/精英/普通，倍率仅用于新实体 | 忠实迁移数值及抽样次序；Math.random改为每局Random是批准的隔离改动，不保证重放旧全局随机轨迹。 |
| 射击 | strategy/*与Game.shootAction → 同名策略、世界双计数；直射y+2d/vy+5d、精锐双发，散射横速-2/0/2，环射20发、先截断再加方向 | 保留弹序、坐标、威力与新弹当步移动。英雄初始威力30，Boss4，其余射击敌机10。 |
| Boss | Game.spawnBoss/handleBossDefeat/postProcess → spawnBoss/awardKill/defeatBoss/清理；一只活动Boss，普通阈值100/HP180，困难阈值120/基础HP250及按已召唤数0.3递增 | 保留击毁100分、20经验、升级奖励后记录分差；三件随机道具，先BOMB后BOSS_DEFEATED；不重复结算，不宣告多人胜利。撞击无奖励，Boss免疫炸弹/冻结。 |
| 五种道具 | prop/*与PropSimpleFactory → 对应五类道具及简单工厂 | 血包+30且不超开局血包上限；普通火力散射、超级火力环射；道具一次拾取，致死当步不回血。 |
| 炸弹/冰冻 | PropObserver与各实体效果 → 同步观察者 | 普通/精英/精锐炸毁并计分经验、不掉落；王牌伤害`min(60,hp-1)`；普通永久冻、精英100步、精锐75步、王牌125步×0.5减速、敌弹125步；Boss免疫。 |
| 火力时间 | Game的异步8秒与暂停余额 → 世界单调时钟采样 | 批准的确定化：真实8秒、暂停保存/恢复续时、同一步到期先于射击，保留重拾刷新。不使用逻辑8秒替代真实时间。 |
| 冲刺 | HeroAircraft与机身碰撞 → 英雄专有forward、世界startDash/碰撞 | 6步每步向上25，后6步无敌，剩4步复位，归零开始冷却；冲刺/复位前撞毁非Boss有分/经验无掉落，无敌撞Boss仍致命。 |
| 升级 | HeroAircraft.addExperience → 同名方法及HeroStatusView | 普通/精英/精锐/王牌/Boss经验2/3/4/5/20；阈值level×10+20；每级maxHP与当前HP+60、威力+3、总冷却-5最低25；血包上限不随升级增长。 |
| 计分 | Game击毁和升级结算 → awardKill/addScore | 普通击毁10、Boss100、每升一级200；单次Boss从0级得到300；先升级再记下次Boss分差。原饱和保护保留。 |
| 难度 | Easy/Medium/HardGame → 三档Rules | 生成周期、容量、HP、掉率、倍率按旧值；射击使用M11批准公式。困难英雄由旧加快改为放慢、敌机分别递减；普通英雄固定20保留Lab1课程差异。 |
| 暂停/终局/事件 | Game.step/setPaused/GameObserver → final模板、CoreWorld、WorldEvent | 暂停保存、终局冻结、致死短路及事件次序保留；音效/绘制/排行榜留平台层，领域事件不持有回调或可变实体。 |

## F. 最终测试与兼容证据

环境实测为Apple Silicon ARM64、macOS 26.7.1、Temurin 21.0.13+9-LTS、Gradle 8.14.3。用户环境说明的macOS版本未当作本轮实测值。编译仍使用JDK21 toolchain及`options.release=11`。

| 项目 | suite / 实际testcase | failures / errors / skipped | 结果 |
| --- | ---: | --- | --- |
| 起始HEAD Core clean test | 38 / 395 | 0 / 0 / 0 | 本轮实际重跑基线。 |
| 最终Core clean test | **38 / 403** | **0 / 0 / 0** | 原395保留，新增8，无缺失。 |
| 旧桌面回归 | 3 / 29 | 0 / 0 / 0 | 既有run.sh all、JUnit Console 1.11.4。 |
| 旧几何回归 | 3 / 58 | 0 / 0 / 0 | 13种尺寸及30条碰撞数据保持；3是JUnit引擎suite数，非测试类数。 |
| 额外前后差分回放 | 9场景 × 1600输入步 | 14,400步指纹一致 | 沿用AuditFullReplay场景；不加到403项总数。 |
| Gradle build | 不重复计数 | 成功，test为UP-TO-DATE | 产出JAR并检查runtimeClasspath无依赖。 |
| Java11 / API | 51/51生产class major55 | 公开及protected签名差异0 | 生产Java仍47文件，无新增/删除生产类。 |
| jdeps | JAR仅java.base | 无平台/第三方生产依赖 | summary与class级输出归档。 |

新增8项：DifficultyAtomicityTest新增2项（异档拒绝/随机不消费/失败重试），DynamicShootCycleIntegrationTest新增1项（直接apply后真实750步递进），CoreWorldViewTest新增2项（不可变实体/事件列表），CollisionRulesTest新增3项（MAX/MIN双轴边界与大尺寸）。测试方法没有删除；已有同名方法中的断言调整逐项见C。参数化case比较只规范化对象地址，不模糊实际参数；最终suite属性tests与实际testcase节点一致。

完整单机回放已有9项（三档×种子1/11/20261111），每场1600次输入含48次暂停、有效tick1552，跨两次难度递进，验证冲刺、道具、升级、Boss、致死及20次终局稳定性，第三世界额外抽数不干扰。另把同一回放测试拷到仓库外插入SHA-256状态输出，分别使用起始与最终class运行；比较每一步完整快照、事件、内部计数、余量、火力和Random序列化状态，只忽略本轮删除的派生bossActive字段。两份轨迹SHA-256均为`40d79ef5b85c8e467d331c8b72127f838a991c18d01050733faa23e04883c50d`。这证明所选正常回放的行为保持，不是所有可能输入的形式化等价证明。

关键覆盖还包括：正式默认tick0/1/749/750/751/1499/1500/4499/4500/4501/7499/7500/7501/15000、周期变化保留计数、冻结与新弹当步移动；三种策略；观察者通知/清理；完整模板与短路；Boss重复结算/再生/免疫；火力±1纳秒到期、暂停、重拾、时钟回拨/回绕；冲刺/复位/冷却和不可变HUD/历史视图。

独立证据目录（仓库外，不提交日志/XML/构建文件）：

`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m12-20261111/`

主要索引：`main-java-inventory.txt`、`test-java-inventory.txt`、三份`m12-*-audit.md`为只读审查记录；`core-baseline-xml/`、`core-final-xml/`、`desktop-regression-xml/`与`junit-counts.json`记录实际计数；`baseline-test-comparison.json`验证无删测；三组baseline-red/targeted-green日志及XML保存复现；`differential-replay.json`和两份replay日志保存前后比较；`production-scope-api.json`、两份production-api文本及空diff保存API/字节码/token核查；`core-build-dependencies.log`、`jdeps-*.txt`、`gradle-version.txt`与`verification-commands.txt`记录环境和命令。最终文件范围、未跟踪资料哈希和Git/PR状态见G节证据。

Java11编译和仅java.base是已经验证的事实；**未执行Java11运行时实跑，也未执行Android API26真机、D8/R8或跨ART/JVM轨迹验证**。本轮正常构建/全量没有环境阻塞；定向红灯均是刻意对旧代码复现。

## G. Git状态、提交及实际文件

- 起始HEAD：`949207006c2d56a6f115f1e1f618c22830c930a1`。
- 分支始终为`feature/core-legacy-completion`，没有修改main。起始核实main为`71f6e7770f122d159a363a4a8729c491fc63380e`、PR #7已合并；PR #8 Open、Draft、未合并、目标main且无冲突。
- 本轮代码/测试提交（均先完成相应定向和最终全量验证）：
  - `12246f8e0182d3af396ac5ee01dd22d50f8248c5` — `fix(core): bind difficulty consistently through public entry points`
  - `a96931559e1ebff344a1344935b1646ec461973f` — `fix(core): guard collision arithmetic and clarify domain contracts`
  - `54464b0b79a0b187725cb899471b3de4885be24c` — `fix(core): accept immutable snapshot inputs and simplify world state`
- 最后追加本报告及状态文件的文档提交`docs(core): finalize single-player migration audit`。**最终HEAD为包含本报告的该次文档提交**；Git提交内容不能自引用自身哈希，所以其完整40位SHA、全部4个新增提交和远端相等核实写入仓库外`final-git-state.txt`，并在交付回复列出。最终代码HEAD为上列`54464b0...`，文档不改变测试对象。
- 普通push至现有分支；起始HEAD仍为最终HEAD祖先，原迁移/审计历史完整保留。不使用force/reset/clean，不改或删除原未跟踪课程ZIP与`未命名/`。受跟踪文件及课程ZIP的前后哈希对照见`scope-and-preservation.json`；未命名目录未进行写入、移动或清理，其内容未列入该哈希清单。
- [PR #8](https://github.com/kun520c/aircraft-war-android/pull/8)继续Draft，未自动合并或解除Draft。远端最终核验结果以`final-pr-state.json`、`final-git-state.txt`为准；若push或核验未通过，H节成功结论不成立，须按实际阻塞交付。
- PR正文同步本轮已验证结果，替换旧M08摘要中PR #7尚未合并、规则未批准和220项测试的过时状态；不发送评论，不变更目标分支、Draft或合并状态。

最终仓库修改共28个文件：20个生产Java、6个测试Java、2个Markdown。全部位于`game-core/src/`及`docs/core-migration/`。完整相对路径清单如下，根目录是：

`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/`

- `docs/core-migration/M03_M08_STATUS.md`
- `docs/core-migration/M12_FINAL_CORE_AUDIT.md`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/DecreasingShootCycle.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/BossEnemy.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/Bullet.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/EliteEnemyPLUS.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/FlyingObject.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/MobEnemy.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/BossEnemyFactory.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/EliteEnemyPLUSFactory.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/MobEnemyFactory.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/factory/SuperEliteEnemyFactory.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/geometry/Geometry.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy/CircleShootStrategy.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy/ScatterShootStrategy.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy/ShootStrategy.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/strategy/StraightShootStrategy.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/EnemySpawnProfile.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/EntityView.java`
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldView.java`
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DifficultyAtomicityTest.java`
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DynamicShootCycleIntegrationTest.java`
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/CollisionRulesTest.java`
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/AuditCombatBoundaryTest.java`
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/CoreWorldViewTest.java`
- `game-core/src/test/java/edu/hitsz/aircraftwar/core/world/DeterministicReplayTest.java`

正式报告实际绝对路径：

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M12_FINAL_CORE_AUDIT.md`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M03_M08_STATUS.md`

未另外生成内容重复的CORE_MIGRATION_COMPLETION.md。旧桌面、Android、服务端、协议、Gradle、旧报告及M00A CSV均未修改。

## H. 迁移最终结论与人工验收边界

1. **全部生产源码已检查**：实际枚举47文件，全量阅读并在A逐文件登记；38测试类也全部审查。
2. **没有未解决P0/P1**：本轮两项公开入口缺陷已复现、修复、回归。F08为已明确范围的长期P2风险。
3. **可读性优化完成**：清理高价值重复状态/复制逻辑和过时注释，保留仍清楚的模块，不按行数拆世界。
4. **已批准游戏规则未改**：默认公式、事件/实体/抽数顺序、Boss/成长/火力时序保留。直接apply绑定、合法只读列表和极端碰撞为明确错误修复，不能统称纯重构。
5. **必要测试完整保留**：395项全部保留，最终403项通过；仅加强既有测试的真实调用路径，不删除或弱化基线。
6. **五种设计模式符合要求**：均在真实世界调用链中执行，完整final主流程和私有桥保留。
7. **单机Core达到迁移成功标准**：在正式规则和普通单局输入范围内，功能、架构、代码质量、测试与兼容静态验证均满足本轮封板要求；以最终远端核实成功为交付完成条件。
8. **PR #8具备最终人工合并的技术条件**：保持Draft，人工需审查本报告、代码和普通英雄固定20的课程差异；不由自动流程解除Draft或合并。
9. **后续平台/多人事项**：Android渲染、触控、生命周期、音效、性能、API26设备与D8/R8；服务端房间、身份/归属、友伤、团队计分、断线/恢复、同步协议、多人Boss胜利和在线榜单。不属于本轮已完成范围。
10. **不阻塞本轮的长期风险**：F08容量与极端位移、可信串行调用/钩子契约、少量白盒测试结构耦合、跨平台轨迹和实机平衡体验未验证。当前测试不证明无限运行、恶意输入、所有平台或课程原始细节完全无差异。

**旧版 Java 单机 Game Core 的迁移与工程级代码审查完成，达到单机核心逻辑封板条件。** 此结论限定为上述范围，并以最终Git/PR证据核实为准；不代表Android整个项目、双人共享战场、网络同步或游戏平衡已经完成。停止在PR #8 Draft人工验收状态。
