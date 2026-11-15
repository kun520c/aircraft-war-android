# Astra 独立审计：单机 Core 迁移与必要修复

> **历史记录说明（2026-11-15）**：本文的“当前”“Draft”“尚未合并”及实现范围保留撰写时点。PR #7/#8 后续已合入 main；多人增量与最新 Git、验证边界见 [D01 文档对齐收据](../server/DOCUMENTATION_ALIGNMENT_20261115.md)。本文不代表 Android 设备或多人功能已验收。

审计日期：2026-11-11（Asia/Shanghai）。范围：`game-core/` 与本目录。旧版、服务端、Android 和协议均未修改。本文记录源码对照、独立复现和修复后的证据，不把测试通过等同于全部迁移验收。

## A. 总体结论

- **PR #7：修复后建议按其 M02B2 范围合并。** 三种策略数学公式、子弹类型、工厂方法、射击计数及新弹同一步移动与旧版一致。审计发现终局写入口缺少保护（部分继承自 M02A/M02B1，PR #7 的新工厂入口同样存在），已在其自身分支最小修复，166 项基线测试加 3 项回归全部通过。此建议不代表 PR #8 已验收。
- **PR #8：继续保留 Draft，不建议合并或宣告完整迁移完成。** 已修复配置原子性、Boss 唯一性、终局/初始血量边界、火力时钟、数值与生成计数问题。最终 Core 253 项全部通过，但完整游戏循环模板与已批准的 M00B 结构不一致（A09），射击动态公式尚未定案；状态输出还不足以完整呈现经验和冲刺 HUD（A10）。
- **单机主要逻辑链已接通，但不能称为“忠实、完整且全部正确”。** 五类敌机、三种弹道、五种道具、Boss、生成、冲刺、升级、单机积分和领域事件均有迁移实现；行为对照见 C。没有开发多人规则、服务端或 Android。Android API 26 设备运行未验证。
- 未发现常规已配置单机路径上的 P0。已修复的 P1/P2 见 B；未解决的 A09、待批准公式阻塞 PR #8 最终合并。A10 影响单机显示接口完整性，应在完整迁移验收前解决。A11 属于极限输入/长时间运行的剩余风险，不声称已做无界数值安全证明。

### 证据来源严格分层

1. **旧版事实**：`legacy-desktop/src/edu/hitsz/` 的 `Game.step`、三个难度子类、实体、策略、工厂、道具；以及桌面 29 项和 M00A 58 项几何回归。旧代码有全局随机数和极限整数缺陷，不能将这些缺陷当成应复制的玩法。
2. **课程要求**：本机正式 Lab1～Lab6 PDF；本学期根目录外的 `../任务书.md` 和仓库 `docs/REQUIREMENTS.md`。Lab1 第 6 页涉及射击周期方向，Lab2 第 3/9/10 页涉及两种工厂，Lab3 第 7 页涉及策略/Boss/掉落，Lab4 第 22 页涉及 JUnit，Lab5 第 18 页涉及火力时长恢复，Lab6 第 4/8/9/13 页涉及观察者、难度及主流程模板。已直接抽取 PDF 页面并目视核对 Lab6 第 13 页；图片保存在外部证据目录。
3. **已批准设计**：M00B 的几何、每局独立英雄、单调时间 8 秒/暂停续时、设计模式保留、困难英雄周期延长的方向；本次任务进一步明确每局 Random 与王牌 `Math.min(60, hp - 1)`。本次明确指示优先于早期 M00B 文本中仍写“待确认”的随机/炸弹条目。
4. **Cursor 实现选择**：困难射击固定 14、普通固定 20、敌机固定周期、到期检查先于该步射击、参数更新模板与世界循环分离。这些实现存在并不等于已获玩法或架构批准。
5. **尚未批准的新玩法**：友伤、归属、团队分、Boss 胜利、多人输入/重连/断线射击等均未实现、未定案。单机 Boss 击毁不会结束本局。

## B. 问题清单

下列路径在 `game-core/src/main/java/edu/hitsz/aircraftwar/core/` 下。行号为代码提交 `7da96bf` 的位置；修复前位置来自 `8d4e664`，完整映射见外部 `source-locations.txt`。测试位于同包 `src/test/java/`。

### A01 · P1 · 终局还能被外部写入口修改 · 已修复

- 位置：`world/CoreWorld.java:136,160,317,328,359,471,987`；PR #7 修复前 `moveHero:131`，PR #8 修复前 `moveHero:340`。
- 触发：致命敌弹后调用移动、加敌机/子弹、改血量或改射击周期。旧结果是终局坐标、列表或血量仍变化；`step()` 自己的结束检查不能保护其它入口。
- 依据：M00B 终局稳定性、本次任务明确要求“结束后的移动、生成、计分与事件”；这是接口生命周期缺陷，不能只因旧鼠标监听也漏了结束检查就保留。
- 修复：移动和暂停在终局忽略；配置/实体创建在终局抛 `IllegalStateException`，在创建对象或消耗随机数之前拒绝。PR #8 新入口补同样保护。原局不复活。
- 测试：`TerminalWorldTest` 2 项修复前均失败；`WorldLifecycleBoundaryTest.newMigrationEntryPointsAlsoRespectGameOver`。PR #7 修复提交 `49bfc0c`，PR #8 通过普通 merge 继承。

### A02 · P1 · 难度安装失败留下半套状态/绑定 · 已修复

- 位置：`difficulty/AbstractDifficultyRules.java:31`、`world/CoreWorld.java:240,532`；修复前 `apply:31`、`useDifficulty:228`。
- 触发：首次规则返回 0 射击周期、NaN 掉率；第二世界复用已绑定规则；动态更新抛异常。
- 错误：英雄已变成困难 800 血，静态参数已安装，世界/规则已占用；失败后不能重试。失败的 `step` 还消耗了一个 tick。与“非法配置不改变原状态”及世界独占规则冲突。
- 修复：先读完全部钩子并校验，再提交；成功后才绑定规则。动态倍率也先整体验证；规则配置失败恢复 tick。失败不消耗随机数。只处理合法扩展规则的返回值/异常，不承诺对主动重入并修改世界的恶意钩子提供事务沙箱。
- 测试：`DifficultyAtomicityTest` 6 项，包括静态/动态失败、共享规则拒绝后的重试、零血量缩放。原前 5 项全部失败，修复后全部通过；既有钩子调用顺序测试保持通过。

### A03 · P1 · 多个 Boss 与单个活跃引用脱节 · 已修复

- 位置：`world/CoreWorld.java:198,810`；修复前 `placeBossEnemy:191`。
- 触发：连续两次 `placeBossEnemy`。列表有两个 Boss，`activeBoss` 只指向第一个。第二个被击毁可加分却不执行三件掉落/击败事件/阈值更新。
- 依据：旧 `Game.spawnBoss` 用活跃标记保证单个 Boss；本次任务要求引用与列表一致。
- 修复：已有 Boss 时在工厂构造和随机取样前拒绝第二次放置。
- 测试：`WorldLifecycleBoundaryTest.duplicateBossPlacementIsRejectedBeforeConsumingRandomness`；多弹、阈值、边界掉落见 `AuditCombatBoundaryTest`。完整回归发现旧 `EnemyWorldRandomTest` 以第二个 Boss 消耗随机数；改用额外精锐敌机，保留隔离和轨迹断言，不放宽唯一性检查。

### A04 · P1 · 开局血量接口在战斗中成为任意回血接口 · 已修复

- 位置：`world/CoreWorld.java:341`；修复前 `:326`。
- 触发：受伤后或暂停中调用 `setHeroHitPoints`。旧结果重写当前/最大生命和血包上限，与其“只供战斗前配置”的契约不符。
- 修复：只允许第一步之前配置；终局也拒绝。没有新增回血/复活玩法。
- 测试：`WorldLifecycleBoundaryTest.initialHitPointsCannotHealAnAlreadyRunningOrPausedGame`；PR #7 另有 `TerminalWorldTest.hitPointsAreOnlyAnInitialConfiguration`。PR #7 无 tick 字段，用 started 标记；PR #8 合并时复用已有 elapsedTicks，未增加重复状态。

### A05 · P2 · 火力绝对截止时间比较不能正确处理时钟边界 · 已修复

- 位置：`world/CoreWorld.java:471,490,884,890`；修复前 `expireFireIfDue:839`。
- 触发：`nanoTime` 接近 `Long.MAX_VALUE` 时拾取，绝对 deadline 加法回绕；读到回拨时间后暂停会把剩余时间增加；局中换时间源会混用两个时间基准。
- 修复：按采样差值扣减剩余纳秒，允许有符号 long 正常回绕；回拨样本忽略且保留上一次有效基准；暂停保存余额，恢复重设采样基准；换源限于开局。相邻有效采样须小于 2^63 纳秒，这是差值计时的表示范围。
- 测试：`FireClockBoundaryTest` 3 项，覆盖回绕前/后、精确到期、回拨暂停和换源；原 `FireDurationTest` 5 项覆盖两种火力、8 秒前 1ns、刷新、暂停/恢复、无异步修改、两局隔离。修复未改变“射击前检查到期”的暂定顺序。

### A06 · P1（生命）/P2（极大经验） · int 加法回绕 · 已修复

- 位置：`entity/HeroAircraft.java:52,86`。
- 触发：合法的接近 int 上限生命在回血/升级时变成负数；19 点经验再加 `Integer.MAX_VALUE` 后经验回绕，停止升级。
- 修复：生命和经验中间运算用 long；经验保留连续升级后的准确余数。最大生命、当前生命和威力超过 int 表示范围时饱和到 `Integer.MAX_VALUE`。普通范围每级 +60 生命、+3 威力、冷却 -5/最低 25 不变，血包上限不变。极限饱和是数据表示保护，不是新增难度数值。
- 测试：`NumericBoundaryTest` 中回血、大经验连续调用、上限升级 3 项；`AuditCombatBoundaryTest.multiLevelExperienceUsesCurrentHpAndLeavesStartingBloodCap` 验证一次三级、当前血量和死亡后无收益。

### A07 · P2 · 积分/满场生成计数溢出 · 已修复

- 位置：`world/CoreWorld.java:612,737,761`。
- 触发：积分接近 int 上限再击毁，负分导致 `WorldView` 构造抛异常；满场生成计数达到上限后递增回绕，空位出现也不刷怪。
- 修复：分数 long 中间运算后饱和；生成计数达到最大值不继续递增，空位出现仍立即生成。普通 Boss 分差、奖励顺序不变；积分达到表示上限后不能再累积新 Boss 分差，此极端边界已明确而非回绕崩溃。
- 测试：`NumericBoundaryTest` 的 score 与 full-slot 两项，通过反射构造可达但需极长时间累积的边界，未将反射作为生产入口。

### A08 · P2 · 概率/倍率校验不完整 · 已修复

- 位置：`world/EnemySpawnProfile.java:20,54`、`entity/AbstractAircraft.java:79,87`、`world/CoreWorld.java:216,420,438`。
- 触发：负概率、阈值逆序、阈值超过 1 被接受；0、NaN、负生命倍率或很小的正倍率生成仍有效的零生命飞机，随后还可能射击。
- 修复：累积阈值满足 `0 <= ace <= plus <= elite <= 1`；缩放前拒绝不合法倍率/零生命结果；世界配置在生成前验证全部机型，失败不部分写入。正常向零截断和大正数 Java 转 int 的上限行为保留。
- 测试：`DifficultyAtomicityTest.probabilityThresholdsMustBeOrderedInsideTheUnitInterval`、零血倍率原子性测试及 `NumericBoundaryTest` 两项。周期<=0、负伤害/威力、初始生命<=0、非有限概率已有测试继续通过。

### A09 · P1 · 完整游戏流程模板不符合已批准结构 · 未修复，阻塞 PR #8 验收

- 位置：`difficulty/AbstractDifficultyRules.java:31`、`world/CoreWorld.java:532`。
- 证据：M00B_CONTRACT 第 182 行要求“抽象规则基类用一个 final 方法固定本节 D 的阶段顺序”；Lab6 第 9 页要求游戏主流程为骨架，第 13 页明确要求 action 模板。当前 `apply` 的固定骨架仅为参数安装/更新；Boss、生成、射击、移动、碰撞、清理、结束阶段完全在 final 类 `CoreWorld` 中，三个难度子类不继承完整主循环骨架。
- 结论：**参数更新确实使用了模板方法，不能说它只是射击策略；但也不能把参数模板等同于已批准的完整游戏流程模板。** 当前课程结构验收仍有缺口，不能通过新增数值测试消除。
- 最小方案（待评审，未实施）：让抽象游戏规则提供 `final advanceFrame` 固定现有阶段，三档子类只实现难度钩子；`CoreWorld` 保留唯一实体、Random、计时、计分所有权并委托该骨架。通过同包窄接口调用阶段，不暴露可变列表、不引入通用引擎。移动循环前后顺序用现有组合测试保护，再评审接口可见性。用户要求重大架构变化先报告，因此本次没有直接重写。

### A10 · P2 · 只读视图缺少单机 HUD 状态 · 待接口评审

- 位置：`world/WorldView.java:17`、`world/EntityView.java:19`、`entity/HeroAircraft.java:71`。
- `HeroAircraft` 已保存等级、经验、冲刺/无敌和冷却；世界不泄露英雄实体，这是正确的。但公开快照没有这些字段，既有迁移测试依赖反射读取英雄，客户端无法仅靠现有公开快照完整显示原版等级/技能状态。
- 建议增补小型不可变英雄状态视图（等级/经验/下级阈值/冲刺与无敌状态/冷却），不要返回英雄对象。字段语义与兼容构造应由双方审核。本次不替 Android 端设计 UI，也不把隐藏状态完整比较测试误称为公开序列化/恢复能力。

### A11 · P2 · 剩余边界与维护风险 · 明确保留

- `CoreWorld` 仍约 1,000 行；`mobEnemies` 是完整敌机列表的第二个索引，`bossActive` 与 `activeBoss` 重复。审计覆盖的创建、击毁、出界、炸弹和随机回放路径保持一致；这不是未来新增入口自动正确的证明。
- `elapsedTicks`、`nextEventId` 仍为 int（`CoreWorld:92,93,535,604`）。超出表示上限会回绕/触发快照或事件校验；未改成 long，以免未评审地改变公开 tick/event API。40ms 固定步达到 tick 上限约需 994 天；人工高频调用可更快到达。建议后续先定义容量耗尽行为，再做原子拒绝或兼容的 long 迁移。
- `FlyingObject.scaleSpeed/slow/freeze` 等独立可变实体 API 仍沿用较宽松旧语义；未穷举极端坐标/巨大速度的 int 位移溢出，不能把 HP/计分修复扩大宣称成“所有 int 与参数已安全”。本次标准难度配置不产生这些异常数值。
- 暂停会停止 step、移动输入、冲刺输入、生成/射击计数和难度递进；手工放置及部分配置入口仍是可信调用方的调试/构造能力，可在暂停时调用。它们不是已批准的多人输入协议。建议后续收口构造/调试接口，不在本次擅自改变全部调用约定。
- 本次只提出两项局部拆分方向：火力剩余时间封装为世界独占小对象；普通敌机视图从主列表筛选、Boss 活跃状态从单一引用派生。没有为类长度做大规模重构。

## C. 功能迁移对照与行为结论

下表中的旧类位于 `legacy-desktop/src/edu/hitsz`，新类位于 `game-core/src/main/java/edu/hitsz/aircraftwar/core`。测试除列出的新增项外，均保留原有 JUnit 断言。

| 功能 | 旧类/方法 → 新类/方法 | 逐项行为与批准情况 | 边界证据/剩余风险 |
| --- | --- | --- | --- |
| 五类敌机 | `aircraft/MobEnemy,EliteEnemy,EliteEnemyPLUS,SuperEliteEnemy,BossEnemy.forward` → 同名 `entity/*` | 普通/精英走共享移动并底部失效；精锐/王牌冻结优先、30 步/0.4 转向、边界钳到 1/511；Boss 40 步/0.15、只横移，无余量。工厂速度依次 `(0,10),(0,10),(2,10),(1,8),(2,0)`，基础 HP 30/30/30/30/180；难度覆写 | `EliteAndBossAircraftTest`、`EnemyWorldRandomTest`、完整回放；随机源替换为已批准的每局 Random，不能声称与旧全局 Math.random 的同 seed 轨迹一致 |
| 三种射击 | `strategy/*ShootStrategy.shoot`、`AbstractAircraft.shoot` → 同名策略/新飞机委托 | 直射 `y+2d, vy+5d`，offset 非零仅左右两发；散射横速 -2/0/2，英雄偏移 -20/0/20、敌弹 -10/0/10；环射 20 发，横速 `(int)(4*cos)`，纵速 `(int)(4*sin)+d`，不用射手速度。英雄威力30/d=-1，Boss威力4，其他敌机默认10/d=1 | `ShootStrategyTest`、`AircraftShootTest`、`CoreWorldShootTest`、生成当步射击测试；冻结/无效敌机不射击，计数在移动前推进，新弹当步移动一次 |
| 生成与工厂 | `Game.spawnEnemy/createEnemy`、`factory/*Factory.createAircraft` → `CoreWorld.spawnEnemies` 与五工厂 | 顺序为类型骰→x→y→工厂方向骰；阈值王牌→精锐→精英→普通；x直接为中心 `(int)(r*(512-width))`、y为 `(int)(r*768*.05)`；满场不清生成计数 | `MobEnemyFactoryTest`、`EnemySpawnAndShootTest`；新增阈值和满场计数边界。无全局玩法随机数 |
| Boss | `Game.spawnBoss/handleBossDefeat/postProcessAction` → `CoreWorld.spawnBoss/defeatBoss/step` | 达分差且容量有空位后在本步射击前生成，单只活跃；子弹击毁100分+20经验+升级奖励，之后更新lastBossScore；先BOMB再BOSS_DEFEATED；三件随机道具以间距20、中心夹到40～472；碰撞击毁不计分掉落，冲刺撞Boss仍致命；免疫炸弹/冰冻 | `BossLifecycleTest`、新增多弹与次步生成、边界三掉落、唯一性拒绝。不会因单机Boss击毁宣告多人胜利 |
| 三档难度 | `EasyGame/MediumGame/HardGame` 钩子 → `Easy/Medium/HardDifficultyRules` | 简单：HP1200，上限4，生成28，射击24，敌HP25，掉率.95，阈值.07/.25/.55，无Boss；普通：HP1000，上限5，生成max(10,20-step)，倍率1+.1step/1+.05step，Boss180/间隔100；困难：HP800，上限7，生成max(6,12-2step)，敌HP45/50/50/60，倍率1+.15step/1+.10step，Boss250*(1+.3召唤次数)/间隔120，掉率.7，阈值.13/.35/.65；递进每750活跃步 | `DifficultyRulesTest`、原子性6项。普通掉率.9、默认阈值.1/.3/.6。困难固定14/普通固定20仅兼容占位，动态射击未验收；完整模板见A09 |
| 五种道具 | `PropSimpleFactory.createProp`、`prop/*activate`、`Game.applyPropEffect` → 同名简单工厂/道具及 `CoreWorld.collectProps/applyProp` | 道具速度(0,3)、底部失效；血包30且不超开局HP上限；普通火力散射、超级火力环射；本步移动后拾取，拾取后失效并清理 | `PropEffectTest`、组合致命命中与血包。只有世界执行一次拾取；独立道具对象不是可重复调用安全的外部业务API |
| 观察者效果 | `AbstractProp.notifyObservers` 与各 `onBomb/onFreeze` → 同名通知/实体回调 | 炸弹杀普通/精英/精锐，王牌min(60,hp-1)、Boss免疫，敌弹消失；冰冻普通永久、精英100步、精锐75步、王牌125步×.5、敌弹125步、Boss免疫。只订阅仍有效敌机/敌弹，英雄弹不订阅；同步通知finally清订阅 | `PropEffectTest`、`AuditCombatBoundaryTest.bombSynchronouslyAffectsEveryEnemyTypeAndOnlyEnemyBullets`；二次炸弹不重复结算，冰冻最后一步不射击、不移动，下一步恢复 |
| 真实8秒火力 | `Game.scheduleFireReset/setPaused` → `CoreWorld.armFire/expireFireIfDue/setPaused` | 异步调度改为串行世界执行者读取注入单调时钟，拾取刷新完整8秒，暂停保存余额/恢复续计；已批准。射击前到期是尚未批准的确定性实现选择 | 8项时长/时钟测试；无异步线程写世界；边界与回拨策略见A05 |
| 冲刺/无敌 | `HeroAircraft.startDash/forward`、`Game.resolveAircraftCollisions` → 新英雄同名方法、`CoreWorld.resolveAircraftCollisions` | 冲刺6步，每步y-25/底限0；结束当步设6步无敌，减到4时复位，减到0当步开始冷却125/升级后降低。碰撞在forward之后，所以归零当步可致命。冲刺/复位前无敌撞掉非Boss；复位后无敌挡普通碰撞与敌弹；Boss例外。冲刺中拖动和重复冲刺被拒绝 | `DashProgressionTest`、新增敌弹/Boss/血包叠加与无敌最后一步；这些危险边界是旧规则，未擅自延长保护 |
| 经验/生命 | `HeroAircraft.addExperience/increaseHp` → 新英雄同名方法、血包上限字段 | 经验普通2/精英3/精锐4/王牌5/Boss20；阈值level*10+20，连续升级每级maxHp+60、当前HP+60但不超过maxHp、power+3、冷却-5最低25；开局血包上限独立不增长；死亡不再得经验/回血 | 原升级测试+大整数和一次三级测试；正常公式相同，非法/溢出保护见A04/A06 |
| 计分与掉落 | `Game.awardDefeat/grantKillExp/handleShotDefeat` → `CoreWorld.awardKill/dropPool` | 普通敌机10/Boss100、每升级200；精英3种、精锐4种不含冰冻、王牌5种；普通不掉，Boss固定3；炸弹和冲刺击毁有分经验无掉落。敌弹致命先返回，避免死后杀敌/回血。英雄弹结算早于机身撞击，因此死前本步已合法获得的分数保留 | 同步多弹、炸弹、致命命中、Boss次步阈值；新分数上限保护不改变通常分值 |
| 随机隔离/回放 | `Game.random` +旧敌机Math.random → `CoreWorld.random` 注入各工厂/实体 | 每个世界new Random(seed)，所有玩法骰子共用该局唯一源，无跨局静态Random；相同输入、时钟和调用顺序可复现 | `AuditFullReplayTest`：3种子×1000输入步，比较全部公开快照/事件及隐藏计数、余量、方向、火力、Random序列化状态；第三局额外取样不干扰。不是旧新版随机逐调用等价证明，也不是网络锁步/存档恢复 |
| 事件/快照 | `GameObserver`、旧实体列表 → `WorldEvent/WorldView/EntityView` | 有序事件为不可变事实，无实体回调引用；所有列表复制后unmodifiable，实体字段只含值；旧快照不随后续击毁/移动改变；当前Boss视图与主列表一致 | `CoreWorldViewTest`、`DeterministicReplayTest`、新增集合不可改与完整状态回放。公开快照不含内部所有状态，HUD缺项见A10；没有实现待批准身份/所有者/多人信封 |

### 循环顺序专项核对

旧 `Game.step:249` → 新 `CoreWorld.step:532`：活跃 tick → 难度更新 →（新Core暂定的火力到期检查）→ Boss → 敌机生成 → 英雄射击 → 敌机射击 → 英雄弹移动 → 敌弹移动 → 英雄移动 → 敌机移动 → 道具移动 → 敌弹命中 → 英雄弹命中 → 机身碰撞 → 道具拾取 → 失效清理 → 结束判断。

绘图、DamageText、音乐、排行榜弹窗没有进入核心。死亡目标在下一颗弹和炸弹结算中跳过；击毁与升级奖励先于Boss下次分差记录；当步Boss死亡不会在循环尾再召唤，下一步开头才检查。新增测试特别保留“未命中已死Boss的第二颗弹仍有效，可在下一步命中新Boss”，没有把测试误设成额外子弹自动消失。

## D. 设计模式核验

- **工厂方法：通过。** `AircraftFactory.createAircraft` → 五个具体工厂 → 对应飞机；世界先选择工厂再多态调用，不是把所有敌机创建藏在单个 switch 里。无参/显式HP校验，随机源归世界。
- **简单工厂：通过。** `CoreWorld.placeProp/awardKill/defeatBoss` → `PropSimpleFactory.createProp(Type,x,y)` → 五种道具；枚举顺序与旧掉落池一致。
- **策略：通过。** `CoreWorld.shootHero/shootEnemies` → `AbstractAircraft.shoot` → `ShootStrategy.shoot`；普通/超级火力通过 `setShootStrategy` 切换散射/环射，三种公式独立。
- **观察者：通过。** `CoreWorld.applyProp` 注册 `PropObserver` → `BombSupply/FrozenSupply.activate` → `AbstractProp.notifyObservers` → 实体自身的 `onBomb/onFreeze`；finally清理订阅。世界只组织目标/奖励，未用事件或一串类型判断替代全部效果回调。
- **模板方法：参数层通过，完整主循环结构未通过。** `AbstractDifficultyRules.apply` 为 final，固定静态/动态钩子顺序，三个子类覆写；真实存在模板，不与射击策略混称。但不满足M00B完整阶段骨架，见A09。

## E. Git、修复与发布状态

开工通过 GitHub 插件重新读取 PR 元数据与完整 diff，并核对本地祖先关系；推送前通过 SSH 443 再核实远端。

- main：`332fd419f57d9a45628289969fac43b610464e78`。本地 main 停在较早初始化提交，未切到它开发，未擅自更新它。
- PR #7 原HEAD：`c723c366af92de3fce7d0b57d0c760d8c87d8876`，Open/非Draft，base main，3个原提交、15个文件。
- PR #8 原HEAD：`8d4e66484de13736992b48394972247d326384e3`，Draft，base PR #7分支，8个原迁移提交、43个文件。
- 继承关系：main → PR #7原HEAD → PR #8原8提交；随后PR #7修复通过merge进入PR #8。原8提交、两PR历史均保留，无rebase/强推/自动合并。

新增代码/测试提交：

1. `49bfc0c42607e05dfade4df73aceca72edf9737b`，PR #7分支：终局写入保护与2项测试。
2. `6411255e6d315cba63951fdfc35f4913f5570a23`，PR #8分支：普通merge同步PR #7。冲突仅发生在共同修改的方法，保留完整敌机索引、冲刺与火力暂停逻辑。
3. `d5cdf117c3867a9b8cc69ca376c1572c6eb332b7`：难度原子性、生命周期、单Boss、阈值。
4. `33f544281d984c251f018ec08a223d1b7dc03297`：火力时钟回绕/回拨/换源。
5. `062d09c2ddb10571ae6eaa272a18554d4e5c46ca`：生命、经验、积分、计数和生命缩放。
6. `e42f436e5afc5d83f78121b22f8ee614fd32dbb6`：组合边界与完整状态回放。
7. `7da96bf822874730cf1bd6480df0e2fa1e17a88a`：旧随机测试改用符合单Boss不变量的额外实体。
8. `3a9a3d4dbc9316722057fbb77c4f9cbaff747c44`，PR #7分支：补齐开局生命入口保护，使PR #7可以独立验收。
9. `302f8ca66da253ae786e1211855900cfd70e36ca`，PR #8分支：普通merge继承上述测试与保护，复用已有tick判定，不保留重复started字段。

本报告与状态说明另以文档提交保存；其最终 SHA 见外部 `final-git-state.txt`（避免报告自引用其尚未生成的提交 SHA）。修改范围为5个生产Java文件、7个新增测试类、1个既有测试类及本目录文档；没有修改Gradle依赖/构建配置、协议或其它模块。

两分支代码已普通推送：PR #7 HEAD为`3a9a3d4dbc9316722057fbb77c4f9cbaff747c44`，PR #8代码验证HEAD为`302f8ca66da253ae786e1211855900cfd70e36ca`。本报告及状态说明的后续文档提交也会普通推送，最终远端核实记录见`final-git-state.txt`。不修改PR标题/描述、不发送评论、不解除Draft、不合并。工作区原有课程ZIP和`未命名/`未暂存、未删除。

## F. 验证与原始证据

证据目录（仓库外）：

`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/astra-20261111/`

原M08证据保持原位置：

`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m08/`

直接解析每个JUnit XML的suite属性和实际testcase节点，没有只相信摘要：

| 验证对象 | XML suite数 | tests / testcase | failure / error / skipped |
| --- | ---: | ---: | ---: |
| 既有M08原始证据 | 23 | 220 / 220 | 0 / 0 / 0 |
| PR #7原HEAD本次重跑 | 14 | 166 / 166 | 0 / 0 / 0 |
| PR #7最终修复后 | 15 | 169 / 169 | 0 / 0 / 0 |
| PR #8最终Core | 30 | 253 / 253 | 0 / 0 / 0 |
| 桌面原回归 | 3个引擎suite | 29 / 29 | 0 / 0 / 0 |
| 原几何特征回归 | 3个引擎suite | 58 / 58 | 0 / 0 / 0 |

新增33项：TerminalWorld 3、DifficultyAtomicity 6、WorldLifecycleBoundary 3、FireClockBoundary 3、NumericBoundary 7、AuditCombatBoundary 8、AuditFullReplay 3。参数化回放按3个case计数，不按1个方法计数。M00A的13种尺寸、30行碰撞CSV及原几何行为由原58项与Core碰撞/目录测试覆盖。

实际命令与结果：

- `cd game-core && ./gradlew clean test`：成功；随后 `./gradlew build`：成功，后者复用已完成test任务，未虚报又执行253次。
- `JUNIT_JAR=.../junit-platform-console-standalone-1.11.4.jar ./tools/migration-baseline/run.sh all`：成功；旧源码在独立临时目录编译/运行，生成数据未写回旧版。两个空引擎suite保留计数，没有当成额外用例。
- JDK：Temurin **21.0.13+9-LTS ARM64**；Gradle **8.14.3**；`build.gradle`的toolchain21及`options.release=11`均保留。`compile-toolchain.log`核实实际编译器路径。
- 扫描全部 **45个生产class**，major version集合为 **{55}**；`javap-CoreWorld.txt`保留原始输出。
- `jdeps -summary`：`game-core-0.1.0-SNAPSHOT.jar -> java.base`；类级依赖另存`jdeps-classes.txt`。生产代码未引用AWT、Swing、Java Sound、Android或Spring，也没有生产`List.of/copyOf`调用。新增测试中的JDK集合便捷方法仅在test源码，不打入JAR。
- `git diff --check`：通过。受保护目录与协议相对基线无差异。
- 构建首轮因沙箱不能写`~/.gradle`锁文件失败，按授权使用已有缓存重跑成功；SSH默认沙箱首次解析失败，允许网络后SSH443核实成功。不是代码失败。
- 保留修复前红灯证据：PR #7的2项失败、PR #8最初边界11项中10项失败、数值7项全部失败。第一次全量252项有1项旧多Boss测试失败，证据见`core-first-full.log`/`core-first-full-xml`；修正测试场景后252项全绿；最后补入PR #7开局血量回归并再次全量执行，最终253项全绿。火力回绕测试后来补充回绕前1ns断言，最终通过，不把初版未覆盖的断言伪称为已观察到的红灯。

关键证据文件：`junit-counts.json`（逐suite明细）、`core-final-xml/`、`pr7-baseline-xml/`、`pr7-final-xml/`（第一轮168项另存`pr7-fixed-xml/`）、`desktop-regression-xml/`、`core-clean-test.log`、`core-build.log`、`bytecode-check.txt`、`source-locations.txt`和`final-git-state.txt`。

### Android兼容性边界

静态检查中涉及的较新Java API已按Android官方API表核对：[Double.isFinite](https://developer.android.com/reference/java/lang/Double#isFinite(double))、[LongSupplier](https://developer.android.com/reference/java/util/function/LongSupplier)、[Collection.removeIf](https://developer.android.com/reference/java/util/Collection#removeIf(java.util.function.Predicate))均自API24提供，低于minSdk26。快照用Collections包装拷贝，没有假定API26具有List.copyOf。

本机标准Android SDK platforms目录不存在，本轮没有安装SDK、构建Android模块、跑D8/R8、模拟器或真机。Java11字节码和java.base依赖证明的是JVM构建边界；**不证明Android API26运行、触控、生命周期、音效或性能通过**。同seed回放只在本机JDK完成，Math三角函数经int截断的跨运行时一致性也没有实机对照。

## G. 待批准规则与停止边界

1. 困难英雄射击周期应延长的方向已确认；具体公式未确认。固定14不能当作最终要求。
2. 普通英雄周期是否动态变化未确认；固定20仅兼容旧常量。敌机周期方向/最终动态公式仍须确认，不能用实验一/六的差异自行定稿。
3. 火力到期与同一步射击先后仍待确认。当前先检查到期，再射击，测试验证自洽而非替代玩法批准。
4. 完整游戏循环模板的结构调整按A09提出评审；公共快照HUD字段按A10评审。未据此改造服务端或Android。
5. 多人友伤、归属、团队计分、Boss胜利、断线射击、序号及恢复协议未开发。已批准每局Random不等于双人锁步已完成。
6. 跨平台运行只完成静态检查；Android最低API设备验收、跨JVM/ART完整轨迹、长时间容量耗尽和任意恶意参数均未完整验证。

停止在可供开发人员审查的提交与现有PR状态。PR #7可单独评审最小修复；PR #8保持Draft等待结构及规则决策。未自动合并任何PR，也没有宣称整个Android项目或单机迁移全部正确。
