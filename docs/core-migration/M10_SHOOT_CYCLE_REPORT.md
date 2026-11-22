# M10｜射击周期规则实现与火力时序冻结

> **历史记录说明（2026-11-15）**：本文的“当前”“Draft”“尚未合并”及实现范围保留撰写时点。PR #7/#8 后续已合入 main；多人增量与最新 Git、验证边界见 [D01 文档对齐收据](../server/DOCUMENTATION_ALIGNMENT_20261115.md)。本文不代表 Android 设备或多人功能已验收。

日期：2026-11-11（Asia/Shanghai）。范围：`game-core/` 及本目录的三份状态文档。机制及回归已完成，PR #8 保持 Draft 等待最终验收。候选动态数值没有进入无参默认配置。

## 1. Git 基线与交付状态

- 仓库：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android`。
- 工作分支：`feature/core-legacy-completion`；开工本地与远端 HEAD 均为 `47bb414444f59e382afe016aa99c660da9fe3a7c`。
- main：`71f6e7770f122d159a363a4a8729c491fc63380e`。GitHub 核实 PR #7 已合并，该 SHA 是普通 merge 提交；本轮不修改 main。
- [PR #8](https://github.com/kun520c/aircraft-war-android/pull/8)：Open、Draft、未合并，base main；开工及推送前检查均无合并冲突。
- `5fa8812127346a71ca4d310d98cb20c781ff936d`：新增递增/递减规则及固定周期回归。
- `d47079aed2460437d9e3c9d513253fee1719475e`：普通难度注入、困难规则说明及真实循环集成测试。
- `870cb30a4b331f880a51a23edeebe4da7ae666d0`：火力批准状态与明确的到期时序测试；也是最终代码验证 HEAD。
- 本报告和两份状态说明为第四个文档提交。最终交付 HEAD 为该提交；为避免文档自引用尚未生成的 SHA，最终完整 SHA、普通推送结果及远端核实写入仓库外 `final-git-state.txt`、`final-pr-state.json`。

只显式暂存本轮必要文件，保留原迁移、审计和 merge 历史。没有创建其他 PR，没有强推、自动合并或解除 Draft。原有未跟踪课程 ZIP 和 `未命名/` 未暂存、移动或删除。

## 2. 课程材料、旧代码、用户决策与当前配置

直接读取并渲染核对上学期正式 PDF：

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/pdfs/实验一实验指导书2026.pdf`：物理第 6 页，游戏难度设定（2）（3）。
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/pdfs/实验六实验指导书.pdf`：物理第 8 页 §4.2.1，第 9 页主流程模板要求，第 13 页迭代清单。

两份 PDF 的 SHA-256 均与上学期 `Lab1.zip`、`Lab6.zip` 中正式指导书成员一致。没有修改或重新打包课程材料。页面文本和四张渲染图保存在本轮仓库外证据目录。

| 规则 | 正式指导书 | 旧桌面实际实现 | 已确认用户决策 | 本轮默认行为 | 推荐方案（仍待批准） |
| --- | --- | --- | --- | --- | --- |
| 简单双方周期 | Lab6 第8页：简单不随时间变化；指导书不规定24 | EasyGame 为24，敌机继承 Game 的英雄周期 | 保留明确旧值 | 固定24 | 继续固定24，无需动态化 |
| 普通英雄周期 | Lab1 第6页：普通也延长；Lab6 第8页普通递进项只列生成周期、速度、血量 | MediumGame 固定20 | 本轮不得认定必须动态 | 固定20，可显式注入 | 优先保留20；若决定采用Lab1方向，备选 min(24,20+s) |
| 困难英雄周期 | Lab1 第6页明确延长；Lab6 第8页列为递进项，未规定方向 | HardGame 为 max(8,14-s)，实际越打越快 | **延长方向已批准**，具体增量、上限未批准 | 临时固定14，绝非最终动态规则 | min(24,14+s) |
| 普通敌机周期 | Lab1 第6页要求缩短；Lab6 第8页普通未列射击递进 | Game 默认等于英雄周期，即20 | 本轮实现可配置缩短机制，最终数值未批准 | 固定20，可独立注入 | max(14,20-s)，是否启用须连同普通模式方案确认 |
| 困难敌机周期 | Lab1 第6页要求缩短；Lab6 第8页列为递进项但无方向/数值 | 默认共享 HardGame 的 max(8,14-s) | 可配置递减机制，最终数值未批准 | 临时固定14，可独立注入 | max(8,14-s)，这是候选，不因旧代码采用便自动获批 |
| 火力到期顺序 | 本次射击周期章节没有规定同一步顺序 | Game 用调度线程投递 Swing 回调，未在 step 中保证先后 | **每个有效步先检查到期，恢复直射，再射击** | 已按批准顺序执行 | 无待定项；真实8秒、暂停余额及恢复语义保留 |

差异结论：旧 HardGame 的英雄缩短公式与 Lab1 及已批准方向相反，不能迁入新默认规则；Lab6 对普通模式的列项差异不能被解释为已再次批准普通动态射击。本轮保留兼容默认并提供可选机制。

## 3. 实现与接口兼容

`ShootCycleRule` 仍只有 `int cycle(int difficultyStep)`；原签名及 `FixedShootCycle` 实现不改，已有 lambda/自定义实现继续可用。新增：

- `IncreasingShootCycle(initialCycle, increment, maxCycle)`：`min(maxCycle, initialCycle + increment * step)`。初值、增量必须正，上限不得小于初值，负 step 抛异常。
- `DecreasingShootCycle(initialCycle, decrement, minCycle)`：`max(minCycle, initialCycle - decrement * step)`。初值、减量、下限必须正，下限不得大于初值，负 step 抛异常。

两个类均 final、字段 private final，不保存世界或递进状态。先将乘法提升为 long，钳制后转 int。任意非负 int step 与正 int 参数的乘积及加减均在 long 范围内，结果保持正整数并单调饱和。初值等于边界也合法。不同世界可以复用这些不可变数值策略，但不得复用有绑定状态的 `AbstractDifficultyRules` 对象。自定义策略应无副作用；原子性承诺不包含恶意重入或主动修改世界的回调。

- **EasyDifficultyRules**：不改，继续双方固定24。
- **MediumDifficultyRules**：保留无参构造，显式创建两份固定20策略；新增双 `ShootCycleRule` 构造，分别委托英雄/敌机周期，null 提前拒绝。
- **HardDifficultyRules**：复用已有双策略构造，可传英雄递增、敌机递减；无参仍为双方固定14，代码明确标注临时兼容状态。

`AbstractDifficultyRules.apply()`、`advanceFrame()`、`CoreWorld` 的战斗阶段、计数器和火力算法均没有功能改写。它们只同步必要注释。没有改 Boss、生成、碰撞、道具、冲刺、经验、积分、每局 Random 或五种设计模式。

## 4. 完整循环、750 步边界与配置原子性

首次 `useDifficulty()` 在 tick0 安装 step0。活跃 `step()` 先加 tick，再通过原参数模板更新本步周期，然后检查火力到期，继续 Boss、生成、英雄射击、敌机射击、子弹移动、实体移动、碰撞、拾取、清理和结束判断。暂停/终局不进入这些阶段。

递进继续使用 `elapsedSeconds = floor(tick * 40 / 1000)`，普通/困难 `s = floor(elapsedSeconds / 30)`，因此750个有效步对应30个逻辑秒。动态规则在第750步射击前更新，并非第749步提前更新，也非等到第751步。

`DynamicShootCycleIntegrationTest.injectedRulesChangeExactlyAt750And1500ActiveTicks` 对普通和困难各执行一次真实连续循环，测试探针为英雄 `(7,3,20)`、敌机 `(19,3,7)`，期望值逐项写明：

| tick | 逻辑秒 | s | 英雄周期 | 敌机周期 |
| ---: | ---: | ---: | ---: | ---: |
| 0、1 | 0 | 0 | 7 | 19 |
| 749 | 29 | 0 | 7 | 19 |
| 750 | 30 | 1 | 10 | 16 |
| 751 | 30 | 1 | 10 | 16 |
| 1499 | 59 | 1 | 10 | 16 |
| 1500 | 60 | 2 | 13 | 13 |

测试用静止、远离弹道的普通敌机占满生成容量，防止随机战斗提前结束；不跳过主循环阶段，不反射改 tick。只读反射用于核对私有计数器。保留原 `GameFlowTemplateTest` 和组合战斗回归，以覆盖阶段顺序及实际生成、碰撞等路径。

原子性验证包含普通/困难、非法返回值及主动抛异常：首次失败不安装静态参数、不占用规则或世界；第750步失败退回tick749，旧英雄/敌机/生成周期和倍率均保持，生成/射击计数与时钟读取次数不变。修复测试探针后重试同一步成功。

## 5. 射击计数器证据

`changedCyclesPreserveCountersAndApplyBeforeThisStepsShooting` 在普通/困难各实际推进：

- tick749 时双方周期1000，计数749。
- tick750 时英雄变2000，保留计数至750，不射击；敌机变2，即使累计计数远大于周期仍只发一轮并清零。
- tick751 敌机计数1，无新弹；tick752 再发一轮、清零。精英首发子弹在生成当步由y102移至y117。
- 英雄在tick1999仍保留计数1999；tick2000首次发射并清零，新弹当步移至y678；tick2001计数1，无第二发。

`bothCountersAlsoHandleDirectShorteningAndLengtheningWithoutReset` 同时验证两个计数器先缩短后延长：20步周期累计10后改3，下一步只一轮；发射后累计1再延长至5，累计到5才再次触发。该测试检查世界配置入口，不定义任何难度的正式数值。

暂停测试在tick749反复调用1000次step仍保持tick和计数，恢复后正好进入tick750。终局测试在tick749死亡，后续1000次step无射击、无递进、无事件，计数保持。

## 6. 正式批准的火力时序

**到期检查先于本步射击，现为正式批准规则，不再待确认。** 原真实经过时间8秒、暂停保存剩余时间、恢复继续、再次拾取刷新8秒以及每局独立时钟全部保留，没有用200个逻辑步替代8秒，也没有引入计时线程。

新增 `ApprovedFireExpirationOrderTest` 12项全部使用注入假时钟：

- 普通火力与超级火力各在8秒前1ns、正好8秒、8秒后1ns构造恰逢射击计数到点的逻辑步，共6项。前1ns分别发3/20颗；到期及之后均仅1颗直射。核对新弹本步坐标和下一步位移，证明当前弹道和当步移动。
- 两种火力各在3秒暂停，暂停至100秒不推进步数或发弹；恢复后剩5秒，在105秒前1ns仍强化，105秒到点的射击先恢复直射，共2项。
- 两种火力各在第7秒再次拾取同类道具，旧第8秒仍强化，第15秒前1ns仍强化，第15秒恢复，共2项。
- 两个世界分别到期，互不推进/影响，1项；暂停step不读取时钟，1项。

原 `FireDurationTest` 5项和 `FireClockBoundaryTest` 3项全部保留，包括切换火力种类、回绕、回拨、暂停余额和换源限制。仅前者的历史批准状态注释更新，旧断言不变。

## 7. 候选周期参数（只在报告中，未启用）

下表的 `s` 每750个活跃步加一。按外部调度理想40ms/步，周期C对应间隔40C毫秒、频率25/C轮每秒。轮数不等于弹数：直射/散射/环射每轮分别1/3/20颗，敌机还受机型、冻结和存活影响。卡顿导致逻辑步不足时实际墙钟频率降低；火力8秒仍来自独立单调时钟。

| 用途 | 候选公式 | 初始 → 边界 | 名义轮次频率 | 到达边界的活跃逻辑时长 | 建议及理由 |
| --- | --- | --- | --- | --- | --- |
| 简单双方 | 固定24 | 960ms | 1.042轮/秒 | 不递进 | 保持简单档稳定体验 |
| 普通英雄，优先建议 | 固定20 | 800ms | 1.250轮/秒 | 不递进 | 保留旧兼容及Lab6列项，待解决材料差异 |
| 普通英雄，可选动态 | min(24,20+s) | 800 → 960ms | 1.250 → 1.042 | 120秒 | 若确认采用Lab1方向，每30秒只延长40ms，最终降频16.7% |
| 困难英雄，建议 | min(24,14+s) | 560 → 960ms | 1.786 → 1.042 | 300秒 | 初期沿用14；每30秒+1步，降频上限41.7%，避免与既有HP/速度递进同时过快压低输出 |
| 困难英雄，更强备选 | min(24,14+2s) | 560 → 960ms | 1.786 → 1.042 | 150秒 | 同一上限但两倍速度变慢；适合更短对局，建议先玩测再决定 |
| 普通敌机，候选 | max(14,20-s) | 800 → 560ms | 1.250 → 1.786 | 180秒 | 温和增加压力，是否启用须连同普通递进范围确认 |
| 困难敌机，候选 | max(8,14-s) | 560 → 320ms | 1.786 → 3.125 | 180秒 | 保留旧敌机侧曲线作为可比较起点；上限增频75%，结合英雄降频需实玩评估 |

这些建议是基于周期换算、旧初值和现有生命/速度增长的工程判断，没有实机体验数据，不等于平衡验收。优先建议困难英雄+1而非+2；普通英雄保持20，敌机方案待批准后显式注入。无需先引入非线性算法；若后续确有非线性需求，可另增 `ShootCycleRule` 实现而不重写主循环。

## 8. 实际验证结果与环境

| 验证项 | 实际结果 |
| --- | --- |
| 新增 IncreasingShootCycleTest | 20项通过：明确整数期望、非法参数/step、大整数、饱和及单调性 |
| 新增 DecreasingShootCycleTest | 19项通过：下限、非法参数/step、大整数及单调性 |
| 新增 FixedShootCycleTest | 8项通过 |
| 新增 DynamicShootCycleIntegrationTest | 26项通过 |
| 新增 ApprovedFireExpirationOrderTest | 12项通过 |
| Core最终 clean test | **374 = 原289 + 新85**，0失败/错误/跳过 |
| 旧桌面回归 | 29项通过，0失败/错误/跳过 |
| 旧几何回归 | 58项通过，0失败/错误/跳过 |
| build | 成功；test任务UP-TO-DATE，未重复宣称执行374次 |
| Java/Gradle | Temurin 21.0.13+9-LTS，ARM64；Gradle 8.14.3；实际编译和测试均使用JDK21 |
| Java11兼容 | `options.release = 11` 保留；扫描全部51个生产class，major version全为55 |
| 平台依赖 | JAR的jdeps summary仅java.base，完整类级依赖已保存 |
| 差异及范围 | git diff --check通过；受保护目录、协议、旧CSV、Astra报告、Gradle构建配置均无差异 |

实际执行 `cd game-core` 后的 `./gradlew clean test`、`./gradlew build`，另附仓库外 init script 把JUnit XML直接输出仓库外；clean test带 `--info` 留存编译工具链证据。初期47项规则、56项接入及原模板、30项火力及模板定向测试也通过；这些是重叠验证，不能再加到374项总数中。旧版使用原 `tools/migration-baseline/run.sh all` 和JUnit Console 1.11.4，在独立临时目录编译/运行。

JUnit逐suite属性和testcase节点计数一致；基线比较使用多重集合，规范化参数化测试名称中的对象地址，原289项无缺失。旧测试源码只改FireDurationTest注释，没有删测试或降低断言。

初次火力新测试编译失败是错误假设EntityView提供速度getter；改为已有公开坐标及连续两步位移后通过。失败日志保留为 `fire-test.log`，通过日志为 `fire-test-verified.log`。初次默认沙箱SSH解析受限，获工具权限后通过已配置SSH443核实远端；Gradle使用已授权的既有缓存。无未解决测试失败。

## 9. 批准状态、遗留事项与明确回答

已批准：困难英雄周期延长方向；火力到期先于射击；真实8秒及暂停续时；每局独立Random；原射击策略及完整游戏循环模板保持。

尚未批准：困难增长幅度/上限及是否需非线性；普通英雄是否递进；敌机最终变化量及下限；多人战斗、归属和同步规则。候选参数等待开发人员批准并进行体验评估，PR #8 最终人工验收未完成。

**暂时不批准动态参数，Core仍能正常运行吗？能。** 通过三档无参难度得到明确兼容配置：英雄/敌机分别固定24/20/14。困难14是迁移期兼容配置，并不宣称已完成最终动态玩法验收。

**后续确定参数，能否只配置已有规则？能。** 对本报告的固定/线性递增/线性递减候选，只需开局构造对应 `FixedShootCycle`、`IncreasingShootCycle`、`DecreasingShootCycle` 并注入普通或困难规则，无需修改 `apply`、`advanceFrame` 或 `CoreWorld.step`。同一局仍不可在中途替换难度实例；不同局各自创建难度实例。

没有开展Android构建/设备验收或多人开发。JDK/字节码/jdeps通过不等于Android API26、ART轨迹、触控或性能通过。Astra A11的极长时间tick/event容量等历史限制保留；本轮只保证新增周期算法的int参数运算不溢出。原PR正文保留较早迁移摘要，当前批准状态和测试证据以本报告及M03–M08最新状态节为准。

## 10. 交付文件与仓库外证据

正式报告路径：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M10_SHOOT_CYCLE_REPORT.md`。

完整执行日志、JUnit XML、PDF核对页面、JDK/字节码/依赖、范围及远端验证保存于：

`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m10-20261111/`

关键文件：`junit-counts.json`、`core-final-xml/`、`desktop-regression-xml/`、`core-clean-test.log`、`core-build.log`、`desktop-geometry.log`、`compile-toolchain.txt`、`bytecode-check.json`、`jdeps-summary.txt`、`jdeps-classes.txt`、`protected-paths.json`、`final-git-state.txt`、`final-pr-state.json`。基线既有XML副本明确标为 `baseline-existing-xml/`，不当作本轮重跑证据。

本轮源码、测试及文档的实际绝对路径清单如下。

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M03_M08_STATUS.md`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M09_FINALIZATION_REPORT.md`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M10_SHOOT_CYCLE_REPORT.md`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/DecreasingShootCycle.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/HardDifficultyRules.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/IncreasingShootCycle.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/MediumDifficultyRules.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/ShootCycleRule.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DecreasingShootCycleTest.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DynamicShootCycleIntegrationTest.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/FixedShootCycleTest.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/IncreasingShootCycleTest.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/prop/ApprovedFireExpirationOrderTest.java`

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/prop/FireDurationTest.java`
