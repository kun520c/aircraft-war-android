# 最终 main 集成与后端交付报告

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/最终main集成与后端交付报告.md) · [游客版源码入口](README.md)

供老师和两位组员核对 11 月 22 日的正式交付。先看集成提交与两次独立回归的关系，再按功能追到源码、XML 指纹及 GitHub 回执。 [对应测试 · CoopBattleNetworkIntegrationTest](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopBattleNetworkIntegrationTest.java)

2026-11-22，北京时间。Java 后端交接分支为 `main`。#23～#36 完成普通合并后的实测提交为 [6fa32f350290e9f9bd49196f33cd59c99443a415](https://github.com/kun520c/aircraft-war-android/commit/6fa32f350290e9f9bd49196f33cd59c99443a415)。账号及成绩使用 HTTP v1，双人战斗使用 WebSocket v2。Android 组员从同一主线开发。文档发布后的精确 HEAD、第二次干净构建、原始 XML 指纹及最终五项裁决见[最终文档 PR 的交付回执](https://github.com/kun520c/aircraft-war-android/pull/37#issuecomment-7076709118)。

## A. PR 合并

用户于本次集成任务中确认，两名项目组员已在同一台电脑上线下审阅项目代码，并授权进行主线集成。该确认来自用户陈述，不能等同于 GitHub 正式 APPROVED Review。

实时 GitHub 分支返回 `protected=false`。该私有仓库的保护详情和规则集接口返回 HTTP 403，提示升级套餐才能启用；仓库允许普通 Merge Commit，自动删除 head 分支已关闭。逐项核对原验收 SHA、前置合并、三点差异（共同祖先至 head）及预测文件树。每次调用普通合并接口时传递已验证的 head SHA，再读取 `merged=true`、两位父提交和新 `origin/main`。本轮没有启用管理员绕过。

| PR 与阶段 | 合并前 main | 验收原 head | 实际合并提交 | 本轮合并前检查 |
| --- | --- | --- | --- | --- |
| [#23](https://github.com/kun520c/aircraft-war-android/pull/23) B06-B 权威移动 | `10fafc1a225640cb13aeb2120b543ec740f7479f` | `ca0db13790b38617896d9a4e8b08ef8600f6f43d` | [ea28200cf9140dc27e7e5bdcf96579afec485164](https://github.com/kun520c/aircraft-war-android/commit/ea28200cf9140dc27e7e5bdcf96579afec485164) | core 439、server 59 |
| [#24](https://github.com/kun520c/aircraft-war-android/pull/24) D01 文档 | `ea28200cf9140dc27e7e5bdcf96579afec485164` | `fe0907f01d6ea35b7676b6f13ca918b19295f584` | [a2faca535c53ada324bae023bc40b1e43049b473](https://github.com/kun520c/aircraft-war-android/commit/a2faca535c53ada324bae023bc40b1e43049b473) | 27 份 Markdown |
| [#25](https://github.com/kun520c/aircraft-war-android/pull/25) D02 交接 | `a2faca535c53ada324bae023bc40b1e43049b473` | `5d3c7444d8846b248d2b6c114680ca9e9f237178` | [dcd43b5c1c4a3ae7bd7314ac06204eb0193a59ad](https://github.com/kun520c/aircraft-war-android/commit/dcd43b5c1c4a3ae7bd7314ac06204eb0193a59ad) | 12 份 Markdown |
| [#26](https://github.com/kun520c/aircraft-war-android/pull/26) B06-C 原子开局 | `dcd43b5c1c4a3ae7bd7314ac06204eb0193a59ad` | `0ff91a1f8f437f882946a11fb96dc8b76211b895` | [6456b3f6c2e21165642ccc9ac7c1bd9586aa3886](https://github.com/kun520c/aircraft-war-android/commit/6456b3f6c2e21165642ccc9ac7c1bd9586aa3886) | server 140 |
| [#27](https://github.com/kun520c/aircraft-war-android/pull/27) B06-D 战斗网络 | `6456b3f6c2e21165642ccc9ac7c1bd9586aa3886` | `02622ed659fda628c853c20e663bb1d02fa84107` | [d1341ceff2488c2bdc7ab1956de5a789189c287c](https://github.com/kun520c/aircraft-war-android/commit/d1341ceff2488c2bdc7ab1956de5a789189c287c) | server 147 |
| [#28](https://github.com/kun520c/aircraft-war-android/pull/28) B07 共享战斗 | `d1341ceff2488c2bdc7ab1956de5a789189c287c` | `4de13ade736888c506dd02159f7c08b39eaf9043` | [84654da449c5c6aeac7e095312c2adfa01ea945c](https://github.com/kun520c/aircraft-war-android/commit/84654da449c5c6aeac7e095312c2adfa01ea945c) | core 460、server 257 |
| [#29](https://github.com/kun520c/aircraft-war-android/pull/29) B09 断线恢复 | `84654da449c5c6aeac7e095312c2adfa01ea945c` | `59b07c1bfbe732d46f4bba8075c82c4198607693` | [96241b7e5bf88db5c02fe5f2b67bfa1b17f25107](https://github.com/kun520c/aircraft-war-android/commit/96241b7e5bf88db5c02fe5f2b67bfa1b17f25107) | core 25、server 164 |
| [#30](https://github.com/kun520c/aircraft-war-android/pull/30) R1 持续移动 | `96241b7e5bf88db5c02fe5f2b67bfa1b17f25107` | `5bc30c7d8783ab41dcf1f1d517812bfa333ddcfb` | [3bb909a6d57be0fa6b76b5861f63363b658cef1e](https://github.com/kun520c/aircraft-war-android/commit/3bb909a6d57be0fa6b76b5861f63363b658cef1e) | core 40、server 85 |
| [#31](https://github.com/kun520c/aircraft-war-android/pull/31) R2 单 Token | `3bb909a6d57be0fa6b76b5861f63363b658cef1e` | `0e33918e6562df4554fcd1d64dc990904dd03743` | [7b17335353649d027e41502eaaccbc422277baee](https://github.com/kun520c/aircraft-war-android/commit/7b17335353649d027e41502eaaccbc422277baee) | server 480 |
| [#32](https://github.com/kun520c/aircraft-war-android/pull/32) R3 自动恢复 | `7b17335353649d027e41502eaaccbc422277baee` | `632bc39ec5138b0b0f968511686abe29f03d4a45` | [6ae1d50cdf55a25fd2024fd6a1fa24514f29a9d9](https://github.com/kun520c/aircraft-war-android/commit/6ae1d50cdf55a25fd2024fd6a1fa24514f29a9d9) | server 197 |
| [#33](https://github.com/kun520c/aircraft-war-android/pull/33) R4 投递与 v2 | `6ae1d50cdf55a25fd2024fd6a1fa24514f29a9d9` | `d92c14a5e4e61d832b4362907d851dedeb206582` | [c6007aa5bde88e04cae7718b86b188ec59511622](https://github.com/kun520c/aircraft-war-android/commit/c6007aa5bde88e04cae7718b86b188ec59511622) | server 310 |
| [#34](https://github.com/kun520c/aircraft-war-android/pull/34) R5 验收 | `c6007aa5bde88e04cae7718b86b188ec59511622` | `ab917ce989cc68a80119e65a40c4c47c206a0d4b` | [2e896df50116ab3bb48b23fbce6ddd159e26277b](https://github.com/kun520c/aircraft-war-android/commit/2e896df50116ab3bb48b23fbce6ddd159e26277b) | server 159 |
| [#35](https://github.com/kun520c/aircraft-war-android/pull/35) B10/B11 成绩及验收 | `2e896df50116ab3bb48b23fbce6ddd159e26277b` | `33dd5bbbd21fc347f9b386216c0dcdaf7116b3a8` | [fbc21f948e23978917cc9603e5b401652fde170f](https://github.com/kun520c/aircraft-war-android/commit/fbc21f948e23978917cc9603e5b401652fde170f) | core 465、server 507 |
| [#36](https://github.com/kun520c/aircraft-war-android/pull/36) B11 文档收口 | `fbc21f948e23978917cc9603e5b401652fde170f` | `cf1520dff7c763b5581ccd347af0ba95e496127b` | [6fa32f350290e9f9bd49196f33cd59c99443a415](https://github.com/kun520c/aircraft-war-android/commit/6fa32f350290e9f9bd49196f33cd59c99443a415) | 8 份 Markdown |

阶段列的测试有重叠，文档 PR 按实际文件、协议样例、链接和固定源码检查。#32 首次专项 197 项中有 1 项失败。恢复与 Logout 并发时，测试辅助函数等待观察新连接登记达 5 秒超时。门闩已确认服务端进入恢复分支，源码允许随后的 Logout 先于下一次轮询清理绑定，首次运行的具体线程次序未被记录。同一原 head、同一断言的单项复跑及原 197 项整组复跑均通过。首轮失败和复跑 XML 分别保存在 `pr32/attempt-1`、`pr32-isolated` 和 `pr32`。历史 v1 使用各阶段自带测试。各阶段日志、新生成的 XML、变更文件及调整 base 前后的 GitHub 读取分别保存在 `pr23`～`pr36` 的本地证据目录。

## B. 主线代码身份

- 初始主线为 `10fafc1a225640cb13aeb2120b543ec740f7479f`。#36 后全树与其原 head `cf1520dff7c763b5581ccd347af0ba95e496127b` 相同，#35 的 `33dd5bbbd21fc347f9b386216c0dcdaf7116b3a8` 也是主线祖先。
- 已逐一验证 14 个合并提交、每一阶段的原 head，以及各增量中的 44 个原提交。每个父 PR 合并后，后继相对 `main` 的提交集、变更文件和 Git 对象均与原增量相同。
- 对 373 个跟踪路径核对文件模式和 Git 对象，覆盖 248 个 Java 源文件，其中 Core/Server 生产 Java 共 96 个。`game-core` 树为 `644ff682a9f9e9d14437f653883524b0765ad473`，`game-server` 树为 `b3a94b457bfe88f451d41745f912a51b57d38a6c`，与 #35 一致。Android、桌面参考、数据库迁移和测试也按路径比对。合并未增加业务修复。在核对过的生产调用链、实际增量和回归范围内，未发现阻断交付的 P0/P1。
- 实际注册的战斗入口为 `/ws/v2/battle`。Bearer、原登录恢复、双端开局、发送顺序和成绩事务已复核；V1/V2 迁移文件保留以维护 Flyway 校验和，旧双 Token 认证、显式 RESUME 和 v1 战斗均未重新挂载。#9/#10/#11 三个原 head 都不在正式祖先链。

文档合并后的完整 40 位交接 SHA 以同一份[最终文档 PR 的交付回执](https://github.com/kun520c/aircraft-war-android/pull/37#issuecomment-7076709118)为准，也可用下面的命令从 GitHub 读取。

```sh
gh pr view 37 --repo kun520c/aircraft-war-android --json mergeCommit --jq '.mergeCommit.oid'
```

## C. 干净检出与原始测试

从 GitHub 克隆 `main` 并确认 `HEAD == origin/main == 6fa32f350290e9f9bd49196f33cd59c99443a415`，工作区为空。macOS 26.7.1 arm64，Temurin 21.0.13，仓库 Gradle Wrapper 8.14.3，Docker Engine 29.9.2，Testcontainers MySQL 8.4.7。Core 与 Server 按下面的顺序执行。每份 XML 的 suite 计数和 testcase 子节点独立核对，测试任务实际执行。

```sh
(cd game-core && ./gradlew clean test build --no-daemon --console=plain)
(cd game-server && ./gradlew clean test build --no-daemon --console=plain)
```

| 模块 | 测试开始和结束（北京时间） | XML 套件 | 通过 | 失败 | 错误 | 跳过 | 原始 XML 压缩包 SHA-256 |
| --- | --- | ---: | ---: | ---: | ---: | ---: | --- |
| Core | 16:34:06–16:34:18 | 41 | 465 | 0 | 0 | 0 | `32032b6e62b142078ad7e294eda83b0cb59a722c7544a945f379abdec48d03f1` |
| Server | 16:34:18–16:38:36 | 46 | 507 | 0 | 0 | 0 | `eb4d63dc8a5933ba769b78b3e2af2eb9a0020acb8a0f789654a7cbe130289058` |

本轮主线共 972 项。两条构建日志、全部原始 XML 和逐用例索引位于课程目录 `验收证据/后端最终验收/2026-11-22-main集成/main-integrated/`。正式文档进入主线后，按同一命令在另一个新克隆复测，最终提交的原始 XML 分别位于 `main-final/game-core-junit.zip` 和 `main-final/game-server-junit.zip`，对应的完整 SHA 与指纹见[最终文档 PR 的交付回执](https://github.com/kun520c/aircraft-war-android/pull/37#issuecomment-7076709118)。

首次导出用例清单时，参数化测试名中的换行影响了文本索引。已从原始 XML 直接提取并核对各用例。另一次升级探针因相对路径无法加载主线 JAR，改用相同 JAR 的绝对路径和新数据库后完成验收。原始构建结果、首次启动日志及原因均保存在 `main-integrated/`。

## D. 业务验收

| 场景 | 本轮证据与观察 |
| --- | --- |
| 账号与单 Token | `AuthHttpIntegrationTest` 通过注册、登录、Bearer 查询、Logout、重登替换、延迟旧 Logout、禁用和固定到期检查。账号经 MySQL 保存，游戏服务重启后须重新登录。 |
| 房间与战斗 | Java HTTP/WebSocket 双客户端完成建房、加入、READY、房主 START，收到同一局权威世界。`CoopBattleNetworkIntegrationTest` 的 MEDIUM/HARD 对局验证共享 Boss、双方贡献和同一结算。Core 与网络用例覆盖 MOVE、回中 `MOVE(0,0)` 和 DASH。 |
| 接管与终局 | `RecoveryNetworkIntegrationTest` 验证原登录重建连接、原战场继续、队友离线时自然结束及原登录领取同一结果。旧连接的命令和回调失效；新端按首条 STATE 选择 IDLE、WAITING、RUNNING 或 ENDED。 |
| 双端原子开局与出站顺序 | `BattleNetworkConcurrencyTest` 验证第二端容量不足时两方均不开局、恢复后可重试，以及旧 ENDED 先于后续大厅。8 个 writer 在发送入口被测试门闩阻塞时，第 9 个健康连接仍推进。 |
| 容量与资源 | `BattleCapacityIntegrationTest` 在本机回环使用 64 个活跃房间、128 条真实 WebSocket，覆盖推进和关闭。慢 writer 的受控阻塞与真实网络连接容量分别取证。 |
| SOLO、排行榜与历史 | `ScoreHttpIntegrationTest` 覆盖相同键和内容的幂等回执、同键改内容冲突、并发去重、榜单排序与当前账号范围。在真实服务运行 Android 指南示例，实收 HTTP 201、200、409。 |
| COOP 双行事务 | `CoopScoreTransactionTest` 在第二条 INSERT 失败时核实第一条也回滚，恢复后可重试。并发重放只保留原双人成绩，变更结果或成员被拒绝。 |
| 迁移、重启与失败处理 | R5 可执行 JAR 先在单独 MySQL 上建立 V1/V2 并注册账号，测试过的主线 JAR 随后升级为 V3，V1/V2 历史校验和逐项相等，原账号登录保留同一 playerId。`CoopProcessRestartTest` 验证数据库暂时中断时另一房间继续推进，杀掉测试子 JVM 并重启后已提交记录仍可读，未提交对局为零行。`CoopScoreWriterTest` 覆盖队满、三次尝试、关闭和未确认任务。 |

同一终局的正常成绩由一个后台线程写入，队列最多容纳 64 场等待，暂时故障最多尝试三次。InnoDB 把双方两行作为一个事务提交。JVM 崩溃、队满或重试耗尽时，未提交成绩可能丢失。Android 收到 ENDED 即可显示比赛结果。只有具备排名资格的对局才需查询个人历史，找到相同 `matchId` 即可确认成绩已同步。

## E. Markdown 和 GitHub 证据

本次同步 README、AGENTS、需求、架构、协议、开发指南、Android 交接、分工、后端路线图、Git 跟踪、工程档案、中文导航和本报告。当前入口统一指向 `main`。旧 B01～B11、R1～R5 和历史 Draft 收据保留原时点。已合并的是 B06、B07、B09、R1～R5、B10/B11 的相应交付范围；B08 为选做暂缓。

主线验收前已核验 #36 后的 55 份 Markdown、相对路径、标题锚点、GitHub 固定提交和 JSON。同步文档的最终路径核对、锚点、JSON 数量和原始清单随[最终文档 PR 的交付回执](https://github.com/kun520c/aircraft-war-android/pull/37#issuecomment-7076709118)归档。现行接口对应的 Java 类、方法、配置与命令分开对照源码、JUnit XML 和实际服务请求。[现行协议](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md) · [交接导航](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/文档导航.md)

## F. 本地整理

原有 16 个工作区全部保留。`aircraft-war-android` 和 `aircraft-war-b02-1` 含未提交内容，分别有 10 项和 1 项，已登记路径与 SHA-256。课程任务书、旧 XML、B11/R5 收据、学习笔记、整理清单和原有归档均保留。既有课程文件移动 0、删除 0。

主线实测证据位于课程目录 `验收证据/后端最终验收/2026-11-22-main集成/`。其中 `临时清理逐项清单.tsv.gz` 按绝对路径列出本轮克隆、数据库升级试验和可重建缓存的删除项，常规文件附 SHA-256。`dirty-start.json`、`dirty-end.json` 用于复核原始改动，`local-main.json` 给出课程目录内可直接使用的干净主线位置。

## G. 分支与历史

#36 合并后抓取到 37 个远端分支，其中 34 个 tip 已包含在主线。原有 40 条本地分支记录按各自仓库分别盘点。工作区占用、未提交文件、现有文档的分支引用及开放 PR 均单列。原有本地分支与所有远端分支均保留。最终逐分支 SHA、占用工作区、未提交状态和直接引用文档见证据目录的 `branches-final.tsv`。

- #23～#36 的正式阶段和 #1～#8、#12～#22 的历史集成可按 GitHub PR 和固定 SHA 追溯。#22 先合入 #15 分支，再进入主线。
- 保留独立历史方案 `docs/account-auth-redesign-20261111`、`feature/server-guest-session`、`feature/server-session-contract`。#9、#10 已关闭，#11 保持原先的草稿。三者均未合并。
- 12 个非主线远端分支名有既有工作区占用，原始脏工作区另有内容指纹。仅列出满足已合并、无工作区、无直接文档引用且无开放 PR 使用的清理候选：无。候选仅供日后决定。本轮文档分支和发布后状态以回执里的分支清单为准。

## H. Android 组员交接

从 `main` 克隆完整仓库，使用 JDK 21、仓库 Wrapper 和 Docker。服务端指定专用库的 `ACCOUNT_DB_URL`、`ACCOUNT_DB_USERNAME`、`ACCOUNT_DB_PASSWORD`，迁移另用 `ACCOUNT_DB_MIGRATION_USERNAME`、`ACCOUNT_DB_MIGRATION_PASSWORD`。在 `game-server/` 执行 `./gradlew bootRun` 后访问 `/actuator/health`。模拟器用 `10.0.2.2:8080`；真机用可达的测试服务地址。构建参数 `aircraftServerBaseUrl` 对应 Android 的服务地址。[构建命令与地址配置](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/开发环境与运行指南.md) · [两个账号的联调入口](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/Android接入与双端联调指南.md)

账号 `/api/v1/auth/register`、`/api/v1/auth/login`、`/api/v1/auth/logout` 和 `/api/v1/me` 使用 HTTP v1。战斗握手 `/ws/v2/battle` 携带 Bearer。成绩接口为 `POST /api/v1/scores/solo`、`GET /api/v1/leaderboards` 和 `GET /api/v1/me/matches`。SOLO 固定四字段为 `clientMatchId`、`difficulty`、`score`、`finishedAtMs`。201/200 收到同一 `recordId` 后标记已同步，409 留作冲突。COOP 成绩由服务端写入。[各字段与 JSON 示例](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md#b10-scores)

## I. 课程剩余验收

Android 正式客户端、双真机、前后台与触控表现、部署 HTTPS/WSS 以及校园弱网仍待两位成员联调。B08 进阶协作暂缓。服务限于单 JVM 的会话和房间模型；对局结束到数据库提交之间有内存丢失窗口。Java 后端在本次交接后冻结。

## J. 最终裁决

#36 后的独立验收已确认 `BACKEND_FINAL_VERIFIED=YES`、`MAIN_INTEGRATED=YES`、`MAIN_TESTS_PASSED=YES`。文档发布后的五项裁决随最终合并提交签发，正文和签发回执共同构成本节。回执同时列出完整 `origin/main` SHA、两个模块的新 XML 指纹和验收范围。课程目录中的 `最终主线收据.json` 的 `verdict` 字段提供相同结果。[最终文档 PR 的交付回执](https://github.com/kun520c/aircraft-war-android/pull/37#issuecomment-7076709118)。

| 裁决项 | 最终签发依据 |
| --- | --- |
| `BACKEND_FINAL_VERIFIED` | 正式代码与 #35 逐文件相同，认证、房间、恢复、成绩和数据库升级在最终主线实测。 |
| `MAIN_INTEGRATED` | 14 个阶段的 GitHub 合并状态、原 head 和普通合并的双父链相符。 |
| `MAIN_TESTS_PASSED` | 文档合并提交在新检出执行 Core 和 Server 完整构建，按新 XML 核对失败、错误和跳过数。 |
| `DOCUMENTATION_SYNCED` | 文档 PR 确实合入 main，13 个目标 Markdown 均在最终文件树。 |
| `ANDROID_HANDOFF_READY` | Android 可从已签发的 main 开始开发，指南中的成绩示例通过真实服务验证。 |
