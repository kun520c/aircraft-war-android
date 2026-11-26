# Java 后端最终整理与 GitHub 集成审计

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/Java后端最终整理与GitHub集成审计.md) · [游客版源码入口](README.md)

**阶段记录**　本次独立审计发生在主线合并之前。评审者可按原分支、测试提交和 SHA 核对 B11 候选版本，再查正式主线交付报告了解后续合并结果。 [对应测试 · CoopScoreTransactionTest](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/score/CoopScoreTransactionTest.java) · [现行协议](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md)

**页内导读**　[A. 验收结论](#a-验收结论) · [B. 从空构建目录运行两模块](#b-从空构建目录运行两模块) · [E. GitHub 起始 36 个分支](#e-github-起始-36-个分支) · [I. 可核验收据](#i-可核验收据) · [J. 剩余工作](#j-剩余工作)

2026-11-22，北京时间。复验对象为 `feature/b10-score-leaderboard` 的 `33dd5bbbd21fc347f9b386216c0dcdaf7116b3a8`，直接基线为 R5 的 `ab917ce989cc68a80119e65a40c4c47c206a0d4b`。GitHub 默认分支 `main` 指向 `10fafc1a225640cb13aeb2120b543ec740f7479f`，落后候选 42 个提交。[候选代码](https://github.com/kun520c/aircraft-war-android/tree/33dd5bbbd21fc347f9b386216c0dcdaf7116b3a8) · [主线快照](https://github.com/kun520c/aircraft-war-android/tree/10fafc1a225640cb13aeb2120b543ec740f7479f) · [原始 B11 阶段收据](B11_Java后端最终验收.md)

## A. 验收结论

Java 后端和共享 Core 完成本机独立复验，已检查范围内未发现待修复的 P0/P1。源码、数据库迁移及测试均沿用候选提交。本次文档分支只记录复验、文件整理和审核依据。正式 PR 链缺少两位成员的审核，`MAIN_INTEGRATED=NO`，`INTEGRATION_BLOCKED_BY_REVIEW=YES`。Android 正式客户端与跨端联调尚未开始。

## B. 从空构建目录运行两模块

HTTPS 独立克隆取得固定 HEAD，工作目录起始为 clean。北京时间 15:01:49 至 15:06:40，macOS 26.7.1 arm64、Temurin 21.0.13、Gradle Wrapper 8.14.3、Spring Boot 3.5.16、Docker Desktop 4.96.3 / Engine 29.9.2。Core 使用 JDK 21 编译为 Java 11 字节码。Server 使用现有 MyBatis、Flyway、JUnit 5、Testcontainers 和 MySQL 8.4.7。Docker 使用当前 Desktop Unix socket，测试库随机端口、禁用容器复用。

```sh
(cd game-core && ./gradlew clean test build --no-daemon --console=plain)
(cd game-server && ./gradlew clean test build --no-daemon --console=plain)
```

| 模块 | XML 套件 | testcase / 通过 | 失败 | 错误 | 跳过 | Gradle 耗时 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Core | 41 | 465 / 465 | 0 | 0 | 0 | 10 秒 |
| Server | 46 | 507 / 507 | 0 | 0 | 0 | 4 分 18 秒 |
| 合计 | 87 | 972 / 972 | 0 | 0 | 0 | 两次构建均成功 |

逐份核对了套件属性和 testcase 子节点。两次构建的 test 任务均实际执行。历史 B11 文档中的 `695514f1` 是当时的验证提交，本次直接验证 PR #35 的 `33dd5bbb`。原始 XML、测试名称、构建日志及本次升级记录收在本地 `Core-Server原始复验收据.zip`，SHA-256 为 `198069d4ff50ac8e760a772ec39cfd62efa89666ad7c987f47d45d340aee99b1`。

## C. 按业务核对本次证据

| 场景 | 本次实测 | 主要 JUnit 套件或独立实测 |
| --- | --- | --- |
| 账号与权限 | 注册、密码校验、登录、单 Token、Logout、重登替换、禁用和在途授权边界通过。服务重启保留账号，旧会话失效。 | AuthHttpIntegrationTest、AuthValidationHttpTest、AuthRestartHttpTest、OnlineAuthorizationIntegrationTest |
| 双人房间 | 两个独立 Java WS 客户端完成 CREATE/JOIN/READY/START、取消、离开和重新开局。非法或并发重复 START 保持单一世界。 | BattleWebSocketIntegrationTest、RoomMatchStartTest、BattleNetworkIntegrationTest |
| 移动与共享 Boss | 普通、困难均由两个客户端操纵各自飞机。MOVE 零向量回中，DASH 使用本人的比赛和方向。双方共用敌机、子弹和 Boss，每局只收一个相同的权威结果，随后可重新建局。 | CoopBattleNetworkIntegrationTest、BattleNetworkIntegrationTest、CoopMatchLifecycleTest |
| 得分及快照 | 普通在 tick 158 胜利，对齐 157 个共同快照，个人成绩 130/20、Boss 伤害 60/120。困难在 tick 212 胜利，对齐 211 个共同快照，成绩 140/10、伤害 100/150。历史、榜单与结算逐人核对。 | 原始 XML 中的 real sockets 和 verified COOP 输出 |
| WS v2 与恢复 | 旧战斗 v1 路径拒绝。物理断线在 tick 87、心跳静默在 tick 109 恢复原 matchId、世界和玩家实体，均在 tick 156 获胜。另测旧连接失权、离线队友获胜后原会话取回终局及旧终局先于新大厅。 | RecoveryNetworkIntegrationTest、RunningRecoveryTest、BattleNetworkConcurrencyTest |
| SOLO | 首次 201，相同请求 200，同键异内容 409。8 次并发得到 1 个 201、7 个 200，recordId 同为 32。分类榜单以分数、完成毫秒、id 稳定排序，个人历史只返回当前账号。 | ScoreHttpIntegrationTest、打包 JAR 上的指南示例 |
| COOP 事务 | 固定两个席位同事务。第二次 INSERT 注入真实约束失败后库内 0 行，正常重试 2 行，再次重放仍为 id 16、17。四事务同时保存同局只留两行。 | CoopScoreTransactionTest |
| 迁移与重启 | 从 R5 提交重新构建 JAR，先建立 V1/V2 并注册账号，再以本次 B11 JAR 升 V3。旧 playerId 可登录，校验和为 37197100、-58220741、2031563899。使用同一款新建 Testcontainers 镜像，指南实收 201/200/409，SOLO 榜单与历史相同。 | 独立升级记录、AccountMigrationTest |
| 容量与故障 | 64 房间、128 条真实 WS、4 次重连。64 次 PING 中位 142 µs、p95 459 µs。另用门闩阻塞 8 个 writer，第 9 个健康连接在 2.620 ms 收到新 tick。出站满、慢写、终局与新大厅竞争及关停均通过，普通/慢写场景回收后 writer 都为 0。 | BattleCapacityIntegrationTest、BattleNetworkConcurrencyTest、RoomBroadcastTest |
| 成绩故障 | 暂停本轮数据库时，其他比赛推进到 tick 8。恢复后原比赛写入两行。队满、重试三次耗尽及关停待处理项用可控夹具验证。锁住提交后强制结束比赛 JVM，同库新 JVM 可查原 1 条 SOLO 与 4 条 COOP，提交前的一场为 0 行。 | CoopProcessRestartTest、CoopScoreWriterTest |

Boss 场景固定种子和出场节奏，碰撞、命中、计分均执行真实 Core。局域测试经本机回环、Tomcat、HTTP 和 WS，慢 writer 用门闩控制。设备、WSS 部署、校园真实弱网和长时间压测均在本次执行范围之外。联机 ENDED 表示比赛已结算，个人历史出现相同 matchId 才说明已入库。内存待写结果在进程退出时仍可能丢失。[协议与查询](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md#b10-scores)

## D. 课程文件整理

整理前课程目录 12,368 个文件，逻辑 681,452,910 字节，文件实际分配 716,677,120 字节。对原有文件结算，整理后保留 12,365 个，逻辑 681,441,254 字节，实际分配 716,656,640 字节。新生成的审计材料另计。16 个已登记工作区的 HEAD、分支、未提交状态和 10,049 个工作文件的内容复核一致，两处含本地修改的工作区原位保留。

M01 解压目录有 14 个文件，ZIP 有 10 个。保留原 XML、MANIFEST、辅助源码，仅删除 `XmlRun.class`、`XmlRun$Recorder.class`、`XmlRun$CaseResult.class`。三者用 JDK 21、`--release 11` 和原 junit-platform-console-standalone 1.11.4 逐个重建并核对 SHA-256。M02B1 的 16 个实验文件与 tar.gz 的有效载荷逐一相同，解压目录整体转入本地可恢复隔离，原包原位保留。旧桌面修复包的 244 个有效载荷也相同，保留个人报告、源码和可读目录。两份历史 B11 ZIP 的 127、131 个清单项全部通过校验。详细文件、引用命中和回滚方法见课程根目录的 `文件整理清单.md`。

## E. GitHub 起始 36 个分支

使用 GitHub 实时 refs、`git merge-base`、`git branch -r --merged`、`git rev-list --left-right --count`、每分支的 `git log main..head` 和文件差异交叉核对。表内“领先”大于零表示提交尚未进入 main。19 个历史分支已成为 main 祖先。另有 13 个正式依赖、3 个分叉旧方案和 main。起始快照未见其他独立分支。创建文档 Draft #36 后远端共 37 个分支，新增 `review/backend-final-housekeeping`。回读时原 36 个分支的 HEAD 均与起始快照相同。

| 起始远端分支 | HEAD | 领先 / 落后 main | 本轮处置 |
| --- | --- | --- | --- |
| `main` | `10fafc1a225640cb13aeb2120b543ec740f7479f` | 0 / 0 | 主线，保留 |
| `feature/b06-b-authoritative-movement` | `ca0db13790b38617896d9a4e8b08ef8600f6f43d` | 2 / 0 | 正式链 #23，保留待审 |
| `docs/d01-documentation-alignment-20261115` | `fe0907f01d6ea35b7676b6f13ca918b19295f584` | 3 / 0 | 正式链 #24，保留待审 |
| `docs/d02-chat-handoff-20261115` | `5d3c7444d8846b248d2b6c114680ca9e9f237178` | 5 / 0 | 正式链 #25，保留待审 |
| `feature/b06-c-match-lifecycle` | `0ff91a1f8f437f882946a11fb96dc8b76211b895` | 8 / 0 | 正式链 #26，保留待审 |
| `feature/b06-d-battle-websocket` | `02622ed659fda628c853c20e663bb1d02fa84107` | 11 / 0 | 正式链 #27，保留待审 |
| `feature/b07-shared-coop-battle` | `4de13ade736888c506dd02159f7c08b39eaf9043` | 14 / 0 | 正式链 #28，保留待审 |
| `feature/b09-running-recovery` | `59b07c1bfbe732d46f4bba8075c82c4198607693` | 19 / 0 | 正式链 #29，保留待审 |
| `refactor/r1-movement-recovery` | `5bc30c7d8783ab41dcf1f1d517812bfa333ddcfb` | 24 / 0 | 正式链 #30，保留待审 |
| `refactor/r2-single-token-auth` | `0e33918e6562df4554fcd1d64dc990904dd03743` | 27 / 0 | 正式链 #31，保留待审 |
| `refactor/r3-auto-resume` | `632bc39ec5138b0b0f968511686abe29f03d4a45` | 29 / 0 | 正式链 #32，保留待审 |
| `refactor/r4-delivery-simplification` | `d92c14a5e4e61d832b4362907d851dedeb206582` | 35 / 0 | 正式链 #33，保留待审 |
| `review/r5-final-acceptance` | `ab917ce989cc68a80119e65a40c4c47c206a0d4b` | 38 / 0 | 正式链 #34，保留待审 |
| `feature/b10-score-leaderboard` | `33dd5bbbd21fc347f9b386216c0dcdaf7116b3a8` | 42 / 0 | 正式链 #35，保留待审 |
| `docs/taskbook-sync-20261109` | `eafd9a0c1664648a80ca3664c4f5cad1900c0a4f` | 0 / 98 | 已包含，未来归档候选 |
| `feature/core-00-baseline` | `fc2e3adcf50c07456be976ada3f2b25739ef6981` | 0 / 98 | 已包含，未来归档候选 |
| `feature/core-00b-contract` | `e33e0f4a9fa58b04d17c8510745cf04475850cdf` | 0 / 95 | 已包含，未来归档候选 |
| `feature/core-01-geometry` | `f8e08b564ed9f536a836a1453a9934d9999d0618` | 0 / 89 | 已包含，未来归档候选 |
| `feature/core-02a-world` | `e454d9027e4ae9f281a0b0cc9d9669d06624b3f3` | 0 / 85 | 已包含，未来归档候选 |
| `feature/core-02b1-combat` | `faeeda278fcf61260c920caf83d3c5b083e74219` | 0 / 79 | 已包含，未来归档候选 |
| `feature/core-02b2-shoot-factory` | `3a9a3d4dbc9316722057fbb77c4f9cbaff747c44` | 0 / 73 | 已包含，未来归档候选 |
| `feature/core-legacy-completion` | `b56c0c604386519558c7af97fd3882bb46f45a19` | 0 / 44 | 已包含，未来归档候选 |
| `feature/server-account-persistence` | `24b847fb5a9303e6d6956e2b167b274e956a3abf` | 0 / 40 | 已包含，工作树占用，先保留 |
| `feature/server-account-auth` | `590170f19a9c18adc10c4eabcbab5af99a2a5958` | 0 / 39 | 已包含，未来归档候选 |
| `feature/server-websocket-foundation` | `7f921200812acb9570826c69d81ac251e47daa89` | 0 / 38 | 已包含，未来归档候选 |
| `feature/server-room-lobby` | `7e84f115b5e86470c1da1e6e139fcec7e1518d90` | 0 / 29 | 已包含，未来归档候选 |
| `feature/server-room-state-machine` | `05a47698d0aba853a49142ba9c685e83dac1f7b8` | 0 / 26 | 已包含，未来归档候选 |
| `fix/server-room-phase-lock-boundary` | `b80054fea8ccdb944f8b83dea7f23a698a0e26ad` | 0 / 23 | 已包含，未来归档候选 |
| `feature/server-room-loop` | `eb826d70cf613c739acc5ae4b068b2fa6d016878` | 0 / 20 | 已包含，未来归档候选 |
| `refactor/server-joystick-input` | `f47ac8ab4ed00ccb6daae6d5399fa00b1d754dde` | 0 / 17 | 已包含，未来归档候选 |
| `feature/server-shared-world` | `f178f117ee3a69a36c34db943948811e5d0e0327` | 0 / 12 | 已包含，工作树占用，先保留 |
| `docs/g03-online-authorization-20261114` | `27ede061e76bcb8624da5d71b672b3ccd8a6eee7` | 0 / 1 | 已包含，未来归档候选 |
| `fix/g03-websocket-session-auth` | `4ce92330b5c6a936be00f27e15b41846ac9f5b8a` | 0 / 30 | 已包含，未来归档候选 |
| `feature/server-session-contract` | `779f58534eeeda9295509f368d9dc6577d253ff3` | 4 / 42 | 分叉旧方案 #9，保留历史 |
| `feature/server-guest-session` | `ce886b247e2c8ee4e53d697a59eb5a25d71f5430` | 7 / 42 | 分叉旧方案 #10，保留历史 |
| `docs/account-auth-redesign-20261111` | `61109615164f256e704b1f301e6326425ca68134` | 2 / 42 | 分叉旧方案 #11，保留历史 |

旧方案中，#11 仅有 6 个文档路径，含账号设计的固定引用，仍为 OPEN/Draft，GitHub 报冲突。#9 的 4 个路径记录早期访客契约，#10 的分叉共 24 个路径，含访客内存会话及其测试。#9、#10 已关闭且未合并，#10 的提交仍用于两个本地工作区，其中一个有修改。正式账号、R2 单 Token 和 R3 握手恢复已取代这些旧入口。可留作身份设计迁移、输入校验和并发测试的历史材料。可归档的 19 个分支仍须由成员逐个确认工作树、PR base、文档、脚本及 SHA 固定链接的可达性。[历史账号设计](https://github.com/kun520c/aircraft-war-android/blob/61109615164f256e704b1f301e6326425ca68134/docs/server/ACCOUNT_AUTH_REDESIGN.md)

## F. PR 依赖与双方审核

起始共有 35 个 PR，其中 19 个已合并、2 个关闭未合并、14 个开放。#23～#35 的共同状态为 OPEN / Draft，GitHub 对各自原 base 报 MERGEABLE，正式 Review、未解决讨论线程和普通评论均为 0。各 head 没有 CI 检查，仓库 Actions 运行记录为 0。逐项确认 base 是 head 的祖先，相邻项的 base 就是上一项的 head。下列提交均包含在本轮测试的最终候选中，未逐个检出 13 个中间提交重跑。

| PR | base SHA | head SHA | 文件 | 需双方查看 |
| --- | --- | --- | --- | --- |
| [#23](https://github.com/kun520c/aircraft-war-android/pull/23) | `10fafc1a2256` | `ca0db13790b3` | 28 | Core、C05、Android 对接 |
| [#24](https://github.com/kun520c/aircraft-war-android/pull/24) | `ca0db13790b3` | `fe0907f01d6e` | 27 | C05、Android 对接 |
| [#25](https://github.com/kun520c/aircraft-war-android/pull/25) | `fe0907f01d6e` | `5d3c7444d884` | 12 | C05、Android 对接 |
| [#26](https://github.com/kun520c/aircraft-war-android/pull/26) | `5d3c7444d884` | `0ff91a1f8f43` | 36 | C05、Android 对接 |
| [#27](https://github.com/kun520c/aircraft-war-android/pull/27) | `0ff91a1f8f43` | `02622ed659fd` | 24 | C05、Android 对接 |
| [#28](https://github.com/kun520c/aircraft-war-android/pull/28) | `02622ed659fd` | `4de13ade7368` | 33 | Core、C05、Android 对接 |
| [#29](https://github.com/kun520c/aircraft-war-android/pull/29) | `4de13ade7368` | `59b07c1bfbe7` | 64 | Core、C05、Android 对接 |
| [#30](https://github.com/kun520c/aircraft-war-android/pull/30) | `59b07c1bfbe7` | `5bc30c7d8783` | 23 | Core、C05、Android 对接 |
| [#31](https://github.com/kun520c/aircraft-war-android/pull/31) | `5bc30c7d8783` | `0e33918e6562` | 87 | C05、Android 对接 |
| [#32](https://github.com/kun520c/aircraft-war-android/pull/32) | `0e33918e6562` | `632bc39ec513` | 47 | C05、Android 对接 |
| [#33](https://github.com/kun520c/aircraft-war-android/pull/33) | `632bc39ec513` | `d92c14a5e4e6` | 64 | C05、Android 对接 |
| [#34](https://github.com/kun520c/aircraft-war-android/pull/34) | `d92c14a5e4e6` | `ab917ce989cc` | 28 | C05、Android 对接 |
| [#35](https://github.com/kun520c/aircraft-war-android/pull/35) | `ab917ce989cc` | `33dd5bbbd21f` | 59 | C05、Android 对接 |

双方审核时，请记录所审提交、成员及结论。后端成员核对账号失效、开局与终局竞态、双行事务和待写丢失窗口。Android 成员核对共享 Core 移动/伤害、C05 的 v2 STATE、握手恢复及成绩来源和同步显示。两人共同确认公共规则和协议。完成各项审核后，顺序从 #23 开始，每次合并后重新读取下一项 base/head、差异、祖先及测试结果，再决定调整 base 和合并。桌面测试和 GitHub 的 mergeable 字段不能代替成员签署。[集成跟踪](GitHub分支集成与历史记录.md#b11-integration)

## G. 文档版本与修订

正式本地 B11 工作区的 372 个文件按 Git 规范化后全部匹配 GitHub B11。其中 369 个磁盘文件逐字节相同，三个模块的 `gradlew.bat` 按 `.gitattributes` 用 CRLF 检出，仓库 blob 使用 LF。54 份 Markdown 的原始字节全部相同。GitHub main 有 310 个文件。B11 的 54 份 Markdown 中，1 份与 main 内容相同、29 份在 main 有旧版、24 份只在候选存在。所有 54 份均检查相对路径、锚点与 JSON 代码块。基线检查了 847 个相对链接、159 个站内 Markdown 锚点、16 个固定提交 Markdown 锚点、35 处固定源码行号及 52 个 JSON 代码块。实收 RUNNING/ENDED 的字段结构及 6 个成绩样例另行核对。此次审计也检查了每个远端分支树中的相对链接和 JSON 样例。#27～#30 的历史协议各有三段逐行发送的消息，分别按帧解析，每帧均为合法 JSON。文档提交及 GitHub 回读凭据见[文档 Draft #36](https://github.com/kun520c/aircraft-war-android/pull/36)和本地交付收据。

| 仓库路径 | B11 版本与 main 的关系 | 本次文档分支 |
| --- | --- | --- |
| `README.md` | main 有旧版 | 修订 |
| `AGENTS.md` | main 有旧版 | 沿用原文 |
| `docs/REQUIREMENTS.md` | main 有旧版 | 沿用原文 |
| `docs/ARCHITECTURE.md` | main 有旧版 | 修订 |
| `docs/PROTOCOL.md` | main 有旧版 | 修订 |
| `docs/ANDROID_BACKEND_INTEGRATION_GUIDE.md` | main 有旧版 | 修订 |
| `docs/DEVELOPMENT_GUIDE.md` | main 有旧版 | 修订 |
| `docs/WORK_SPLIT.md` | main 有旧版 | 沿用原文 |
| `docs/server/B10_成绩与排行榜源码指南.md` | main 无此文件 | 沿用原文 |
| `docs/server/B11_Java后端最终验收.md` | main 无此文件 | 沿用原文 |
| `docs/server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md` | main 有旧版 | 修订 |
| `docs/server/GIT_INTEGRATION_TRACKER.md` | main 有旧版 | 沿用原文 |
| `docs/server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md` | main 有旧版 | 沿用原文 |
| `docs/文档导航.md` | main 无此文件 | 修订 |
| `docs/server/B06_A_SHARED_WORLD_GUIDE.md` | main 有旧版 | 沿用原文 |
| `docs/server/B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md` | main 无此文件 | 沿用原文 |
| `docs/server/B06_C_MATCH_LIFECYCLE_GUIDE.md` | main 无此文件 | 沿用原文 |
| `docs/server/B06_D_BATTLE_NETWORK_GUIDE.md` | main 无此文件 | 沿用原文 |
| `docs/server/B07_SHARED_COOP_BATTLE_GUIDE.md` | main 无此文件 | 沿用原文 |
| `docs/server/B09_运行中断线恢复与安全续战.md` | main 无此文件 | 沿用原文 |
| `docs/server/R2_单Token认证.md` | main 无此文件 | 沿用原文 |
| `docs/server/R3_握手自动恢复.md` | main 无此文件 | 沿用原文 |
| `docs/server/R4-A_STATE_v2草案.md` | main 无此文件 | 沿用原文 |
| `docs/server/R4-A_消息投递安全基线.md` | main 无此文件 | 沿用原文 |
| `docs/server/R4-B_直接投递源码指南.md` | main 无此文件 | 沿用原文 |
| `docs/server/R4-C_WebSocket_v2_STATE与Android接入.md` | main 无此文件 | 沿用原文 |
| `docs/server/R4_完整重构交付与测试收据.md` | main 无此文件 | 沿用原文 |
| `docs/server/R5_最终验收与Java简洁性审查.md` | main 无此文件 | 沿用原文 |

R1 的现行入口在架构和协议的移动章节，B08 是暂缓项。上述历史指南保留原提交、数字与时点，R4/R5 的验收也保留独立意义。修订说明明确 Android 工程的骨架状态、克隆候选的命令及会话随服务进程重启失效。B05.1/B06-A 四份早期临时日志在原路径已不可读，进度表已注明，历史数字未重写。旧主克隆还有 7 份不同于当前所有远端分支同路径内容的本地文档，其中含独有的 Core 学习稿，均保留在原工作区。

## H. Java 实现

沿注册/登录、连接换绑、开局、固定步、终局、成绩事务和读查询复核调用链。相对 R5，成绩模块新增 Controller、Service、Mapper、ScoreView 和后台 writer 共 5 个生产 Java 文件，Core 生产源码无变更。榜单与个人历史共用 ScoreView。UUID 固定席位与数据库唯一键处理并发重放，Spring 事务代理保障两条成绩共同提交。游戏步释放业务锁后才交付不可变结果，单写线程和容量 64 的队列用于限制数据库等待。字段 `activeMatch` 用于停机时定位在途比赛。对局投递回调用于接入 writer 和测试夹具。

没有发现需要删除的重复 DTO、明显无用字段、生产调试输出或 Python 运行依赖。外部历史 Python 脚本仅用于旧阶段材料。现有 Java 分层足以覆盖课程要求，本次保留 R5 结构。[成绩源码与事务](B10_成绩与排行榜源码指南.md) · [共享战斗与终局](B07_双人协作Boss战与权威结算.md)

## I. 可核验收据

- 业务分支为 `feature/b10-score-leaderboard`，HEAD 为 `33dd5bbbd21fc347f9b386216c0dcdaf7116b3a8`。文档分支为 `review/backend-final-housekeeping`，基线为同一 HEAD。
- 本次 B11 可执行 JAR 的 SHA-256 为 `554c27f87bfbea76f94702b24d760a4aeaf6c9288046351ace60a47970873882`。本次 R5 升级起点 JAR 的 SHA-256 为 `113a4fd3f21c753badc04f17746060c7a94d40c3331aeecc88b73ef79a42d552`。
- 本地测试包含 87 份 XML、972 条 testcase 索引、两份构建日志、两次启动与升级见证及包内 SHA256SUMS。本地审计包保留 GitHub 快照、每个分支和 PR 的具体文件列表、按文件的三方 blob 比较、文件移动与删除哈希。版本化文档只提交复验结果和必要勘误。

## J. 剩余工作

两位成员审核公共 Core 与 C05 后，逐项处理正式依赖链，并单独决定旧 Draft #11 的去留。Android 正式开发、设备联调与课程环境验收仍待开始。旧临时日志仅保留出处，已知内存待写窗口按协议交接。
