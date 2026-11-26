# Git 集成跟踪与历史收据

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/GitHub分支集成与历史记录.md) · [游客版源码入口](README.md)

供维护者从主线合并记录回查各阶段提交、原 PR、测试条件与回退点。请先看正式主线集成，再按日期回看当时的分支依赖。 [源码入口 · GameServerApplication](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/GameServerApplication.java)

**页内导读**　[2026-11-22 正式主线集成](#2026-11-22-正式主线集成) · [2026-11-14 G03-S1/S2 最终集成收据](#2026-11-14-g03-s1s2-最终集成收据) · [2026-11-16 B09 集成与验收收据](#2026-11-16-b09-集成与验收收据) · [2026-11-20 R4-B 与 R4-C 交付](#2026-11-20-r4-b-与-r4-c-交付) · [2026-11-20 R5 独立验收](#2026-11-20-r5-独立验收)

<a id="main-delivery"></a>
## 2026-11-22 正式主线集成

#23～#36 已依赖次序逐个合入 `main`。每项均记录原 head、合并前 main、普通 merge commit 与两个父提交。#36 合并后 `main` 为 `6fa32f350290e9f9bd49196f33cd59c99443a415`，正式代码与 #35 相同，整树与 #36 原 head 相同。[逐项 SHA 与验收](最终main集成与后端交付报告.md) · [后端集成提交](https://github.com/kun520c/aircraft-war-android/commit/6fa32f350290e9f9bd49196f33cd59c99443a415)

用户于本次集成任务中确认，两名项目组员已在同一台电脑上线下审阅项目代码，并授权进行主线集成。该确认来自用户陈述，不能等同于 GitHub 正式 APPROVED Review。

历史记录日期：2026-11-14。以下是补充指令之前的核查记录；当时暂停合并，状态已由文末补充记录更新。

截至 2026-11-15，远端 main 为 `10fafc1a225640cb13aeb2120b543ec740f7479f`；#22 已合入 #15，#15～#21 均已合入 main，业务集成提交为 `902403ffec472833810899072dc30dae9f237f29`。[PR #23](https://github.com/kun520c/aircraft-war-android/pull/23) Open / Draft，base main、head `ca0db13790b38617896d9a4e8b08ef8600f6f43d`，main 是该 head 的祖先。详见 [D01 历史收据](D01_全仓文档审计与阶段状态核对.md)和 [G03-S2 最终集成](#g03-s2-integration)。以下 G01/G02/G03 各段保留当时结论，不代表当前仍阻塞。

- 整理前及本次结束时远端 main：`7124539f094001ff28c4b949549fd6372c4c300c`；本地 main 为 `ce2d0647c99d08f3d8376acc5b7ca46e249e4498`，未更新。
- 正式依赖顺序：#12 → #13 → #14 → #15 → #16 → #17 → #18 → #19 → #20。每个 head 包含前一 head；当前 #12 base 为 main，后续 PR 的 base 是前一 PR 的 head 分支。
- #12 `24b847fb5a9303e6d6956e2b167b274e956a3abf`、#13 `590170f19a9c18adc10c4eabcbab5af99a2a5958`、#14 `7f921200812acb9570826c69d81ac251e47daa89` 均仍为开放 Draft，未改 base、未合并，无 Merge Commit。GitHub 对当前各自 base 显示 CLEAN；改 base 后仍须重新检查。
- #13、#14 修改双方共管协议，GitHub 没有评审记录；项目 AGENTS.md 要求双方审核。#14 当前仅在握手时认证，退出、过期、禁用等不会撤销已建立的连接；当前仅支持 PING/PONG，此限制须在允许后续受保护业务前解决或完成明确的安全边界评审。鉴于本批须整体通过准入，暂停合并；代码重点审查不等于完整安全审计。
- 在固定提交的 `git archive` 临时导出中分别运行 `game-server/./gradlew clean test build --no-daemon --console=plain`：#12 通过 111 项、#13 通过 202 项、#14 通过 249 项，失败、错误、跳过均为 0。MySQL 使用 Testcontainers 临时容器。#14 对应 game-core 同命令通过 403 项，失败、错误、跳过均为 0。Java 21.0.13，Docker 29.9.2。证据保留于 `/private/tmp/aircraft-g01-d7ng0E`，属临时文件。
- 三个固定 head 均无 GitHub Check Runs 或提交状态；Actions 查询无运行记录，不能视为 CI 通过。GitHub #12～#14 无已提交评审及 review threads。独立访客实现 #9/#10 与账号设计 #11 仍为开放 Draft，暂保留待后续评估归档。
- G01-A 后续：完成双方协议评审并处理或明确接受 WebSocket 在线撤销边界；重新核验远端 SHA、差异、检查和测试，然后按 #12 → #13 → #14 逐项使用 Merge Commit；每次完成后复核并为下一项更新 base。禁止 squash/rebase 和删分支。
- G01-B 先等待 G01-A 完成，再依次核查 #15、#16、#17 的新 base、差异、并发边界、评审及回归；G01-C 随后以同样方式处理 #18、#19、#20。当前均未合并。
- `feature/server-shared-world` 当前 `177df6ec2ca4ec686a870e1f6b7352f6a70f6f98` 包含现有远端 main，可在现有分支继续开发；未来 merge commit 产生后须重新检查其祖先关系。旧分支及访客方案可能需要整理，未经评估不删除。
- 原工作树上的 Handler 空行修改、Core 学习稿、课程 ZIP、未命名目录保留；未使用 stash、reset、clean、额外 worktree 或切换分支。本记录为当前开发分支上的新建未跟踪文件，尚未提交或推送。

## 2026-11-14 补充指令后的 G01-A 收口

- 用户确认 Android 尚未开始开发，协议 v1 是后端暂定开发基线；客户端开发时联合验收，并未声称双方批准。缺少 Android 评审不再单独阻止本批合并。`docs/PROTOCOL.md` 的这一说明及安全门禁目前仅为开发分支本地未提交改动，未进入 main。
- #14 风险评估：握手时数据库验证 Bearer，注册表按玩家替换连接并条件删除旧回调；已建立连接在退出、禁用、Token 过期、刷新或新登录后不主动撤销，故仍可能进行 PING/PONG。当前仅开放心跳、未知业务类型拒绝，有限接受该边界，不代表完整在线授权；涉及房间/战斗的连接生命周期不可沿用此假设。受保护的房间和战斗业务正式合并前，须评审并解决或明确接受注销、禁用和到期的安全语义，并验证替换与并发边界；不得逐帧访问 MySQL。
- #12 已合并：Merge Commit `318cd31ec82f52ef7578b357e523f980ad269102`，父提交依次为原 main `7124539f094001ff28c4b949549fd6372c4c300c`、head `24b847fb5a9303e6d6956e2b167b274e956a3abf`。
- #13 已合并：Merge Commit `70ad9684fd6ffbbf7ad656556b28cbab91ac8880`，base 改为 main 后 merge-base 为 #12 head，增量仅 #13 自身提交。
- #14 已合并：Merge Commit `af5b00b02c3583f95d582ac5d22646baec62d37c`，base 改为 main 后 merge-base 为 #13 head，增量仅 #14 自身提交。最终 main 与 #14 head 的文件树一致。三次合并均使用 Merge Commit 且保留源分支。
- 本轮重新核验 head 未变化，沿用本日固定提交的实际回归：服务端 #12 111、#13 202、#14 249 项，Core #14 403 项，均无失败/错误/跳过；未重新运行。三个 head 无 GitHub Check Runs，不能称 CI 已通过。
- #15～#20 仍是开放 Draft；#15 base 仍为 `feature/server-websocket-foundation`，改 base 前须先完成上述安全门禁，随后核验真实差异、冲突、测试与协议验收安排；本轮未操作 G01-B/C。#9～#11 保持开放，旧分支未删除。
- 现有 `feature/server-shared-world` 包含 #14 head，但不包含 main 新增的三个 Merge Commit：merge-base 为 `7f921200812acb9570826c69d81ac251e47daa89`，main 独有 3 个合并提交、开发分支独有 14 个提交。可继续开发 B06-B；后续整合时须重新核查并保留合并历史。
- 原本地修改、未跟踪个人文件及本跟踪文档保留。未切换、stash、重置或清理工作树；本地 main 仍是旧引用。

## 2026-11-14 G02 安全门禁与交接

- 通过 GitHub 连接器复核：main `af5b00b02c3583f95d582ac5d22646baec62d37c`；#15～#20 均为开放 Draft，仍依次以先前特性分支为 base，未合并。#9～#11 均为开放 Draft。SSH DNS 在本执行环境不可用，未更新本地远端引用；`gh auth status` 未通过，不能据此断定凭据永久失效。
- **门禁不通过**：#15 Handler 从握手 principal 保存身份，业务消息只在 `connections` Monitor 内检查连接是否当前，然后修改房间；未核对会话是否退出、失效、过期或账号被禁用。新密码登录只替换数据库会话，除非建立新 WS，旧 WS 仍是注册表当前连接。refresh 轮换同样不撤销已连接 WS。`ConnectionRegistry` 条件删除与共用 Monitor 能保护已登记的新连接免受旧连接迟到消息/关闭回调影响，但不能证明账号授权仍有效。数据库故障时现有连接的房间操作不查库，因此不会安全失败。
- **并发边界**：在锁外先查库、再取得房间锁提交仍有 TOCTOU；注销、刷新、禁用或新登录可能在检查和修改之间提交。仅按固定时间轮询亦不能保证立即撤销。需要先明确单实例/多实例、管理端禁用入口和授权线性化语义；建议把会话版本/到期身份绑定连接，所有会话变更与受保护提交在统一可证明的同步/事务边界排序，成功撤销后条件失效连接，过期按服务端时间判断，数据库失败安全拒绝。数据库认证和网络发送不得持房间全局锁；跨进程或直接改库必须有一致性机制，不能假设本地事件可靠。实现须独立提交并覆盖退出、刷新重放、到期、禁用、新登录、旧回调、数据库故障和受控并发交错；再逐 PR 回归。方案仍需按实际部署与约束细化，不宣称已有修复。
- 按用户门禁停止 #15～#20 合并，未改 base、未关闭分支。B06-B 不能从当前 main 直接开始：main 尚无 B05/B05.1/B06-A；现有功能分支可做隔离研究，但安全修复和依赖链集成后需重新核对基线。
- 本轮指南见 [Android 交接](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/Android接入与双端联调指南.md)。固定历史测试：#14 服务端 249、Core 403；#20 PR 报告服务端 348、Core 425，均为此前结果，不是本轮重跑。当前环境 Docker socket 访问被拒绝，真实 MySQL/WebSocket 回归本轮未运行。
- GitHub 当前开放 PR 共 9 个（#9～#11、#15～#20）。#9/#10 已被正式账号路线替代，但仍有独立测试矩阵、实现和历史资料，尚未逐条确认全部可保留；#11 原设计与 main 的实现文档并非相同内容，未完成逐项核对。三者暂不关闭或标记已完整迁移。
- #1～#8 的远端 head 已被 main 包含，且未作为当前开放 PR 的 head/base；本地 worktree 清单未显示它们被检出。可供后续人工删除的候选为 `docs/taskbook-sync-20261109`、`feature/core-00-baseline`、`feature/core-00b-contract`、`feature/core-01-geometry`、`feature/core-02a-world`、`feature/core-02b1-combat`、`feature/core-02b2-shoot-factory`、`feature/core-legacy-completion`；删除前仍应复核远端和协作者需求。本轮未删除。`feature/server-account-persistence` 有本地 worktree，`feature/server-websocket-foundation` 是 #15 的 base，均暂保留。
- **本轮补充测试**：上文 Docker socket 被拒绝属于受限沙箱内首次检查；后续获得运行权限后，在 `/private/tmp/aircraft-g02-main-rfL5PM` 导出的 main `af5b00b` 上，使用 Gradle 8.14.3、Java 21、隔离 Gradle 缓存执行 `test build --offline --no-daemon --console=plain`：Core 38 suites/403 tests，server 18 suites/249 tests，失败、错误、跳过均为 0，二者 BUILD SUCCESSFUL。服务端测试包含真实 MySQL/HTTP/WebSocket 回归；这些是 #14 main 基线，不是 #15 的安全门禁验证。Gradle 原始输出保留于执行会话，JUnit XML 位于上述临时目录各模块 `build/test-results/test/`，属临时文件。

<a id="g03-security-gate"></a>
## 2026-11-14 G03 安全门禁与长期证据

- **审查结论**：实际源码支持在线授权缺口，主档案沿用 [P-019](后端工程实践与问题复盘.md#p019-g03)，验收沿用 [V-002](后端工程实践与问题复盘.md#v002-g03)。当前没有生产修复提交；数据库复核、同步失效与有界有效期仅为候选方案。最小 logout → 旧 WS READY 场景未做专项红灯复现，不能把基线通过记成安全绿灯。
- **基线与回归**：G03 经 SSH 443 核实 main 为 `af5b00b02c3583f95d582ac5d22646baec62d37c`，与 #14 Merge Commit 一致。已有临时独立 clone `/private/tmp/aircraft-g03-20261114` 的 `fix/g03-websocket-session-auth` 停在 #15 head `1f3320540e915b54049d2358ea2b99f5ab42c0ce`，尚无修复提交。在其 `game-server/` 执行 `./gradlew test --no-daemon --console=plain`，BUILD SUCCESSFUL，20 suites / 272 tests，失败/错误/跳过均为 0；真实 MySQL/HTTP/WebSocket 原回归通过，不证明在线撤销。Java 21.0.13、Gradle 8.14.3、Docker 29.9.2；初始沙箱 Docker/网络访问失败后获执行权限，不能记成测试一直被环境阻塞。原始输出在 G03 执行记录，XML 位于该 clone 的 `game-server/build/test-results/test/`，是可清理的临时证据。
- **PR 复核**：本次文档补录再次通过 GitHub 连接器确认 #14 已合并、#15～#20 均 OPEN/Draft，head 未改变：#15 `1f3320540e915b54049d2358ea2b99f5ab42c0ce`；#16 `be7cab1f23de09071d0059640ae1a1e13bb3dcc6`；#17 `c449819e000cb6e95d41c603a6fa46c6edc27e2b`；#18 `e3d899ad0671412462a3537880f01f2c82ae0a6e`；#19 `36665a860a1cc9ee7eab90156692aca48df0577d`；#20 `177df6ec2ca4ec686a870e1f6b7352f6a70f6f98`。base 仍为前一开发分支（#15 base 为 `feature/server-websocket-foundation`），未执行后续合并或改变 base。
- **安全集成顺序**：先实现修复并验证 V-002，再按 #15 → #16 → #17 → #18 → #19 → #20 核查及普通 Merge Commit 合并。若 #15 head 改变，必须重新检查下游旧祖先关系与真实差异；每次复核 main SHA、父提交、最终文件树和安全行为。B06-B 最终起点尚未确定，不把当前 main 或旧 #20 head 误记为已完成安全集成的起点。
- **归档**：G03 已向 #9/#10 添加访客方案退役说明并关闭，保留 PR 历史与分支；#11 仍含有效设计且被现行文档引用，保持 OPEN/Draft。本次补录复核上述状态，没有再次关闭或评论。G03 核查远端为 21 个分支，未删除任何远端分支，历史 Core 清理候选仍须执行前复核。
- **文档保存与提交边界**：本次扩充既有主档案并同步本记录、路线图、现有 Android 指南与 PROTOCOL，不创建重复指南或问题档案。原工作树留在 `feature/server-shared-world`；原有文档成果继续保留，Handler 空行、Core 学习稿、课程 ZIP 与未命名目录不纳入文档提交。文档须基于最新开发链独立保存，待 G03 修复与文档收口时核查最终增量，不能把 #15 引入、后续持续修改的路线图提前覆盖到旧 main；文档提交不构成生产修复或解除合并门禁。
- **本次文档分支**：在临时独立 clone `/private/tmp/aircraft-g03-docs-k0uxuq2j/repository` 创建 `docs/g03-online-authorization-20261114`，基于当前最新开发链 `177df6ec2ca4ec686a870e1f6b7352f6a70f6f98`，只保存上述五份文档（包含其已有交接成果）。本分支用于单独提交及 Draft 审阅，后续随 G03 修复收口，不直接合入旧 main；原工作区不切分支、不暂存或提交其他用户内容。
- **补录检查**：五份文档的 31 个 JSON 样例解析通过，78 处本地链接目标、新增显式锚点及引用式链接检查通过；P/H/D 原有编号保持，P-019 未重复，V-002 的 14 项均未勾选。文档差异空白检查通过。范围外原有未提交文件经 SHA-256 比对未变；本次没有改生产代码、重跑 Java 测试或执行 Android 联调。


<a id="g03-s2-integration"></a>
## 2026-11-14 G03-S1/S2 最终集成收据

- 起始重新核对 main `af5b00b02c3583f95d582ac5d22646baec62d37c`、#15 `1f3320540e915b54049d2358ea2b99f5ab42c0ce`、#21 `8db6ac038b67b2643735129c50e5b166fe509317`、#22 `44b26945979e46e9bea521968df0954724809ce4`。复用 `/private/tmp/aircraft-g03-20261114` 隔离 clone，未操作原工作区分支和未提交内容。
- S1 红灯 `10a2afffaddb68e39ba0b354fefeed719af8580c`、生产修复 `73bcf0443acfa6cc5da44cc876e1aa22d7fdb946`；S2 红灯 `1881129ca64f5e6f0aa2bec39301fe2075ef5d48`、最小修复 `f21432a9a7c943404c29f0e75cc131d0264ffcdc`、#22 最终审核 head `4ce92330b5c6a936be00f27e15b41846ac9f5b8a`。
- [#22](https://github.com/kun520c/aircraft-war-android/pull/22) 以 Merge Commit `7e84f115b5e86470c1da1e6e139fcec7e1518d90` 合入 `feature/server-room-lobby`，与审核 head 全树一致；正常向每层合入更新父分支后，原子、非强推发布五个分支。

| PR | 通过回归的开发分支 head | 合入 main 的 Merge Commit | server 测试 / 失败 / 错误 / 跳过 |
| --- | --- | --- | --- |
| [#15](https://github.com/kun520c/aircraft-war-android/pull/15) | `7e84f115b5e86470c1da1e6e139fcec7e1518d90` | `84b9dc9293f39a81878bb6d02e2be53ffb6e45b9` | 300 / 0 / 0 / 0 |
| [#16](https://github.com/kun520c/aircraft-war-android/pull/16) | `05a47698d0aba853a49142ba9c685e83dac1f7b8` | `b5b61bf20c23bff64fc7769fad3a4f8b53cc7736` | 320 / 0 / 0 / 0 |
| [#17](https://github.com/kun520c/aircraft-war-android/pull/17) | `b80054fea8ccdb944f8b83dea7f23a698a0e26ad` | `9294a31050a10b63ebe71a212b249438f6d6029d` | 327 / 0 / 0 / 0 |
| [#18](https://github.com/kun520c/aircraft-war-android/pull/18) | `eb826d70cf613c739acc5ae4b068b2fa6d016878` | `ee9bfc10f83f43d5b3000ae4020d82c0af399590` | 355 / 0 / 0 / 0 |
| [#19](https://github.com/kun520c/aircraft-war-android/pull/19) | `f47ac8ab4ed00ccb6daae6d5399fa00b1d754dde` | `d2114304c3c6b7474d78f027bee75db807dc2f25` | 376 / 0 / 0 / 0 |
| [#20](https://github.com/kun520c/aircraft-war-android/pull/20) | `f178f117ee3a69a36c34db943948811e5d0e0327` | `902403ffec472833810899072dc30dae9f237f29` | 376 / 0 / 0 / 0 |

- 每层真实执行 `game-server/./gradlew clean test build --no-daemon --console=plain`，MySQL Testcontainers、HTTP/WebSocket 均执行；最终 Core 同命令 39 suites/425 项全通过，0 失败/错误/跳过。#18 首次因 Handler 构造器测试夹具未适配编译失败，修复后完整重跑 355 项通过。未声称 GitHub Actions、Android、WSS 或多实例通过。
- 每层安全生产文件及专项测试与 #22 一致；保留 RoomManager 状态机/Monitor 和 RoomGameLoop 队列/方向模型，40ms 步不查库。合入 main 前后逐次核验预期 tree、实际双亲及安全提交祖先关系；没有重写 #12～#14 或丢弃后续业务改动。
- #21 文档分支从原 head 普通 merge 最新 main，人工保留历史与当前证据。相对业务 main 只修改文档；Before/After 的 23 个 S1 固定源码片段、S2 到期补测、Android 规则和原有工程记录共同保留。文档 PR 的最终合并状态及 main SHA 由 GitHub PR 和最终 evidence manifest 记录，本文不自引尚未生成的提交 SHA。
- B06-B 以包含 `902403ffec472833810899072dc30dae9f237f29` 的最新 main 为基线；文档收口不会改变已测代码。#11 仍为设计参考，本轮未处理其他历史 PR；全部远端源分支保留。未来网络游戏输入授权、消费时撤销及方向安全停止尚待独立验收，不因本次合并视为完成。
- 长期证据：`~/Documents/Reports/aircraft-war-android/2026-11-14-G03-S2-test-evidence/`，含原始红/绿/各层回归日志、XML、preflight/merged 收据及 manifest；S1 的原证据目录保留。原工作区 `feature/server-shared-world`/`177df6e` 的 tracked diff、status 与 untracked 哈希单独核对，未 stash/reset/clean、未改分支、未纳入提交。

<a id="b06-c-integration"></a>
## 2026-11-15 B06-C 内部对局收据

- **基线。** 重新核对远端 main `10fafc1a225640cb13aeb2120b543ec740f7479f` 与 #23、#24、#25 的 Open / Draft 状态、base/head、源码差异及祖先关系。依赖链为 main → #23 `ca0db13790b38617896d9a4e8b08ef8600f6f43d` → #24 `fe0907f01d6ea35b7676b6f13ca918b19295f584` → #25 `5d3c7444d8846b248d2b6c114680ca9e9f237178`。#11 是历史设计。
- **分支。** [PR #26](https://github.com/kun520c/aircraft-war-android/pull/26) 为 Open / Draft，`feature/b06-c-match-lifecycle` 派生自 #25，base 为 `docs/d02-chat-handoff-20261115`。实际验证的代码提交为 [`dee230a4e29b2f57feb0bb1f5e248f340c906266`](https://github.com/kun520c/aircraft-war-android/commit/dee230a4e29b2f57feb0bb1f5e248f340c906266)。
- **工作区。** 检查了本地分支、HEAD、差异、工作树和未跟踪文件。初建的管理工作树受写入权限限制，后续在课程目录下的独立 checkout 实施。原检出的用户改动和个人资料保留。D02 目录继续保存交接时点。
- **测试及口径。** 本轮 Core 40 套件/439 项、server 35 套件/439 项，均无失败、错误或跳过。真实 MySQL、HTTP、WebSocket 和实际内部分步已验证。D01 数量留作历史。详见 [B06-C 验证与证据](B06-C_双玩家原子开局与对局调度.md#验证与证据)。
- **集成范围。** 交付供 Draft 审查，战斗网络接线、双方协议评审、实际跨端与部署验收按后续阶段推进。


<a id="b06-d-integration"></a>
## 2026-11-16 B06-D 战斗网络收据

- **真实直接依赖。** 开工通过 GitHub 连接器核实 #26 仍 Open / Draft，head `feature/b06-c-match-lifecycle` / `0ff91a1f8f437f882946a11fb96dc8b76211b895`，base `docs/d02-chat-handoff-20261115` / `5d3c7444d8846b248d2b6c114680ca9e9f237178`。HTTPS fetch 的实际 main 为 `10fafc1a225640cb13aeb2120b543ec740f7479f`，上游尚未进入主线；依赖仍为 main → #23 → #24 → #25 → #26 → B06-D。
- **工作区保护。** 原 `aircraft-war-android` checkout 仍在 `feature/server-shared-world`，有用户未提交内容和课程文件。复用干净的 `aircraft-war-android-b06-c` checkout 新建独立 `feature/b06-d-battle-websocket`；没有 reset/clean、强推、合并或删除原分支，B06-C 分支引用保留。
- **固定代码与 Draft。** `a0c1a6fa370b8f28c173f3785cfa37e3bd7a2c4b` 包含生产和测试，后续提交只改文档。[PR #27](https://github.com/kun520c/aircraft-war-android/pull/27) 已创建并回读为 Open / Draft，base 为 `feature/b06-c-match-lifecycle` / `0ff91a1f8f437f882946a11fb96dc8b76211b895`，状态 `DONE_DRAFT`，未合并。创建时本地、远端和 PR HEAD 一致为 `7c699384a8208288329d859a3489683951586e7d`；回填 PR 链接后的最终 SHA 与再次核对结果保存于 `~/Documents/University/实验课/软件构造实验/2026-11-16-B06-D-测试证据/final-git-receipt.json`，避免在提交正文内自引用尚未生成的提交哈希。
- **验证。** Core/server 顺序完整构建、实际 XML 数量、失败与复测、退化补丁以及真实双客户端步骤见 [B06-D 指南](B06-D_战斗WebSocket与异步投递.md#验证与原始证据)。测试用隔离 Testcontainers MySQL，不操作个人数据库。
- **边界。** 后端 Java 客户端自测不等于 Android 协议确认或双机验收；真实慢 socket/WSS/部署/持续 TPS 未验收。用户个人学习状态不自动变为通过。专用 Security Review 子代理在本环境不可用，本轮为 Codex 直接源码复核、测试与故障注入，未声称独立代理审计。
- **额度。** 本轮授权仅在可确认剩余 ≤1% 时最多使用一张重置卡；实际消耗 0 张，没有在额度/卡状态不明时调用重置。


<a id="b07-integration"></a>
## 2026-11-16 B07 共享战斗交付

- 开工通过 GitHub 连接器和实际 fetch 核实 #27 Open/Draft，base `feature/b06-c-match-lifecycle`，HEAD `02622ed659fda628c853c20e663bb1d02fa84107`。#23/#24/#25/#26 仍依次为 Open/Draft，HEAD `ca0db13` / `fe0907f` / `5d3c744` / `0ff91a1`，main `10fafc1`。
- 复用干净 checkout `~/Documents/University/实验课/软件构造实验/aircraft-war-android-b06-c`，创建 `feature/b07-shared-coop-battle`；原始 `aircraft-war-android` checkout 的未提交改动、课程 ZIP 和其他分支保持不变，没有 reset/clean/强推/自动合并。
- 实现/测试提交 `ccde81fe3ccce590b0382e00a4b133f8addbfb54`。[B07 PR #28](https://github.com/kun520c/aircraft-war-android/pull/28) 已创建为 Open/Draft，状态 `DONE_DRAFT`；直接 base 为 `feature/b06-d-battle-websocket` / `02622ed659fda628c853c20e663bb1d02fa84107`，不跨过未合并前置。文档提交 `11423ccb07766210c787c8d876418e19f1383ac2`；回填 PR 链接后的最终 SHA 保存于证据目录 `final-git-receipt.json`，并再次核对本地、远端和 PR HEAD。
- 在 `ccde81f` 按 Core → Server 执行 clean test build：Core 41/460，Server 39/491（套件/用例），失败/错误/跳过均 0；后续仅文档提交，最终 HEAD 以 PR 和本地 final-git-receipt.json 为准。证据目录为 `~/Documents/University/实验课/软件构造实验/2026-11-16-B07-测试证据.qjImws/`。实际规则、失败/修复、测试层次和源码学习见 [B07 指南](B07_双人协作Boss战与权威结算.md)。
- 共享协议/规则仍待 Android 组员审核，Draft 不是双方确认或真机验收。B09 安全续接和 B10 持久化未实现；个人 `NEEDS_LEARNING` 不变。


<a id="b09-integration"></a>
## 2026-11-16 B09 集成与验收收据

- **状态** `DONE_DRAFT`，[PR #29](https://github.com/kun520c/aircraft-war-android/pull/29)，OPEN / Draft，未合并。head 分支 `feature/b09-running-recovery`；base `feature/b07-shared-coop-battle` / `4de13ade736888c506dd02159f7c08b39eaf9043`。已验收代码 HEAD 为 `966e9669636a4a9310af16bc1751aa27482dda62`；其后只更新文档，最终分支 HEAD 可在 PR Commits 核对。本地最终完整 HEAD / PR/base 收据在下述证据目录 `final-git-receipt.json`，避免把尚未生成的文档提交 SHA 写成事实。
- **当前远端复核** main `10fafc1a225640cb13aeb2120b543ec740f7479f`；#23 `ca0db13790b38617896d9a4e8b08ef8600f6f43d` → #24 `fe0907f01d6ea35b7676b6f13ca918b19295f584` → #25 `5d3c7444d8846b248d2b6c114680ca9e9f237178` → #26 `0ff91a1f8f437f882946a11fb96dc8b76211b895` → #27 `02622ed659fda628c853c20e663bb1d02fa84107` → #28 `4de13ade736888c506dd02159f7c08b39eaf9043` → #29。相邻 PR 的 head 分支是下一项 base；全部 OPEN / Draft。#9/#10 CLOSED 且未合并，#11 仍 OPEN / Draft；#12～#21 已合并，#22 先合入 #15 再进入 main。本轮无 merge、rebase、强推或删分支。
- **提交** `c3b88e0` 实现与专项；`04ea609` 将恢复围栏限定于恢复消息并保留 G03 已准入大厅响应；`c8020b8` 让并发测试以授权/房间不变量验证扫描先关闭；`966e966` 补齐原认证/开局用例的只读不变量和受控扫描分支。后续文档提交见 PR，不改变已测代码。
- **测试** 在上述代码 HEAD 按 Core → Server 分别执行 `./gradlew clean test build --offline --no-daemon --console=plain`。Core 41 suites / 464 tests，Server 42 suites / 527 tests；两个 BUILD SUCCESSFUL，失败、错误、跳过均为 0。XML 属性汇总与 testcase 实数一致。2026-11-16 19:24（北京时间）完成；环境 macOS 26.7.1 arm64、Temurin 21.0.13、Gradle 8.14.3、Docker Desktop 4.96.3 / Engine 29.9.2、Testcontainers mysql:8.4.7。不是 GitHub CI 或 Android 验收。
- **证据** `~/Documents/University/实验课/软件构造实验/2026-11-16-B09-测试证据/`：manifest、最终日志/XML、保留的失败记录、GitHub 元数据、文档链接检查及哈希清单。构建产物与可能含测试凭据的原始日志留本地，不上传仓库；摘要及可重跑源码见 [B09 指南](B09_运行中断线恢复与安全续战.md)。
- **工作区** 在原本干净的 `aircraft-war-android-b06-c` checkout 创建独立 B09 分支。`aircraft-war-android` 的 `feature/server-shared-world`、用户未提交/未跟踪资料及其他工作区均未修改。
- **文档整改** 顶部“最新 B06-D”更新为 B09，并补全 B07/#28 与 B09/#29 的真实依赖；旧 B05/B06 下一步、D01/D02 和阶段指南加历史标识，原测试数字不回写。中文导航为唯一目录入口，既有内容源未复制/重命名。B08 OPTIONAL 用户暂缓，B10 PLANNED；Android/C05 及个人学习仍待验收。

<a id="r1-integration"></a>
## 2026-11-19 R1 移动与断线规则

- 直接基线为 `59b07c1bfbe732d46f4bba8075c82c4198607693`。R1 使用独立 worktree，回看原规则可直接检出该提交。
- 提交顺序为规则测试 `ece7d8d`、实现 `e993951`、网络并发验证 `f4df323`、文档 `c504cf4`。R1 以 `feature/b09-running-recovery` 为目标分支交付。[Draft PR #30](https://github.com/kun520c/aircraft-war-android/pull/30)。
- Temurin 21.0.13、Gradle 8.14.3，按 Core → Server 执行 `clean test build --offline --no-daemon --console=plain`。Core 41 套件、465 项，Server 42 套件、528 项。最终失败、错误、跳过均为 0。Server 使用 Testcontainers `mysql:8.4.7` 与真实 HTTP/WebSocket。
- 普通、困难两个共享 Boss 均由两名玩家实际参战并统一结算。心跳、Refresh、Access 到期及双方轮换四种恢复场景也完成了 Boss 战。Android 双真机待验收。


<a id="r2-integration"></a>
## 2026-11-19 R2 单 Token

R2 的直接基线是 R1 Draft #30 的 `5bc30c7d8783ab41dcf1f1d517812bfa333ddcfb`。生产代码提交为 `4a14ae5f039208eb4c5e991fa10bcea416a3a469`，测试与预先编写的迁移表为 `3c85b672d72c2f4e5f4917047de62a9b296cbab7`。[R2 分支的 Pull Request](https://github.com/kun520c/aircraft-war-android/pulls?q=is%3Apr+head%3Arefactor%2Fr2-single-token-auth)

- 在 R2 独立工作树依次执行 Core、Server 的 Gradle `clean build`。两个模块各 41 个 JUnit 套件。Core 465/465、Server 480/480 通过，失败、错误、跳过均为 0。Server 使用隔离的 Testcontainers `mysql:8.4.7`、真实 HTTP 和 Java WebSocket。
- 普通、困难双人 Boss 战终局分别在第 158、212 步结算，双方合计 Boss 伤害为 180、250，两局总分均为 150。心跳超时和物理断网后，同一 Token 显式 RESUME 时为第 119、89 步，随后在第 156、158 步完成原局。
- 以类名和规范化 JUnit 显示名按出现次数比较 R1 的既有 XML，Server 450 项匹配，R2 有 30 项新增或改名，R1 有 78 项退役或改名。原 Core 465、Server 528 属于历史收据。中途两次回归分别发现开局测试的门闩放错阶段、广播过滤妨碍物理断连清理，均保留原断言后修复。[业务映射、源码与并发说明](R2_单Token认证.md)

B10 成绩与排行榜尚未开发，Android 双真机尚未验收。

<a id="r3-integration"></a>
## 2026-11-19 R3 连接归属与自动恢复

原 Token 握手后按首帧恢复，沿用 WebSocket v1 和单 JVM 会话。[源码学习指南](R3_握手自动恢复.md) · [可执行的协议示例](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/docs/PROTOCOL.md#r3-auto-recovery)

直接基线为 R2 的 `0e33918e6562df4554fcd1d64dc990904dd03743`。R3 实现与回归提交为 `1bfcbdce597b923e5341ac99ab5863cf83c47312`。R3 以 `refactor/r2-single-token-auth` 为目标分支。[R3 Draft PR #32](https://github.com/kun520c/aircraft-war-android/pull/32) · [R2 Draft PR #31](https://github.com/kun520c/aircraft-war-android/pull/31)

- **完整构建。** 2026-11-19 在 macOS 26.7.1 arm64、Temurin 21.0.13、Gradle 8.14.3 和 Docker Engine 29.9.2 上依次进入 `game-core`、`game-server` 运行 `./gradlew clean test build --offline --no-daemon --console=plain`。Core 41 套件、465/465 项通过。Server 41 套件、491/491 项通过。两个构建均成功，XML 的测试项实数与套件属性一致，失败、错误、跳过均为 0。Server 使用隔离的 Testcontainers `mysql:8.4.7`。
- **真实双 WebSocket。** 两个新账号经 HTTP 登录、建房、准备、开局、移动并共同击败 Boss，再次开局。普通和困难分别比对 157、211 份双端快照，在 tick 158、212 结束。实际 Boss 伤害分别为 180、250，两局队伍总分均为 150。传输断开在 tick 87、心跳静默在 tick 117 自动接回同一世界，均于 tick 156 获胜。独立测试还校验了原大厅席位恢复、撤销立即释放，以及队友在玩家离线时获胜后重连首帧交付完整相同的结果。[双人主链](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopBattleNetworkIntegrationTest.java) · [自动恢复网络测试](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RecoveryNetworkIntegrationTest.java)
- **并发边界。** `RunningRecoveryTest` 26 项、`BattleNetworkConcurrencyTest` 16 项。可控时钟、游戏步门闩与阻塞发送器覆盖最后一击和恢复同时发生、旧输入和迟到快照、同 Token 双握手、慢端与终局、拒绝操作不得延长原有期限，以及初始投递失败后下一条连接仍能接回原局。Android 双真机尚待移动端验收。[恢复竞争](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RunningRecoveryTest.java) · [发送竞争](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkConcurrencyTest.java)
- **R3 文档校验。** 14 份变更 Markdown 的本地路径、锚点与引用均可解析；39 个 JSON 代码块解析成功。7 条自动恢复样例另外使用本轮编译的 Java 类核验了房间字段、首帧顺序、原世界 tick 0 投影、回中输入及终局内容。

<a id="r4-a-integration"></a>

## 2026-11-19 R4-A 设计与安全基线（未重构）

- **Git 边界。** 开工时核实 #32 为 open/draft，head `refactor/r3-auto-resume` = `632bc39ec5138b0b0f968511686abe29f03d4a45`，base `refactor/r2-single-token-auth`；本地 R3 HEAD 和远端 head 相同。从该提交建立独立工作树与 `refactor/r4-delivery-simplification`。本轮 [Draft #33](https://github.com/kun520c/aircraft-war-android/pull/33) 只指向 R3，不修改 #32、main 或旧工作树。保护测试提交：`404ed53c47d6b8d287d91b8434529fb1672faccc`。
- **隔离环境。** 实测 macOS 26.7.1 arm64、Temurin 21.0.13、仓库 Gradle Wrapper 8.14.3、Docker Desktop Engine 29.9.2；Server 使用 Testcontainers `mysql:8.4.7` 临时库、真实 HTTP 和 Java WebSocket 客户端。没有使用开发库、已有数据卷或 Android 客户端，未提交日志/构建产物。
- **复现。** 在独立工作树的 `game-core/`、`game-server/` 中分别运行 `./gradlew clean test build --offline --no-daemon --console=plain`。先跑完全未改的 R3，再对新测试定向运行 `./gradlew test --tests '*BattleNetworkConcurrencyTest.queuedEndKeepsItsOriginalRoomAndPrecedesNextBattleOnTheSameSocket' --tests '*BattleNetworkConcurrencyTest.writeFailureAfterTakeoverCannotDetachReplacementOrInterruptItsInputs' --offline --no-daemon --console=plain`（Server 目录），最后全量重跑 Server 和 Core。

| 代码与范围 | 套件 | 实际执行 / 通过 | 失败 / 错误 / 跳过 |
|---|---:|---:|---:|
| 原始 R3 Core | 41 | 465 / 465 | 0 / 0 / 0 |
| 原始 R3 Server | 41 | 491 / 491 | 0 / 0 / 0 |
| A 新增的两个门闩用例，定向 | 1 | 2 / 2 | 0 / 0 / 0 |
| A 交付态 Core | 41 | 465 / 465 | 0 / 0 / 0 |
| A 交付态 Server | 41 | 493 / 493 | 0 / 0 / 0 |

两个阶段的完整构建均成功。数量来自各模块 `build/test-results/test/TEST-*.xml`，逐项数 `<testcase>` 并与套件统计核对；定向 2 项已包含在 493 内。`BattleNetworkConcurrencyTest` 16→18 项，`RunningRecoveryTest` 仍为 26 项。交付态真实双 WebSocket 的 MEDIUM/HARD 分别比对 157/211 份同 tick 快照，终局 tick 158/212，Boss 总伤害 180/250，两场总分各 150。门闩慢写和迟到 IOException 是受控 transport 测试，不等于真实弱网测量。

文档验证：6 份变更 Markdown 的本地链接与锚点已核对；9 个 JSON 样例均可解析且无重复键。用本轮编译的 Java 类生成完整实体投影，比对 RUNNING tick 21 的全部玩家、敌机、子弹和 Boss，以及同轨迹 tick 223 的结束原因、比分和 Boss 伤害。另穷举五个生命周期动作的局部顺序，明确区分「R3 允许」与「B 要排除」的交错；不把该有限模型当成目标系统的压力测试。

[架构、锁图与保护矩阵](R4-A_消息投递安全基线.md) · [v2 草案和真实实体样例](R4-A_STATE_v2草案.md)。R4-B/C 均未开始：上述数字只证明 R3 现行语义可重跑；没有测试尚不存在的直接 outbox、v2 服务端、Android 双真机、多慢端压力或生产性能。B 准入 `CONDITIONAL_GO`，不是合并或提前切协议的授权。

<a id="r4-integration"></a>

## 2026-11-20 R4-B 与 R4-C 交付

R4 沿用 Draft #33，head 分支为 refactor/r4-delivery-simplification，base 为 refactor/r3-auto-resume。以下固定点按祖先顺序排列。

- R3 基线为 [632bc39](https://github.com/kun520c/aircraft-war-android/commit/632bc39ec5138b0b0f968511686abe29f03d4a45)。
- R4-A 的设计与保护测试为 [b0d957d](https://github.com/kun520c/aircraft-war-android/commit/b0d957d7a2442a2890fd0e2205f6674aec89ce17)。
- R4-B 的独立 v1 回退点为 [a5551b2](https://github.com/kun520c/aircraft-war-android/commit/a5551b2e168bb4cae36e900179227d99c1b5a37d)。Core 465 项，Server 494 项，B1～B4 均通过。
- 单一 v2 协议、独立客户端及容量测试为 [ce5204d](https://github.com/kun520c/aircraft-war-android/commit/ce5204d765980e035e546d8fb64974ab1ee6911e)。
- [7325ca0](https://github.com/kun520c/aircraft-war-android/commit/7325ca0aa7bdfa69662b28ea6dacfdd31695b5a6) 单独验证 Jackson 编码失败后另一端仍在原局。最后一个提交汇总协议、源码与收据，其完整 SHA 记录在 PR 正文和本地交付证据。

[阶段与最终回归收据](R4_完整重构交付与测试收据.md) · [Draft PR #33](https://github.com/kun520c/aircraft-war-android/pull/33)


<a id="b11-integration"></a>
## 2026-11-22 合并前的历史集成计划

以下记录 B11 候选提交当时的依赖和计划。执行结果见[正式集成收据](#main-delivery)。

1. 按 #23 → #24 → #25 → #26 → #27 → #28 → #29 → #30 → #31 → #32 → #33 → #34 → #35 顺序评审。#24、#25 的文档提交也在 #26 的祖先链。双方复核共享 Core 的移动、伤害和 Boss 规则，逐项审核 C05 的对外协议。
2. 按原链逐个使用保留祖先的 merge commit。每个父 PR 合入后，先刷新 main 和后继 base/head，核对 `git merge-base --is-ancestor`、三点差异和 GitHub 合并性，再调整后继的 base 并复跑 Core、Server。当时的 v1 按各阶段回归，Android 联调使用 v2。
3. #34 后复核 B10 的 V3、双人事务、Android C05 和进程故障边界。B10 的三个实现/测试回退点是 `7f73188`、`e384e01`、`695514f`。按依赖逆序审查普通 revert。已保存的玩家成绩随数据库保留，Flyway V3 迁移用后续版本向前修正。双真机、校园网络和 HTTPS/WSS 单列课程证据。[各 PR 基线和核验收据](B11_Java后端最终验收.md)

<a id="r5-integration"></a>

## 2026-11-20 R5 独立验收

核对的远端 main 为 `10fafc1a225640cb13aeb2120b543ec740f7479f`。#23～#33 均为 Open / Draft，GitHub 对各自现有 base 报告可合并。每项 base SHA 都是其 head 的祖先，上一项 head 分支是下一项 base。依赖从 #23 顺序到 #33，再到 R5。#24/#25 虽然主要是文档，也处于 #26 的祖先链。

R5 从 #33 的 `d92c14a5e4e61d832b4362907d851dedeb206582` 创建，普通提交可逐项审查。合并前应先取得双方对公共 Core 和 v2 约定的审核。按编号从主线端依次集成，每次用保留祖先的 merge commit，复核合并后的 `main`、后续 PR 的 base、差异和完整构建。遇到主线变动、冲突或审批缺失时，暂停对应 PR 并复核。现有分支与回退点继续保留。[各 PR 的 SHA、差异范围及门槛](R5_最终验收与Java简洁性审查.md#r5-git)
