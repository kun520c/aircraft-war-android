# M09｜完整主流程模板与英雄 HUD 状态视图

> **历史记录说明（2026-11-15）**：本文的“当前”“Draft”“尚未合并”及实现范围保留撰写时点。PR #7/#8 后续已合入 main；多人增量与最新 Git、验证边界见 [D01 文档对齐收据](../server/DOCUMENTATION_ALIGNMENT_20261115.md)。本文不代表 Android 设备或多人功能已验收。

日期：2026-11-11（Asia/Shanghai）。范围：`game-core/`、`docs/core-migration/`。A09、A10 已完成实现和本地回归；PR #8 保持 Draft，等待人工验收。本报告不代表未批准玩法、Android 设备运行或多人规则已经验收。

历史问题以 [Astra 独立审计 A09–A11](ASTRA_CORE_AUDIT_20261111.md) 为准，原报告没有重写。修改前结构分析先保存于仓库外 `m09-20261111/structure-plan.md`；下文记录最终实现。

## 1. Git 基线、提交及 PR

仓库实际路径：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android`。

- 开工分支：`feature/core-legacy-completion`；本地与远端 HEAD 均为 `5ed19b3c6a546a7a956ee7cce169dbb05f139290`。
- `origin/main`：`332fd419f57d9a45628289969fac43b610464e78`。
- [PR #7](https://github.com/kun520c/aircraft-war-android/pull/7)：Open、非 Draft、未合并，base `main`，HEAD `3a9a3d4dbc9316722057fbb77c4f9cbaff747c44`。本轮没有修改或重新提交其既有代码。
- [PR #8](https://github.com/kun520c/aircraft-war-android/pull/8)：Open、Draft、未合并，base `feature/core-02b2-shoot-factory`。全部 M09 提交追加在其现有分支，不创建第三层 PR。
- A09：`55c43f3c71a83efcf6b403cbe1161d4ee94b9193`，`refactor(core): align full game loop with template method`。
- A10：`4e20381492c48a5aff7f15c85c60e614616a770c`，`feat(core): expose immutable hero status view`。
- 本报告及状态更新单独提交。该文档提交即本轮最终 HEAD，其完整 SHA 和推送后远端/PR 核实值写在仓库外 `final-git-state.txt`、`final-pr-state.json`，避免提交内自引用尚未生成的 SHA。

开工无未提交的已跟踪改动。课程 ZIP 和 `未命名/` 是原有未跟踪参考资料，未暂存、未删除。保留 Cursor 的 8 次迁移提交、Astra 修复及两次 merge 历史；逐个祖先检查见 `ancestry-check.json`。仅显式暂存本轮文件，普通 push，不 rebase、不强推、不合并、不解除 Draft。推送前再次核对 PR #7 未合并及 PR #8 目标分支不变；最终远端证据在上述文件中。

## 2. A09：真实主流程模板

### 原问题与方案比较

原 `AbstractDifficultyRules.apply(CoreWorld)` 是真实的参数模板：首次读取并安装静态配置，随后读取动态周期和倍率；所有参数先校验再提交，成功后才绑定规则。它没有组织生成、射击、移动、碰撞等游戏阶段。完整循环仍位于 `CoreWorld.step()`，所以原结构不能满足 M00B 所要求的完整主流程模板。

本轮比较了三种方式：把难度类移到 world 包能使用包级方法，但会破坏现有 import；把世界阶段改成 public 会扩大可变 API；保留现有包并使用窄执行上下文，则可以同时保持调用兼容性和状态封装。选择第三种，不引入通用引擎或第二套世界状态。

最终源码位置（行号以 M09 代码提交为准）：

- `game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java:37`：`public final WorldView advanceFrame(Frame frame)`，直接列出真实阶段与条件分支。
- 同文件第 77 行：`Frame` 抽象执行桥，阶段方法全部 `protected`，没有实体、列表、Random 或世界的读取入口。
- `game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java:536`：`step()` 选取本局规则并调用上述模板。
- 同文件第 545 行：`private final class WorldFrame`，适配世界内部操作；唯一新增的数据是当步事件列表，不保存游戏状态副本。
- 同文件第 651 行：私有 `UnconfiguredFlow`，仅继承同一流程，不安装任何难度参数。

`EasyDifficultyRules`、`MediumDifficultyRules`、`HardDifficultyRules` 均直接继承 `AbstractDifficultyRules`，继承的 `advanceFrame` 无法被覆写。模板在难度阶段通过上下文调用当前规则的 `apply`，继续使用三档原有数值钩子。它固定的是完整算法顺序，不是仅调用一个 `stepEverything()` 的空壳，也不只是保留参数模板来满足形式要求。按 M00B 已批准的课程结构，本轮已补齐该偏差；课程最终验收仍由人工完成。

### 修改前后调用链

修改前：`CoreWorld.step → 活跃检查 → tick++ → difficulty.apply → 世界内完整阶段 → snapshot`。抽象规则基类只负责参数层。

修改后：`CoreWorld.step → 当前规则继承的 final advanceFrame → 私有 WorldFrame 各阶段 → CoreWorld.snapshot`。未配置难度的世界也调用同一 `advanceFrame`，只在参数阶段跳过 `apply`，保留原零生成/射击周期与手工实体行为，不套用简单模式。

两者的有效步顺序相同：

1. 活跃门禁（暂停或终局直接返回空事件快照）。
2. 活跃 tick 加一；更新难度参数，失败则回退 tick 并抛出原异常。
3. 火力到期检查。
4. Boss 出场检查，然后生成普通敌机。
5. 英雄射击，然后敌机射击。
6. 英雄弹移动，然后敌弹移动。
7. 英雄移动，然后敌机移动，然后道具移动。
8. 敌弹命中；非致命才处理英雄弹命中、机身碰撞；机身非致命才拾取道具。
9. 清理失效敌弹、英雄弹、敌机、普通敌机索引、道具及 Boss 引用。
10. 结束判断并追加结束事件；复制不可变快照及有序事件。

事件仍在对应领域事实发生时按原顺序累积，最后随快照发布。致命敌弹命中只短路后续碰撞/拾取，不跳过清理和结束判断。没有推迟本步新敌机射击，也没有推迟新子弹移动。暂停/结束不会执行参数、时钟、生成、射击、移动、碰撞或清理阶段，仅执行只读门禁和快照。

### 所有权、封装和原子性

`CoreWorld` 继续独占英雄、全部实体集合、普通敌机索引、Boss 引用、每局 Random、经验/积分归属和火力计时。上下文只引用唯一外层世界，不复制这些状态；实例每次由 `step()` 私下创建，不返回调用方，也不传入可覆写的难度钩子。外部能看到抽象 `Frame` 类型，但只能实现自己的上下文，无法取得某个世界的私有执行能力。

`CoreWorld` 的阶段方法没有改成 public，正常推进入口仍为 `step()`。已有可信配置/手工放置入口保持原契约。`apply` 的校验、提交和绑定逻辑未修改：无效参数不部分提交，失败不提前绑定、不消耗 tick，同一有状态难度对象不能绑定两个世界。

## 3. A10：HeroStatusView

新增 `world/HeroStatusView.java`，类为 `final`，全部 12 个字段为 `private final` 基本类型，无修改方法。包级 `of(HeroAircraft)` 仅在快照创建时复制 getter 值，不存英雄、策略、集合或世界引用。实现值相等和 hashCode，供调用方与回放比较。

完整字段及含义：

- `level`：当前等级，初始 0。
- `experience`：当前等级内累计经验，升级已消耗的经验不包含在内。
- `experienceToNextLevel`：升下一级需要的完整阈值，不是“还差多少经验”。
- `power`：当前英雄射击威力。
- `dashing`：是否正在冲刺。
- `invincible`：冲刺或冲刺后保护窗口，仍保留 Boss 碰撞例外。
- `dashTicks`：冲刺剩余活跃步数。
- `dashDuration`：冲刺总步数，现有规则为 6。
- `cooldownTicks`：当前冷却剩余步数。
- `cooldownDuration`：当前等级下的冷却总时长；升级改变未来时长，不截短正在运行的旧冷却，因此剩余值可能暂时大于此值。
- `preRestoreInvincible`：冲刺结束、位置复位前的无敌窗口，可撞毁非 Boss 敌机。
- `bloodCap`：开局血包恢复上限；升级改变最大生命时不变。

坐标、当前生命、最大生命继续由 `getHero()` 的 `EntityView` 提供，不重复存储。`EntityView.getPower()` 仍只表示子弹威力，飞机返回 null；英雄威力明确从 HUD 获取。未新增玩家身份、网络字段或 UI 动画状态，也没有更改 `HeroAircraft` 的玩法实现。

### 公共 API 前后及兼容性

原调用 `CoreWorld.step()`、`view()`、`useDifficulty(...)` 及 `WorldView.getHero()` 均保留。新增 `WorldView.getHeroStatus()` 和带最后一个 `HeroStatusView` 参数的完整构造重载；新增抽象规则执行桥，不增加世界阶段的公共入口。

`CoreWorld.view()` 与 `step()` 始终返回非 null HUD，涵盖开局、未配置难度、暂停和终局。原有 4、5、6、11 参数 `WorldView` 构造函数全部保留；手工构造时没有 HUD 数据，`getHeroStatus()` 返回 null，明确表示缺失，不推测零等级或默认冷却。新完整构造也允许显式 null，语义一致。

Android 或 Java 调用方可通过 `WorldView.getHeroStatus()` 读取上述单机 HUD，无需反射或取得内部可变英雄。它是展示用快照，不是包含 Random、余量、计数器的存档恢复格式，更不是多人协议。

## 4. Java 修改文件与测试覆盖

本轮全部 Java 文件如下（均为实际绝对路径）：

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/EntityView.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldView.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/HeroStatusView.java`（新增）
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/GameFlowTemplateTest.java`（新增 10 项）
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/world/GameFlowIntegrationTest.java`（新增 6 项）
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/world/HeroStatusViewTest.java`（新增 20 项）
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/world/DashProgressionTest.java`（保留 3 项，将世界内英雄 HUD 反射读取改为公开快照）

`GameFlowTemplateTest` 通过仅测试用的窄上下文记录器验证完整阶段顺序、三个难度真实继承同一 final 方法、暂停/结束、两种致命分支、配置失败回退和桥接可见性。`GameFlowIntegrationTest` 对三档及未配置世界实际调用 step，验证移动先于碰撞、致命后仍清理、空事件终局、手工世界行为及 Boss 先 BULLET_HIT、BOMB、BOSS_DEFEATED，计分含升级奖励后再确定下次分差。

`HeroStatusViewTest` 从公开世界接口验证初值、经验不足升级、单级及同帧连续升级、升级威力与旧弹稳定、完整冲刺/复位/无敌/冷却过程、冷却中升级、各阶段暂停、终局冻结、旧快照/两局隔离、值对象不可变结构及全部旧构造兼容。

原 `DifficultyRulesTest` 与 `DifficultyAtomicityTest` 继续覆盖首次安装、动态钩子顺序、750 步递进、非法配置原子性与共享规则拒绝；原 `EnemySpawnAndShootTest.spawnOrderIsTypeThenXThenYThenDirection` 和 `placedAircraftShootInListOrderAndNewBulletsMoveThisStep` 继续锁定新敌机当步射击与新弹当步移动。碰撞、Boss、火力边界、数值溢出、观察者、工厂、射击策略、随机隔离及完整回放测试全部保留执行。

## 5. 回归结果与兼容性证据

实际解析 JUnit XML 的 suite 属性及 testcase 节点，两种计数一致：

- 开工已有基线产物：253 项。开工 `test --offline` 显示 UP-TO-DATE，明确不是重新执行 253 项；副本仅用于比对测试清单。
- A09 全量实际执行：269 项，0 失败、0 错误、0 跳过。
- A10 全量实际执行：289 项，0 失败、0 错误、0 跳过。
- 最终 `./gradlew clean test --info`：289 项、33 个 suite，0 失败、0 错误、0 跳过。
- 随后 `./gradlew build`：成功；test 任务 UP-TO-DATE，没有重复宣称执行 289 次。
- 桌面旧回归：29 项全部通过；几何旧回归：58 项全部通过。均由 `tools/migration-baseline/run.sh all` 在仓库外临时目录重新编译、独立 JVM 执行；JUnit Console 1.11.4、headless、javac --release 11。
- 逐 testcase 对比基线：253 项原用例无一缺失，新增 36 项。参数化测试按实际 case 计数。

环境与静态检查：

- 实际工具链为 Temurin `21.0.13+9-LTS`、ARM64；Gradle `8.14.3`。本机 Gradle 检测操作系统 `Mac OS X 26.7.1 aarch64`，按本次实际输出记录，不沿用环境说明中的旧版本号。
- `build.gradle` 保持 toolchain 21、`options.release = 11`；clean 编译日志明确使用 `/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home`。
- 扫描全部 49 个生产 class，major version 全部为 55。
- `jdeps -summary` 仅 `java.base`；Gradle 生产 runtimeClasspath 无外部依赖。源码及类依赖检查未发现 AWT、Swing、Java Sound、Spring 或 Android 生产依赖；不引入 record、sealed、List.copyOf 等兼容风险。
- `git diff --check` 通过。相对开工基线，`legacy-desktop/`、`game-server/`、`android-app/`、`docs/PROTOCOL.md`、Core 构建配置均无差异。构建产物和测试证据不提交。
- 开工默认沙箱 SSH DNS 失败，使用获准的既有 SSH 443 连接后 fetch 成功；Gradle 使用已授权的本机缓存。上述不是代码或测试失败。

## 6. 旧行为对照与尚未批准规则

本轮不修改数值钩子、工厂、策略、道具、英雄实体或结算公式。每局独立 Random、固定种子回放、整数碰撞及命中/死亡顺序保持；王牌炸弹仍为 `Math.min(60, hp - 1)`；火力仍为真实 8 秒、暂停保存余额；冲刺 6 步、随后 6 步无敌、减至 4 时复位、无敌结束才开始冷却。单机 Boss 积分、升级奖励、三件掉落和事件顺序保持，炸弹/冰冻仍走同步领域观察者。

继续待批准：

1. 困难英雄射击周期延长的最终公式；固定 14 只是临时兼容配置。
2. 普通英雄射击周期是否随时间变化；当前固定 20 不是最终动态规则。
3. 敌机射击周期的最终动态公式。
4. 火力到期相对于同一步射击的先后。当前仍先到期、后射击，回归证明保持原实现，不替代玩法批准。
5. 所有多人归属、友伤、团队计分、Boss 胜利、断线射击、序号与恢复协议。

## 7. 仍存在的限制与风险

A11 未借此次局部重构全面处理：CoreWorld 仍为 1083 行；普通敌机第二索引及 Boss 引用/标记仍需保持一致；elapsedTicks 和事件编号仍为 int，极长运行的容量耗尽未定义；任意极端坐标/速度的位移溢出未穷举；暂停时部分可信构造/调试入口仍可写入。规则钩子仍是可信扩展，不承诺对主动重入或修改世界的恶意钩子提供事务隔离。

没有 Android SDK/API 26 模拟器、真机、D8/R8 或跨 JVM/ART 轨迹验证；本次 Java 11 字节码及 java.base 依赖检查不能代替 Android 运行验收。HUD 不包含完整模拟恢复状态。没有线程安全或多人协作能力的新承诺。

## 8. 交付文件与证据目录

- 本报告：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M09_FINALIZATION_REPORT.md`。
- 更新的迁移状态：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M03_M08_STATUS.md`。
- 仓库外原始证据：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m09-20261111/`。

主要证据为 `structure-plan.md`、`a09-targeted.log`、`a09-full.log`、`a09-full-xml/`、`a10-targeted.log`、`a10-full.log`、`a10-full-xml/`、`core-clean-test.log`、`core-build.log`、`core-final-xml/`、`desktop-geometry.log`、`desktop-regression-xml/`、`junit-counts.json`、`gradle-version.txt`、`java-version.txt`、`runtime-dependencies.txt`、`bytecode-check.json`、`jdeps-summary.txt`、`jdeps-classes.txt`、`template-bytecode.txt`、`public-api.txt`、`protected-paths.json`、`ancestry-check.json`、`final-git-state.txt`、`final-pr-state.json`。

停止于现有 PR #8 的 Draft 交付，等待 ChatGPT 和开发人员最终审查；不自动开展多人开发或合并 PR。

## 2026-11-11 M10 后续状态补充

本节是后续状态，前文保留 M09 当时的 Git、批准状态和验证记录。详细实现与候选参数见 [M10 射击周期报告](M10_SHOOT_CYCLE_REPORT.md)。

- PR #7 现已普通 Merge 合入 main，merge SHA 为 `71f6e7770f122d159a363a4a8729c491fc63380e`。PR #8 已面向 main，仍为 Draft；M10 在其原分支追加提交，未改写迁移和审计历史。
- 火力到期在本步射击前检查已获明确批准，不再待确认。M10 新增 12 项明确边界测试，保留原 FireDurationTest 5 项、FireClockBoundaryTest 3 项；只更新流程注释和旧测试的批准状态注释，不改变 8 秒计时或阶段执行顺序。
- 可配置递增/递减周期已实现；普通模式新增双策略构造，困难模式复用原构造。原无参兼容值 24/20/14 不变。困难英雄延长方向已批准，增长参数及上限、普通英雄是否递进、敌机最终数值仍待批准。
- 最终 Core 374 项（原 289 + M10 新增 85）、桌面 29 项、几何 58 项全部通过。JDK21、release11、全部 51 个生产 class 的 major55、仅 java.base 均通过。
- A11 的极长时间容量、Android API26 实机及多人规则限制仍保留；M10 不修改服务端、Android 或协议，不自动解除 Draft 或合并。
- 本轮证据目录：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m10-20261111/`，最终完整 SHA 与 PR 核实值在 `final-git-state.txt` 和 `final-pr-state.json`。
