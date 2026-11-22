# M11｜单机射击规则冻结与 PR #8 验收准备

> **历史记录说明（2026-11-15）**：本文的“当前”“Draft”“尚未合并”及实现范围保留撰写时点。PR #7/#8 后续已合入 main；多人增量与最新 Git、验证边界见 [D01 文档对齐收据](../server/DOCUMENTATION_ALIGNMENT_20261115.md)。本文不代表 Android 设备或多人功能已验收。

日期：2026-11-11（Asia/Shanghai）。正式默认配置已接入，Core 395 项、桌面 29 项、几何 58 项全部通过。单机 Core 具备进入 PR #8 最终人工合并验收的技术条件；PR 继续保持 Draft，不自动合并。本结论不代表 Android 设备、多人功能或游戏平衡体验已经验收。

## A. 最终单机默认规则

`s = floor(elapsedActiveSeconds / 30)`。沿用 `AbstractDifficultyRules.elapsedSeconds(tick)` 的 `floor(tick * 40 / 1000)`：每 750 个有效逻辑步递进一次，开局 s=0，暂停和终局不增加。周期单位为逻辑步，周期越大射击越慢。

| 难度 / 射击方 | 初始周期 | 正式公式 | 最小 / 最大周期 | 首次达到最终边界 |
| --- | ---: | --- | --- | --- |
| 简单英雄 | 24 | 24 | 24 / 24 | 开局固定，不递进 |
| 简单敌机 | 24 | 24 | 24 / 24 | 开局固定，不递进 |
| 普通英雄 | 20 | 20 | 20 / 20 | 开局固定，不递进 |
| 普通敌机 | 20 | `max(14, 20-s)` | 14 / 20 | s=6，tick4500，180秒有效逻辑时间 |
| 困难英雄 | 14 | `min(24, 14+s)` | 14 / 24 | s=10，tick7500，300秒有效逻辑时间 |
| 困难敌机 | 14 | `max(8, 14-s)` | 8 / 14 | s=6，tick4500，180秒有效逻辑时间 |

| s | 简单英雄 / 敌机 | 普通英雄 / 敌机 | 困难英雄 / 敌机 |
| ---: | --- | --- | --- |
| 0 | 24 / 24 | 20 / 20 | 14 / 14 |
| 1 | 24 / 24 | 20 / 19 | 15 / 13 |
| 2 | 24 / 24 | 20 / 18 | 16 / 12 |
| 6 | 24 / 24 | 20 / 14 | 20 / 8 |
| 10 | 24 / 24 | 20 / 14 | 24 / 8 |
| 20 | 24 / 24 | 20 / 14 | 24 / 8 |

这些是本轮用户明确批准的正式单机默认参数，已通过无参构造进入真实世界，不再是 M10 候选值。简单模式内部递进钩子仍返回0；表中全局有效时间 s 不使简单周期发生变化。

## B. 决策来源与课程差异

课程依据沿用 [M10 报告](M10_SHOOT_CYCLE_REPORT.md) 已核验的正式 Lab1、Lab6 PDF 及其 ZIP 成员哈希、页面证据；本轮另核对了只读旧版 `EasyGame`、`MediumGame`、`HardGame` 和 `Game.getEnemyShootCycle()`。没有重写指导书，也没有把工程数值写成课程原始要求。

| 层次 | 依据与结论 |
| --- | --- |
| 课程原始要求 | Lab1 物理第6页描述普通、困难英雄周期延长、敌机周期缩短。Lab6 第8页普通递进项列生成、速度、血量，困难列射击递进，未给出本轮具体数值；第9/13页要求完整主流程模板。两份材料的列项差异继续保留。 |
| 旧桌面实际行为 | EasyGame 固定24；MediumGame 固定20；HardGame 为 `max(8,14-s)`。Game 默认敌机周期等于英雄周期，所以旧困难双方均加快。 |
| 用户最终工程决策 | 本次 M11 指令明确批准 A 节全部公式，并要求普通、困难无参构造正式启用。困难英雄改为延长，禁止重新引入旧缩短方向。 |
| 课程人工确认项 | **普通模式英雄固定 20 是本次批准的工程配置选择，但与 Lab1 的部分表述不完全一致，课程验收时应保留该差异供人工确认。** Lab6 的列项差异不能消除 Lab1 的原始要求。 |

M00B、Astra 审计、M09 和 M10 报告原文均保留。早期“待批准”“临时固定”的描述是历史状态；最新规则以本报告及 `M03_M08_STATUS.md` 顶部 M11 节为准。PR 原正文仍是较早迁移摘要，人工审查应同时读取本次冻结报告。

## C. 实际实现与不变量

`MediumDifficultyRules()` 改为 `FixedShootCycle(20)` 与 `DecreasingShootCycle(20,1,14)`；`HardDifficultyRules()` 改为 `IncreasingShootCycle(14,1,24)` 与 `DecreasingShootCycle(14,1,8)`。两者原双策略构造完整保留。`EasyDifficultyRules`、递增/递减算法、参数校验和绑定机制未修改。

生产代码的行为改动仅为上述两处无参构造。`ShootCycleRule`、`FixedShootCycle`、`CoreWorld` 只同步过时的批准状态注释。仓库外 `source-scope-review.json` 对去除注释和空白后的源码进行比较，验证除此两处外没有生产代码变化。

现有调用链已经满足要求：`CoreWorld.step()` → 继承的 `final advanceFrame()` → tick加一 → 难度参数更新 → 火力到期 → Boss/生成 → 英雄/敌机射击 → 子弹/实体移动 → 碰撞/道具 → 清理/终局。因此无需重写游戏循环，也没有另一套时间状态。

射击计数仍先加一，达到本步周期就发一轮并清零；更换周期保留累计计数，超过新周期也不补发多轮。新子弹当步移动，冻结敌机不射击。每局 Random、生成周期、生命与速度倍率、Boss、碰撞优先级、冲刺、经验和计分均保持。

五种课程模式继续使用：敌机工厂方法、道具简单工厂、弹道策略、道具同步观察者、完整游戏流程模板。`CoreWorld` 继续独占可变战场状态；没有公开阶段接口或新增可变状态副本。

**火力到期先于本步射击是 M10 已正式批准的规则。** 真实8秒、暂停保存余额、恢复续时、再次拾取刷新8秒及无异步计时线程均保留，不再列为待批准。

## D. 测试更新与实际证据

更新旧预期时，只替换与 M11 公式直接冲突的临时兼容值，没有删除整个测试方法，也没有降低无关断言。

| 既有测试 | 修改及保留内容 |
| --- | --- |
| `DifficultyRulesTest.progressionWaitsForActiveTicksAndPauseDoesNotAdvanceIt` | tick750 普通敌机20→19，困难英雄/敌机14/14→15/13；暂停、生成、生命、速度和生成实体生命断言全部保留。 |
| `DifficultyRulesTest.hardShootCyclesStayConfigurableAndDoNotCopyTheShorteningFormula` | 默认 tick751 改为15/13；显式注入、非法策略及原子性预期不变。 |
| `DynamicShootCycleIntegrationTest.defaultsRemainCompatibleThroughTwoProgressions` | 改名为 `defaultsFollowApprovedRulesThroughProgressionsAndSaturation`，保留三档独立世界与原边界，扩展为正式整数对照表。 |
| `AuditFullReplayTest.fullStateAndEventsReplayDespiteAnUnrelatedWorldConsumingExtraRandomness` | 保留原普通模式三种子1/11/20261111，再加入简单、困难各三种子；1000次输入扩为1600次，增加明确周期、冲刺、升级与终局断言。 |

真实默认周期对照覆盖 tick **0、1、749、750、751、1499、1500、4499、4500、4501、7499、7500、7501、15000**。全部连续调用真实 `CoreWorld.step()`，不反射写入 tick；使用 M10 静止普通敌机占满容量的安全场景，避免随机碰撞提前结束。既有 `DifficultyRulesTest` 的局部反射生成边界场景保留，由这些连续步进测试补足真实时间链。

`DynamicShootCycleIntegrationTest` 新增6个方法、15个实际用例：

| 新测试方法 | 用例数 | 验证内容 |
| --- | ---: | --- |
| `explicitFixedRulesRetainTheMigrationCompatibilityScenario` | 2 | 显式固定策略仍支持原普通20/困难14的兼容场景。 |
| `defaultHardHeroKeepsAccumulatedCountWhenCycleLengthens` | 1 | tick749计数7，tick750延长后计数8，tick756不发，tick757发一轮并清零；新弹y678。 |
| `defaultEnemyShorteningKeepsCountAndFiresOneMovedRound` | 3 | 普通tick759、困难tick755按新周期发弹；普通tick1500累计19超过新周期18仍只一轮、清零，下一步计数1；核对新弹当步坐标。 |
| `defaultPauseAt749PreservesCyclesCountersAndBullets` | 3 | 三档在tick749暂停后调用1000次不递进、不改弹和计数；恢复进入tick750。 |
| `defaultGameOverBefore750StopsCyclesCountersAndNewBullets` | 3 | 三档在tick749致死，后续1000次调用不发新弹、不递进、事件为空。 |
| `frozenEnemyDoesNotShootUnderDefaultCycles` | 3 | 真实拾取冰冻道具，跨750边界及多轮射击无敌弹；解冻后重新射击。 |

原注入测试继续验证计数远超新周期时只发一轮、延长保留计数，以及非法配置回退、共享规则拒绝等边界。原模板、所有权、Boss、道具、碰撞和火力测试全部保留。`ApprovedFireExpirationOrderTest` 12项、`FireDurationTest` 5项、`FireClockBoundaryTest` 3项均通过。

完整单机模拟复用 `AuditFullReplayTest`，共 **3档 × 3种子 = 9项**。每局1600次相同输入和40ms假时钟推进，扣除48次暂停后精确到tick1552，跨两次递进；比较逐步快照、事件、隐藏计数、余量、火力状态及 Random 序列化状态，另一个世界持续抽随机数不能干扰结果。断言道具拾取、冲刺和升级实际发生；普通/困难验证 Boss 出场和击败，简单验证不出 Boss；最后注入致命敌弹并核对终局稳定性。沿用原测试开局高生命安全配置和可控放置入口，不改变生产生命规则；这是可复现逻辑回归，不是实机平衡测试。没有真实 sleep 或新模拟框架。

| 验证项 | 实际结果 |
| --- | --- |
| 定向测试 | 58项，0失败/错误/跳过；与全量重叠，不重复加总。 |
| Core `clean test` | **395 = M10基线374 + 新15 + 回放新增6**；38个suite，0失败、0错误、0跳过。 |
| 旧桌面回归 | 29项，0失败、0错误、0跳过。 |
| 旧几何回归 | 58项，0失败、0错误、0跳过；M00A CSV不改。 |
| Gradle `build` | 成功，test为UP-TO-DATE，没有再次宣称执行395项。 |
| Java工具链 | Temurin 21.0.13+9-LTS，ARM64，Gradle 8.14.3；本机实际macOS 26.7.1。 |
| Java11字节码 | `options.release = 11` 保留；全部51个生产class主版本均为55。 |
| 依赖 | JAR `jdeps -summary` 仅 `java.base`；类级结果无AWT/Swing/Android/Spring依赖；生产runtimeClasspath无外部依赖。 |
| 差异与保留 | 空白检查通过；变更只在允许目录，历史报告、基线CSV、受保护模块及原未跟踪参考资料保持。 |

数量来自本轮 JUnit XML 的 suite 属性和实际 testcase 节点，两种计数一致。与 M10 374项清单比较，规范化参数化名称中的对象地址和索引，将原三种子回放映射到普通档后，无用例缺失；同时检查测试方法保留，避免仅靠重名参数化case计数掩盖删测。详见 `junit-counts.json`、`baseline-test-comparison.json`、`source-scope-review.json`。

实际执行 Core 的 `./gradlew clean test --info` 和 `./gradlew build dependencies --configuration runtimeClasspath`，附仓库外 init script，使XML直接输出到独立M11目录；桌面和几何沿用 `JUNIT_JAR=... ./tools/migration-baseline/run.sh all`、JUnit Console 1.11.4，在仓库外临时目录编译运行。命令及证据索引另存 `verification-commands.txt`。

首次定向启动因默认沙箱不能写已有 `~/.gradle` Wrapper锁而失败，获工具权限后执行58项成功；SSH核实首次也受默认沙箱DNS限制，使用已配置SSH443权限后成功。这两次为环境限制，没有测试断言失败。无未解决编译或测试失败。

## E. Git 与人工验收边界

- 开工分支 `feature/core-legacy-completion`；本地和远端起始HEAD均为 `7503802770c2ac0f1fbc5cafd7cd941a37252e41`。
- 开工实时核实 PR #7 已合并；远端main为 `71f6e7770f122d159a363a4a8729c491fc63380e`。只更新远端跟踪引用，没有修改本地main。
- [PR #8](https://github.com/kun520c/aircraft-war-android/pull/8) 开工为Open、Draft、未合并、base main、无冲突。本轮普通push至原分支；保持Draft，不发送评论、不修改旧PR正文、不合并。
- 代码和对应回归合为一个可通过验证的逻辑提交：`27eb99c45c4c9bfdd9004b97e3f2e006226102b8`，`feat(core): freeze approved default shooting cycles with regression coverage`。文档另行提交，避免拆出默认配置改变而测试尚未更新的中间版本。
- 本报告及最新状态为后续文档提交。最终完整SHA、提交列表、远端一致性、PR状态及文件范围写入仓库外 `final-git-state.txt`、`final-pr-state.json` 和 `final-pr-files.json`，避免提交内自引用尚未生成的SHA。
- 起始HEAD仍为最终HEAD的祖先，保留原迁移、审计及merge历史；课程ZIP、`未命名/`没有暂存、移动、覆盖或删除。没有强推、reset、clean或扩大模块范围。

本轮没有发现新的阻塞缺陷，单机Core具备进入最终PR人工合并验收的技术条件。最终课程差异判断、代码审核及解除Draft/合并由人工完成。

## F. 完成范围与尚未验证事项

单机Core已完成既有几何、敌机与Boss、射击策略、五种道具、火力计时、冲刺、经验升级、计分、不可变快照/HUD、完整流程模板，以及本次最终默认射击参数。测试证明本机JDK上的逻辑回归和可复现性，不宣称整个Android游戏项目完成。

- Android API26未做真实设备验证；本轮未执行Android构建、D8/R8、触控、生命周期、音效、性能或跨JVM/ART轨迹验证。
- Java服务端多人房间与同步尚未完成；玩家身份、实体归属、友军伤害、断线处理、多人Boss胜利及恢复协议尚未实现。
- A11极限tick/事件计数容量和极端坐标/速度数值风险仍待长期处理；周期策略已有的long中间运算不能代替整个Core的无界安全证明。
- 参数已批准不等同于实机难度平衡评估完成。普通英雄固定20与Lab1的差异继续提交人工判断。

停止在PR #8最终人工验收状态，不自动开始服务端、Android或多人开发。

## G. 实际文件路径与证据

本轮文件均位于 `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/`，实际绝对路径如下：

- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/MediumDifficultyRules.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/HardDifficultyRules.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/ShootCycleRule.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/FixedShootCycle.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DifficultyRulesTest.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DynamicShootCycleIntegrationTest.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/game-core/src/test/java/edu/hitsz/aircraftwar/core/world/AuditFullReplayTest.java`
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M11_RULE_FREEZE_REPORT.md`（新增）
- `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android/docs/core-migration/M03_M08_STATUS.md`

仓库外独立证据目录：

`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/m11-20261111/`

其中保存 `core-final-xml/`、`desktop-regression-xml/`、定向及全量日志、`junit-counts.json`、基线清单比较、工具链与class版本、`jdeps`、范围及历史保留检查、最终Git/PR状态。测试XML、构建日志、Gradle缓存和临时文件均不提交。
