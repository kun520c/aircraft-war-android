# M03–M08 单机规则迁移状态

本文件记录 `feature/core-legacy-completion` 相对 PR #7（`feature/core-02b2-shoot-factory`）补上的单机规则。服务端、Android 界面和 `docs/PROTOCOL.md` 没有改。

## 2026-11-11 M12 最新状态：单机 Core 迁移封板

完整逐文件清单、发现、迁移矩阵和最终证据见 [M12 全量终审报告](M12_FINAL_CORE_AUDIT.md)。本节为 2026-11-11 M12 时点的最终状态，以下各节保留各自历史结论。PR #8 后续已合入 main；最新 Git 与多人边界见 [D01 收据](../server/DOCUMENTATION_ALIGNMENT_20261115.md)。

- 全部 **47个生产Java文件、38个测试类** 已逐项审查。两项P1已修复：直接apply绕过难度绑定，以及WorldView拒绝合法JDK不可变列表。未留下正常单机路径P0/P1。
- 局部修复极端碰撞中间算术，删除Boss重复布尔状态、统一快照复制，校正过时注释并加强公开路径测试。未增加公共API、改变课程设计模式或重写世界循环。
- 三档正式周期及M10火力先到期后射击规则保留；普通英雄固定20与Lab1部分表述不一致，继续作为课程人工确认项披露。
- Core最终 **403项 = 原395项 + 新8项**，38个suite；桌面29项、几何58项，全部0失败/错误/跳过。额外9场景、14,400步前后回放指纹一致；build通过，51个生产class均major55、公开及protected签名不变，jdeps仅java.base。
- **旧版 Java 单机 Game Core 的迁移与工程级代码审查完成，达到单机核心逻辑封板条件。** PR #8具备最终人工合并的技术条件，保持Draft、未合并；最终远端一致性与SHA见独立证据，不自动解除Draft。
- Android API26设备/渲染/触控/生命周期、服务端多人同步/身份/归属/友伤/断线及实机平衡仍属后续任务。本轮未修改这些模块或协议。A11的int tick/事件容量与极端位移风险保留，不宣称无限运行或所有平台兼容已验证。
- 证据目录：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m12-20261111/`，含全量XML、红绿复现、差分回放、API/依赖和Git/PR核验。最终交付以其中`final-git-state.txt`与`final-pr-state.json`为准。

## 2026-11-11 M11 阶段状态：单机射击参数已冻结（历史）

完整规则、课程差异、测试及交付清单见 [M11 规则冻结报告](M11_RULE_FREEZE_REPORT.md)。本节保留M11时的状态；下文及 M00B、Astra、M09、M10 报告保留各阶段原始记录，不将历史待定状态改写为当时已批准。

- 正式无参默认周期（`s = floor(有效逻辑秒/30)`，每750步递进）：简单英雄/敌机固定24；普通英雄固定20、敌机 `max(14,20-s)`；困难英雄 `min(24,14+s)`、敌机 `max(8,14-s)`。普通敌机/困难敌机在180秒达到下限，困难英雄在300秒达到上限。原双策略注入保留。
- **普通英雄固定20是本次批准的工程配置，与Lab1部分表述不完全一致，课程验收须保留差异供人工确认。** 不修改课程原件，不重新引入旧困难英雄缩短周期。
- 火力到期先于本步射击继续为已批准规则；真实8秒、暂停续时、每局Random、射击计数、完整final流程模板及五种设计模式均保留。
- Core全量 **395项**（原374项保留/按批准公式更新，新增21个用例）、桌面29项、几何58项全部通过，0失败/错误/跳过。三档各三种子的完整回放跨两次递进并结束；build、Java11全部51个class major55、仅java.base及范围检查通过。
- PR #8仍在原分支 `feature/core-legacy-completion`，面向main，保持Draft、未合并。单机Core具备进入最终人工合并验收的技术条件；最新完整SHA、远端一致性及实时PR状态见仓库外证据。
- Android API26实机、服务端多人房间/同步、身份/归属/友伤/断线/多人Boss胜利尚未完成；A11极限容量和极端数值风险保留。没有启动Android、服务端或多人开发。
- 仓库外独立证据：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m11-20261111/`。

## 2026-11-11 M10 阶段状态（历史）

完整规则对照、候选参数、测试及文件清单见 [M10 射击周期报告](M10_SHOOT_CYCLE_REPORT.md)。本节保留M10当时的批准状态，当前状态见上方M11节；Astra历史审计原文不改。

- **已批准**：困难英雄射击周期随递进延长；每个有效步射击前检查火力到期，到期先恢复直射；真实经过时间 8 秒、暂停保存余额、恢复续时；每局独立 Random；既有射击策略和完整流程模板继续保留。
- 新增不可变的 `IncreasingShootCycle`、`DecreasingShootCycle`，保留 `ShootCycleRule.cycle(int)` 和 `FixedShootCycle`。普通模式新增双策略构造注入，困难模式复用已有注入。默认双方周期仍为简单 24、普通 20、困难临时兼容 14。
- 困难固定 14 不是最终动态规则。困难增量/上限、普通英雄是否递进、敌机最终递减数值及多人规则仍未批准；具体候选只在 M10 报告中。
- Core clean test **374 项**全部通过：原 289 项保留，新增 85 项。桌面 29 项、几何 58 项重新通过；build、JDK21/Java11 major55、仅 java.base、范围和空白检查通过。
- PR #7 已普通 merge 到 main（`71f6e7770f122d159a363a4a8729c491fc63380e`）；M10 追加在 PR #8 原分支 `feature/core-legacy-completion`，PR #8 面向 main，保持 Draft。
- 仓库外日志及 XML：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m10-20261111/`。最终 HEAD/远端和 PR 实际状态见其中 `final-git-state.txt`、`final-pr-state.json`。

## 2026-11-11 M09 阶段验收状态（历史）

完整实现、源码位置、API 兼容说明、文件清单及实际证据见 [M09 完成报告](M09_FINALIZATION_REPORT.md)。以下保留 M03–M08 和第一轮审计的历史记录。

- A09 已修复：`AbstractDifficultyRules.final advanceFrame` 明确固定完整游戏阶段，三档难度真实继承；`CoreWorld.step` 通过私有执行上下文委托骨架，世界状态所有权不变，未公开阶段操作。未配置难度的测试世界同样复用此骨架。
- A10 已修复：新增只含 12 个基本类型字段的深不可变 `HeroStatusView`，从 `WorldView.getHeroStatus()` 读取等级、经验、威力、冲刺、无敌、冷却、复位前状态及血包上限。CoreWorld 快照始终提供完整值；旧手工视图构造保留，缺少 HUD 时返回 null。
- Core 最终 clean test 共 289 项，0 失败/错误/跳过；原 253 项全部保留，新增 36 项。桌面 29 项、几何 58 项本轮重新执行通过。build、JDK21/Java11 major55、仅 java.base 检查通过。
- A09 与 A10 分别提交为 `55c43f3`、`4e20381`，文档独立追加提交；全部进入原 PR #8 分支，保持 Draft，PR #7 未修改。旧审计报告保持原文，不覆盖历史缺陷记录。
- 动态射击公式、火力先到期后射击的最终玩法批准仍待确认；A11 剩余风险和 Android API26 实机未验收状态仍保留。没有修改旧桌面、服务端、Android 或协议。
- 本轮仓库外证据：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m09-20261111/`，最终 HEAD 和远端状态见其中 `final-git-state.txt`。

## 2026-11-11 独立审计更新

本节为第一轮独立审计时的验收状态；下文保留原迁移记录。完整发现、旧新映射、修复提交与证据见 [Astra 独立审计](ASTRA_CORE_AUDIT_20261111.md)。

- PR #7 已在自身分支补终局/开局生命边界，169 项通过；PR #8 通过普通 merge 同步，原8次迁移提交和PR历史保留。
- PR #8 修复难度配置部分提交、重复Boss、局中重设初始HP、火力时钟边界、生命/经验/积分及生成计数溢出、非法概率/生命倍率。新增33项回归，最终Core共253项，0失败/错误/跳过；桌面29项、几何58项重新执行通过，旧M08的220项XML也已逐suite/case核对。
- **PR #8 继续Draft。** 参数更新的`AbstractDifficultyRules.apply`确实是模板方法，但完整游戏阶段仍在`CoreWorld.step`，尚未满足M00B要求的完整主流程模板；此架构偏差未未经评审重写。公开快照缺少等级/经验/冲刺冷却等HUD状态，留待接口评审。
- 困难/普通/敌机动态射击公式与火力到期相对射击顺序仍未批准。JDK21、Java11字节码major55和java.base依赖检查通过，不代表Android API26设备运行通过。
- 本次证据在仓库外`aircraft-war-core-migration-evidence/astra-20261111`。没有自动合并或解除Draft，也没有改动服务端、Android和协议。

## 原始设计模式记录（M03–M08）

- 工厂方法：`AircraftFactory`，以及 `MobEnemyFactory`、`EliteEnemyFactory`、`EliteEnemyPLUSFactory`、`SuperEliteEnemyFactory`、`BossEnemyFactory` 的 `createAircraft`。
- 简单工厂：`PropSimpleFactory.createProp`。Boss 掉落和本局生成都走这个入口。
- 策略：`ShootStrategy`，`StraightShootStrategy`、`ScatterShootStrategy`、`CircleShootStrategy`。英雄用 `setShootStrategy` 替换弹道。
- 观察者：`PropObserver`。`BombSupply` / `FrozenSupply` 在 `activate` 里同步通知并清空订阅。普通、精英、精锐、王牌、Boss 和敌弹各自实现 `onBomb` / `onFreeze`。
- 模板方法：`AbstractDifficultyRules.apply` 是 `final` 骨架。`EasyDifficultyRules`、`MediumDifficultyRules`、`HardDifficultyRules` 只覆盖钩子。状态仍在 `CoreWorld`。

## 已按旧代码迁入

- 五类敌机的生命、速度、出生和互不相同的移动。精锐、王牌钳制，精英反弹，Boss 不走基类共享 `move()`。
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

## 原始 M08 验证范围

`game-core` 的 Gradle 测试、`javap` 主版本和 `jdeps` 输出放在仓库外的 `aircraft-war-core-migration-evidence/m08`。没有做 Android API 26 真机验证。`legacy-desktop` 的 Swing 回归没有在本轮重新执行。
