# 飞机大战 Java 后端｜工程亮点、技术难题与设计决策档案

**当前状态（2026-11-22）**　`main` 已交付 Java 后端。40 ms 游戏步在锁外提交不可变结果，数据库等待由独立成绩线程承担。COOP 成绩由一个后台线程写入，最多 64 场等待，每场最多尝试三次。两名玩家的成绩同一事务提交。JVM 崩溃、队满或重试耗尽时，尚未提交的成绩可能丢失。 以下工程案例保留各阶段测量日期、故障条件与限制。[最终主线与复验](最终main集成与后端交付报告.md) · [B10 源码](B10_成绩与排行榜源码指南.md) · [B11 历史故障收据](B11_Java后端最终验收.md)

> 长期维护主档案。首次建立：2026-11-12（Asia/Shanghai）。初次归档和 B03-A 发送设计复核的代码基线为 `88267e4aa22d886753e85e1644f8a8635b7d63fc`，分支 `feature/server-room-lobby`。

导航：[项目现状](#chapter-1) · [工程亮点](#chapter-2) · [问题日志](#chapter-3) · [架构决策](#chapter-4) · [简历草稿](#chapter-5) · [待验证事项](#chapter-6) · [长期更新](#chapter-7)

<a id="chapter-1"></a>
## 第一章：项目现状与真实性声明

### 1.1 定位、分工和使用原则

这是哈尔滨工业大学（深圳）软件构造课程的 Android 飞机大战项目，也作为 2028 届本科生准备 Java 后端实习的学习项目。本人主要负责 Java 后端设计、开发、源码学习与验证，另一名组员主要负责 Android 客户端；共享 Core 和协议需要共同维护。代码和设计使用 Codex 辅助完成，Git 作者名、提交数量和测试数量不能证明本人已经独立掌握实现。

本档案记录“项目真实存在的成果”，不自动等同于“本人完全独立设计实现的能力”。正式投递前，须能解释关键源码、独立复现主要问题，并如实说明辅助开发及个人贡献。当前没有真实用户规模、QPS、并发在线人数、性能收益百分比或生产运行经历的证据，不作相关声明。

本人贡献以实际完成的需求取舍、源码审阅、修改、调试和验证为依据。对 Codex 辅助生成的实现，能在 IDEA 跟踪关键调用、独立修改并解释设计取舍后，再记录本人已掌握的范围。

证据分四类：**实际问题**须有历史失败或修复记录；**设计风险**表示主动防范，不能说成发生过的线上事故；**已实现待验证**须写明验证层次；**未实现**只能列计划。方案比较中标为“复盘对照”的内容是本次分析，不冒充当时实际讨论过的备选方案。历史状态限定于各条目注明的基线；后续增量见长期更新日志与进度文档。

### 1.2 初次归档的 Git / PR 状态（2026-11-12）

本次通过 GitHub 连接器读取 PR #7–#15 及远端 main，并用本地提交历史和源码交叉核对；没有切分支、创建 worktree、合并、关闭、变基或强推。

- **远端 main 与本地 origin/main**：`7124539f094001ff28c4b949549fd6372c4c300c`，已合入单机 Core；服务端仍是健康检查骨架。**本地 main** 停在初始化 `ce2d0647c99d08f3d8376acc5b7ca46e249e4498`，落后远端 57 个提交，不能用它代表最新主线。
- [PR #7][pr7]：已合并，head `3a9a3d4dbc9316722057fbb77c4f9cbaff747c44`，合并提交 `71f6e7770f122d159a363a4a8729c491fc63380e`；射击策略、普通敌机工厂及终局保护。
- [PR #8][pr8]：已合并，head `b56c0c604386519558c7af97fd3882bb46f45a19`，合并提交为上述 main；剩余单机迁移、审查与 M12 封板。PR 正文和旧报告仍有“继续 Draft”措辞，**实时 merged 状态优先**。
- [PR #9][pr9]：OPEN / Draft，head `779f58534eeeda9295509f368d9dc6577d253ff3`，base main；早期访客契约。[PR #10][pr10]：OPEN / Draft，head `ce886b247e2c8ee4e53d697a59eb5a25d71f5430`，base `feature/server-session-contract`；访客实现。两者为已被正式账号路线取代的探索，没有合入当前实现链。
- [PR #11][pr11]：OPEN / Draft，head `61109615164f256e704b1f301e6326425ca68134`，base main；账号重设计的文档依据，独立于实现分支，不代表认证功能已交付。
- [PR #12][pr12]：OPEN / Draft，head `24b847fb5a9303e6d6956e2b167b274e956a3abf`，base main；账号持久化。
- [PR #13][pr13]：OPEN / Draft，head `590170f19a9c18adc10c4eabcbab5af99a2a5958`，base `feature/server-account-persistence`；正式 HTTP 认证。
- [PR #14][pr14]：OPEN / Draft，head `7f921200812acb9570826c69d81ac251e47daa89`，base `feature/server-account-auth`；原生 WebSocket。
- [PR #15][pr15]：OPEN / Draft，head `88267e4aa22d886753e85e1644f8a8635b7d63fc`，base `feature/server-websocket-foundation`；WAITING 大厅。本地 HEAD 和 origin 对应分支同 SHA。

当前实现链是 `main → #12 → #13 → #14 → #15`；#11 是设计来源，#9/#10 不是当前正式认证前置。后端功能“在开发分支实现并有本地测试”与“已合并主线、双方协议验收、Android 真机联调”是不同结论。

### 1.3 已完成和未完成

已实现（B03-A 基线）：平台无关的单机 Core；MyBatis/MySQL/Flyway 账号持久化；Spring Security 注册、登录、查询、刷新、退出；经认证的原生 WebSocket 及应用层 JSON PING/PONG；两人 WAITING 房间创建、加入、准备、离开、30 秒成员恢复和状态广播。

B03-A 归档时尚未接入真实业务：双人权威战场、START_GAME、RUNNING/FINISHED 战斗状态流转、双人 Boss 伤害与计分、战场快照恢复、排行榜持久化、WebSocket 心跳超时和在线认证撤销通知。双方 ready=true 仍是 WAITING，matchId=null；Core 单机 Boss 已存在，不能据此宣称共享 Boss 战完成。

初次归档的[架构说明][architecture]、README 和[分工][work-split]留有早期阶段描述。这里以固定提交源码和[协议 B03-A][protocol]界定该阶段的实现范围，持续进度另见[开发进度与路线图](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。

B04 增量建立了四态枚举、开局条件和同对局结束规则，生产仅接入 WAITING 关闭及大厅状态门禁。状态机规则已准备，真实 RUNNING/FINISHED 业务接入尚未完成。验证与提交见[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)，生产源码解释见[B04 指南](B04_ROOM_STATE_MACHINE_GUIDE.md)。

B05 调度与输入基础已实现，真实战场接入待 B06。生产源码提供房间内有界输入、单次固定步消费和停止清理，验证通过内部 RUNNING 夹具。网络游戏操作、真实开局、战场快照与生产调度仍待接线。见 [B05 源码指南](B05_ROOM_LOOP_GUIDE.md)和[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b05-room-loop)。

B05.1（2026-11-14）纠正了用户源码学习发现的移动语义偏差：内部 MOVE 从目标坐标改为 360° 摇杆方向分量，完整回归通过。该阶段提出的首版固定基础速度、径向死区 0.1、归一化、方向保持与安全停止均为 B06 实现契约，未实现权威移动。沿用 H-012、D-011、V-017，问题另记 P-025；不新增重复亮点。

B06-A 双玩家世界已合入 main。B06-B 分支完成内部权威移动、授权与控制失效后的停止，以及受房间 CAS 保护的精确位置快照。B06-C 已接内部原子开局、共享调度和结束发布。B06-D 分支已接战斗网络与非排名生命周期结束，见 H-016/P-026/D-014。见 H-012～H-015、V-002、V-017 及 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

**以下为修复前 G03 历史快照，当前结果见 [G03-S2](#p019-g03-s2-integration)。** G03（2026-11-14）复核发现已有连接的授权生命周期尚未闭合，沿用 [P-019 的安全门禁审查](#p019-g03)和 [V-002 验收矩阵](#v002-g03)。当前 main 已合并 #12～#14，#15～#20 因安全门禁未合并；#15 基线 272 项回归通过不证明在线撤销安全。尚无生产修复，不新增已完成亮点或架构决策。以下早期 Git / 测试记录保留其历史时间范围，最新状态见 [Git 收口记录](GIT_INTEGRATION_TRACKER.md#g03-security-gate)。

### 1.4 证据等级与初次归档的验证口径

- **源码已核对**：引用使用完整 Commit SHA 固定的 GitHub 文件链接；类、方法及测试名对应真实文件。固定源码链接默认取 `88267e4`，历史访客和原设计单独固定到各自 SHA。PR 链接提供讨论与当次记录，不能代替源码。
- **历史执行、初次归档复核**：初次归档时直接解析当时的 JUnit XML。服务端 `game-server/build/test-results/test/` 为 20 suites、272 tests，Core `game-core/build/test-results/test/` 为 38 suites、403 tests；两者实际 testcase 数一致，失败/错误/跳过均为 0。服务端 XML 时间为 2026-11-12 07:41–07:42 UTC（北京时间 15:41–15:42），与 B03-A 验证记录相符。本地 build 目录会被后续构建覆盖，不能视为不可变的 CI 制品或单凭 XML 证明源树身份。
- **独立归档复核**：M12 的 `core-final-xml/` 为 403 项，`desktop-regression-xml/legacy/` 为 29 项，`desktop-regression-xml/geometry/` 为 58 项，均零失败/错误/跳过。读取三类缺陷红灯日志、难度/几何红灯 XML、Astra 终局/数值红灯 XML及 `differential-replay.json`；后者记录 9 场景 × 1600 步 = 14,400 步、前后指纹一致。该比较是 **M12 起始与最终 Core**，不是旧 Swing 与新 Core 的所有随机轨迹等价证明。
- **仅历史报告支持**：#10 的 194 项、#12 的 111 项、#13 的 202 项、#14 的 249 项是各阶段记录，不相加为独立用例总数；本次未逐阶段重跑，也未为这些历史版本找到逐次不可变服务端制品。初次归档时的 272 项可佐证保留测试在后续阶段通过。
- **初次归档未执行**：Gradle/Java 测试、数据库启动或迁移、Android 构建和真机联调、WSS 部署及压测。此次实际执行的是历史读取、XML 计数、引用/结构/范围检查。没有业务代码改动，不把历史构建成功伪称为本次重新构建成功。

原始 Core 证据根目录为 `/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-core-migration-evidence/`，使用子目录 `astra-20261111/`、`m12-20261111/`。本机可复查，未上传仓库；远端读者先看[M12 报告][m12]及[Astra 报告][astra]。原始日志缺失时应降级结论，不补写事故故事。

<a id="chapter-2"></a>
## 第二章：工程亮点候选库

状态定义：`READY` = 工程证据足够，可作简历候选，仍需本人掌握；`NEEDS_LEARNING` = 实现和证据存在，须补理解/独立复现；`NEEDS_VALIDATION` = 目标表述仍缺关键验证；`NOT_FOR_RESUME` = 不宜写为当前成果。状态不代表已通过课程或跨端验收。

### H-001｜平台隔离、单局状态所有权与真实流程模板

**亮点 ID：H-001**

- **标题**：平台隔离、单局状态所有权与真实流程模板
- **所属开发阶段**：M00–M12 / PR #7、#8
- **业务背景**：旧 Swing Game 继承 JPanel，调用图片、Timer、音效和全局英雄，无法直接承载多房间独立状态。
- **遇到的工程挑战**：拆掉平台和全局状态，同时保留课程玩法、模式及结算顺序。
- **实际设计与实现**：CoreWorld 每局 new HeroAircraft、Random；step 委托 final advanceFrame；逻辑尺寸替代图片尺寸，输出不可变视图/事件。保留工厂方法、道具简单工厂、射击策略和同步观察者。当前每世界仍是一架英雄。
- **使用的核心技术**：Java、对象所有权、模板方法/策略/工厂/观察者、Gradle Composite Build。
- **为什么采用这个方案**：先建立可测试的规则边界，再由客户端或未来服务端执行者驱动。
- **相比更简单方案的优势及代价**：比复制 Swing Game 易隔离和复用；代价是维护平台适配、玩法等价测试与规则差异。Core 本身按串行调用设计，不是线程安全多人引擎。
- **实际源码位置**：[旧 Game][legacy-game]、[旧英雄][legacy-hero]；[CoreWorld 构造/step][core]、[AbstractDifficultyRules.advanceFrame][rules]、[WorldView][view]。
- **PR / Commit 证据**：[PR #7][pr7]、[PR #8][pr8]；[独立英雄 f8e08b5][c-f8e08b5]、[流程模板 55c43f3][c-55c43f3]。
- **已验证的测试或行为**：InstanceIsolationTest、CoreWorldOwnershipTest、[GameFlowTemplateTest][flow-test]及 M12 403 项；历史字节码 major55、jdeps 仅 java.base。
- **尚未验证的边界**：Android API26/ART、D8/R8未实测；Java11字节码不等于Java11运行时已实跑；双人核心未实现。
- **是否适合 Java 后端实习简历**：NEEDS_LEARNING；可作规则引擎与封装素材，不能写成已交付权威多人战场。
- **是否需要本人进一步学习或独立复现**：需要：从旧 Game 跟到新模板，独立解释阶段顺序、状态归属及五种模式的实际调用。

### H-002｜用确定性回放和红绿证据保护迁移行为

**亮点 ID：H-002**

- **标题**：用确定性回放和红绿证据保护迁移行为
- **所属开发阶段**：M08–M12
- **业务背景**：迁移容易改变碰撞取整、随机消费次序、火力到期及致死短路。
- **遇到的工程挑战**：单个数值断言不足以发现长流程偏差，也不能把“同种子”当跨平台同步证明。
- **实际设计与实现**：每局随机源、注入时钟、不可变历史视图；回放比较公开快照/事件和隐藏计数/随机状态；M12缺陷分别保留旧版红灯与修复后绿灯。
- **使用的核心技术**：JUnit、参数化测试、可控时间、回归与差分回放。
- **为什么采用这个方案**：给规则迁移和局部重构提供可追溯证据。
- **相比更简单方案的优势及代价**：比手玩更可复现；代价是夹具维护和部分白盒结构耦合，有限样本不构成形式化等价。
- **实际源码位置**：[AuditFullReplayTest][replay]、[CoreWorldViewTest][view-test]；CoreWorld(seed)/setTimeSource。
- **PR / Commit 证据**：[PR #8][pr8]；[12246f8][c-12246f8]、[a969315][c-a969315]、[54464b0][c-54464b0]；[M12 F 节][m12]。
- **已验证的测试或行为**：M12 403 项，原395保留、新增8；归档9场景14,400步差分equal=true；桌面29、几何58项。
- **尚未验证的边界**：未覆盖所有输入、极限位移或ART/JVM一致性；快照不是存档恢复格式。
- **是否适合 Java 后端实习简历**：READY；适合表述验证方法与发现的具体缺陷，不能换算成性能提升。
- **是否需要本人进一步学习或独立复现**：仍需：独立构造一个旧版失败用例，解释快照之外为什么还比较随机与计数状态。

### H-003｜稳定玩家身份与可验证的 MyBatis/MySQL 持久化

**亮点 ID：H-003**

- **标题**：稳定玩家身份与可验证的 MyBatis/MySQL 持久化
- **所属开发阶段**：B02-A1、A2/A3
- **业务背景**：访客重建身份不能承接长期战绩归属；昵称可重名，不能当认证身份。
- **遇到的工程挑战**：统一username规范化、并发唯一性、事务参与以及UTC时间映射。
- **实际设计与实现**：注册生成稳定UUID playerId；username规范化后唯一，nickname可重复；Mapper XML参数绑定/显式resultMap；Flyway V1/V2版本演进，共用DataSource的Spring事务。
- **使用的核心技术**：MyBatis Mapper XML、MySQL/InnoDB唯一约束、Flyway、Spring事务、UTC DATETIME(6)。
- **为什么采用这个方案**：业务SQL可见且独立维护；数据库裁决跨连接冲突，账号身份独立于登录会话。
- **相比更简单方案的优势及代价**：比内存身份和业务直写JDBC更适合持续存储与学习；代价是SQL/XML/DTO映射维护、数据库启动依赖。MyBatis仍依赖底层JDBC。
- **实际源码位置**：[AccountRepository.createWithoutCredentials/findByPlayerId][account]、[AccountMapper.xml][account-xml]、[AuthTransactions.register][transactions]、[V1][v1]、[V2][v2]。
- **PR / Commit 证据**：[PR #11][pr11]、[PR #12][pr12]、[24b847f][c-24b847f]、[PR #13][pr13]。
- **已验证的测试或行为**：[AccountRepositoryTest][account-test]：8线程同名写入仅1成功；同昵称合法；新连接池仍查回原ID；Mapper提交前外部不可见、提交后可见；[AccountMigrationTest][migration-test]与[AuthRestartHttpTest][auth-restart]重建上下文。
- **尚未验证的边界**：未验证数据库进程崩溃恢复、生产权限/TLS、多版本MySQL或成绩落库；A1无凭据记录为DISABLED，不能称A1已实现登录。
- **是否适合 Java 后端实习简历**：READY；适合持久化、唯一约束、事务和时间语义。
- **是否需要本人进一步学习或独立复现**：仍需：独立写一次Mapper映射，复现两事务唯一键竞争、回滚和UTC微秒往返。

### H-004｜Spring Security 可信身份与密码认证闭环

**亮点 ID：H-004**

- **标题**：Spring Security 可信身份与密码认证闭环
- **所属开发阶段**：B02-A2/A3
- **业务背景**：注册/登录后，HTTP与WS握手必须从凭据推出身份，不能相信客户端playerId。
- **遇到的工程挑战**：把密码、principal、过滤器异常和Controller异常分开，避免匿名回退和状态泄漏。
- **实际设计与实现**：AuthenticationManager→PasswordLoginProvider→UserDetailsService/PasswordEncoder；Argon2id加盐，锁外计算后锁内复核；Bearer过滤器建立不含密码/token的principal，默认拒绝未授权路由。
- **使用的核心技术**：Spring Security、Argon2id、STATELESS、SecurityContext、AuthenticationProvider。
- **为什么采用这个方案**：复用安全链处理身份，把业务接口与认证细节解耦；密码使用抗猜测的内存成本。
- **相比更简单方案的优势及代价**：比Controller手写鉴权路径清楚；代价是学习过滤器顺序、401/403边界与密码运算成本。STATELESS不等于没有数据库会话。
- **实际源码位置**：[SecurityConfiguration.passwordEncoder/apiSecurity][security]、[PasswordLoginProvider][provider]、[OpaqueTokenAuthenticationFilter][filter]、[AuthErrors][errors]。
- **PR / Commit 证据**：[PR #13][pr13] / [590170f][c-590170f]；[认证导航][auth-guide]。
- **已验证的测试或行为**：[AuthHttpIntegrationTest][auth-http]：加盐Argon2参数、未知/禁用/错误密码统一拒绝、Query/Cookie/重复Header拒绝、principal身份及上下文隔离。
- **尚未验证的边界**：没有生产安全认证结论；未知账号假哈希不保证网络绝对恒时；未完成密码找回/修改与Android安全存储。
- **是否适合 Java 后端实习简历**：NEEDS_LEARNING；优先简历候选，掌握调用链后使用。
- **是否需要本人进一步学习或独立复现**：需要：画出一次密码登录与一次Bearer认证的执行顺序，说明密码Argon2id和随机Token的SHA-256为何用途不同。

### H-005｜数据库会话、原子轮换与并发撤销

**亮点 ID：H-005**

- **标题**：数据库会话、原子轮换与并发撤销
- **所属开发阶段**：B02-A2/A3
- **业务背景**：账号需要单会话替换、短期访问和可续签；刷新、退出、新登录可能交错。
- **遇到的工程挑战**：保证消费旧refresh、写新refresh、轮换access原子完成，重放撤销必须真正提交。
- **实际设计与实现**：32字节随机不透明token只存SHA-256；Access默认15分钟、session/refresh绝对7天；玩家行锁后以FOR UPDATE当前读复核会话，轮换在同事务；重放返回rejected，事务外再抛401。authVersion在登录/有效撤销递增，自然到期和普通刷新不增。
- **使用的核心技术**：Spring事务代理、MyBatis、InnoDB行锁与当前读、版本字段、一次性refresh。
- **为什么采用这个方案**：即时HTTP失效和会话替换直接由数据库表达；短Access减少单凭访问凭据的使用窗口，refresh承担续签。
- **相比更简单方案的优势及代价**：比长效单token更可控；代价是每次HTTP鉴权/握手查库，严格重放策略会使重复刷新赢家也失效，响应丢失需重新登录。
- **实际源码位置**：[AuthTransactions.login/refresh/logout/matches/revoke][transactions]、[AuthService.refresh][service]、[AuthMapper.xml锁查询][auth-xml]、[TokenCodec][codec]。
- **PR / Commit 证据**：[PR #13][pr13] / [590170f][c-590170f]；[认证实现状态][auth-design]。
- **已验证的测试或行为**：[AuthHttpIntegrationTest][auth-http]的重放提交与并发刷新；[AuthTransactionIntegrationTest][auth-tx]的回滚、并发登录/退出/刷新；[AuthCommitFailureHttpTest][auth-commit]提交前KILL连接。
- **尚未验证的边界**：503不证明所有网络分区下一定回滚；无refresh宽限或明文重发缓存；在线WS不会自动得知撤销；未穷尽所有线程交错。
- **是否适合 Java 后端实习简历**：NEEDS_LEARNING；最值得深入的事务素材。
- **是否需要本人进一步学习或独立复现**：需要：用两个连接独立复现P-010～P-012，解释普通快照读与锁定当前读、提交后报错和客户端single-flight。

### H-006｜严格 HTTP 输入边界及未结束 chunk 的提前拒绝

**亮点 ID：H-006**

- **标题**：严格 HTTP 输入边界及未结束 chunk 的提前拒绝
- **所属开发阶段**：B02.1探索、B02-A2/A3正式实现
- **业务背景**：请求可能无Content-Length、分块传输或用多字节/转义放大，不能只验证解析后字符串。
- **遇到的工程挑战**：按实际字节拒绝超限，同时防止读取器为了等chunk结束而阻塞。
- **实际设计与实现**：AuthRequestReader显式最多读limit+1，超限立即413；严格UTF-8、唯一字段、字符串类型、无尾随根对象；不同接口分别设字节上限。AuthErrors写出后flush。
- **使用的核心技术**：Servlet InputStream、Jackson严格解析、真实Socket回归。
- **为什么采用这个方案**：先约束原始输入，再做语法和字段校验，避免仅依赖声明长度。
- **相比更简单方案的优势及代价**：比直接反序列化边界清楚；代价是单独维护Reader及错误优先级。字节上限不等于完整慢速请求防护。
- **实际源码位置**：[AuthRequestReader.read/decode][reader]、[AuthErrors.write][errors]。
- **PR / Commit 证据**：[PR #13][pr13] / [590170f][c-590170f]；[认证导航开发问题第4项][auth-guide]。
- **已验证的测试或行为**：[AuthValidationHttpTest.overLimitChunkedRequestReturnsBeforeClientFinishesBody][auth-validation]：声明4096字节chunk但仅发513字节，refresh上限512，未补齐chunk即收到413；精确上限与合法chunked也有测试。
- **尚未验证的边界**：没有保留本次可复核的修复前阻塞原始日志；历史报告、最终源码和现存绿灯可对应，不能声称线上DoS事件或全部慢请求已解决。
- **是否适合 Java 后端实习简历**：READY；可写真实开发问题与验证方法，注明证据层次。
- **是否需要本人进一步学习或独立复现**：仍需：自行复现阻塞，解释为什么MockMvc不能替代尚未结束的真实Socket输入。

### H-007｜复用安全链的原生 WebSocket 与连接替换

**亮点 ID：H-007**

- **标题**：复用安全链的原生 WebSocket 与连接替换
- **所属开发阶段**：B02.2-A、B03-A增量
- **业务背景**：两个登录玩家需要持续通信，同账号重连会产生旧回调。
- **遇到的工程挑战**：把认证身份、当前连接登记、实际网络关闭和消息序号分别处理。
- **实际设计与实现**：/ws/v1/battle握手经安全链；Handler从Authentication中的AuthenticatedPlayer取ID；上行playerId=null。注册表replace后关闭旧连接，remove(key,value)只删本连接。独立上下行seq与严格七字段JSON信封。
- **使用的核心技术**：Spring原生WebSocket、ConcurrentHashMap条件删除、Jackson、JDK WebSocket测试客户端。
- **为什么采用这个方案**：当前自定义协议只需直接消息收发，原生Handler易于跟踪；未引入STOMP broker。
- **相比更简单方案的优势及代价**：比裸Socket复用HTTP认证及框架；比STOMP职责少但需自管协议/发送/连接。不存在两框架性能对比证据。
- **实际源码位置**：[WebSocketConfig][ws-config]、[BattleWebSocketHandler.afterConnectionEstablished/processMessage][handler]、[ConnectionRegistry.replace/remove][registry]。
- **PR / Commit 证据**：[PR #14][pr14] / [7f92120][c-7f92120]；[PR #15][pr15]增加注册表临界区。
- **已验证的测试或行为**：[BattleWebSocketIntegrationTest][ws-test]双账号真实登录、PING/PONG、握手拒绝、重复seq、4096字节/分片/多字节；[ConnectionRegistryTest][registry-test]迟到回调与close失败。
- **边界及后续修复**：B02.2-A 当时仅握手认证；后续 G03 已对连接登记与 WAITING 受保护命令重新授权，见 [P-019](#p019-g03-s1)。G03 当时自然到期、退出或禁用不会主动通知空闲连接；B09 后续已补内存失效扫描与心跳。PING/PONG 是应用 JSON，不是 WebSocket 控制帧，也不构成新的数据库认证。
- **是否适合 Java 后端实习简历**：NEEDS_LEARNING；适合通信基础和生命周期防范素材。
- **是否需要本人进一步学习或独立复现**：需要：独立解释put新连接→close旧连接→旧回调的交错，以及入站seq和下行seq为什么不能复用。

### H-008｜双人 WAITING 房间的双索引一致性

**B06-C** 延用同一 RoomManager 锁发布运行时和维护两份索引。版本覆盖 READY 往返和成员离开后重新加入，结束同锁释放两个位置。[源码指南](B06_C_MATCH_LIFECYCLE_GUIDE.md)

**亮点 ID：H-008**

- **标题**：双人 WAITING 房间的双索引一致性
- **所属开发阶段**：B03-A
- **业务背景**：按房间查成员，同时按玩家阻止重复入房，第三人不能占最后一个名额。
- **遇到的工程挑战**：两份Map和成员容量必须一起检查/更新，线程安全Map不能自动保证复合操作。
- **实际设计与实现**：RoomManager单例使用同步方法；rooms与playerRooms一起更新；普通成员离开重置房主ready，房主离开删除房间及全部归属；返回不可变State。Handler用connections锁把当前连接检查、业务修改和广播排队包在一起。
- **使用的核心技术**：Java synchronized、HashMap/LinkedHashMap、不可变record快照、显式状态约束。
- **为什么采用这个方案**：当前单实例两人大厅适合短临界区，优先把不变量写清楚。
- **相比更简单方案的优势及代价**：比散落Map操作更容易核对一致性；代价是全实例串行临界区、服务重启丢失房间，不能跨实例扩展。
- **实际源码位置**：[RoomManager.create/join/ready/leave/removeMember][rooms]、[GameRoom][room-model]、[Handler.handleTextMessage][handler]。
- **PR / Commit 证据**：[PR #15][pr15] / [88267e4][c-88267e4]。
- **已验证的测试或行为**：[RoomManagerTest][room-test]抢最后一席只有一名赢家、同玩家并发create仅一个归属；[真实WS大厅用例][ws-test]创建/加入/准备/离开/关闭。
- **尚未验证的边界**：无RUNNING状态、开局规则或战斗循环；同玩家并发加入不同房间由共同锁/requireOutside推导受控，现有专项并发用例是同玩家create，仍宜补cross-room join专项测试。
- **是否适合 Java 后端实习简历**：NEEDS_LEARNING；适合并发不变量和有限状态管理，勿写完整对局状态机。
- **是否需要本人进一步学习或独立复现**：需要：列出容量≤2、玩家至多一房及索引相符三项不变量，手推两种并发交错。

**2026-11-12 B04 初始增量（沿用 H-008，31993ba 历史实现）：** [RoomPhase][b04-phase] 只允许四条合法边；[GameRoom][b04-room] 用私有相位/对局标识和同步业务方法，在校验完毕后一起提交状态，避免重复开局覆盖 matchId。RoomManager 继续保护成员与双索引，关闭时先保留清理名单，转换成功后再删索引。模型锁不替代管理器锁或当前连接检查。开局/结束方法没有生产调用者，仅用独立对象或测试夹具验证规则；非空 matchId 不证明战场存在。H-008 保持 NEEDS_LEARNING，不能写作已完成真实对局。

**2026-11-12 锁边界审查增量：** 用户在源码学习中主动指出不同 Monitor 的风险，详见 [P-014 同步边界记录](#p014-lock-boundary)。本次将内部提交统一交给 RoomManager，同一个临界区覆盖成员检查和生命周期写入，GameRoom 只执行规则并检查所属锁；没有增加锁系统，也没有开放真实开局。初始实现的模型锁结论限于当时的独立对象测试。

### H-009｜成员身份独立于连接的 30 秒 WAITING 恢复

**亮点 ID：H-009**

- **标题**：成员身份独立于连接的 30 秒 WAITING 恢复
- **所属开发阶段**：B03-A
- **业务背景**：短暂断网不应立即丢掉房间位置，但无限占位也不合理。
- **遇到的工程挑战**：连接替换、显式RESUME、到期清理及迟到旧回调不能互相覆盖。
- **实际设计与实现**：Member保存playerId、session和deadline；断线解绑/取消ready但保留成员30秒；新连接需RESUME；now>=deadline失效，请求前与定时扫描复用离开规则。新连接未恢复不延长原窗口。
- **使用的核心技术**：Clock、成员状态迁移、条件绑定、Spring @Scheduled。
- **为什么采用这个方案**：稳定账号身份让重新认证后的连接能认领原成员；网络对象只是当前传输载体。
- **相比更简单方案的优势及代价**：比断线立即删除体验可恢复；代价是保留容量、deadline边界和清理分支复杂度。房主过期关闭整房，成员过期仅退席。
- **实际源码位置**：[RoomManager.disconnected/resume/expireDisconnected][rooms]、[Handler.afterConnectionClosed/cleanExpiredRooms][handler]。
- **PR / Commit 证据**：[PR #15][pr15] / [88267e4][c-88267e4]；[B03-A指南][room-guide]。
- **已验证的测试或行为**：[RoomManagerTest][room-test]精确30秒边界；[RoomBroadcastTest][broadcast-test]重复建连不续期、请求前清理；[真实WS测试][ws-test]恢复、替换及真实定时清理。
- **尚未验证的边界**：NEEDS_VALIDATION所指为端到端恢复体验：无Android双设备、静默断网及时检测、WSS；服务重启丢房间；不恢复RUNNING战场/快照。
- **是否适合 Java 后端实习简历**：NEEDS_VALIDATION；只可写“本地测试验证的WAITING成员恢复”，暂不写完整断线重连能力。
- **是否需要本人进一步学习或独立复现**：需要：独立演示旧回调不影响新绑定，并在双设备环境记录断网识别时间与30秒窗口起点。

### H-010｜锁外有序广播、有界队列与发送权交接

**亮点 ID：H-010**

- **标题**：锁外有序广播、有界队列与发送权交接
- **所属开发阶段**：B03-A
- **业务背景**：`RoomManager` 是同一 Spring 容器内的单例 Bean，实例同步方法共用该对象的 Monitor。若在这些方法里直接调用阻塞的 `sendMessage()`，同房玩家及其他房间的操作都可能等待慢客户端释放锁。
- **遇到的工程挑战**：快照必须与业务变更对应，同时避免同连接并发写、下行序号错乱，以及移出锁后交接发送权时遗漏消息。
- **业务锁与网络 I/O**：`RoomManager` 在同步方法内修改状态、复制快照并确定收件人。Handler 在外层 `connections` 锁内组织连接校验、调用业务方法和 `broadcast()` 入队。入队发生在房间方法返回之后，`flushPending()` 在两把业务锁都释放后执行网络发送。该边界使慢网络写不持有业务锁，业务处理和排队本身仍占用共享临界区。
- **每连接有界队列**：`ConnectionState` 为每条连接持有容量 **256** 的 `ArrayBlockingQueue<Outbound>`。`enqueue()` 用 `offer()`，队满时立即返回失败，清理积压并入队 1013 关闭指令，已经进入网络发送的消息不会被中断。256 只限制单条连接的排队项，服务器连接数、总消息量和全局 `pendingSends` 没有同等上限。
- **CAS 单发送者**：`flush()` 用 `sending.compareAndSet(false, true)` 取得当前连接的发送权。CAS 失败的线程直接返回，无需等待该连接的网络发送。同一连接按 FIFO 处理 PONG、ERROR、ROOM_STATE，由发送者统一分配 `serverSeq`。不同连接有独立发送权，可以由不同调用线程并发发送。
- **并发设计亮点｜释放发送权后再检查 outbox**：线程 A 的最后一次 `poll()` 已返回空，`sending` 仍为 true。此时 B 把新的 `Outbound` 放入 `outbox`，再把 session 放入 `pendingSends`。B 的 `flushPending()` 已取走通知，但进 `flush()` 时 CAS 失败。此后 A 若只释放发送权就退出，该消息可能要等后续发送操作再次触发。通知队列只记录待尝试发送的 session，消费通知时并不保证获得发送权。
- **交接顺序**：`flush()` 在 `finally` 中释放 `sending`，随后用 `do-while` 检查 `outbox`。队列非空时 A 重新竞争发送权，另一线程若先取得发送权则由其处理。若把最后一次检查放在释放之前，新消息仍可能在“检查为空、发送权尚未释放”的窗口入队，新的发送尝试依旧可能因 CAS 失败而返回。
- **使用的核心技术**：JUC 有界 FIFO、CAS、不可变快照、临界区划分。
- **为什么采用这个方案**：业务变更和消息排队顺序一致，每条连接按队列顺序发送，慢接收时限制待发项数量。
- **方案代价**：需要维护出站队列、关闭状态和发送权交接。`flushPending()` 没有独立后台消费者，`flush()` 可在请求、连接回调或定时扫描的调用线程里阻塞于网络写。若该线程先遇到慢连接，后续收件人的响应也可能延迟。
- **实际源码位置**：[broadcast/enqueue][handler-queue]、[flushPending/flush][handler-flush]、[ConnectionState/Outbound][handler-outbound]、[GameRoom.State][room-model]。
- **PR / Commit 证据**：[PR #15][pr15] / [88267e4][c-88267e4]。
- **已验证的测试或行为**：[RoomBroadcastTest][broadcast-test] 的既有 XML 记录 6 项通过。模拟连接检查了 send/close 不持有两把业务锁、房主发送阻塞时另一线程仍可更新房间并给队友发送、并发 READY/PING 下同连接无重叠发送且 seq 单调、队满后待阻塞写返回再关闭 1013，以及失败收件人的隔离。
- **尚未验证的边界**：NEEDS_VALIDATION。已有测试未精确控制“最后一次 poll 返回空到释放发送权”的窗口，交接方案来自固定版本源码复核，尚未覆盖所有调度与异常路径。没有真实慢连接压力、网络写超时或全局容量实测，无法得出完全异步发送、跨连接延迟隔离或性能提升的结论。
- **是否适合 Java 后端实习简历**：NEEDS_VALIDATION；当前只适合“业务锁外发送与每连接队列保护”的限定表述。
- **是否需要本人进一步学习或独立复现**：需要。画出两个线程的交接时间线，在 IDEA 解释 CAS 失败、`finally` 释放和补查的顺序，并复现现有慢发送测试。

### H-011｜对昂贵密码运算和认证入口设置资源上限

**亮点 ID：H-011**

- **标题**：对昂贵密码运算和认证入口设置资源上限
- **所属开发阶段**：B02-A2/A3
- **业务背景**：Argon2占用内存和CPU，认证入口不能无限排队。
- **遇到的工程挑战**：并发执行上限、等待名额、拒绝语义和许可证释放都要一致。
- **实际设计与实现**：BoundedPasswordEncoder双Semaphore控制默认2个执行/8个等待，等锁最多5秒；AuthRateLimiter使用有界内存表、IP/用户名/session配额，用户名key用进程HMAC，拒绝信任伪造代理头。
- **使用的核心技术**：Semaphore、tryAcquire/finally、限流、429/503。
- **为什么采用这个方案**：对已选择的密码成本作配套资源保护，而不是只配置哈希算法。
- **相比更简单方案的优势及代价**：比无限执行/等待有明确拒绝路径；代价是校园NAT误限可能、单实例限流重启丢失，参数要按部署实测。
- **实际源码位置**：[BoundedPasswordEncoder.execute][bounded]、[AuthRateLimiter][limiter]。
- **PR / Commit 证据**：[PR #13][pr13] / [590170f][c-590170f]。
- **已验证的测试或行为**：[AuthPrimitiveTest][auth-primitive]执行/等待名额；[AuthRateLimitHttpTest][auth-limit]默认配额、冷却边界、Retry-After及伪造代理头。
- **尚未验证的边界**：2/8/5秒和10000个key都是配置边界，不是承载用户数或已证明的生产容量；未压测。
- **是否适合 Java 后端实习简历**：NEEDS_LEARNING；可作安全资源控制补充，避免堆砌限流概念。
- **是否需要本人进一步学习或独立复现**：需要：独立解释两个Semaphore为何不同、异常/中断如何释放，并测部署机成本。

### H-012｜房间有界输入队列与固定步消费

**B06-C** 在应用共享的两个线程上执行定延迟调度，信号量限 64 个候选或运行登记。40 ms 是逻辑步和回调间隔配置，实跑验证持续推进和两房隔离，TPS 与容量留待压力验收。

- **B06-B（2026-11-14）** B06-B 延伸了固定步消费：每名玩家只用最后有效 MOVE 走一次 9.6 单位，按成员顺序推进。40 ms 步进下验证两人方向、回中和历史快照；与 DASH 保留的 FIFO 次序共存。 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

- **业务背景与挑战**：网络操作的到达时点不固定，两个玩家可同时输入。必须限制待处理操作和每步检查量，并让同一房间的 FIFO 顺序和逻辑步号保持一致。
- **B05.1 需求纠正（2026-11-14）**：用户在源码学习中发现目标坐标协议不符合 Android 任意角度虚拟摇杆操作。`axisX/axisY` 表达持续方向更新和回中，客户端提交控制意图，服务端世界拥有位置和速度决定权；原 `targetX/targetY` 已被取代。旧单英雄 `CoreWorld.moveHero(x, y)` 保留鼠标定位语义，不能直接代表双人玩法。见 P-025。
- **方案与理由**：每个运行对局独立持有容量 128 的 `ArrayBlockingQueue`。用 `offer()` 拒绝最新的超额请求，保留原有 MOVE/DASH 次序。每个玩家的当前连接每固定 1 秒窗口最多 100 次有效序号尝试。用 `AtomicBoolean` 控制同房执行权，内部 `tickOnce()` 每次到期只推进一个 40 ms 逻辑步，最多出队检查 32 项。每房间独立的队列、执行权和步号隔离运行数据。
- **实际源码**：[RoomGameLoop.submit/tickOnce][b05-loop]、[RoomManager.openLoop][b05-manager]。B03 的 `outbox` 是服务器 → Android 的每连接待发消息，B05 队列是 Android → 服务器的每房间待处理操作，当前由内部入口提交。见 H-010。
- **PR、提交与验证**　专项验证覆盖 FIFO、重复提交与消费、容量和限频、时钟边界、同房重入和两房间隔离。见 [PR #18][pr18]、[f20d24f][c-f20d24f]和 [RoomGameLoopTest][b05-tests]。
- **B05.1 源码与验证**：[PlayerInput 构造器与 move][b05-1-input]改为有限 `[-1, 1]` 分量；原始任意角度、小幅输入及 `(1, 1)` 都原样保留。`RoomGameLoop` 只补语义注释，算法不变。[PlayerInputTest 34 项][b05-1-input-tests]和 [RoomGameLoopTest 15 项][b05-1-loop-tests]覆盖输入形状及同一步转向/DASH/回中 FIFO；完整服务端 348 项、Core 403 项通过。见 [2e46e85][c-2e46e85]、[PR #19][pr-b05-1]及[执行证据](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b05-1-joystick-input)。
- **B05.1 当时的 B06 实现要求**：最新有效方向持续作用于固定逻辑步；首版在径向死区外归一化为单位方向，按服务端固定基础速度更新权威位置，遵守边界、碰撞、冻结、减速和冲刺。回中、连接失效与控制超时需要停止普通移动；超时策略待 B06 确认。未来模拟量速度及同一步保留最新方向都须另行评审，不能随意抹掉影响轨迹/碰撞的转向，更不能合并 DASH。队列 TTL 与当前方向有效期分开，见 D-011、V-017。
- **计时与预算的准确边界**：`offer()` 不等待空位，但 `submit()` 仍获取共享 Monitor 和队列内部锁，不能称为无锁或完全不阻塞。40 ms 是两次成功逻辑步的时间门控，不是每条消息必等 40 ms；空队列也推进内部步号，失效项同样占 32 项检查预算。CAS 在 `finally` 释放，当前没有持续调度器，未证明稳定运行 25 TPS。128、32、100、1000 ms 都是设计参数，不是测量结果。
- **当前局限**：到期调用晚到时只补当前一步，逻辑时间会落后于墙钟。队满保留旧请求意味着最新 MOVE 或 DASH 都可能被拒绝，单个玩家的突发流量仍可占据多数队列位置。状态只存在单实例内存，尚未验证真实战斗步耗时、持续高负载、快照和设备联调。见 V-017。
- **学习进展（2026-11-14）**：第一轮生产源码讲解完成，部分关键场景已经口头复核；能解释队满拒绝、CAS、固定步时间比较、消费复核和停止锁边界，主动提出共享 Monitor 竞争及输入语义问题。独立编码、调试与修改能力尚待验收；不是本人独立编写测试或压测的证据。
- **简历与学习**：`NEEDS_LEARNING`。可作“房间级有界队列与固定步输入处理基础”的候选，需本人独立解释容量、每步预算、限频和步进门控各自控制什么，并复现 FIFO 与同房重入。

### H-013｜消费时复核输入身份与停止清理

**B06-C** 每步检查双方绑定、期限和在线状态。空输入也能触发整局中止。世界部分修改后异常时，丢弃该局运行时并回收，禁止后续步和结果入队。[P-024 生命周期证据](#p024-b06-c)

- **B06-B（2026-11-14）** B06-B 同时复核入队绑定和已采纳方向，可因旧连接、Access 到期、成员控制解绑或对局结束停止。回中和 250 ms 控制期限清除方向。步进与快照在同一次 CAS 内完成。 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

- **业务背景与挑战**：操作排队期间可能发生连接替换、断线、过期或对局结束。旧输入可能仍含正确的玩家 ID，其会话和对局资格却已经失效。
- **方案与理由**：使用 `PlayerInput` 保存可信玩家、提交会话、房间、对局、原始 `seq` 与业务参数。提交与消费均按 `ConnectionRegistry → RoomManager` 顺序复核当前连接、成员与 RUNNING 对局，等待满 1 秒的输入丢弃。沿用连接原始序号，房间只记录对应玩家、当前会话的提交水位以拒绝内部重放。结束时停用循环并清空队列和准入状态，关闭后移除房间与玩家索引。
- **实际源码**：[PlayerInput（B05.1 方向模型）][b05-1-input]、[RoomGameLoop.submit/tickOnce/stop][b05-loop]、[RoomManager.acceptsInput/finishMatch/closeFinishedRoom][b05-manager]。消费复核和有限批次提交共享临界区，B04 的 RoomManager Monitor 仍保护生命周期与成员。下列 B05 测试链接保留历史版本，当前参数验证见 H-012 的 B05.1 证据。
- **PR、提交与验证**　内部验证覆盖非法参数、旧连接、断线、错误对局、TTL、结束和关闭后的拒绝，以及未提交逻辑步遇到停止时的行为。见 [PR #18][pr18]、[f20d24f][c-f20d24f]、[PlayerInputTest][b05-input-tests]和 [RoomGameLoopTest][b05-tests]。
- **时间与序号细节**：经过时间由 `System.nanoTime()` 差值计算，排队达到 1000 ms 即丢弃。`discarded` 仅为本次出队检查丢弃数，不累计，也不包含未入队请求。限频或队满已占用原始 seq，固定窗口重置不会重置序号。
- **生命周期细节**：`openLoop()` 拒绝同局重复登记，`new RoomGameLoop` 不启动线程。`submit()` 与 `stop()` 共用 Manager Monitor：先提交则随后清队列，先停止则后续提交被拒绝。`finishMatch()` 停止，`closeFinishedRoom()` 经关闭路径再清房间/玩家双索引。输入纳入某步后再换连接，不回滚已提交的内部步。
- **B05 阶段局限**：输入提交点只决定哪些输入进入当前内部逻辑步，B06 要将实际世界推进放在同房执行权内和共享锁外。运行中断线保留、重连、退出与结算尚待接线。
- **学习进展（2026-11-14）**：本条主要方法第一轮讲解及部分口头复核完成；独立实现与修改仍待验收，不自动改为 READY。
- **简历与学习**：`NEEDS_LEARNING`。可作“异步输入消费的身份复核和资源边界”的候选。本人仍需解释稳定玩家 ID 与连接身份的区别，演示入队后换连接，以及说明连接变更和逻辑步提交的先后顺序。

### H-014｜组合复用单机实体的双玩家共享世界基础

**B07 增量（2026-11-16，Draft 待交付）** SharedWorld 现已持有同一批普通/精英/Boss/子弹，两个 HeroAircraft 独立位置、HP、射击、分数和 DASH；工厂、策略、碰撞与难度数据复用旧核心，新增 SharedBattleRules 只读取数值。普通/困难真实双客户端共同击败 Boss，详见 [B07 指南](B07_SHARED_COOP_BATTLE_GUIDE.md)。原下文的 B06-A 范围保留为历史，不代表 B07 仍只有移动；当前仍未验收 Android 和个人独立掌握。

- **B06-B（2026-11-14，Draft）** B06-B 的权威中心使用双精度，整机矩形保持在场内，B06-A 的整数实体视图保留为兼容投影。独立 Core 专项覆盖斜向等速、小数累计、四边夹取和历史视图。 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

- **阶段与业务挑战**：B06-A，`DONE_MERGED`。两名玩家属于同一对局，但飞机状态必须互相独立，且不能污染另一局的相同账号；读取不得泄漏可变对象。
- **实际方案与源码**：[SharedWorld.create/playerView/applyDamage/snapshot](https://github.com/kun520c/aircraft-war-android/blob/f60cc689fb9d5d87b3914722b9a570e0988806bf/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java) 在一个世界内按成员顺序建立 UUID → 私有飞机关联，复用 `HeroAircraft`、`EntityView.of` 和逻辑尺寸。实体号为局内 1/2，跨局使用 matchId + entityId；不依赖昵称或连接 ID。初始生命明确由服务端传入，不宣称应用完整三档难度。
- **初始化完整性**：复制输入列表，先验证恰好两名不同 UUID、非空对局、正数生命及出生完整矩形，再创建/返回两架独占飞机。不修改外部集合或房间 RUNNING，不将半成品登记出去；不等于已解决多个候选初始化或并发重复开局。
- **只读结果**：[PlayerAircraftView](https://github.com/kun520c/aircraft-war-android/blob/f60cc689fb9d5d87b3914722b9a570e0988806bf/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/PlayerAircraftView.java) 与 [SharedWorldView](https://github.com/kun520c/aircraft-war-android/blob/f60cc689fb9d5d87b3914722b9a570e0988806bf/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorldView.java) 为 final 类，成员列表复制后只读，元素和嵌套 `EntityView` 均不可变。真实伤害沿用实体 HP 归零与失效规则，旧快照不会变化；B06-A 当时不维护平行的 HP/位置/死亡状态；B06-B Draft 后新增 double 权威中心，整数实体坐标为兼容投影。
- **固定提交与验证**：[PR #20](https://github.com/kun520c/aircraft-war-android/pull/20)（随 G03-S2 合入 main）；[f60cc68](https://github.com/kun520c/aircraft-war-android/commit/f60cc689fb9d5d87b3914722b9a570e0988806bf)；[SharedWorldTest](https://github.com/kun520c/aircraft-war-android/blob/f60cc689fb9d5d87b3914722b9a570e0988806bf/game-core/src/test/java/edu/hitsz/aircraftwar/core/world/SharedWorldTest.java) 22 项通过。`createsTwoPlayersInOneWorldWithStableIdentityAndDeclaredOrder`、`actualDamageAndDeathDoNotPolluteTeammateOrAnotherWorldWithSameAccounts`、`spawnsFullLogicalRectanglesInsideFieldWithoutOverlap`、`snapshotsAndSinglePlayerViewsRemainHistoricalAfterWorldMutation`、`snapshotCopiesListAndExposesOnlyFinalImmutableValueFields`、`initializationFailureDoesNotPublishPartialWorldOrMutateCallerData` 分别提供身份、真实状态隔离、边界、历史/嵌套快照和初始化失败证据，其他反例验证非法入参与未知身份。完整 Core 425 / server 348 项通过，见[本轮执行记录](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b06-a-shared-world)。
- **理由与代价**：旧 `CoreWorld` 和单英雄视图不动，新世界只复用实体/快照能力，不复制千行碰撞/难度逻辑。代价是新增三类及每次快照复制，世界必须由外部串行调用；不是任意线程安全。后续规则提取、实体 ID 扩展和开局发布仍需设计。
- **B06-A 阶段未实现/验证**：移动、控制超时、调度、开局事务、网络快照、敌机/Boss/伤害归属、双设备、高负载、Android 最低 API 真机。快照复制不能与世界修改并发；现有 `TickResult` 返回后的 CAS 已释放，不能在其外部补做世界计算。
- **学习与简历**：`NEEDS_LEARNING`，待本轮生产源码复盘、独立修改及解释反例。只可表述“双玩家世界模型和快照基础已实现”，不能写“已实现可玩双人联机”。这是新能力及预防性不变量验证，没有虚构串号/血量污染线上事故。

### H-015｜长连接授权与认证提交的受控排序

**B06-C** 将共同准入扩展到两名玩家。两次 Access 查询与最终开局在同一组物理授权段锁中，查询期不持共享业务 Monitor。[D-013](#d013-auth-order)

- **B06-B（2026-11-14，Draft）** B06-B 将握手已校验截止时间和注册代际用于内存战斗授权。应用内认证变更在真实事务提交前撤销该授权；5 个真 MySQL 用例覆盖登录、刷新、退出、重放与禁用，旧 socket 仍打开。WAITING 授权与恢复测试全部保留。 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

- **依据与状态**：G03-S1 已有真实生产提交、旧树红灯、21 项安全绿灯和 293 项完整回归；见 [P-019](#p019-g03-s1)、[PR #22，已合并](https://github.com/kun520c/aircraft-war-android/pull/22)。G03-S2 已补充 7 项到期准入测试并完成顺序集成；最终服务端 376 / Core 425 项通过。编号继续避开既有 H-012～H-014。
- **工程内容**：统一授权门禁、Access 哈希精确轮换识别、单 JVM 有界玩家锁与实际事务提交边界、数据库失败拒绝、WAITING 生命周期保持。
- **G03-S2 证据边界**：不包含后台扫描、心跳、多实例、高频输入或 Android 验证，也没有性能收益数据。G03-S2 审查及 Stacked PR 集成已完成，保证范围未因此扩大。
- **真实性与学习（2026-11-15）**：用户提出横切关注点和安全要求，G03 分项原理已通过多轮问答，综合口述曾获反馈并修正；B06-B 分项问答已完成。生产代码与测试主要由 Codex 完成，本人独立实现、调试、修改仍未验收，不得改写为“本人独立实现”。

### H-016｜真实双客户端战斗网络与最小终止

- **背景与实现**：B06-C 只有内部开始/快照/结束。B06-D 将真实 WebSocket START 接到原双人授权和原子发布；MOVE/ACTION 用可信会话与原 seq 进入既有 loop。单一结果消费者显式投影两玩家 DTO，全部下行走统一异步 outbox。
- **关键不变量**：保持玩家物理 stripe 升序、真实事务提交边界及 connections → rooms 锁序；高频输入与 40 ms 步不查库。上下文固定原双方 Binding，结束立即封闭旧快照，发送路径统一分配 seq。限流、队列、全局任务和连接发送状态均有上限。
- **证据与限制**：真实 HTTP/MySQL/两条 Java WebSocket 的开局、移动、回中/超时、DASH 无世界效果、结束/下一局通过；受控 Mock 另测阻塞/故障。完整原始证据见 [B06-D 指南](B06_D_BATTLE_NETWORK_GUIDE.md#验证与原始证据)。DASH 不等于冲刺完成，GAME_ENDED 不等于结算，Android/生产负载/个人掌握尚未验收。

### H-017｜从已接纳战场产生一次权威结果

- **业务理由**：协作胜利、主动退出和断线可能竞争；快照队列满时仍必须保留真实最终分数。
- **实现**：`RoomManager.completeStep` 在原 Monitor 内接纳不可变状态和条件结束；`endMatch` 清理前生成 `MatchResult`。快照是否排队与权威状态是否接纳分开，保留原 CAS、预留结束槽和 outbox 围栏，不增加生命周期管理器。
- **证据**：`CoopMatchLifecycleTest` 用真实 Boss 击败步和门闩验证退出/胜利各自先行、一次 Ended/取消/回收；有界队列饱和时仍获得实际得分。真双客户端共同攻击和一致结果见 `CoopBattleNetworkIntegrationTest`，完整结果见 [B07](B07_SHARED_COOP_BATTLE_GUIDE.md)。
- **边界与归属**：leaderboardEligible 仅为业务资格，ranked=false；没有 MySQL 成绩、断线续战或吞吐承诺。实现与测试主要由 Codex 完成，个人 `NEEDS_LEARNING`。

<a id="h018-recovery"></a>
### H-018｜同一世界的原会话恢复与真实心跳

- **成果与范围**：B09 DONE_DRAFT，在既有单 JVM 房间/认证/发送模型上补 30 秒合法活动超时、30 秒 RUNNING 恢复、正常 HTTP Refresh 续战与自然结果领取；未增加顶层生产类、数据库表或线程池。
- **关键不变量**：原 roomId/matchId/world 不变；原会话与当前 Access 同时复核；旧 Binding、旧输入和旧 Flight 不能恢复资格；快照来自已接纳不可变视图。
- **证据**：真实 HTTP/MySQL/双 WS 的静默、Refresh、Access 到期和双方轮换均最终共同击败 Boss；撤销/事务/游戏步/发送竞争与 Core 464 / Server 527 完整回归通过，见 [B09 指南](B09_运行中断线恢复与安全续战.md#validation)。
- **限制**：逻辑截止不等于网络必达，无生产性能、Android 双机、WSS、跨 JVM 或真实分区证据。个人仍 NEEDS_LEARNING，不冒充独立完成。

<a id="chapter-3"></a>
## 第三章：开发难题与问题解决日志

“实际 Bug”均指开发/审查中发现的问题，不表示发生过生产事故。P-001～P-006 有提交与 Core 原始红绿证据；P-007～P-009 由当时报告、最终修复源码及回归对应，修复前独立日志尚未完整核实。预防性并发测试即使能构造竞争，也不自动变成真实故障记录。

### P-001｜公开 apply 绕过世界难度绑定

**问题 ID：P-001**

- **问题名称**：公开 apply 绕过世界难度绑定
- **首次发现阶段或日期**：2026-11-11，M12 F01
- **问题类型**：实际 Bug
- **当时的业务背景**：公开useDifficulty与规则apply应维护同一世界/难度归属。
- **具体问题及触发条件**：先绑定困难，再直接apply简单可混档；只直接apply困难到tick750仍可能保持14/14，不进入预期动态更新。
- **如果不处理会发生什么**：英雄HP、Boss资格、生成和射击取不同档参数；公开入口行为不一致。
- **考虑过的解决方案**：历史采用统一绑定；复盘对照：仅修useDifficulty无法覆盖另一公开入口，删除apply又改变公共API。
- **最终采用的方案**：首次apply经bindThroughWorld回到世界唯一绑定检查；失败未installed则清候选绑定，保持可重试。
- **关键源码和技术原理**：[AbstractDifficultyRules.apply/bindThroughWorld][rules]与[CoreWorld.useDifficulty][core]。
- **如何验证修复或防范有效**：新增3项在起始版本全部失败，修复后通过；directApplyCannotReplaceTheWorldsBoundDifficulty、failedDirectApplyCanRetryTheSameBinding和动态750步用例。
- **最终处理状态**：已修复、已合并main；不是服务器多人难度缺陷。
- **相关 PR / Commit / 测试证据**：[PR #8][pr8]、[12246f8][c-12246f8]、[M12 F01][m12]、[难度测试][difficulty-test]、[动态测试][dynamic-test]；M12 difficulty-baseline-red.log/targeted-xml。
- **后续是否还有改进空间**：Core仍依赖可信串行调用，不能承诺恶意钩子重入/多线程原子性。
- **面试时如何解释这个问题**：先讲两个公开入口如何绕开同一不变量，再讲统一绑定和失败不留下半套状态，最后演示旧版红灯。

### P-002｜合法不可变列表触发快照构造 NPE

**问题 ID：P-002**

- **问题名称**：合法不可变列表触发快照构造 NPE
- **首次发现阶段或日期**：2026-11-11，M12 F02
- **问题类型**：实际 Bug
- **当时的业务背景**：调用者可传入合法的List.of/List.copyOf实体或事件列表。
- **具体问题及触发条件**：旧copy/copyEvents直接调用输入contains(null)，JDK某些不可变列表不允许该查询，即使元素全合法也抛NPE。
- **如果不处理会发生什么**：快照构造拒绝合法输入，实体列表和事件列表两条路径都受影响。
- **考虑过的解决方案**：历史采用先复制再校验；复盘对照：要求调用者换列表把实现细节泄露到API，catch任意NPE会掩盖其他错误。
- **最终采用的方案**：统一immutableCopy：先判集合非null，复制为ArrayList，检查null元素，再包装unmodifiableList。
- **关键源码和技术原理**：[WorldView.immutableCopy][view]；复制元素必须是不可变值，单纯包装原列表不等于深不可变。
- **如何验证修复或防范有效**：legacyConstructorAcceptsImmutableEntityLists和completeConstructorAcceptsImmutableEventListsInOrder旧版失败；原21项运行中新增2项失败，修复后绿灯。
- **最终处理状态**：已修复、已合并main。
- **相关 PR / Commit / 测试证据**：[PR #8][pr8]、[54464b0][c-54464b0]、[CoreWorldViewTest][view-test]、[M12 F02][m12]；world-view-baseline-red.log。
- **后续是否还有改进空间**：维持旧构造默认值、元素顺序和历史快照不随世界变化的测试；Android最低API仍需实测。
- **面试时如何解释这个问题**：用List.of合法元素却不能contains(null)的反例说明“只读集合”不代表所有查询都有相同可选异常行为。

### P-003｜碰撞中间整数溢出破坏严格边界与对称性

**问题 ID：P-003**

- **问题名称**：碰撞中间整数溢出破坏严格边界与对称性
- **首次发现阶段或日期**：2026-11-11，M12 F03
- **问题类型**：实际 Bug
- **当时的业务背景**：迁移必须保留旧取整顺序和相切不命中语义。
- **具体问题及触发条件**：极端中心坐标或大尺寸使int加减回绕；同中心可能不相交，交换两对象还可能得到不同结果。
- **如果不处理会发生什么**：几何判断违反对称性，边界测试与正常语义脱节。
- **考虑过的解决方案**：历史采用扩宽中间量；复盘对照：改浮点矩形或调整严格不等号会改变原玩法。
- **最终采用的方案**：尺寸求和、中心加减比较提升到long；飞机纵向先各自除2，横向先求和再除2，保留严格比较。
- **关键源码和技术原理**：[Geometry.overlaps][geometry]。
- **如何验证修复或防范有效**：CollisionRulesTest新增3项边界旧版失败；原30条碰撞CSV保留，旧几何58项及最终Core403项通过。
- **最终处理状态**：已修复、已合并main；极端输入复现，未声称实际玩家遭遇。
- **相关 PR / Commit / 测试证据**：[PR #8][pr8]、[a969315][c-a969315]、[CollisionRulesTest][geometry-test]、[M12 F03][m12]；geometry-baseline-xml中37项、3失败。
- **后续是否还有改进空间**：仅修碰撞算术；位移和tick/event容量仍见P-020。
- **面试时如何解释这个问题**：先指出溢出发生在加法之后再转long已太晚，再说明怎样保留旧整数除法及相切语义。

### P-004｜终局后写入与局中重设初始生命

**问题 ID：P-004**

- **问题名称**：终局后写入与局中重设初始生命
- **首次发现阶段或日期**：2026-11-11，Astra A01/A04及PR #7补修
- **问题类型**：实际 Bug
- **当时的业务背景**：结束后的世界应冻结，初始HP入口应只用于开局配置。
- **具体问题及触发条件**：旧入口可在结束后移动/改配置；部分开局生命入口可在运行或暂停后重设状态。
- **如果不处理会发生什么**：结束快照不稳定，配置入口可绕过正常伤害/生命流程。
- **考虑过的解决方案**：历史修复生命周期门禁；复盘对照：只让step早返回不能阻止其他公开写入入口。
- **最终采用的方案**：终局输入忽略、构造/配置写入拒绝；开局生命要求第一步前且未结束，补齐PR #7独立可验收路径。
- **关键源码和技术原理**：[CoreWorld.moveHero/setPaused/requireOpenWorld及生命配置][core]；[TerminalWorldTest][terminal-test]。
- **如何验证修复或防范有效**：Astra pr7-red-xml两项失败；边界红灯含initialHitPointsCannotHealAnAlreadyRunningOrPausedGame；后续TerminalWorld三项绿灯。
- **最终处理状态**：已修复，PR #7/#8合并。
- **相关 PR / Commit / 测试证据**：[49bfc0c][c-49bfc0c]、[3a9a3d4][c-3a9a3d4]、[d5cdf11][c-d5cdf11]、[Astra报告][astra]。
- **后续是否还有改进空间**：区分暂停的允许配置入口与终局冻结；未来多人输入需另设授权和阶段边界。
- **面试时如何解释这个问题**：说明“主循环停了”不等于“对象不再变化”，要逐个保护公开变更入口。

### P-005｜火力计时的回拨、回绕与换源边界

**问题 ID：P-005**

- **问题名称**：火力计时的回拨、回绕与换源边界
- **首次发现阶段或日期**：2026-11-11，Astra A05
- **问题类型**：实际 Bug
- **当时的业务背景**：火力真实持续8秒，暂停保留余额，不能由后台线程直接改世界。
- **具体问题及触发条件**：旧绝对截止/读数处理对回拨或long回绕不稳，开始后换时间源也会破坏基准。
- **如果不处理会发生什么**：可能错误到期或增加暂停时剩余时长，计时行为不可复现。
- **考虑过的解决方案**：历史采用剩余时间+采样差值；复盘对照：改为固定tick计时会改变真实8秒需求。
- **最终采用的方案**：记录fireRemainingNanos和fireLastReadNanos，使用差值扣减、忽略负差值，暂停保存余额/恢复重置基准；开局后拒绝换源。
- **关键源码和技术原理**：[CoreWorld.armFire/expireFireIfDue/setPaused/setTimeSource][core]。
- **如何验证修复或防范有效**：[FireClockBoundaryTest][clock-test]覆盖回绕、回拨、换源；原始边界红灯明确包含回拨与换源。回绕前1ns断言后来补充，不冒称其初版曾失败。
- **最终处理状态**：已修复；同一步先到期再射击在M10批准，M11沿用，不能继续写“未定”。
- **相关 PR / Commit / 测试证据**：[PR #8][pr8]、[33f5442][c-33f5442]、[Astra A05][astra]、[M11][m11]。
- **后续是否还有改进空间**：相邻采样间隔须小于2^63纳秒；跨运行时和超长期运行未验证。
- **面试时如何解释这个问题**：区分墙上时间、单调时钟与逻辑步，用暂停/恢复例子解释为什么保存剩余量。

### P-006｜生命、经验、积分和生成计数的数值溢出

**问题 ID：P-006**

- **问题名称**：生命、经验、积分和生成计数的数值溢出
- **首次发现阶段或日期**：2026-11-11，Astra A06–A08
- **问题类型**：实际 Bug
- **当时的业务背景**：成长、补血和计分会累加，满场生成计数可持续等待。
- **具体问题及触发条件**：极大加法、倍率、连续升级或满场计数使int回绕；分数负值还可能导致快照构造失败。
- **如果不处理会发生什么**：状态变负、活体零HP、经验余量丢失或在结算后才异常。
- **考虑过的解决方案**：历史采用宽中间量、校验和容量钳制；复盘对照：仅在快照末端检查无法撤回已修改状态。
- **最终采用的方案**：生命/经验/奖励计算按实际实现使用宽值，非法生命倍率先拒绝；分数和生成计数保护上限，不改正常公式。
- **关键源码和技术原理**：[HeroAircraft.addExperience][hero]、[AbstractAircraft.scaledPositiveHitPoints][aircraft]、[CoreWorld.addScore/生成逻辑][core]。
- **如何验证修复或防范有效**：[NumericBoundaryTest][numeric-test]7项旧版全失败、最终全通过；原始pr8-numeric-red-xml已复核。
- **最终处理状态**：已修复所列范围，不能扩大为所有整数入口安全。
- **相关 PR / Commit / 测试证据**：[062d09c][c-062d09c]、[Astra A06–A08][astra]、[PR #8][pr8]。
- **后续是否还有改进空间**：tick、事件号和极端位移仍未全面防护，见P-020。
- **面试时如何解释这个问题**：先给一个溢出反例，再解释提前验证、宽计算、钳制的适用差别，说明仍存的边界。

### P-007｜MySQL username 正则允许末尾换行

**问题 ID：P-007**

- **问题名称**：MySQL username 正则允许末尾换行
- **首次发现阶段或日期**：2026-11-11，初始B02-A1
- **问题类型**：实际 Bug
- **当时的业务背景**：数据库约束需要阻止绕过Java校验的非法账号值。
- **具体问题及触发条件**：MySQL正则中的 `$` 可匹配末尾换行之前，仅锚定 `^[a-z][a-z0-9_]{3,31}$` 不够。
- **如果不处理会发生什么**：直接SQL可能写入Java认为非法的username，使数据库约束与应用规则不一致。
- **考虑过的解决方案**：历史增加非白名单字符排除；复盘对照：只依赖Java或猜测Java/MySQL正则等价都不能保证数据库边界。
- **最终采用的方案**：V1 CHECK同时要求原格式及NOT REGEXP_LIKE(username,非白名单字符)。这是V1首次开发内修正，后续Mapper/认证阶段未改已定稿V1。
- **关键源码和技术原理**：[V1 ck_player_username][v1]；[Username.normalize][username]。
- **如何验证修复或防范有效**：[AccountRepositoryTest.databaseConstraintsAlsoRejectWritesThatBypassJavaValidation][account-test]包含pilot\n，检查MySQL错误码/SQLState及数据未变。
- **最终处理状态**：已在初始A1内修正；随 #12 合入 main。历史发现来自A1报告，未核实独立修复前红灯日志。
- **相关 PR / Commit / 测试证据**：[c4f7245][c-c4f7245]、[PR #12][pr12]、[A1导航第2/4节][a1-guide]。
- **后续是否还有改进空间**：部署其他数据库或版本要重测，不假设正则引擎相同。
- **面试时如何解释这个问题**：说明应用校验和数据库约束各有职责，测试要直接越过Java打到真实MySQL。

### P-008｜读满 limit+1 后仍等待未结束 HTTP chunk

**问题 ID：P-008**

- **问题名称**：读满 limit+1 后仍等待未结束 HTTP chunk
- **首次发现阶段或日期**：2026-11-11，B02-A2/A3
- **问题类型**：实际 Bug
- **当时的业务背景**：超限请求应尽早得到413，而不是等待发送方结束body。
- **具体问题及触发条件**：历史记录中InputStream.readNBytes(int)读满后仍做零长度read；Tomcat处理尚未结束chunk时可能继续等数据。
- **如果不处理会发生什么**：已知超限却不响应，占住处理线程；仅MockMvc不能揭示真实网络等待。
- **考虑过的解决方案**：历史采用显式循环并flush；没有通过删除Socket用例或延长超时绕过。
- **最终采用的方案**：while count<limit+1才read，到额立即退出并抛超限；错误响应主动flush。
- **关键源码和技术原理**：[AuthRequestReader.read][reader]、[AuthErrors.write][errors]，具体JDK/Tomcat行为限定在报告环境。
- **如何验证修复或防范有效**：[AuthValidationHttpTest.overLimitChunkedRequestReturnsBeforeClientFinishesBody][auth-validation]只发513字节而不结束chunk，即收到HTTP413；当前XML保留通过记录。
- **最终处理状态**：已随 #13 合入 main；旧失败原始日志待补。
- **相关 PR / Commit / 测试证据**：[590170f][c-590170f]、[PR #13][pr13]、[认证导航“开发中发现和修复”第4项][auth-guide]。
- **后续是否还有改进空间**：字节限制不能替代连接/读取超时或外部网关限流；真实低速请求压力未测。
- **面试时如何解释这个问题**：从“已经知道超限为什么还等”讲起，展示Socket只发前缀的复现方式，避免称为线上事故。

### P-009｜访客 expiresAt 在独立 MockMvc 中被序列化为数值

**问题 ID：P-009**

- **问题名称**：访客 expiresAt 在独立 MockMvc 中被序列化为数值
- **首次发现阶段或日期**：2026-11-11，B02.1早期实现
- **问题类型**：实际 Bug
- **当时的业务背景**：访客HTTP契约约定UTC字符串时间。
- **具体问题及触发条件**：初轮122项中3项在standalone MockMvc下因Instant数值序列化失败。
- **如果不处理会发生什么**：JSON时间类型与契约不一致；测试装配与完整应用行为也可能有差别。
- **考虑过的解决方案**：历史在DTO声明格式；复盘对照：放宽断言接受数值会损害契约。
- **最终采用的方案**：IssuedSession.expiresAt增加@JsonFormat(shape=STRING)，保留原断言；后续完整访客测试194项。
- **关键源码和技术原理**：[历史IssuedSession][guest-dto]；只能在访客提交读取，当前正式认证未使用此DTO。
- **如何验证修复或防范有效**：[PR #10][pr10]记录122项中3失败及修复；[历史源码导航][guest-guide]与最终DTO对应。本次未重跑访客测试。
- **最终处理状态**：历史已修复，整个访客方案已被取代；NOT_FOR_RESUME作为当前认证成果。
- **相关 PR / Commit / 测试证据**：[2849952][c-2849952]、[ce886b2][c-ce886b2]、[PR #10][pr10]；没有独立fix提交或已核实红灯制品。
- **后续是否还有改进空间**：可学习HTTP序列化契约；不能把MockMvc失败说成真实客户端事故。
- **面试时如何解释这个问题**：说明这是测试暴露的契约偏差，讲清显式格式与测试上下文差异，并说明方案后来退役。

### P-010｜重放检测若在事务内直接抛401，撤销可能一起回滚

**问题 ID：P-010**

- **问题名称**：重放检测若在事务内直接抛401，撤销可能一起回滚
- **首次发现阶段或日期**：2026-11-11，B02-A2/A3设计与实现
- **问题类型**：设计风险
- **当时的业务背景**：严格refresh重放策略要求撤销当前会话。
- **具体问题及触发条件**：事务更新revoked_at/authVersion后若抛运行时业务异常，默认事务回滚会撤销这些写入。
- **如果不处理会发生什么**：HTTP看似拒绝重放，但新凭据仍可能可用，撤销只停留在响应文字。
- **考虑过的解决方案**：有记录的方案为返回rejected并在事务外报错；复盘对照：noRollbackFor需要审慎区分异常，不能笼统禁止回滚。
- **最终采用的方案**：AuthTransactions.refresh正常返回rejected让代理提交；AuthService.refresh在代理返回后转换401。数据库写失败仍抛异常并回滚/503。
- **关键源码和技术原理**：[AuthTransactions.refresh/revoke][transactions]、[AuthService.refresh][service]。
- **如何验证修复或防范有效**：[refreshReplayCommitsRevocationBeforeReturningUnauthorized][auth-http]检查新access/refresh均失效和DB版本；[failedReplayRevocationIsReportedUnavailableAndRetryCanCommitIt][auth-tx]检查失败/重试。
- **最终处理状态**：已防范并有真实MySQL回归；无证据证明该漏洞曾存在于发布版本。
- **相关 PR / Commit / 测试证据**：[PR #13][pr13] / [590170f][c-590170f]；[认证导航第6节][auth-guide]。
- **后续是否还有改进空间**：新增撤销原因/外部通知时仍须保持提交边界；在线WS撤销未接通。
- **面试时如何解释这个问题**：画出事务代理包围范围，区分业务拒绝结果和需要回滚的技术失败。

### P-011｜并发刷新、旧快照与严格重放的用户体验

**问题 ID：P-011**

- **问题名称**：并发刷新、旧快照与严格重放的用户体验
- **首次发现阶段或日期**：2026-11-11，B02-A2/A3
- **问题类型**：设计风险
- **当时的业务背景**：两个请求可能携带同一个refresh到达服务端。
- **具体问题及触发条件**：定位playerId的查询先建立快照；等待锁后若继续普通快照读，可能看不到另一事务刚消费的状态。
- **如果不处理会发生什么**：重复轮换或错误判断；客户端可能把一次200误当成持续有效。
- **考虑过的解决方案**：历史使用统一玩家行锁和锁后当前读，并选择严格重放；宽限窗口/缓存明文新响应未采用。
- **最终采用的方案**：lockPlayer后lockSession/lockRefresh FOR UPDATE；首请求轮换，次请求读到used_at后撤销；两个响应可200/401，但赢家token最终也失效。
- **关键源码和技术原理**：[AuthMapper.xml locateRefreshPlayer/lockSession/lockRefresh][auth-xml]、[AuthTransactions.refresh][transactions]。
- **如何验证修复或防范有效**：[concurrentRefreshHasOneWinnerThenRevokesThatWinnersTokens][auth-http]真实HTTP屏障竞争，验证200/401、新token拒绝和版本变化；不是睡眠猜测交错。
- **最终处理状态**：已防范；Android single-flight尚待接入验证，没有“偶发掉线故障已修复”的历史依据。
- **相关 PR / Commit / 测试证据**：[PR #13][pr13] / [590170f][c-590170f]；[原设计][old-design]。
- **后续是否还有改进空间**：响应丢失须重新登录；若未来调整宽限策略需重新定义重放威胁与幂等语义。
- **面试时如何解释这个问题**：解释为什么加锁之外还要当前读，以及安全选择怎样要求客户端合并刷新请求。

### P-012｜旧退出/刷新不得撤销新的密码登录

**问题 ID：P-012**

- **问题名称**：旧退出/刷新不得撤销新的密码登录
- **首次发现阶段或日期**：2026-11-11，B02-A2/A3
- **问题类型**：设计风险
- **当时的业务背景**：同账号单会话，新密码登录替换旧sessionId。
- **具体问题及触发条件**：旧设备退出或refresh请求延迟到新登录后，不能只按playerId撤销当前会话。
- **如果不处理会发生什么**：旧凭据可能误伤新设备会话；logout/refresh竞争也可能遗留有效凭据。
- **考虑过的解决方案**：历史采用玩家→会话→refresh统一锁序与sessionId复核；复盘对照：仅凭playerId批量撤销过于宽泛。
- **最终采用的方案**：重查refresh是否属于当前session；新登录删除旧会话及级联历史。旧匹配消失则退出幂等返回或refresh拒绝。
- **关键源码和技术原理**：[AuthTransactions.login/logout/matches][transactions]、[AuthMapper.xml][auth-xml]、[V2外键][v2]。
- **如何验证修复或防范有效**：[laterLoginReplacesSessionAndDelayedOldLogoutCannotRevokeNewLogin][auth-http]验证延迟旧logout；[并发新登录/旧refresh、logout/refresh测试][auth-tx]核对最终凭据。
- **最终处理状态**：已防范；真实测试涵盖所列场景，不能说穷尽所有调度。
- **相关 PR / Commit / 测试证据**：[PR #13][pr13] / [590170f][c-590170f]。
- **后续是否还有改进空间**：并发“新登录与旧logout”有锁序/匹配推导及串行延迟用例，但尚无专名的同步竞争专项测试，列待验证。
- **面试时如何解释这个问题**：区分稳定playerId和一次登录sessionId；用“旧钥匙不能关掉新会话”说明匹配条件。

### P-013｜旧连接关闭回调误删新连接的竞争条件

**问题 ID：P-013**

- **问题名称**：旧连接关闭回调误删新连接的竞争条件
- **首次发现阶段或日期**：2026-11-12，B02.2-A，B03-A继续保护
- **问题类型**：设计风险
- **当时的业务背景**：同账号新WebSocket连接替换旧连接，close回调可能迟到或close失败。
- **具体问题及触发条件**：put(B)后close(A)，A回调若remove(playerId)会删掉B。
- **如果不处理会发生什么**：注册表丢失当前连接；若连带房间解绑，已恢复成员也会被标离线。
- **考虑过的解决方案**：历史采用remove(key,value)；复盘对照：先get判断再普通remove存在检查/删除间竞态。
- **最终采用的方案**：原子条件删除只清A；映射替换和网络关闭分离，close失败不回滚B；B03-A在当前连接/房间操作间增加共同临界区。
- **关键源码和技术原理**：[ConnectionRegistry.replace/remove/close][registry]、[Handler.afterConnectionEstablished/afterConnectionClosed][handler]。
- **如何验证修复或防范有效**：[delayedCloseCallbackCannotRemoveReplacement][registry-test]、[oldMessagesAndDelayedLifecycleCallbacksDoNotAffectNewConnection][handler-test]及真实重连用例。
- **最终处理状态**：已防范，未发现真实运行故障记录；测试模拟不是生产事故。
- **相关 PR / Commit / 测试证据**：[PR #14][pr14] / [7f92120][c-7f92120]、[PR #15][pr15] / [88267e4][c-88267e4]。
- **后续是否还有改进空间**：删除映射不会自动关闭TCP连接，网络关闭也不保证回调；未来撤销推送要保持同样的连接代际检查。
- **面试时如何解释这个问题**：直接手推A/B交错，说明条件删除的原子性，以及为何两步网络操作不能混为一谈。

### P-014｜抢最后一席与玩家多房归属的一致性

**问题 ID：P-014**

- **问题名称**：抢最后一席与玩家多房归属的一致性
- **首次发现阶段或日期**：2026-11-12，B03-A
- **问题类型**：设计风险
- **当时的业务背景**：房间≤2人，玩家至多属于一间房，两个方向索引必须一致。
- **具体问题及触发条件**：两个线程都先读人数1，或者同玩家同时通过无房检查，再分别更新Map。
- **如果不处理会发生什么**：超员、一人多房或孤儿索引，后续离开/恢复找不到一致状态。
- **考虑过的解决方案**：当前选择RoomManager同步方法；复盘对照：分别换ConcurrentHashMap仍无法原子化跨Map检查和更新。
- **最终采用的方案**：requireOutside、容量判断、成员加入和playerRooms写入在同一监视器；离开和过期也走相同管理器。
- **关键源码和技术原理**：[RoomManager.create/join/removeMember][rooms]。
- **如何验证修复或防范有效**：[concurrentJoinHasExactlyOneWinner/concurrentCreateHasExactlyOneRoomAndOnePlayerIndex][room-test]；真实WS拒绝第三人、非成员和错误roomId。
- **最终处理状态**：已防范；同玩家cross-room join的专项竞争用例待补，不能把create用例说成已跑join用例。
- **相关 PR / Commit / 测试证据**：[PR #15][pr15] / [88267e4][c-88267e4]、[B03-A指南][room-guide]。
- **后续是否还有改进空间**：全局锁限制扩展；多实例需改变所有权/存储方案，不能仅增加线程数。
- **面试时如何解释这个问题**：先写出不变量，再划临界区；说明为什么每个Map线程安全仍可能业务不一致。

**2026-11-12 B04 增量（沿用 P-014）：** 大厅显式限制 WAITING，CLOSED 通知与双索引删除保持原行为。新增状态模型测试检查重复启动不覆盖标识，Manager 规则测试检查非 WAITING 的非法大厅请求不改变玩家归属。属于预防性验证，不是已发生的线上 Bug；真实初始化与成员变动竞争尚待 B05/B06。

<a id="p014-lock-boundary"></a>
#### P-014 补充｜B04 成员修改与生命周期使用不同 Monitor

- **发现背景**：2026-11-12，用户阅读 B04 源码时主动发现，由源码调用链复核确认。**问题类型**仍为设计阶段发现的并发风险，不是已发生的线上 Bug。
- **影响范围**：未来 START_GAME / 权威战场接入。初始 `startAfterInitialization()` 和 `finish()` 没有生产调用者，当前客户端无法开局；原注释要求外部持 Manager 锁，但没有入口和运行时约束保证调用方遵守。
- **原有锁**：[初始 GameRoom][b04-room] 的同步方法锁房间实例；[初始 RoomManager.ready][b04-manager] 锁 Manager 实例。相同 synchronized 关键字不代表相同 Monitor，模型独立单赢家测试不能证明成员写入也受保护。
- **发生条件与准确交错**：若开局已持 GameRoom 锁，随后进入的 ready 会在 phase() 处等待，不能直接套用“此时立刻取消成功”的时间线。但 ready 可先短暂取得 GameRoom 锁读出 WAITING，释放后仍持 Manager 锁；随后未来直接调用的开局线程取得 GameRoom 锁并检查 ready，成员线程在其检查后写入 false，开局线程仍可能提交 RUNNING。也可能先提交 RUNNING，先前已通过门禁的 ready 才写入。两次检查之间或最后检查之后都存在错误接线下的交错窗口。
- **方案与取舍**：沿用 RoomManager 的同一 Monitor。新增包内同步 `commitStart()` 与 `finishMatch()`，将归属、状态、最终资格检查、phase/matchId 和快照一起处理；原 ready/leave/resume/断线/到期及双 Map 更新不改同步边界。GameRoom 去掉自身 synchronized，用 `Thread.holdsLock(owner)` 拒绝未持所属 Manager 锁的生命周期调用；不向 Handler 暴露可变对象。相比继续要求调用者同时拿两把锁，职责更清楚且少一层锁；所有房间仍共享 Manager 临界区，不能声称提升吞吐。
- **修复后关键源码**：[RoomManager][lockfix-manager] 的 commitStart/finishMatch、[GameRoom][lockfix-room] 的 requireOwnerLock。锁顺序为 connections → RoomManager；锁内不发送网络消息，也不调用未来初始化器。
- **验证设计**：[RoomManagerConcurrencyTest][lockfix-tests] 通过真实 Manager 内部入口覆盖取消先完成、提交先完成、双启动及关闭竞争。CountDownLatch 暂停资格检查，断言持 Manager Monitor，并用 ThreadMXBean 观察取消线程阻塞的锁确为该 Manager；随后验证错误码、phase/matchId 与两个索引。模型误用测试另验证无锁、GameRoom 锁和其他 Manager 锁都不能提交。
- **处理状态**：本次锁边界已在 [5d56c79](https://github.com/kun520c/aircraft-war-android/commit/5d56c792cc7902290c3b2acd88a089ec39016450) 修复并验证，[Draft #17](https://github.com/kun520c/aircraft-war-android/pull/17) 待审核/合并；不表示真实战场已接入。服务端完整构建 23 suites / 299 tests、Core 38 suites / 403 tests，失败/错误/跳过均为 0。新增 Manager 入口竞争测试 7 项；原模型双启动用例迁移到 Manager 入口，模型套件保留规则断言并新增错误锁拒绝用例，仍为 15 项。旧版本交错依据源码审查，未运行旧版本并发复现。
- **B05 开工复核**：2026-11-12 在线核对 Draft #17 仍开放、未合并，base 为 `feature/server-room-state-machine`，head 为 `fix/server-room-phase-lock-boundary` 的 `c449819e000cb6e95d41c603a6fa46c6edc27e2b`，与本地开发基线一致。源码与既有用例确认取消准备和提交竞争同一把 Manager 锁。增加重复检查只能缩小旧代码的竞态窗口，最后一次检查与提交仍须在共享临界区内完成。保留 P-014 的设计风险分类和上述历史验证口径。
- **未完成边界**：这些是内部状态提交测试，没有真实初始化或对局。未来先在锁外初始化，再依连接锁→Manager 锁复核当前连接、成员/难度与候选战场一致性，提交失败在锁外释放候选资源。此轮不实现初始化、初始化去重、候选版本/成员绑定、回收或 GAME_STARTED。

#### B06-C｜候选跨锁外构造的版本检查

源码核对发现，若最终只比较 READY 和成员 UUID，取消再准备、离开再加入后可恢复到相同值。每房间增加有限的大厅版本，留在原 Manager 锁内。Binding 另行比较登记对象。同值 READY 与 PING 无需淘汰候选。去掉 revision 比较时，两个往返测试均接受了旧候选。原实现同组拒绝，通过的同值 READY 也有单独断言。[源码与红绿记录](B06_C_MATCH_LIFECYCLE_GUIDE.md#验证与证据)

### P-015｜离开、断线、恢复与房主生命周期不能混为一谈

**问题 ID：P-015**

- **问题名称**：离开、断线、恢复与房主生命周期不能混为一谈
- **首次发现阶段或日期**：2026-11-12，B03-A
- **问题类型**：设计风险
- **当时的业务背景**：网络抖动和主动退出的意图不同，房主与普通成员也有不同职责。
- **具体问题及触发条件**：断线即删除会使RESUME无成员可认领；重复建连若重置deadline可无限占位；旧回调可能覆盖新绑定。
- **如果不处理会发生什么**：房间状态突变、位置泄漏或恢复后又离线；旧ready也可能未经新队友确认继续有效。
- **考虑过的解决方案**：当前选择30秒保留与显式RESUME；复盘对照：立即踢出更简单但不支持恢复，永久保留会占容量。
- **最终采用的方案**：断线ready=false/session=null；普通成员离开/过期释放席位并重置房主ready；房主离开/过期关闭房间。RESUME只绑定同玩家保留身份，精确到期拒绝。
- **关键源码和技术原理**：[RoomManager.disconnected/resume/expireDisconnected/removeMember][rooms]、[GameRoom.Member][room-model]。
- **如何验证修复或防范有效**：[RoomManagerTest][room-test]过期前/精确边界/重复回调；[RoomBroadcastTest][broadcast-test]新连接未RESUME不续期；[真实定时任务测试][ws-test]。
- **最终处理状态**：已实现WAITING范围；无心跳检测，静默断网必须等传输层发现才开始30秒。
- **相关 PR / Commit / 测试证据**：[PR #15][pr15] / [88267e4][c-88267e4]；[协议断线章节][protocol]。
- **后续是否还有改进空间**：需Android实测网络切换、休眠和提示；RUNNING恢复另行设计，不能套用等待房间删除规则。
- **面试时如何解释这个问题**：把playerId成员身份与WebSocketSession分开，再逐条解释普通离开、房主离开、断线保留和超期。

**2026-11-12 B04 增量（沿用 P-015）：** 断线回调和到期扫描只执行 WAITING 规则，不能把运行中的房主超时误当等待关闭。当前网络不可进入 RUNNING；B06 开放前须先接最小运行中断线、退出、异常结束和资源清理，B09 再完善保留与恢复。FINISHED 的结果保留时长未冻结，本轮不设置定时关闭。

### P-016｜锁外发送后的顺序、慢连接和队列上限

**问题 ID：P-016**

- **问题名称**：锁外发送后的顺序、慢连接和队列上限
- **首次发现阶段或日期**：2026-11-12，B03-A
- **问题类型**：设计风险
- **当时的业务背景**：多个业务动作会广播给同连接，网络发送可阻塞。
- **具体问题及触发条件**：锁内发送可能阻塞所有房间修改，直接解锁后并发发送可能重排快照或重复分配 seq。持有发送权的线程已取空队列时，另一个线程也可能入队并消费通知，随后因 CAS 失败返回，详见 H-010。
- **如果不处理会发生什么**：状态回退、同连接并发写、积压失控，或消息滞留到下次触发发送。
- **考虑过的解决方案**：采用锁内快照入队、锁外单发送者；复盘对照：每次新建异步任务没有天然顺序，无界队列没有积压上限。
- **最终采用的方案**：每连接256项FIFO，CAS抢发送权，统一serverSeq；最后poll到释放CAS之间可能入队，释放后再查非空防漏发；满队列排1013关闭。
- **关键源码和技术原理**：[Handler.enqueue/flush/send/flushPending][handler]。
- **如何验证修复或防范有效**：[RoomBroadcastTest][broadcast-test]验证持锁检查、阻塞发送下另一线程业务更新、混合消息seq、满队列关闭和失败收件人隔离。
- **最终处理状态**：业务锁隔离、每连接发送顺序及积压控制有测试证据。发送权交接窗口属于源码中已防范的设计风险，暂无事故记录或定点调度复现。网络写持续阻塞时，关闭指令也可能延后。
- **相关 PR / Commit / 测试证据**：[PR #15][pr15] / [88267e4][c-88267e4]。
- **后续是否还有改进空间**：`pendingSends` 是未设总上限的 `ConcurrentLinkedQueue`。先测真实慢连接、总容量和收件人延迟，出现实际瓶颈后再评估受控发送执行器及发送超时。
- **面试时如何解释这个问题**：说明锁保证业务顺序，FIFO与单发送者保证每连接输出顺序；主动指出业务锁隔离不等于投递完全隔离。

### P-017｜访客内存身份无法承接长期账号与成绩归属

**问题 ID：P-017**

- **问题名称**：访客内存身份无法承接长期账号与成绩归属
- **首次发现阶段或日期**：2026-11-11，PR #11重设计
- **问题类型**：技术选型
- **当时的业务背景**：项目从短期访客通信扩展到跨登录历史和未来成绩补传。
- **具体问题及触发条件**：每次SessionService.create生成新UUID；内存store重启丢失，同昵称无法证明是同一人。
- **如果不处理会发生什么**：同一用户的长期数据失去可靠归属；持久化成绩也不能解决身份认领。
- **考虑过的解决方案**：[原设计][old-design]比较继续访客、Spring Security+JWT与服务端不透明token；不是凭空宣布旧测试无价值。
- **最终采用的方案**：稳定playerId/MySQL账号、登录凭据与会话分离；仅选取旧昵称规则及相关测试复用，没有把访客Controller/Store合入正式分支。
- **关键源码和技术原理**：[历史SessionService][guest-service]、[历史InMemorySessionStore][guest-store]、[AuthTransactions.register/login][transactions]。
- **如何验证修复或防范有效**：旧源码确实新建UUID/进程Map；正式[HTTP闭环][auth-http]和[重建上下文][auth-restart]保留原playerId。
- **最终处理状态**：已随 #12/#13 合入 main；#9/#10 已退役并关闭，不作为当前认证亮点。
- **相关 PR / Commit / 测试证据**：[PR #9][pr9]、[PR #10][pr10]、[PR #11][pr11] / [6110961][c-6110961]、[PR #12][pr12]、[PR #13][pr13]。
- **后续是否还有改进空间**：排行榜/离线补传未实现；未来增加账号迁移或找回也须证明身份。
- **面试时如何解释这个问题**：承认早期探索满足短时会话，说明是业务需求变化促使身份/会话分离，而不是宣称发现过数据丢失事故。

### P-018｜真实 MySQL 故障测试与依赖装配的开发障碍

**问题 ID：P-018**

- **问题名称**：真实 MySQL 故障测试与依赖装配的开发障碍
- **首次发现阶段或日期**：2026-11-11，A1、A2/A3
- **问题类型**：技术选型
- **当时的业务背景**：验证真实约束、事务和故障，不能靠H2或泛化异常断言代替。
- **具体问题及触发条件**：历史构建遇到bcprov缺版本；普通测试用户建触发器被binary log权限拒绝；CHECK3819/HY000被Spring归为UncategorizedSQLException。
- **如果不处理会发生什么**：编译/故障注入不能完成；若放宽安全配置或断言，测试通过也不能证明目标行为。
- **考虑过的解决方案**：历史做法：显式固定Bouncy Castle版本、仅测试容器root执行故障DDL、精确断言数据库码；未采用关闭安全检查。
- **最终采用的方案**：业务仍使用普通测试用户，保留隔离容器；断言码/SQLState/约束名和数据不变；原A1的33字符边界fixture也按报告纠正。
- **关键源码和技术原理**：[AuthTransactionIntegrationTest.executeTestDdl/assertCheckViolation][auth-tx]、[AccountRepositoryTest][account-test]；[认证导航第8节][auth-guide]。
- **如何验证修复或防范有效**：后续202/272项全绿；源码可见故障DDL分离、精确断言；历史首次错误以报告为证，原日志未全部核实。
- **最终处理状态**：开发阻碍已处理；作为验证方法素材，不包装成业务线上Bug或性能成果。
- **相关 PR / Commit / 测试证据**：[PR #12][pr12]、[PR #13][pr13] / [590170f][c-590170f]、[A1导航][a1-guide]。
- **后续是否还有改进空间**：生产DDL/DML权限分离未验收；测试容器root不代表生产应用需要高权限。
- **面试时如何解释这个问题**：强调先分清依赖配置、测试权限和业务失败，不能为绿灯降低数据库安全或接受任意异常。

### P-019｜已有 WebSocket 未接心跳超时及在线认证撤销

**问题 ID：P-019**

**当前状态（2026-11-19）**　R3 已将当前传输归属集中到 ConnectionRegistry。新连接从已接纳的不可变世界视图开始接收，游戏线程继续推进原局。以下 B02、G03、B06、B09 的认证、显式 RESUME 和测试数字均为历史证据。[R3 源码与竞争边界](R3_握手自动恢复.md)

- **问题名称**：已有 WebSocket 未接心跳超时及在线认证撤销
- **首次发现阶段或日期**：截至2026-11-12，B02.2-A/B03-A
- **问题类型**：未解决问题
- **当时的业务背景**：握手成功后的长连接可能遇到静默断网、退出、禁用或新密码登录。
- **具体问题及触发条件**：现有逻辑只在握手查库；heartbeatTimeoutMs=null，PING/PONG没有超时扫描。
- **如果不处理会发生什么**：静默断网不能及时进入30秒恢复；HTTP凭据失效不会立即终止已认证旧连接的业务操作。
- **考虑过的解决方案**：协议已明确后续补心跳和撤销生命周期；本次没有确定实现方案。不能把定时清房间当成定时查在线会话。
- **最终采用的方案**：本阶段仅拒绝失效凭据的新握手；同玩家新WS连接会替换旧连接。完整撤销通知/心跳尚未实现。
- **关键源码和技术原理**：[SecurityConfiguration][security]、[Handler][handler]、[RoomManager.snapshot][rooms]、[协议][protocol]。
- **如何验证修复或防范有效**：[真实握手拒绝测试][ws-test]证明新连接门禁；没有测试证明退出后已有连接立即关闭。
- **最终处理状态**：未解决；不得写入已完成亮点。
- **相关 PR / Commit / 测试证据**：[PR #14][pr14]、[PR #15][pr15]；[B03-A指南][room-guide]。
- **后续是否还有改进空间**：设计自然到期与主动撤销的不同策略，覆盖版本变化、静默掉线、回调代际、房间状态和客户端提示。
- **面试时如何解释这个问题**：直接说明范围：当前确认的是握手身份和WAITING恢复，不是在线认证全生命周期。

<a id="p019-g03"></a>
#### 2026-11-14 G03 安全门禁审查

**来源与状态（修复前 G03 历史记录）。** 来源为 G02/G03 安全审查与实际源码复核，不是线上事故或真实攻击事件。P-019 仍为未解决问题；本节只登记证据、目标与候选方案，没有生产修复提交。心跳超时继续由 V-001 跟踪，不能用心跳或断线房间清理替代授权撤销。

**已核实的调用链与已有保护：**

1. [PR #14][pr14] 的握手经 Spring Security、`OpaqueTokenAuthenticationFilter` 调用 `AuthTransactions.authenticateAccess()`；`AuthMapper.xml` 联查账号和会话状态，验证 Access、撤销及到期。基线 head 为 `7f921200812acb9570826c69d81ac251e47daa89`，已由 `af5b00b02c3583f95d582ac5d22646baec62d37c` 合入 main。
2. [PR #15][pr15] 的 `BattleWebSocketHandler.afterConnectionEstablished()` 将 principal 内的 `AuthenticatedPlayer` 保存到连接状态；`handleTextMessage()` 在 `ConnectionRegistry` Monitor 内检查 `isCurrent()`，随后进入房间操作。#15 head 为 `1f3320540e915b54049d2358ea2b99f5ab42c0ce`；相关生产路径可见固定 [Handler][handler]、[RoomManager][rooms] 和 [AuthTransactions][transactions]。
3. `isCurrent()` 只证明 `playerId` 当前映射到此 `WebSocketSession`，不证明数据库中的账号授权仍有效。当前 CREATE/JOIN/READY/LEAVE/RESUME 未持续验证 Access 自然到期、refresh 轮换、退出、新登录、禁用或会话撤销；数据库不可用时也可能继续按缓存身份修改房间。
4. 已实现的连接替换、共享 Monitor 与条件删除必须保留：新 WS 登记后，旧连接不再是 current；迟到关闭回调不能删除新映射。不能误记为“完全没有校验”。HTTP 新登录只替换数据库会话，尚未建立新 WS 时不等于注册表已替换连接。
5. B05 `RoomGameLoop.submit/tickOnce()` 已在 `connections → rooms` 临界区复核房间、对局、成员与当前连接；它没有完成账号授权闭环。`PlayerInput` 带玩家/连接身份，不等同有效授权凭据。当前 `START_GAME`、`MOVE_INPUT`、`ACTION_INPUT` 尚未接通网络，统一按未实现消息拒绝；不能据此声称发现了真实可利用的飞机移动攻击路径。

**根因与最小复现计划。** HTTP 请求会重新经过认证链，WS 消息不会自动再次经过握手过滤器；握手成功不是永久授权。连接有效、账号授权有效、业务操作合法是三个分别需要满足的条件。认证数据库事务与内存房间提交尚无统一、可证明的同步边界；即使先查库再修改房间，撤销仍可能在检查通过与提交之间发生，形成 TOCTOU。

最小场景：登录 → 使用 Access 完成 WebSocket 握手 → `CREATE_ROOM`（seq=1，保留返回的 roomId）→ HTTP logout 返回 204 → 同一旧连接发送 `READY`（seq=2）。源码支持旧连接仍可能把 ready 改为 true；**尚未执行该专项修复前红灯复现**，不能将它写成实测失败记录。测试应观察真实 `ROOM_STATE` 和房间状态，而不只断言连接未关闭。

**目标契约，尚未实现。** 过期、刷新替换、退出、新登录替换、重放撤销和禁用后的旧授权不得提交新的受保护房间操作。撤销生效前已完成的操作可以保留；撤销成功并返回后，旧会话不能再提交新的操作。物理连接何时关闭与操作何时失去权限须分别定义；不能把异步关闭通知当成线性化点。

**候选方案与取舍，尚未定案：**

- **A：低频房间操作查库复核。** 可及时检查账号、会话及当前 Access，但必须把复核到内存修改纳入与认证变更相容的同步边界。仅先查库后加房间锁不成立；仅持数据库行锁也须分析事务连接失效、回滚、提交确认不明和内存修改不能随数据库回滚的问题。代价为数据库延迟与可用性依赖，不能未经验证宣称消除了撤销竞态。
- **B：会话变更同步失效在线授权。** 登录、refresh、logout、重放及未来禁用入口与房间提交共用明确的排序机制，可结合低频复核和有界授权有效期。代价为维护在线状态、覆盖全部变更入口和故障恢复；异步事件或仅轮询只能提供延迟失效，不能证明撤销成功返回后无旧提交。同步边界须覆盖 Spring 代理实际提交完成的时刻，不能只覆盖 `@Transactional` 方法体。须验证回滚、提交后失效失败及提交结果不明时如何安全拒绝。
- **身份与代际。** 候选连接授权至少要关联稳定 playerId、sessionId、授权代际、Access 到期时间与确切的 `WebSocketSession`。现有 `AuthenticatedPlayer` 保存 sessionId/authVersion/accessExpiresAt；普通 refresh 只轮换 Access/Refresh，不改变 sessionId 或 authVersion，故只比较这两项不足以识别旧 Access。需评估可区分 Access 轮换的代际或安全哈希关联，不缓存或记录明文 Token，也不把到期时间当成唯一代际。
- **时间与故障。** 可在受保护提交边界按服务端时钟拒绝到期授权；本地时间判断不识别提前撤销。必要查库失败不得退回握手缓存身份放行；若使用有效期缓存，必须量化最后成功复核时间、失效截止和故障拒绝时机，不能承诺瞬时发现所有数据库故障。
- **锁与事务。** A/B 可组合，但最终实现须列出全部锁的获取顺序、认证事务提交点和房间修改点。禁止持有整个 ConnectionRegistry 或 RoomManager 的全局 Monitor 做长时间数据库 I/O，网络关闭/发送也应在业务锁外。按玩家排序等仍只是候选，须验证不同玩家隔离、旧回调、锁反转与两种先后顺序，不预先记为架构决策。
- **部署与未来输入。** 当前只有单实例内存房间；不引入 Redis、MQ 或分布式锁，不宣称跨实例同步。绕过应用直接改数据库状态能否即时发现尚无保证；最终方案必须说明支持的禁用入口、检测边界、最长容忍窗口和故障条件。目前不能给出已实现的有限撤销窗口。未来 B06 高频 MOVE 和 40ms 固定步不得逐条、逐帧查 MySQL；需同时使排队输入和已采纳的持续方向在授权失效后安全停止。B05 尚未维护持续方向，不能把这一目标记成已实现能力。

**证据与后续记录。** G03 在隔离副本 `/private/tmp/aircraft-g03-20261114`、#15 固定 head `1f3320540e915b54049d2358ea2b99f5ab42c0ce` 的 `game-server/` 执行 `./gradlew test --no-daemon --console=plain`，BUILD SUCCESSFUL；JUnit XML 为 20 suites / 272 tests，失败、错误、跳过均为 0，包含既有真实 MySQL/HTTP/WebSocket 回归。补录时重新读取 XML 核对计数，未重跑 Java 测试。这是缺陷仍在的基线，既不是专项红灯，也不是安全修复绿灯。XML 位于该临时副本的 `game-server/build/test-results/test/`，可能被清理或覆盖，不是长期不可变 CI 制品。

完成实现后再记录实际修复 SHA、采用与放弃的方案、真实失败交错、测试命令/结果、部署边界和残余风险，并新增或更新 D 系列决策。仅在这些证据齐备后，才评估“WebSocket 长连接认证撤销与房间操作并发一致性”亮点候选；不提前新增 H 条目或宣称性能收益。本人学习状态保持 `NEEDS_LEARNING`，独立解释与代码修改另行验收。


<a id="p019-g03-s1"></a>
#### 2026-11-14 G03-S1：生产修复、红绿验证与源码演进

**验收范围与当时状态（G03-S1，后续集成见 G03-S2）。** 本轮已实现并验证单实例 WAITING 房间命令的在线授权边界，提交为 `73bcf0443acfa6cc5da44cc876e1aa22d7fdb946`，独立 [Draft PR #22](https://github.com/kun520c/aircraft-war-android/pull/22)，base 为 #15 的 `feature/server-room-lobby`。这不代表 P-019 的心跳、空闲连接主动失效通知或 V-002 的下游输入消费要求全部完成；这些剩余项继续开放。没有合并 #15～#21，没有修改 #12～#14 的历史。主工程记录就在本节，不另造一个相同问题编号。

**复核基线。** 开始与推送前分别通过 GitHub API / HTTPS 远端核对：main=`af5b00b02c3583f95d582ac5d22646baec62d37c`；#15=`1f3320540e915b54049d2358ea2b99f5ab42c0ce`；#21=`8db6ac038b67b2643735129c50e5b166fe509317`。使用已有干净隔离 clone `/private/tmp/aircraft-g03-20261114` 与 `fix/g03-websocket-session-auth`，原工作区仍停在 `feature/server-shared-world`，未暂存或覆盖其中改动。SSH 443 的密钥认证失败后，用已有 GitHub CLI 凭据助手走 HTTPS 成功推送，没有打印或提交令牌。

##### 问题发现、用户思路和方案取舍

完整发现路径为：HTTP 握手过滤器查库 → `AuthenticatedPlayer` 缓存在连接状态 → `isCurrent()` 验证连接归属 → `processBusiness()` 调用内存房间方法。前三个动作分别解决初始身份、连接身份保存和连接替换安全，不能推导出执行时的授权有效性。Refresh 在相同 sessionId/authVersion 下更换 Access；HTTP logout、新登录及禁用也不自动重跑 WS 握手过滤器。由此先识别缺失的持续授权，再识别“查完库、撤销提交、房间才修改”的 TOCTOU 空隙。

用户提出将授权视为**横切关注点**，希望统一处理，因而关联到 Spring AOP。该抽象方向有价值：统一门禁可避免每个业务分支分别写校验。实际实现选择显式 `withActiveAccess()` 调用边界，未引入 AOP 切面。只有 `@Before` 校验会在 advice 返回后释放检查时资源，另一个线程仍可撤销，再让目标方法修改房间；所以它不能独立解决 TOCTOU。即使改成 `@Around`，也必须明确与事务拦截器的顺序，并让锁覆盖真实 commit/rollback，而不只是目标方法体；自调用绕过代理也必须分析。统一入口、事务边界、互斥生命周期是三个不同问题，不能用“加一个 if/注解”替代。

实际评估的方案如下。除最后采用方案外均为设计评估，没有把它们伪装成已经提交、运行失败的实现。

1. **继续使用握手缓存 / 只查 isCurrent。** 无额外数据库成本，能正确拒绝被替换的旧连接；完全不能检测会话失效，9 项真实红灯否决其作为授权依据。
2. **仅比较 playerId/sessionId/authVersion 或到期时间。** 实现轻量、可发现新登录/部分撤销；Refresh 可保持这些字段全部相同，因此仍漏掉 Access 轮换。冻结时钟的 JOIN_ROOM 红灯直接证明边界。
3. **单纯 AOP 前置查库或业务方法开头查库。** 集中检查、实现简单；检查到内存提交之间仍有撤销窗口。只是候选分析，没有制作一个假中间提交来声称实验否决。
4. **将数据库 I/O 放进 ConnectionRegistry/RoomManager 全局 Monitor。** 容易包住房间修改；会让一个慢查询冻结全部玩家，且认证事务不共享此 Monitor 时仍无排序。本轮明确拒绝，测试探针证明实际查询不持两把 Monitor。
5. **数据库行锁与房间修改放同一个事务。** 可与其他数据库写者排序；但 Java Map 不参与 MySQL 回滚，若修改内存后 commit 失败，无法自动恢复。需要补偿、持久化房间等更大改造，本轮不采用，也不声称行锁天然提供跨存储原子性。
6. **事务提交事件、轮询、授权 TTL 缓存或异步关闭连接。** 能减少查询/改善通知体验；异步处理存在延迟，关闭也不能撤回已进入临界区的命令。单纯缓存还需规定故障时授权租期。本轮不增加这类状态，不宣称瞬时关闭全部失效连接。
7. **每玩家动态锁 Map。** 减少不相关玩家之间碰撞；须处理引用计数、等待者、清理与锁对象被重新创建的问题，否则容易泄漏或产生两把同玩家锁。相比之下，固定分段锁内存有界、生命周期简单；接受不同玩家哈希碰撞导致额外串行化。
8. **最终采用：256 段公平 ReentrantLock + TransactionTemplate + 精确 Access 哈希复核。** 当前只有一个 JVM 和内存房间，锁自组件创建到进程退出一直存在；相同 UUID 必然落同一段，最多 256 把锁。锁不覆盖网络发送。代价是每次连接登记及低频房间命令一条认证联查、同段玩家等待数据库延迟，公平锁亦有调度开销；没有做性能/容量收益声明。
9. **Redis/MQ/分布式锁或多实例。** 超出本轮部署和授权范围，不引入；当前实现不能据此推广为多实例线性化方案。

##### 修复前后的源码对照

###### 1. 修复前：原始代码（全部固定到 #15 HEAD）

以下均来自 `1f3320540e915b54049d2358ea2b99f5ab42c0ce` 的真实文件，仅摘录与问题相关的连续代码。原本正确的连接替换、条件删除、容量检查和数据库事务不被否定。

**① `BattleWebSocketHandler.afterConnectionEstablished()`：缓存身份与连接替换。** 目的为登记可信握手 principal，替换旧连接并使原成员离线；这部分连接生命周期是正确的。缺失的是握手认证到实际登记间再复核；延迟的旧握手可能在新登录后到达。此子场景原基线仅静态确认，本轮额外绿灯为 `delayedOldHandshakeCannotReplaceNewAuthorizedConnection()`，没有将它算进最初 9 项红灯。
固定源码：[ `BattleWebSocketHandler.java` L66–L79](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L66-L79)（连续原文节选）。

```java
        session.getAttributes().put(STATE_KEY, new ConnectionState(player));
        WebSocketSession previous;
        synchronized (connections) {
            expireRooms();
            previous = connections.replace(player.playerId(), session);
            if (previous != null && previous != session) {
                broadcast(rooms.disconnected(player.playerId(), previous));
            }
        }
        if (previous != null && previous != session) {
            ConnectionRegistry.close(previous, ConnectionRegistry.REPLACED);
        }
        if (!session.isOpen()) {
            afterConnectionClosed(session, CloseStatus.NORMAL);
```

**② `handleTextMessage()`：连接归属和房间修改的短临界区。** 原实现把 `isCurrent()` 与房间操作置于同一 Monitor，正确防止连接替换后旧消息再修改房间；缺失会话授权与认证写事务的同步。退出已返回 204 但 WS 未替换时仍会执行 READY；对应 `logoutRejectsOldReadyAndPreservesWaitingRecovery()`，以及两项 Logout 受控交错红灯。
固定源码：[ `BattleWebSocketHandler.java` L92–L106](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L92-L106)（连续原文节选）。

```java
        boolean current;
        // 锁内只校验、修改状态和排队。连接替换也用这把锁，旧连接不能通过校验后再修改房间。
        synchronized (connections) {
            current = connections.isCurrent(state.player.playerId(), session);
            if (current && session.isOpen() && !state.closing) {
                expireRooms();
                if (message.getPayload().getBytes(StandardCharsets.UTF_8).length > MAX_TEXT_BYTES) {
                    enqueueClose(session, state, CloseStatus.TOO_BIG_TO_PROCESS);
                } else {
                    processMessage(session, state, message.getPayload());
                }
            }
        }
        if (!current) {
            ConnectionRegistry.close(session, ConnectionRegistry.REPLACED);
```

**③ `ConnectionRegistry.isCurrent()`：本身不是错误实现。** 它精确判断当前映射是否就是该 session，属于正确的连接代际检查；无法回答 token 是否轮换、账号是否禁用、会话是否已撤销。Logout 后未建立新 WS 时映射没有改变。`replacementAndLateCallbacksStillPreserveResumedRoom()` 在修复前就通过，作为保留语义的回归，不伪造成红灯；各失效测试则证明不能把它当授权检查。
固定源码：[ `ConnectionRegistry.java` L39–L41](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionRegistry.java#L39-L41)（连续原文节选）。

```java
    public boolean isCurrent(UUID playerId, WebSocketSession session) {
        return connections.get(playerId) == session;
    }
```

**④ `processBusiness()`：可信 playerId 与业务分发。** 上行不能伪造 playerId，payload/roomId 的结构检查有效；但使用的是缓存 principal，没有执行时授权。分别由 `newLoginRejectsOldCreateWithoutNewWebSocket()`、`refreshRejectsOldJoinEvenWhenSessionVersionAndExpiryAreUnchanged()` 和 Logout READY 红灯复现。CREATE/READY 节选如下，JOIN 位于同一方法的内部 switch。
固定源码：[ `BattleWebSocketHandler.java` L161–L172](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L161-L172)（连续原文节选）。

```java
            case "CREATE_ROOM" -> {
                require(roomId == null && payload.size() == 1 && payload.path("difficulty").isTextual(),
                        "CREATE_ROOM 需要 null roomId 和 difficulty 字符串");
                broadcast(rooms.create(state.player, session, payload.path("difficulty").asText()));
            }
            case "JOIN_ROOM", "LEAVE_ROOM", "RESUME", "READY" -> {
                require(roomId != null && roomId.matches("[A-Za-z0-9_-]{12}"), "需要有效的 12 位房间码");
                if (type.equals("READY")) {
                    require(payload.size() == 1 && payload.path("ready").isBoolean(), "ready 必须是布尔值");
                    broadcast(rooms.ready(playerId, session, roomId, payload.path("ready").booleanValue()));
                } else {
                    require(payload.isEmpty(), "此消息的 payload 必须为空对象");
```
固定源码：[ `BattleWebSocketHandler.java` L174–L176](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L174-L176)（连续原文节选）。

```java
                        case "JOIN_ROOM" -> broadcast(rooms.join(state.player, session, roomId));
                        case "LEAVE_ROOM" -> broadcast(rooms.leave(playerId, session, roomId));
                        case "RESUME" -> broadcast(rooms.resume(playerId, session, roomId));
```

**⑤ `RoomManager.create()`：业务唯一归属与入房。** 难度校验、随机房间码和双索引维护正确；它是内存业务组件，不应自行承担数据库授权。原调用边界未阻止已失效 principal，新登录/到期/重放/禁用/停库的 CREATE_ROOM 红灯均能到达这里。
固定源码：[ `RoomManager.java` L38–L41](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java#L38-L41)（连续原文节选）。

```java
        GameRoom room = new GameRoom(roomId, player.playerId(), difficulty);
        room.members.put(player.playerId(), new GameRoom.Member(player.playerId(), player.nickname(), session));
        rooms.put(roomId, room);
        playerRooms.put(player.playerId(), roomId);
```

**⑥ `RoomManager.join()`：房间存在与容量。** 原实现正确约束单玩家单房间、两人容量；缺失的是上游当前 Access 的复核，Refresh 后旧连接仍能加入。对应冻结时钟、同 session/version/expiry 的 JOIN 红灯。
固定源码：[ `RoomManager.java` L45–L54](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java#L45-L54)（连续原文节选）。

```java
    public synchronized Update join(AuthenticatedPlayer player, WebSocketSession session, String roomId) {
        requireOutside(player.playerId());
        GameRoom room = requireRoom(roomId);
        if (room.members.size() >= 2) {
            throw error("ROOM_FULL", "房间已满，断线保留成员仍占据位置");
        }
        room.members.put(player.playerId(), new GameRoom.Member(player.playerId(), player.nickname(), session));
        playerRooms.put(player.playerId(), roomId);
        return snapshot(room, false, recipients(room));
    }
```

**⑦ `RoomManager.ready()`：成员身份和绑定连接。** `requireMember()` 正确验证目标房间、成员与 session；认证撤销不改变这些内存引用，所以 Logout 后旧连接仍能 ready=true。对应 Logout READY 红灯。此次保留 RoomManager 方法原样，在调用边界修复授权。
固定源码：[ `RoomManager.java` L56–L61](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java#L56-L61)（连续原文节选）。

```java
    public synchronized Update ready(UUID playerId, WebSocketSession session, String roomId, boolean ready) {
        GameRoom room = requireMember(playerId, session, roomId);
        room.members.get(playerId).ready = ready;
        // 双方准备只改变大厅状态；本阶段没有战场，也不会自动开局。
        return snapshot(room, false, recipients(room));
    }
```

**⑧ `AuthTransactions.login()`：数据库会话替换。** `@Transactional`、锁玩家、复核密码哈希、提升 authVersion 并替换会话本来正确；它与内存房间锁没有关系，新登录返回成功不代表旧 WS 已移除。对应新登录 CREATE 红灯；新增提交前交错用例进一步覆盖真实提交边界。
固定源码：[ `AuthTransactions.java` L43–L46](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java#L43-L46)（连续原文节选）。

```java
    @Transactional
    public Tokens login(CredentialUser verified) {
        CredentialUser current = mapper.lockPlayer(verified.playerId());

```
固定源码：[ `AuthTransactions.java` L62–L68](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java#L62-L68)（连续原文节选）。

```java
            mapper.advanceLogin(current.playerId(), now);
            mapper.deleteSession(current.playerId());
            AuthRows.Session session = new AuthRows.Session(sessionId, current.playerId(), version,
                    accessExpiresAt, now, expiresAt, null);
            mapper.insertSession(session, codec.hash(access));
            mapper.insertRefresh(codec.hash(refresh), sessionId, now);

```

**⑨ `AuthTransactions.refresh()`：原子轮换。** 消费 refresh、插入下一枚 refresh、替换 Access 在同一事务中，重放撤销也正确地通过结果对象在事务外转为 401。安全缺口在于旧连接持有的 principal 无法区别确切 Access 代际；sessionId/authVersion/expiry 均可能不变。对应 Refresh JOIN 和重放赢家连接红灯。
固定源码：[ `AuthTransactions.java` L77–L82](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java#L77-L82)（连续原文节选）。

```java
    @Transactional
    public RefreshResult refresh(byte[] hash) {
        String playerId = mapper.locateRefreshPlayer(hash);
        if (playerId == null) {
            return RefreshResult.rejected();
        }
```
固定源码：[ `AuthTransactions.java` L113–L117](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java#L113-L117)（连续原文节选）。

```java
            mapper.insertRefresh(codec.hash(newRefresh), session.sessionId(), now);
            mapper.rotateAccess(session.sessionId(), codec.hash(newAccess), accessExpiresAt);

            Tokens result = tokens(player, newAccess, accessExpiresAt, newRefresh, session.expiresAt());
            return new RefreshResult(result);
```

**⑩ `AuthTransactions.logout()`：数据库撤销。** 玩家→session→refresh 的行锁顺序、旧 refresh 不能误撤新 session 的 matches 检查正确；但事务提交不受 Java 房间锁约束。单纯在 `@Transactional` 方法体内 lock/unlock，会先 unlock 再由代理 commit，仍留下提交空隙。本轮两个受控并发红灯分别证明“房间已接受后 logout 仍可提交”和“logout 尚未提交房间却已完成”。
固定源码：[ `AuthTransactions.java` L125–L141](https://github.com/kun520c/aircraft-war-android/blob/1f3320540e915b54049d2358ea2b99f5ab42c0ce/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java#L125-L141)（连续原文节选）。

```java
    @Transactional
    public void logout(byte[] hash) {
        String playerId = mapper.locateRefreshPlayer(hash);
        if (playerId == null) {
            return;
        }

        CredentialUser player = mapper.lockPlayer(playerId);
        try {
            AuthRows.Session session = mapper.lockSession(playerId);
            AuthRows.Refresh refresh = mapper.lockRefresh(hash);

            // 已消费或已到期的旧 refresh 仍可退出当前保留会话；不能影响新的 sessionId。
            if (matches(player, session, refresh) && session.revokedAt() == null) {
                revoke(playerId, session, now());
            }
        } finally {
```

###### 2. 修复后：最终生产代码（真实修复提交）

以下原文来自 `73bcf0443acfa6cc5da44cc876e1aa22d7fdb946`，不是预期伪代码。实际修改生产文件只有：`AuthModels`、`AuthTransactions`、`AuthMapper` 与 XML、`BattleWebSocketHandler`，新增 `PlayerAuthorizationCoordinator`。`AuthService` 和 `PasswordLoginProvider` 保留已有公共调用与重试逻辑；`ConnectionRegistry`、`RoomManager` 无代码修改，安全边界移到它们的调用者。

**统一门禁和数据依据。** `AuthenticatedPlayer` 仅新增 SHA-256 Access 哈希，构造及访问都防御性复制，`@JsonIgnore` 且 toString 脱敏；不把明文 token 放进连接状态、数据库或日志。HTTP 请求/响应的暂态 token 仍按原协议存在。现有 `AuthMapper.access(hash)` 单条联查使用哈希匹配当前 Access，同时要求未撤销、ACTIVE、有密码、账号/会话 authVersion 一致；门禁再复核玩家和会话身份并计算有效期限。连接握手本来已有这条 SQL，现在复用于在线命令，不增加数据库表。
固定源码：[ `AuthModels.java` L14–L25](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthModels.java#L14-L25)（连续原文节选）。

```java
    public record AuthenticatedPlayer(UUID playerId, String username, String nickname,
            UUID sessionId, long authVersion, Instant accessExpiresAt, Instant createdAt, @com.fasterxml.jackson.annotation.JsonIgnore byte[] accessHash) {

        public AuthenticatedPlayer {
            accessHash = accessHash.clone();
        }

        @Override
        public byte[] accessHash() { return accessHash.clone(); }

        @Override
        public String toString() { return "AuthenticatedPlayer[playerId=" + playerId + ", credential hidden]"; }
```
固定源码：[ `AuthMapper.xml` L131–L137](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/resources/mapper/auth/AuthMapper.xml#L131-L137)（连续原文节选）。

```xml
    <select id="access" resultMap="access">
        SELECT p.player_id, p.username, p.nickname, s.session_id, s.auth_version,
               s.access_expires_at, s.expires_at, p.created_at
        FROM auth_session s JOIN player_account p ON p.player_id = s.player_id
        WHERE s.access_token_hash = #{hash} AND s.revoked_at IS NULL
          AND p.status = 'ACTIVE' AND p.password_hash IS NOT NULL AND p.auth_version = s.auth_version
    </select>
```
固定源码：[ `AuthTransactions.java` L195–L214](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java#L195-L214)（连续原文节选）。

```java
    public void withActiveAccess(AuthenticatedPlayer player, Consumer<Instant> operation) {
        coordinator.forPlayer(player.playerId(), () -> {
            AuthRows.Access access = mapper.access(player.accessHash());
            if (access == null || !access.playerId().equals(player.playerId().toString())
                    || !access.sessionId().equals(player.sessionId().toString())
                    || access.authVersion() != player.authVersion()) {
                throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
            }
            Instant deadline = access.accessExpiresAt().toInstant(ZoneOffset.UTC);
            Instant sessionDeadline = access.expiresAt().toInstant(ZoneOffset.UTC);
            if (sessionDeadline.isBefore(deadline)) deadline = sessionDeadline;
            if (player.accessExpiresAt().isBefore(deadline)) deadline = player.accessExpiresAt();
            if (!clock.instant().isBefore(deadline)) throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
            operation.accept(deadline);
            return null;
        });
    }

    /** Trusted in-process administrative entry; deliberately not exposed as an unauthenticated HTTP route.
     * Direct SQL/other JVMs do not participate in this coordinator.
```

**Java 同步和事务边界。** `forPlayer()` 拒绝已有事务/事务同步上下文及嵌套玩家边界，再取分段锁。`login/refresh/logout/disablePlayer` 在该锁内调用 `TransactionTemplate.execute/executeWithoutResult`；这些 API 正常返回前已经完成数据库 commit，异常返回前进行 rollback/清理。`register` 仍用原 `@Transactional`，新生成玩家尚无旧房间授权，不参与这条竞争。Refresh/Logout 的 playerId 定位查询在锁外且无事务，只用于定位；进入锁后开启新事务，用原行锁查询重新验证 refresh 与当前 session 的关联，不能拿定位快照直接授权。
固定源码：[ `PlayerAuthorizationCoordinator.java` L20–L43](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/PlayerAuthorizationCoordinator.java#L20-L43)（连续原文节选）。

```java
    public void requireNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Authorization boundary cannot join an ambient transaction");
        }
    }

    public <T> T forPlayer(UUID playerId, Supplier<T> work) {
        requireNoTransaction();
        if (Boolean.TRUE.equals(coordinating.get())) {
            throw new IllegalStateException("Nested player authorization boundaries are not supported");
        }
        int hash = playerId.hashCode();
        ReentrantLock lock = locks[(hash ^ (hash >>> 16)) & (STRIPES - 1)];
        lock.lock();
        coordinating.set(true);
        try {
            return work.get();
        } finally {
            coordinating.remove();
            lock.unlock();
        }
    }
}
```
固定源码：[ `AuthTransactions.java` L52–L57](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java#L52-L57)（连续原文节选）。

```java
    public Tokens login(CredentialUser verified) {
        // execute returns only after commit/rollback and cleanup, all inside the player boundary.
        return coordinator.forPlayer(UUID.fromString(verified.playerId()),
                () -> transaction.execute(status -> loginInTransaction(verified)));
    }

```
固定源码：[ `AuthTransactions.java` L144–L156](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java#L144-L156)（连续原文节选）。

```java
    public void logout(byte[] hash) {
        coordinator.requireNoTransaction();
        String playerId = mapper.locateRefreshPlayer(hash);
        if (playerId == null) {
            return;
        }

        coordinator.forPlayer(UUID.fromString(playerId), () -> {
            transaction.executeWithoutResult(status -> logoutInTransaction(hash, playerId));
            return null;
        });
    }

```
固定源码：[ `AuthTransactions.java` L216–L230](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java#L216-L230)（连续原文节选）。

```java
    public void disablePlayer(UUID playerId) {
        coordinator.forPlayer(playerId, () -> {
            transaction.executeWithoutResult(status -> {
                CredentialUser player = mapper.lockPlayer(playerId.toString());
                try {
                    if (player != null) mapper.disablePlayer(playerId.toString());
                } finally {
                    if (player != null) player.eraseCredentials();
                }
            });
            return null;
        });
    }

    private boolean matches(CredentialUser player, AuthRows.Session session, AuthRows.Refresh refresh) {
```

**实际调用链和线性化点。**

- 密码登录：`AuthService.login → AuthenticationManager → PasswordLoginProvider.authenticate → AuthTransactions.login → forPlayer → TransactionTemplate → loginInTransaction → commit → 解锁`。Refresh/Logout：`AuthService → AuthTransactions.refresh/logout → 定位 playerId → forPlayer → TransactionTemplate → refreshInTransaction/logoutInTransaction → commit/rollback → 解锁`。重放返回 rejected 后，AuthService 才在事务外抛 401。
- 房间命令：`handleTextMessage → 识别五类低频命令 → withActiveAccess → forPlayer → mapper.access → processCurrent → synchronized(connections) → isCurrent/有效期复核 → processMessage/processBusiness → RoomManager → 状态与通知排队 → 退出 Monitor → 退出玩家锁 → flushPending`。无效信封/未知类型/PING 不会调用任何受保护房间修改分支。
- 连接登记：`afterConnectionEstablished → withActiveAccess → forPlayer → 查库 → connections Monitor → 有效期复核/replace/旧成员 disconnected → 解锁 → 关闭旧连接/发送`。旧握手不能用已轮换或被替换的身份覆盖新连接。
- 认证变更的线性化边界是锁内数据库 commit（失败则不宣称变更成功）；房间操作的授权准入点是同一玩家锁内、持有 registry Monitor 的最后有效期/连接复核，内存状态变更在释放两层锁前完成。两者互斥，不会出现受支持应用撤销成功返回后又提交旧身份命令。先获锁并完成的房间操作可保留，它的通知允许因网络排队晚到；通知到达时间不是状态提交时间。
- 时间到期以最终准入处的服务端 Clock 读取为准，`now >= deadline` 拒绝；不是对每条 Java 指令提供物理墙钟原子承诺。等待玩家锁、等待 registry Monitor、查询返回后的到期均有受控测试。
- 固定锁序：玩家段锁 →（认证写：MySQL 玩家行→session→refresh→提交/回滚；或房间授权：完成 autocommit SELECT）→ registry Monitor → room Monitor。数据库 I/O 和认证写事务不在后两把 Monitor 内；网络发送/关闭不在任何玩家/业务锁内。清理和回调只取 registry→room，永远不反向请求玩家锁；禁止嵌套玩家锁防止跨玩家锁反转。哈希碰撞只增添串行化，不改变同玩家排序。
- 房间回调没有外层数据库事务。入口检测 active/synchronization 并拒绝 ambient transaction，因此不存在“房间已改，包着它的认证事务最后才失败”的当前调用路径。真实 MySQL commit 故障测试验证：锁等到异常清理完，随后命令重新查库；已确定回滚时旧 Access 仍可使用。提交确认不明不被视作已回滚，下一次查询依数据库实际状态拒绝/接受，查库失败则拒绝。
固定源码：[ `BattleWebSocketHandler.java` L129–L138](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L129-L138)（连续原文节选）。

```java
                authorization.withActiveAccess(state.player,
                        deadline -> processCurrent(session, state, parsed, oversized, deadline));
            } else {
                processCurrent(session, state, parsed, oversized, null);
            }
        } catch (AuthFailure invalid) {
            rejectAuthorization(session, state, parsed, "UNAUTHENTICATED", CloseStatus.POLICY_VIOLATION);
        } catch (DataAccessException unavailable) {
            rejectAuthorization(session, state, parsed, "AUTH_SERVICE_UNAVAILABLE", CloseStatus.SERVER_ERROR);
        }
```
固定源码：[ `BattleWebSocketHandler.java` L145–L157](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L145-L157)（连续原文节选）。

```java
    private void processCurrent(WebSocketSession session, ConnectionState state, JsonNode request,
            boolean oversized, java.time.Instant deadline) {
        synchronized (connections) {
            if (connections.isCurrent(state.player.playerId(), session) && session.isOpen() && !state.closing) {
                // Waiting for another player's short room operation must not extend this credential's lifetime.
                if (deadline != null) requireUnexpired(deadline);
                expireRooms();
                if (oversized) enqueueClose(session, state, CloseStatus.TOO_BIG_TO_PROCESS);
                else processMessage(session, state, request);
            }
        }
    }

```
固定源码：[ `BattleWebSocketHandler.java` L162–L173](https://github.com/kun520c/aircraft-war-android/blob/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L162-L173)（连续原文节选）。

```java
    private void rejectAuthorization(WebSocketSession session, ConnectionState state, JsonNode request,
            String code, CloseStatus closeStatus) {
        synchronized (connections) {
            if (connections.isCurrent(state.player.playerId(), session) && !state.closing) {
                sendError(session, state, code, "请重新认证并建立连接", safeSequence(request));
                // Detach immediately, even if a slow transport delays the close frame. Keep WAITING grace rules.
                enqueueClose(session, state, closeStatus);
                broadcast(rooms.disconnected(state.player.playerId(), session));
            }
        }
    }

```

**准确失效处理。** Access 自然到期、Refresh 轮换、Logout、新登录、Refresh 重放和账号禁用统一在下一条房间命令复核时拒绝，排队 `UNAUTHENTICATED` 并关闭 1008；MySQL 查询不可用排队 `AUTH_SERVICE_UNAVAILABLE` 并关闭 1011，绝不退回缓存身份。先标 closing 并立即 `rooms.disconnected()`，清除 ready、保留原 30 秒 WAITING 恢复语义，物理关闭由锁外发送队列处理。发送拥塞可能丢失 ERROR 或延迟关闭；既有房间成员离线不等待网络回调。迟到旧关闭仍条件删除自身，不会删除新映射。

禁用支持受协调的内部管理入口 `AuthTransactions.disablePlayer(UUID)`，在玩家行锁下更新状态与 authVersion 并在释放段锁前提交。没有开放未鉴权的 HTTP 管理接口，调用者必须是可信管理代码。直接 SQL 禁用只保证后续查询见到其提交后拒绝；若恰在成功 SELECT 之后外部写入，本次操作可能仍按之前的授权准入完成，不提供同等线性化，也没有固定毫秒检测 SLA。

###### 3. Before / After 对照

| 对比项 | 修复前实际行为 | 修复后实际行为 |
| --- | --- | --- |
| 握手认证 | HTTP 过滤器查库；登记使用缓存 principal | 保留过滤器，登记前再受协调复核，阻止延迟旧握手覆盖新连接 |
| 房间操作授权 | current session + 内存成员检查 | 原检查保留；五类命令额外按确切 Access 哈希查库，同玩家锁保持至修改完成 |
| Access Token 到期 | 只阻止新的 HTTP/握手，旧 WS 可操作 | 查询后及准入处按 Clock 拒绝；等锁跨期也拒绝 |
| Refresh 轮换 | 数据库正确轮换，旧连接缓存身份不变 | 即使 session/version/expiry 不变，旧哈希也不能查到当前授权 |
| Logout 撤销 | HTTP 撤销成功，旧连接仍可 READY | commit 与操作共用玩家边界；后续旧命令 ERROR/1008 |
| 新登录替换会话 | 新 WS 建立前旧连接仍是 current | 新登录提交后旧命令已失权，无需等新 WS |
| 数据库故障 | 缓存身份可继续修改房间 | 复核失败 ERROR/1011，拒绝操作并进入 WAITING 离线流程 |
| 并发提交 | 防连接替换竞态，未防认证提交竞态 | 认证锁覆盖真实 commit/rollback，授权读到房间修改同锁，拒绝外层事务 |
| 高频游戏输入 | #15 未实现网络输入/战斗循环 | 本轮仍未实现；不把 SQL 门禁用于未来 40ms tick，后续另行设计授权代际与停止消费 |

###### 4. 真实 Git Diff 与提交记录

- 原始生产代码：[`1f3320540e915b54049d2358ea2b99f5ab42c0ce`](https://github.com/kun520c/aircraft-war-android/commit/1f3320540e915b54049d2358ea2b99f5ab42c0ce)。
- 可重复运行的红灯测试提交：[`10a2afffaddb68e39ba0b354fefeed719af8580c`](https://github.com/kun520c/aircraft-war-android/commit/10a2afffaddb68e39ba0b354fefeed719af8580c)。其父提交正是 #15，生产代码未改；不是移植回旧树后才补造的失败。
- 生产修复及扩展安全测试：[`73bcf0443acfa6cc5da44cc876e1aa22d7fdb946`](https://github.com/kun520c/aircraft-war-android/commit/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946)。
- [Draft PR #22](https://github.com/kun520c/aircraft-war-android/pull/22)；[完整安全差异（固定 old…fix）](https://github.com/kun520c/aircraft-war-android/compare/1f3320540e915b54049d2358ea2b99f5ab42c0ce...73bcf0443acfa6cc5da44cc876e1aa22d7fdb946)。后续工程记录提交不改变这里的生产代码 SHA。
- [`PlayerAuthorizationCoordinator.java` 的修复 diff](https://github.com/kun520c/aircraft-war-android/commit/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946#diff-c0d465c843c6a77744fa60af61d2cb9ebf53113e689880ebc5ba4b89cceb8223)。
- [`AuthTransactions.java` 的修复 diff](https://github.com/kun520c/aircraft-war-android/commit/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946#diff-49ade1a77fe1446ccb3a3437bed2eb86e74c8b5ea490902d02006e2f3727ba2f)。
- [`AuthModels.java` 的修复 diff](https://github.com/kun520c/aircraft-war-android/commit/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946#diff-21680b879ec7d3f88ced31e5ec945ccc89d2847c9ecb77cbe60a42a5a46de3f2)。
- [`AuthMapper.java` 的修复 diff](https://github.com/kun520c/aircraft-war-android/commit/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946#diff-49755eb4246c97bc9d63beae78f11a04618057eb7f3459199173bfd5aed02bc8)。
- [`BattleWebSocketHandler.java` 的修复 diff](https://github.com/kun520c/aircraft-war-android/commit/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946#diff-26ce2bb161ab1a7e8ca3f982044d69e5668e26e7b88a53dff6dc0b51cfdbe75d)。
- [`AuthMapper.xml` 的修复 diff](https://github.com/kun520c/aircraft-war-android/commit/73bcf0443acfa6cc5da44cc876e1aa22d7fdb946#diff-bd79de9751570eb804ecd83e488166664af0473237d388369a2068b7b5989084)。

###### 5. 红灯 → 代码修改 → 绿灯证据

原始生产 SHA 为 `1f3320540e915b54049d2358ea2b99f5ab42c0ce`；以下红灯实际运行于测试提交 `10a2afffaddb68e39ba0b354fefeed719af8580c` 对应源码，绿灯为 `73bcf0443acfa6cc5da44cc876e1aa22d7fdb946` 对应源码。首轮测试有一次服务端连接尚未登记导致 null session 的测试准备错误，已在红灯提交定稿前用显式等待登记修正；该 NPE 不算漏洞证据。修正后旧树重新执行，10 项中 9 项为安全断言失败、1 项正常回归通过、errors=0、skipped=0。真实失败日志中 7 项收到 `ROOM_STATE` 而非预期 `ERROR`，2 项竞争线程提前完成（应等待同玩家授权边界）。连接替换用例旧树本来就通过，因此保留为回归，并未降低断言制造红灯。

| 原始路径 / 触发条件 | 实际测试方法名（类名前缀见后文） | 修复前 | 对应修改 | 修复后 |
| --- | --- | --- | --- | --- |
| 缓存身份 → Logout 后 READY | `logoutRejectsOldReadyAndPreservesWaitingRecovery` | FAIL：ROOM_STATE | 哈希查库、撤销提交锁、离线保留 | PASS，并验证队友 ready/connected 与重新登录 RESUME |
| 缓存身份 → 新登录后 CREATE | `newLoginRejectsOldCreateWithoutNewWebSocket` | FAIL：ROOM_STATE | 新登录 commit 与授权门禁同锁 | PASS |
| 缓存身份 → Refresh 后 JOIN | `refreshRejectsOldJoinEvenWhenSessionVersionAndExpiryAreUnchanged` | FAIL：ROOM_STATE | 按确切 Access 哈希匹配 | PASS，新 Access 可加入 |
| 缓存身份 → 恰好到期 CREATE | `exactAccessExpiryRejectsRoomCommand` | FAIL：ROOM_STATE | Clock 有效期边界 | PASS |
| 缓存身份 → 重放撤销赢家 Access | `refreshReplayRevokesConnectionUsingWinningAccess` | FAIL：ROOM_STATE | 原重放提交保持，门禁查撤销/版本 | PASS |
| 缓存身份 → 已提交直接 SQL 禁用 | `committedDirectAccountDisableIsDetectedOnNextCommand` | FAIL：ROOM_STATE | 原 SQL 联查 ACTIVE 状态复用于在线命令 | PASS（不证明 SQL 竞态线性化） |
| 缓存身份 → 停止测试 MySQL 后 CREATE | `stoppedOwnedMySqlRejectsExistingConnectionRoomCommand` | FAIL：ROOM_STATE | DataAccessException 拒绝/1011 | PASS |
| isCurrent 通过但未改房间 → 并发 Logout | `logoutCannotCommitBetweenAcceptedAuthorizationAndRoomMutation` | FAIL：Logout 提前完成 | 玩家锁保持到房间修改之后 | PASS |
| Logout beforeCommit 暂停 → 并发 CREATE | `roomCommandWaitsForActualLogoutCommitThenRejects` | FAIL：命令提前完成 | TransactionTemplate 返回后才解锁 | PASS |
| 新旧连接替换 → 迟到关闭/错误 | `replacementAndLateCallbacksStillPreserveResumedRoom` | PASS | 保留 current/条件删除/RESUME | PASS |

前 6 项及最后一项属于 `OnlineAuthorizationIntegrationTest`（7 个）；停库属于 `OnlineAuthorizationDatabaseFailureTest`（1 个）；两项竞争属于 `OnlineAuthorizationConcurrencyTest`。精确交错通过 CountDownLatch 暂停实际 `isCurrent()` 后/房间修改前，或通过 MyBatis 测试插件注册 `TransactionSynchronization.beforeCommit`。测试等待竞争线程进入真实协调锁，或观察其已完成，断言后释放闸门；不用随机 sleep，所有等待都有超时和 finally 释放。测试专用 hook 不进入生产类。

新增加强用例共 11 个执行实例（这些没有在旧树上声称红灯）：

- `OnlineAuthorizationConcurrencyTest.roomCommandWaitsForEveryAuthMutationCommit`：4 个参数 refresh/login/replay/disable，全部 PASS，验证各真实写事务的 beforeCommit 等待。
- `failedPhysicalCommitFinishesBeforeRoomRechecksRolledBackAccess`：PASS；另一个真实 MySQL 连接在 beforeCommit 杀掉当前物理连接，刷新失败且回滚，等待中的旧 Access 命令查到实际保留状态后成功；原 HTTP 物理提交故障测试也完整保留。
- `ambientTransactionIsRejectedBeforeMemoryMutationOrAuthWrite`：PASS；外部 TransactionTemplate 包房间/Logout 时直接拒绝，未创建房间或写撤销，随后正常 CREATE 成功。
- `accessExpiryWhileWaitingForPlayerBoundaryIsRejected`：PASS；认证事务受控回滚而保留凭据，等待期间仅推进 Clock，证明拒绝原因来自到期而非撤销。
- `OnlineAuthorizationBoundaryTest.delayedOldHandshakeCannotReplaceNewAuthorizedConnection`：PASS；旧 principal 延迟登记，不能替换已用新登录建立的连接；迟到关闭仍无害。
- `databaseReadDoesNotHoldGlobalMonitorsAndExpiryIsRecheckedAfterRead`：PASS；SELECT 后暂停，独立探针可获得 registry/room Monitor，并推进 Clock 到期。
- `expiryAfterReadWhileWaitingForRegistryMonitorIsRejected`：PASS；查询完成后由测试持有 registry Monitor，确定工作线程 BLOCKED 后推进 Clock，释放后仍拒绝。
- `credentialFingerprintIsDefensiveAndNotSerializedOrPrinted`：PASS；构造/访问防御性复制，JSON/toString 不暴露哈希或明文 token。

实际运行环境：macOS **26.7.1 ARM64**（以本机 Gradle 实测为准），Temurin Java **21.0.13**，Gradle **8.14.3**，Docker Desktop **4.96.3** / Engine **29.9.2**，Testcontainers MySQL **8.4.7**；测试 JVM Asia/Shanghai，数据库容器 +09:00。仅删除/停止各测试新建且校验过 URL/catalog 的容器数据，未操作现有业务数据库。

| 运行 | 命令（在相应模块） | 测试/失败/错误/跳过 | 结果 |
| --- | --- | --- | --- |
| 旧 #15 服务端基线 | `./gradlew clean test build --no-daemon --console=plain` | 272 / 0 / 0 / 0，20 suites | BUILD SUCCESSFUL |
| 旧生产 + 红灯测试 | `./gradlew test --tests '*OnlineAuthorization*Test' --no-daemon --console=plain` | 10 / 9 / 0 / 0，3 suites | BUILD FAILED，预期安全断言失败 |
| 修复后专项 | 同上专项命令 | 21 / 0 / 0 / 0，4 suites | BUILD SUCCESSFUL |
| 修复后完整服务端 | `./gradlew clean test build --no-daemon --console=plain` | 293 / 0 / 0 / 0，24 suites | BUILD SUCCESSFUL，bootJar/build 成功 |
| 原有共享 Core 回归 | `./gradlew test --rerun-tasks --no-daemon --console=plain` | 403 / 0 / 0 / 0 | BUILD SUCCESSFUL |

逐项比较 JUnit testcase 的 class/name，原 272 项在最终 293 项中全部存在。既有协议/广播单测仅为新增构造依赖提供显式授权 stub，未删旧断言；安全保证来自真实授权/MySQL/HTTP/WS 专项，不能用 stub 单测替代。首次绿灯编译曾遗漏一处测试 principal 构造器参数，修正后重跑；编译错误未被算作安全红灯或通过。

重现红灯应在单独隔离 clone 切到 `10a2afffaddb68e39ba0b354fefeed719af8580c`，执行上述专项命令（预期退出码 1）；绿灯切到 `73bcf0443acfa6cc5da44cc876e1aa22d7fdb946` 同样执行。不要在含用户未提交内容的工作树直接切换。本轮原始日志及 JUnit XML 长期本地路径：`/Users/kun/Documents/Reports/aircraft-war-android/2026-11-14-G03-S1-test-evidence/`；临时执行证据仍在 `/private/tmp/aircraft-g03-s1-evidence/`。`manifest.json` 记录阶段、计数、逐项名称、日志哈希和提交，原始 stdout XML 留本地，不把凭据或整个测试运行日志公开上传。

###### 6. Android 规则、边界与后续整合

Android 需遵守 [R1 留存的历史重新认证规则](https://github.com/kun520c/aircraft-war-android/blob/5bc30c7d8783ab41dcf1f1d517812bfa333ddcfb/docs/PROTOCOL.md#g03-s1-android-重新认证与连接恢复)：失效关闭后停止旧命令；有效 Refresh 必须 single-flight 串行使用并原子保存新凭据；轮换后建立新 WS，seq 从 1 开始；剩余窗口内显式 RESUME，ready 重新置为 true 需新的 READY。Logout/重放/禁用导致 Refresh 不可用时重新登录，数据库暂不可用退避，不用缓存身份继续提交。不能因未收到 ERROR 就认定命令已成功；关闭帧、ERROR 和网络故障都可能先后出现。未执行 Android 真机验收。

仍不能保证的情况：

- **多 JVM、外部 SQL、绕过应用的账号修改**不参加分段锁；支持入口与直接改库的保证不同。需要多实例时须重新设计协调，不能直接部署两份后宣称相同保证。
- **空闲旧连接**没有后台授权扫描，PING 仍可回应，也可能收到其他成员的房间广播；此前合法提交的 ready 状态可保留至下次房间命令/替换/断线检测。没有固定撤销通知时限，也没有新增服务端心跳超时。对广播保密或“退出即消除既有 ready”的更强要求未实现。
- **数据库失败发生在一次成功授权读之后**无法被瞬间发现；当前操作可按此前准入完成。下一次必要查询失败必拒绝。提交确认不明只能重新读真实数据库状态，不能把某个 KILL CONNECTION 确定回滚用例推广到全部网络分区。
- **过载与死锁边界**：当前代码与受控测试未发现新增锁环，禁止外层事务/嵌套玩家边界；但分段碰撞、慢 MySQL、阻塞网络会增加延迟，没有完成负载容量或所有故障调度证明。公平锁不等于有界响应时间。
- **未来 B05/B06 输入与游戏循环**：本轮基于 #15，不包含下游 RoomGameLoop/共享世界整合。未来 40ms tick 不得查询 MySQL，必须另行实现队列消费授权、撤销后已采纳方向停止及参与者授权，不能把本轮大厅门禁直接复制进 tick。没有 Android、多实例、外部 WSS 部署或 B06 验收。

后续 Stacked PR 整合建议（本轮只记录，没有执行）：先审阅 #22 并在授权后把它集成到 #15；#15 head 随之变化，再依次将更新后的父分支正常合入 #16 → #17 → #18 → #19 → #20，各层核对祖先/差异和冲突，保留 `玩家锁 → 无 DB I/O 的 registry/room Monitor` 顺序。重点检查 #17 对房间阶段锁、#18/#19 对队列与 loop、#20 对共享世界的改动；不能把 DB 授权读放进它们的锁/40ms循环。每层运行新增专项及该层全部测试，明确网络 START_GAME/输入尚未接通的地方；#21 文档分支最后按 P-019 同一编号人工合并本轮记录，保留其后续章节，不整文件覆盖旧树。核对 main/#15～#21 的最新 SHA 后才安排正常 Merge Commit，不执行 force push、删除分支或改写 #12～#14。

**工程能力与归属。** 本案例体现可区分身份、连接代际和业务授权；理解 Spring 代理提交时刻、TransactionTemplate 与 MyBatis 行锁；用有界 Java 锁保持跨数据库/内存的操作排序；用 fail-closed、最小凭据指纹和明确故障边界处理安全；用真实容器、CountDownLatch 和红绿测试证明具体不变量。用户提出任务、安全约束、横切关注点/AOP 思路及证据要求，Codex 实际完成本次代码、测试、执行和文档整理；不能表述为用户独立手写或已独立掌握。本人学习状态仍为 `NEEDS_LEARNING`，后续需能独立解释并修改上述路径。

<a id="p019-g03-s2"></a>
#### 2026-11-14 G03-S2：最终审查与过期准入补测

**审查范围。** 从 #22 HEAD `44b26945979e46e9bea521968df0954724809ce4` 继续审查。当前工具无专用 Security Review/Bugbot 子代理，由 Codex 在同一会话直接审查实际 diff 和调用路径；不把此项写成独立第三方安全审计。玩家分段锁、TransactionTemplate 实际提交/回滚覆盖、精确 Access 哈希联查、无外层数据库事务、registry→room 锁序、失败离线和旧回调条件删除保持成立，仍限单 JVM 与受协调入口。

**发现并修复的边界。** S1 的 `processCurrent()` 和登记路径在 `expireRooms()` 前判断到期。清理或序列化用时可能跨过截止，然后继续执行。固定于 `44b2694` 的原代码证据仍保留在上节；本轮不改写 S1 的历史验证记录。新增红灯提交 `1881129ca64f5e6f0aa2bec39301fe2075ef5d48`，在真实 HTTP/MySQL/WS 上通过 RoomManager spy 在真实 cleanup 返回处精确推进 Clock：6 项失败、错误/跳过为 0。CREATE/JOIN/READY/LEAVE 原来返回房间状态；RESUME 原来进入 RESUME_EXPIRED 业务错误而未按授权失效关闭；登记原来替换了现有连接。不能把这 6 项全说成成功修改了房间。

**实际最小修复。** 提交 `f21432a9a7c943404c29f0e75cc131d0264ffcdc` 仅修改 Handler 生产逻辑：传递查询得到的 deadline，保留快速提前检查，在 cleanup 和 payload 校验完成后、每类受保护 RoomManager 调用前做最终检查；连接登记在 cleanup 后、replace 前再检查。登记清理产生的待发通知即使随后认证拒绝，也在锁外 flush，避免遗漏本次清理通知。认证机制和数据库查询策略未重新设计。

**精确定义授权准入。** Access/会话期限取数据库与握手期限的最早值；最终时钟读发生在玩家锁及 registry Monitor 内，紧邻受保护 RoomManager 调用。此处 `now >= deadline` 必须拒绝；已在此处获得授权的短调用允许在 deadline 之后完成，不以网络响应到达时间或每条 Java 写指令的时间定义到期。账号撤销/Refresh/新登录/受协调禁用仍被同玩家锁挡到整个操作结束，故不会在已成功提交撤销后再准入旧命令。外部 SQL、多 JVM 和未来输入消费不在此保证内。

真实修复源码（固定提交，连续节选）：

[Handler L79–L81](https://github.com/kun520c/aircraft-war-android/blob/f21432a9a7c943404c29f0e75cc131d0264ffcdc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L79-L81)

```java
                    expireRooms();
                    requireUnexpired(deadline);
                    previous[0] = connections.replace(player.playerId(), session);
```

[Handler L224–L227](https://github.com/kun520c/aircraft-war-android/blob/f21432a9a7c943404c29f0e75cc131d0264ffcdc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L224-L227)

```java
                // Final admission after cleanup and payload validation; expiry does not cancel an admitted call.
                requireUnexpired(deadline);
                broadcast(rooms.create(state.player, session, payload.path("difficulty").asText()));
            }
```

[Handler L78–L79](https://github.com/kun520c/aircraft-war-android/blob/f21432a9a7c943404c29f0e75cc131d0264ffcdc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L78-L79)

```java
                    requireUnexpired(deadline);
                    expireRooms();
```

**补测与回归。** `OnlineAuthorizationProcessingExpiryTest.expiryDuringCleanupRejectsEveryProtectedCommand` 的 5 个参数、`expiryDuringHandshakeCleanupCannotReplaceCurrentConnection` 均由红转绿；`commandAdmittedBeforeExpiryMayFinishAfterExpiry` 额外证明准入前有效、方法内跨期可完成，而下一条命令拒绝。7 项新增执行实例全通过；完整服务端 `./gradlew clean test build --no-daemon --console=plain`：25 suites / **300 tests**，失败/错误/跳过均 0，包含 S1 全部 293 项，构建通过。仍没有 Android 真机、多实例、负载容量或未来输入授权验收。原始红灯和完整回归日志保存在本轮独立 G03-S2 evidence 目录。

**集成门禁。** #22 只在上述检查通过后以 Merge Commit 进入 #15；然后逐层普通 merge 向 #16～#20 传播，逐层运行完整服务端回归、核对安全文件保持、检查预期 main 合并树。测试或安全异常必须先修复并重验，不能因冲突选整文件旧版本。实际合并 SHA 和各层结果在本轮最终集成记录补齐；在该记录生成前不宣称主链已完成。

<a id="p019-g03-s2-integration"></a>
#### G03-S2：已完成的 Stacked PR 集成与最终证据

**实际顺序。** #22 经审查及 300 项回归后，Merge Commit `7e84f115b5e86470c1da1e6e139fcec7e1518d90` 合入 #15 开发分支，完整文件树与审核 head `4ce92330b5c6a936be00f27e15b41846ac9f5b8a` 一致。随后把每层更新后的父开发分支以普通 Merge Commit 依次合入 #16～#20，分别完成真实回归，再以非强推原子 push 发布五个分支。每个 PR 转向 main 后按顺序合并，没有 squash、rebase、force push 或删除分支。

| PR | 本轮已测 head | 合入 main 的 Merge Commit | 服务端测试 / 失败 / 错误 / 跳过 |
| --- | --- | --- | --- |
| [#15](https://github.com/kun520c/aircraft-war-android/pull/15) | `7e84f115b5e86470c1da1e6e139fcec7e1518d90` | `84b9dc9293f39a81878bb6d02e2be53ffb6e45b9` | 300 / 0 / 0 / 0 |
| [#16](https://github.com/kun520c/aircraft-war-android/pull/16) | `05a47698d0aba853a49142ba9c685e83dac1f7b8` | `b5b61bf20c23bff64fc7769fad3a4f8b53cc7736` | 320 / 0 / 0 / 0 |
| [#17](https://github.com/kun520c/aircraft-war-android/pull/17) | `b80054fea8ccdb944f8b83dea7f23a698a0e26ad` | `9294a31050a10b63ebe71a212b249438f6d6029d` | 327 / 0 / 0 / 0 |
| [#18](https://github.com/kun520c/aircraft-war-android/pull/18) | `eb826d70cf613c739acc5ae4b068b2fa6d016878` | `ee9bfc10f83f43d5b3000ae4020d82c0af399590` | 355 / 0 / 0 / 0 |
| [#19](https://github.com/kun520c/aircraft-war-android/pull/19) | `f47ac8ab4ed00ccb6daae6d5399fa00b1d754dde` | `d2114304c3c6b7474d78f027bee75db807dc2f25` | 376 / 0 / 0 / 0 |
| [#20](https://github.com/kun520c/aircraft-war-android/pull/20) | `f178f117ee3a69a36c34db943948811e5d0e0327` | `902403ffec472833810899072dc30dae9f237f29` | 376 / 0 / 0 / 0 |

每层分别在 `game-server/` 运行 `./gradlew clean test build --no-daemon --console=plain`，全部最终 BUILD SUCCESSFUL；suite 数依次 25、27、28、30、30、30。真实 Testcontainers MySQL、HTTP、WebSocket 包括故障测试均执行，无自动跳过。最终 #20 另在 `game-core/` 同命令通过 **39 suites / 425 tests，失败/错误/跳过均 0**。环境为 macOS ARM64、Temurin Java 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2。原 272、S1 的 293、S2 的 300 测试集合均保留于每个下游结果；测试数不跨阶段相加。

**真实中间失败。** #18 首次回归在 `compileTestJava` 失败：原 `RoomGameLoopTest` 手动构造 Handler 未传新增 AuthTransactions。暂停该层，补明确的测试认证 stub 和 principal 哈希夹具后重跑 355 项通过，没有放松 START_GAME/MOVE/ACTION 仍不可用的断言。#16/#17 的手动 principal 夹具同样只适配构造器。Core 证据集合比较初次发现 3 个参数用例名称含每 JVM 不同的 `DifficultyRules@...` 对象标识；只在证据比较时规范化显示名，原测试源码逐字不变，没有修改或跳过测试。

**防止修复被旧代码覆盖。** 每层核对所有 Auth 生产 Java、Auth Mapper XML、Handler、ConnectionRegistry 与审核后的 #22 版本逐字相同，全部 OnlineAuthorization 专项测试也相同。RoomManager 保留 #16/#17 状态机和统一 Monitor；RoomGameLoop 保留 #18/#19 的队列、方向模型与停止边界，无 AuthTransactions/AuthMapper/JdbcTemplate/DataSource 或在线授权查询。每次 main 合并前用 `git merge-tree --write-tree` 计算结果，合并后验证实际 tree 完全相同、双亲恰为此前 main 和已测 head。S1 与 S2 修复提交均在最终 main 的祖先链，#12～#14 历史不变。

**文档与证据。** #21 的 G03 静态审查、方案比较和历史结果与 #22 的 S1/S2 实施记录人工合并；没有重复 P-019、H-015 或 D-013，23 段固定 SHA 的 S1 Before/After 源码完整保留，另保留 S2 最小 diff/红灯。Android 指南同步实际 ERROR/关闭/重新认证/RESUME 规则。当前源码及协议共同进入文档收口，不代表 Android 已完成。原始日志、JUnit XML、每层 head/tree/双亲和代码保留检查在 `/Users/kun/Documents/Reports/aircraft-war-android/2026-11-14-G03-S2-test-evidence/`，以其中 manifest 为最终收据；S1 证据仍在独立 S1 目录。

**开发基线与未解决项。** 业务代码基线为 main `902403ffec472833810899072dc30dae9f237f29`；#21 的收口只改文档，后续 B06-B 从包含该提交的最新 main 新建分支，不从旧 `177df6e` 继续覆盖。该集成时 B06-B 的方向保持、回中、连接失效/超时停止和同一步顺序仍待实现；未来网络输入授权、入队与消费之间撤销、已采纳方向失效停止、真实开局参与者授权必须单独验收。当前仅单 JVM 且受协调入口有顺序保证，不含外部 SQL、多实例、空闲主动撤销、提交确认不明、WSS/负载或 Android 真机。Codex 实施、测试和集成，用户提出问题与横切思路；本人独立编码能力不据此自动验收。

#### B06-C｜同时复核开局双方

开局需要同时处理两份可信凭据。按玩家 UUID 排序仍可能反向取得共享段锁。B06-C 按物理段号排序，保留单玩家事务模板并在最终发布时重验最早截止。实际回滚实验区分失效回调前失败和绑定已失效后失败，后者即使 MySQL 仍认可原 Access，也要求新握手。直接 SQL 与其他 JVM 不参与排序，现有心跳与空闲通知条目继续开放。[授权源码和测试](B06_C_MATCH_LIFECYCLE_GUIDE.md#双玩家授权与提交边界)

### P-020｜Core tick/事件容量和极端位移仍有边界

**问题 ID：P-020**

- **问题名称**：Core tick/事件容量和极端位移仍有边界
- **首次发现阶段或日期**：2026-11-11，Astra A11、M12 F08
- **问题类型**：设计风险
- **当时的业务背景**：单局正常输入已回归，但公开int容量并非无限。
- **具体问题及触发条件**：长期/人工高频step耗尽tick或事件ID；巨大速度/坐标的位移累加仍可能溢出。
- **如果不处理会发生什么**：回绕、快照/事件校验异常，且异常不保证整帧回滚。
- **考虑过的解决方案**：历史选择保留公开API并披露；候选是定义容量耗尽后原子拒绝或版本化long扩展，尚未实施。
- **最终采用的方案**：只修本轮可定位的碰撞和生命/积分问题，不声称全部极端参数已处理。
- **关键源码和技术原理**：[CoreWorld.WorldFrame.beginTick/事件分配][core]、[M12 F08][m12]。
- **如何验证修复或防范有效**：现有NumericBoundary/CollisionRules测试证明局部保护；没有全域/无限运行证明。
- **最终处理状态**：风险保留，正常单局之外；约994天有效40ms逻辑步是容量估算，不是连续运行实测。
- **相关 PR / Commit / 测试证据**：[Astra A11][astra]、[M12 F08][m12]、[PR #8][pr8]。
- **后续是否还有改进空间**：先约定容量、失败原子性和API兼容，再补极限测试。
- **面试时如何解释这个问题**：说明证明范围比测试数量更重要：已修宽整数计算不等于所有状态永远安全。

### P-021｜难度安装失败留下半套状态或提前绑定

**问题 ID：P-021**

- **问题名称**：难度安装与动态更新未保持失败原子性。
- **首次发现阶段或日期**：2026-11-11，Astra A02；早于M12的公开入口绕过问题P-001。
- **问题类型**：实际 Bug
- **当时的业务背景**：难度钩子配置应整套生效；非法配置失败后允许重新配置，规则只属于一个世界。
- **具体问题及触发条件**：首次返回0射击周期、NaN掉率，跨世界复用规则或动态更新抛异常时，旧实现可能已修改英雄HP和静态参数、占用绑定；失败step仍消耗tick。
- **如果不处理会发生什么**：世界停在混合状态，失败重试被拒绝，逻辑时间推进但规则未安装成功。
- **考虑过的解决方案**：历史采用先读取全部钩子、校验后提交；复盘对照：边校验边写需要复杂的逐字段回滚，单靠捕获异常不能恢复状态。
- **最终采用的方案**：静态和动态参数先整体验证，成功才提交/安装；规则阶段失败回退本次tick；不消耗随机数。M12另补直接apply的绑定入口保护。
- **关键源码和技术原理**：[AbstractDifficultyRules.applyParameters/advanceFrame][rules]、[CoreWorld.useDifficulty/WorldFrame.rollbackTick][core]；这里是对象状态原子性，不是数据库事务。
- **如何验证修复或防范有效**：[DifficultyAtomicityTest][difficulty-test]的静态/动态失败、共享规则拒绝后重试等；Astra记录原前5项旧版失败，原始pr8-boundary-red-xml已核对对应失败名，后续绿灯保留。
- **最终处理状态**：已修复并合入main；与P-001是不同触发原因，不重复计同一缺陷。
- **相关 PR / Commit / 测试证据**：[d5cdf11][c-d5cdf11]、[Astra A02][astra]、[PR #8][pr8]；M12难度测试进一步扩展。
- **后续是否还有改进空间**：只保证约定的可信钩子返回值/异常，不承诺恶意钩子重入修改世界的沙箱原子性。
- **面试时如何解释这个问题**：先给“已把英雄改成800血才发现周期非法”的反例，再解释验证和提交两阶段及tick回退的有限范围。

### P-022｜多个 Boss 与单个 activeBoss 引用脱节

**问题 ID：P-022**

- **问题名称**：重复手工放置Boss破坏单Boss不变量。
- **首次发现阶段或日期**：2026-11-11，Astra A03。
- **问题类型**：实际 Bug
- **当时的业务背景**：单机Boss生命周期按一只活动Boss设计，列表、引用、奖励和下次生成阈值应一致。
- **具体问题及触发条件**：连续两次placeBossEnemy使列表有两个Boss，activeBoss仅指第一个；第二个击毁可能加分但不执行三件掉落、击败事件和阈值更新。
- **如果不处理会发生什么**：结算和实体状态不一致；手工入口能制造主循环无法正确处理的状态。
- **考虑过的解决方案**：历史采用入口拒绝第二只；复盘对照：直接扩成多Boss会改变玩法和结算模型，超出迁移范围。
- **最终采用的方案**：构造工厂对象及消耗随机数之前检查已有Boss并拒绝；M12再删除冗余bossActive布尔值，以activeBoss引用派生活动状态。
- **关键源码和技术原理**：[CoreWorld.placeBossEnemy/defeatBoss][core]；限制创建入口维护不变量，避免列表和引用各自表达不同事实。
- **如何验证修复或防范有效**：WorldLifecycleBoundaryTest.duplicateBossPlacementIsRejectedBeforeConsumingRandomness有真实旧版红灯；多弹、掉落和再生由AuditCombatBoundaryTest/BossLifecycleTest覆盖。旧随机隔离fixture改用额外精锐敌机，保留隔离断言。
- **最终处理状态**：已修复并合入main；不能把单机Boss结算表述为多人共享Boss伤害能力。
- **相关 PR / Commit / 测试证据**：[d5cdf11][c-d5cdf11]、[54464b0][c-54464b0]、[Astra A03][astra]、[M12 F04][m12]、[PR #8][pr8]。
- **后续是否还有改进空间**：未来多人或多Boss需求须显式重设计引用/结算，不能删除门禁就宣称支持。
- **面试时如何解释这个问题**：用“列表允许两只、管理引用只认识一只”的矛盾说明所有创建入口都必须遵守领域不变量。

### P-023｜完整主流程模板与公开 HUD 接口的审查缺口

**问题 ID：P-023**

- **问题名称**：参数模板不足以满足完整流程结构，公开快照又缺少HUD值。
- **首次发现阶段或日期**：2026-11-11，Astra A09/A10，M09补齐。
- **问题类型**：设计风险
- **当时的业务背景**：课程要求保留完整算法模板，Android需要从公开只读视图显示等级、冲刺、冷却等状态。
- **具体问题及触发条件**：原apply只固定参数安装顺序，完整step仍在世界类；英雄已有HUD数据但客户端不能从公开快照取得。属于实际审查确认的结构/接口缺口，未记录线上故障。
- **如果不处理会发生什么**：模式验收不符；客户端可能依赖反射或要求暴露可变英雄，破坏封装。
- **考虑过的解决方案**：[M09][m09]真实比较移包、公开世界阶段、窄执行上下文，选择第三种；HUD采用值视图而非暴露实体。
- **最终采用的方案**：final advanceFrame直接组织真实阶段，私有WorldFrame调用同一世界；新增不可变HeroStatusView复制12个基本类型字段，保留旧WorldView构造的null缺省语义。
- **关键源码和技术原理**：[AbstractDifficultyRules.advanceFrame][rules]、[CoreWorld.step/WorldFrame][core]、WorldView.getHeroStatus；模板固定算法而不是仅调用一个stepEverything空壳。
- **如何验证修复或防范有效**：[GameFlowTemplateTest][flow-test]验证顺序/短路/继承与边界；HeroStatusViewTest验证成长、冷却、历史视图；M09历史253→289项，最终M12保留在403项内。
- **最终处理状态**：M09已补齐并随#8合并；Astra当时“未修复/阻塞”是历史状态。
- **相关 PR / Commit / 测试证据**：[55c43f3][c-55c43f3]、[4e20381][c-4e20381]、[M09][m09]、[PR #8][pr8]。
- **后续是否还有改进空间**：HUD视图不是存档或网络恢复格式；Android消费和渲染仍需联调。条目按一次架构补齐主题归并，未来可补原条目子项。
- **面试时如何解释这个问题**：指出“有参数模板”与“完整游戏流程模板”的差别，解释窄执行桥为何能保留状态所有权。

### P-024｜输入入队后可能丧失对局或连接资格

- **B06-B（2026-11-14，Draft）** B06-B 修正了只复核队列无法停止已采纳方向的问题。FIFO `inputs` 与每玩家持续 `controls` 分开：每步末条有效 MOVE 生效，250 ms 从入队起计，队列通用 TTL 为 1000 ms；DASH 只保留消费次序。步提交先丢弃失效方向和排队输入，再推进；失效在步提交之后发生时，从下一步开始生效。G03 协调的认证事务在 commit 前撤销 Binding，直接 SQL/其他 JVM 不保证即时失效；B06-C 还需校验在途结果的发布。 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

- **阶段与分类**：2026-11-12，B05，设计风险。
- **触发与影响**：旧会话提交合法操作后，在消费前被替换或移除，或房间结束。若只检查入队时的归属，旧移动或冲刺仍可能被纳入新连接所见的状态。
- **处理**：以原始会话对象与对局标识绑定输入，取出后在短 `ConnectionRegistry → RoomManager` 临界区复核再提交本步。以服务端单调时间丢弃过期项，结束时清空积压。已提交的内部步与后续连接变化有先后顺序，禁止用已返回的 `TickResult` 延后执行旧指令。
- **锁边界与代价**：`rooms` 和 `connections` 是共享实例，各房队列/CAS 独立不等于没有跨房竞争。短临界区先维持简单同步，根据后续压力数据决定是否细化；不得在锁内做网络、数据库或完整世界计算。输入提交点之后的连接变化不触发回滚。
- **B05 验证**：预防逻辑在内部 RUNNING 夹具验证。见 [RoomGameLoop][b05-loop]、[RoomGameLoopTest][b05-tests]和[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b05-room-loop)。

<a id="p024-b06-c"></a>
#### B06-C｜在途结果与结束

- **原实现与风险。** B06-B 的 CAS 保护世界和快照复制，到 `tickOnce` 返回即释放。代码复核发现，如果回调单独检查当前 loop 再晚些入队，结束可在其间完成，或者 tick 2 越过暂停的 tick 1。原两段开局入口也可在 RUNNING 时尚未登记 loop。这个风险在内部接线前发现。
- **方案与实现。** 将结果接纳放进房间状态锁，直接比较运行时和递增 tick。用每次开局预留的结束位置保持 FIFO 容量边界。相比在持锁期间执行发送/消费者，拉取式出口把消费工作放在调度外。开局用锁外预登记和同锁激活，避免失去任务所有者的 RUNNING。
- **Before / After。** [B06-B 固定 RoomManager](https://github.com/kun520c/aircraft-war-android/blob/5d3c7444d8846b248d2b6c114680ca9e9f237178/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java) 的 `commitStart/openLoop` 分两次调用。[B06-C 固定 RoomManager](https://github.com/kun520c/aircraft-war-android/blob/dee230a4e29b2f57feb0bb1f5e248f340c906266/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java) 在 `publishMatch` 一次发布，`publishSnapshot/endMatch` 同锁排序。
- **红绿与遗留。** 去除现役身份与 tick 检查后，迟到结果和逆序断言失败。恢复保护后同组通过。在途世界计算、回收、慢消费者、两房隔离与真实 WebSocket 建房测试见 [B06-C 验证记录](B06_C_MATCH_LIFECYCLE_GUIDE.md#验证与证据)。实际出站顺序和 Android 联调由 B06-D/C06 验证。

### P-025｜目标坐标协议与 360° 虚拟摇杆玩法不一致

- **B06-B（2026-11-14）** B06-B 已实现后续算法。MOVE 从成功入队起算控制期限，归一化后服务端固定 240 单位/秒。端上刷新、手感及完整 DASH 顺序仍待联调。 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

- **阶段与分类**：2026-11-14，B05.1，尚未开放战斗接口的需求/协议设计问题，不是线上事故。用户通过源码学习发现，并确认 Android 使用类似《王者荣耀》的任意角度虚拟摇杆。
- **原因与影响**：B05 用逻辑场地坐标校验 MOVE，沿用了旧单机鼠标定位思路。它未表达方向保持、转向和回中，直接套用 `moveHero(x, y)` 会把客户端目标当成位置写入，无法建立服务端按速度/固定步推进的移动契约。
- **B05.1 当时的需求澄清性质**：这是源码学习促成的输入模型重构，不是线上事故；当时 `PlayerInput` 只校验原始分量，死区、归一化、持续方向及实际位移尚未实现。B06-B Draft 后续已实现这些内部能力。
- **B05.1 当时修复范围**：改为有限且各在 `[-1, 1]` 的 `axisX/axisY`，保留任意小数方向、零向量和超单位圆原始向量；MOVE 与 DASH 参数互斥。协议与源码指南同步，M00B 旧坐标输入注明已被取代。未修改单机 Core、DASH、Handler、队列算法、网络接线或 Android UI。
- **验证与状态**：[2e46e85][c-2e46e85]、[PR #19][pr-b05-1]；服务端完整 348 项、Core 403 项通过，详情见[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b05-1-joystick-input)。这是模型、验证与设计约定完成，不是权威移动完成。
- **B05.1 当时的后续边界**：B06 才实现固定基础速度、径向死区与归一化、方向保持和安全停止，并验证同一步转向对轨迹/碰撞和 DASH 的影响。基础速度值、控制超时及刷新策略仍待确认；单位圆、死区和模拟量扩展的取舍见 D-011、V-017。

### P-026｜房间已回收后，旧战斗结果仍在网络链中

- **分类**：开发期设计风险及受控实验，不是线上事故。B06-C 结束立即清除房间与玩家索引；结束时才重查收件人会丢通知，按 playerId 查新连接会把旧局数据送到新连接。快照出队到进入 outbox 之间还存在结束窗口。
- **修复**：开局同锁保留 MatchDelivery，只含原房间/局标识与双方 Binding；内部结束设置可见终止状态。分发及发送准入都复核原 Binding 和终止状态，Ended 入队清旧快照，投递后回收上下文。在途发送可完成但不能越过串行结束通知。
- **验证**：`dequeuedSnapshotCannotEnterOutboxAfterInternalEndEvenBeforeTerminalDispatch` 在终止消息尚未分发前尝试旧快照；`claimedLeaveRechecksOriginalBindingBeforeEnding` 覆盖撤销及同 Session 新 Binding；替换、故障与下一局见网络套件。临时副本退化与最终复测结果见指南。

#### P-016 的 B06-D 补录：异步释放与关闭

旧 `flushPending` 在业务调用线程阻塞、全局 pendingSends 可重复增长。B06-D 去除该通知队列，用每连接单 drain 与有界执行器。源码复核发现如果空 poll 与 finally 释放执行权分离，关闭执行器可落在补提交之前；现改为同锁完成空检查和释放，正常路径不补提交任务。开发中两项旧广播测试因测试辅助函数默认 100 ms 轮询叠加而超时；改为针对发送完成条件的短轮询后原断言通过，未放宽业务安全要求。详见原始首轮日志和复测。

### P-027｜丢弃网络快照不能退回最终成绩

- **分类与发现**：B07 编码前审查的设计缺口。B06-C/D 的 `publishSnapshot` 在队满时直接返回，lastPublishedTick 只代表排队帧；当时没有积分结果，不能把旧阶段说成已发生的成绩丢失事故。
- **风险**：如果 B07 直接用最后排队帧结算，满队列期间的真实击毁分数会遗漏；如果结束线程直接读可变世界，又会与已准入的步竞争。
- **修复**：保留 `settledWorld` 不可变值，先校验并接纳当前步，再决定能否排队；`completeStep` 与 `endMatch` 同锁竞争，结束前只复制已接纳值。终局步先行就一次胜利；退出先行就中止且丢弃整个迟到步。
- **验证**：`saturatedSnapshotQueueRetainsActualBossScoresBeforeRoomCleanup` 在生产伤害规则下击败 Boss，finalTick 大于 lastPublishedTick，Boss 贡献总和等于 180 且结算含 100 分奖励；`naturalBossVictoryAndParticipantLeaveHaveOnlyOneWinner` 控制相反交错。证据见 B07 指南，未虚构旧版红灯或线上事故。

<a id="p028-recovery"></a>
### P-028｜正常轮换不应销毁原局，也不能复活旧授权

- **来源**：B09 开工源码审计发现旧 participants/delivery/Flight 持有 Binding，固定开局 Access deadline 会误伤合法续接；这是工程缺陷与并发风险，不是线上攻击事故。沿用 P-019 的撤销安全基础和 V-004 的恢复验收。
- **处理**：在认证提交前区分轮换与撤销的 pending/offline 围栏，afterCompletion 不恢复旧 Binding；原会话凭据必须重新查库。非阻塞 CAS 确认世界步已接纳后，一次提交成员、输入资格、收件人和三帧基线。
- **实际失败**：恢复围栏误扩展到普通大厅 ROOM_STATE 会丢掉 G03 到期前已准入的响应；每秒扫描也使旧测试“必先收到 ERROR”及“读取状态时调用 resume”假设失效。修复将 Flight 限定恢复者，并以只读房间归属/ready、关闭码及数据库权限继续验证安全，不删除撤销断言。
- **证据**：三次完整 Server 红灯 525/6、527/1、527/1 保留，最终 527 项全绿；真实提交连接异常、pending 时 RESUME 等待与世界推进、自然结果/退出/撤销竞争均有专项。详见 [失败记录](B09_运行中断线恢复与安全续战.md#validation)。
- **未证明**：KILL 提交连接异常不等于完整真实网络分区测试，单 JVM 段锁不覆盖外部 SQL 或其他实例。

<a id="chapter-4"></a>
## 第四章：重要架构决策

决策 ID 使用 D-001 起的稳定编号。历史依据不足的理由标为本次复盘判断；没有性能对比数据时，不使用“性能更高/成本降低”等定量结论。

### D-001｜长期账号替代访客内存身份

- **阶段与状态**：#11 提出设计，#12/#13 实现已合入 main。
- **选择及理由**：playerId只在注册生成，username用于登录且唯一，nickname用于展示可重复，sessionId每次密码登录更新。需求是长期归属，不是让昵称变成身份凭据。
- **优点**：重登录和重建应用上下文仍关联同一玩家；账号与会话寿命分离。
- **代价与备选**：增加密码、数据库、恢复与隐私职责；访客方案仍适合短时匿名试用，但不能自动认领历史。
- **适用边界／何时重评**：成绩持久化尚未落地；不凭当前账号表声称跨设备榜单已经完成。
- **证据**：[原设计第3–5节][old-design]、[历史访客源码][guest-service]、H-003、P-017。

### D-002｜生产持久化采用 MyBatis Mapper XML

- **阶段与状态**：#11明确技术路线，#12将初始JdbcTemplate实现迁移，#13沿用。
- **选择及理由**：SQL从业务Java移至Mapper XML，Repository/事务层保留业务校验和边界，显式resultMap跨越数据库/Java类型。
- **优点**：SQL和行锁语义可直接审查，参数绑定、类型映射与Spring事务都有真实MySQL验证；适合当前学习目标。
- **代价与备选**：比几条JdbcTemplate代码文件更多；需维护XML命名/映射一致性。不是“不用JDBC”，也无MyBatis优于JPA的性能证据。
- **适用边界／何时重评**：当前SQL规模清楚，不引入MyBatis-Plus或泛型DAO；查询规模和维护成本变化时再评估。
- **证据**：[6110961][c-6110961]、[24b847f][c-24b847f]、[A1导航][a1-guide]、[AccountMapper.xml][account-xml]。

### D-003｜不透明 Access/Refresh Token，而非 JWT

- **阶段与状态**：#11有明确方案比较，#13实现。
- **选择及理由**：当前单服务且需要退出/替换/重放撤销，数据库会话直接表达状态；JWT若每次仍查撤销状态，减少查询的收益有限。
- **优点**：凭据无业务载荷，短Access/绝对refresh期限/版本/撤销行为集中可测；无需签名密钥、issuer/audience维护。
- **代价与备选**：每次受保护HTTP和WS握手依赖数据库；JWT可用于多个资源服务本地验签，但同样要解决refresh与撤销。严格轮换丢响应时需重新登录。
- **适用边界／何时重评**：多资源服务或已测得鉴权查询瓶颈时重评；当前并非完整OAuth/OIDC服务。
- **证据**：[原设计第4节][old-design]、[TokenCodec][codec]、[AuthTransactions][transactions]、H-005。

### D-004｜密码用 Argon2id，随机 Token 用 SHA-256

- **阶段与状态**：#11设计，#13实际参数与测试。
- **选择及理由**：密码可被猜测，使用带盐、可配置内存成本的Argon2id；随机token本身有32字节熵，SHA-256用于按哈希查会话并避免存原值，两者职责不同。
- **优点**：相同密码因盐不同得到不同哈希；数据库不保留原始token。DelegatingPasswordEncoder保留算法版本标记。
- **代价与备选**：Argon2消耗资源，因此加入2执行/8等待保护；参数需要部署校准。Token泄漏仍可被持有者使用到失效，哈希存储不能代替TLS。
- **适用边界／何时重评**：当前m=19456KiB、t=2、p=1是实现参数，不能写成通用最优值；没有完成WSS/生产认证验收。
- **证据**：[SecurityConfiguration.passwordEncoder][security]、[TokenCodec.hash][codec]、[密码HTTP测试][auth-http]、H-004/H-011。

### D-005｜Flyway版本化结构与真实 MySQL验证

- **阶段与状态**：B02-A1起，V2在A2/A3新增。
- **选择及理由**：通过版本脚本与历史记录管理表结构；已定稿V1保持不变，认证扩展新增V2，不在应用启动任意重建结构。
- **优点**：迁移顺序和checksum可追踪，同库重建上下文可验证不重复迁移；真实约束/时区语义不被替代数据库掩盖。
- **代价与备选**：维护升级路径、权限与失败策略；增加Docker/Testcontainers开发依赖。测试环境DDL权限不是生产方案验收。
- **适用边界／何时重评**：未来修改已发布结构应新增迁移；大表DDL、备份恢复、崩溃一致性与生产账号权限须单独验证。
- **证据**：[V1][v1]、[V2][v2]、[AccountMigrationTest][migration-test]、[A1导航][a1-guide]。

### D-006｜单实例大厅先用内存 Map 与 synchronized

- **阶段与状态**：B03-A 已随 G03-S2 合入 main。
- **选择及理由**：rooms/playerRooms共用RoomManager监视器，当前连接/业务/入队由Handler外层connections锁串行组织，锁方向为connections→RoomManager。
- **优点**：无需外部房间存储，状态和两个索引的不变量直接可见；并发测试易定位。
- **代价与备选**：所有房间共享临界区，扫描过期成员也有成本；重启丢房间，无法多实例共享。更细锁需解决跨房玩家唯一归属。
- **适用边界／何时重评**：只适合当前WAITING单实例；未测房间总量/连接总量，不把synchronized说成高并发架构。
- **证据**：[RoomManager][rooms]、[B03-A指南第4节][room-guide]、H-008、P-014。

**2026-11-12 B04 锁边界补充：** 状态提交与成员变更统一使用 RoomManager Monitor，去除 GameRoom 冗余同步；生命周期方法检查所属锁，不获取新锁。保留短临界区，耗时初始化、资源回收和网络发送在锁外，详见 P-014。

### D-007｜选择 Spring 原生 WebSocket 而非 STOMP

- **阶段与状态**：B02.2-A已实现，B03-A复用。
- **选择及理由**：保留既有七字段自定义JSON协议，用TextWebSocketHandler与HTTP Security principal直接衔接。当前没有broker目的地、订阅模型或SockJS需求。
- **优点**：类和调用链较少，便于检查身份、seq、roomId和关闭语义。
- **代价与备选**：业务需自己维护JSON契约、广播、连接与队列；STOMP可提供消息路由/订阅框架。没有做两框架吞吐或延迟比较。
- **适用边界／何时重评**：“当前不需要broker”是基于代码和协议的复盘判断，未发现独立STOMP选型会议记录；需求增加时重评。
- **证据**：[WebSocketConfig][ws-config]、[Handler][handler]、[协议][protocol]、[PR #14][pr14]。

### D-008｜暂不引入外部 MQ、Redis、微服务和分布式锁

- **阶段与状态**：现有依赖与实现未使用；边界明确。
- **选择及理由**：MySQL 事务负责账号一致性，单实例两人房间由当前进程管理。出站消息通过 Java JUC 内存队列排队，最终仍需本机 `WebSocketSession` 发送。RabbitMQ 或 RocketMQ 会增加部署、消息一致性、消费及调试工作，实时消息多一跳也未必缩短延迟。目前没有数据支持引入外部 Broker。
- **优点**：部署和一致性链短，便于课程阶段学习与端到端调试。
- **代价与备选**：限流不共享、房间不持久、无法跨实例路由；未来分布式需求不能只靠现有Java锁。
- **适用边界／何时重评**：出现真实业务需求、测得性能瓶颈或明确多实例扩展目标后，再评估 Redis、外部 MQ、微服务或分布式锁。
- **证据**：[原账号设计第4节][old-design]、[RoomManager][rooms]、[Handler 内存队列][handler-outbound]、[架构][architecture]。外部 MQ 与微服务的比较属于复盘判断。

### D-009｜未来联机采用服务端权威战场

- **阶段与状态**：完整服务端权威联网战场仍是架构目标／协议提案。B06-A 双玩家世界模型已合入 main，B06-B 与 B06-C 分支覆盖内部移动、原子开局、调度和即时终止。战斗网络待 B06-D。
- **选择及理由**：计划由服务端按固定逻辑步采纳玩家操作、计算伤害和结算，再广播快照；避免两个客户端各自宣判共享Boss结果。
- **优点**：统一战斗事实和归属，客户端只表达意图，有利于一致结算。
- **代价与备选**：增加服务端计算/网络延迟、输入验证、快照插值、断线恢复和容量责任；需多人Core而不只是多个单机世界。
- **适用边界／何时重评**：除单机 Core 与 WAITING 大厅外，B04/B05 和 B06-A 的内部基础已合入；B06-B 仅在 Draft。权威不代表绝对防作弊；个人伤害/胜利/友伤/成绩规则仍须评审实现。
- **证据**：[ARCHITECTURE房间所有权][architecture]、[PROTOCOL战场/结算提案][protocol]、[WORK_SPLIT B05–B10][work-split]。标记NOT_FOR_RESUME作为已完成成果。

**2026-11-12 B04 决策补充：** 先实现小枚举和内部规则，保持 START_GAME 未实现。没有初始化成功的真实双人战场时，不生成 GAME_STARTED、对局标识、tick 或结算；模型测试使用的标识仅是夹具。后续接线必须重新审查初始化失败清理、重复请求及连接替换，不能把模型的两线程单赢家当作端到端开局证明。

### D-010｜优先可读性和局部重构，使用证据保护规则

- **阶段与状态**：M09–M12，后端学习导航持续沿用。
- **选择及理由**：保留课程模式和能解释的普通控制流；明确所有权/事务边界，删除实际重复状态，避免仅因类长就拆出多套状态。
- **后端实现约束**：优先使用直接的 `if/else`、`for`、`Map`、`synchronized`、清晰的局部变量和必要的 JUC API。复杂 Stream、嵌套 Lambda、泛型抽象或设计模式需要有实际问题支撑。身份认证、事务、并发保护、输入校验、明确的异常处理和必要的自动化测试仍是验收要求。
- **优点**：便于本人源码学习、同伴评审和面试解释；M12删除bossActive、统一快照复制后可用差分回放验证正常行为。
- **代价与备选**：CoreWorld仍较大，有白盒测试耦合；可读性不是拒绝模块化的理由。后续职责确实增长时应重新划分。
- **适用边界／何时重评**：每次重构须区分规则修复与行为保持；复盘理由不冒充本人独立提出，学习完成前维持NEEDS_LEARNING。
- **证据**：[M09][m09]、[M12 C节][m12]、[54464b0][c-54464b0]及[A2/A3源码导航][auth-guide]。

### D-011｜每房间有界 FIFO，按时间门控单步消费

- **B06-B（2026-11-14）** B06-B 选择末条有效 MOVE 决定一次普通位移，保留 FIFO 审计与离散动作顺序。通用排队 TTL 1000 ms 和 MOVE 控制时限 250 ms 独立，积压输入到期不能重新激活方向。 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

- **阶段与选择**：B05 内部实现。沿用单机规则的 40 ms 逻辑单位，按队列顺序处理每步最多 32 项，晚到只推进一步。房间停用后拒绝新输入并清理内存；生产调度随 B06 的真实世界接入。
- **理由与代价**：固定步将逻辑推进和消息到达解耦，容量与检查预算让积压有上限。拒绝最新输入便于解释 FIFO 和离散动作语义，但移动洪峰下延迟会增长，最新意图可能被拒绝。固定窗口不平滑突发流量，当前没有按玩家划分队列槽位，也没有跨进程共享。
- **B05.1 方向模型决策（2026-11-14）**：采用二维连续 `axisX/axisY`，不用四/八方向枚举或目标坐标。输入分量校验与世界移动计算分离；构造器原样保留数据，方向更新不是必达路径点。客户端不能决定权威位置或最大速度，旧单机鼠标控制保持不变。
- **B06 首版速度与单位圆约定**：先用 `r = hypot(axisX, axisY)` 判断径向死区 `r <= 0.1` 并置零，超过死区后统一归一化为单位方向，包括 `(1, 1)`。首版按服务端固定基础速度推进；这样任意角度等速且轻微中心抖动不会触发移动。死区值来自 B05.1 阶段的设计约定，尚无设备手感验证；速度数值待 B06 确认。保留原始幅度供未来评审模拟量速度，本次不添加速度模式或复杂曲线。
- **方向生命周期与顺序约定**：B06 按玩家和有效会话保持当前方向，在后续 40 ms 步中生效；回中、断线、连接失效、控制超时需安全停止。队列 1 秒 TTL 只管尚未消费的消息，不是已采纳方向的有效期。B05.1 不合并输入；B06 评估最新方向策略前，必须分析同一步转向、碰撞和 DASH 的先后并测试，不能把连续输入视为路径点或任意删除转向，也不能覆盖离散动作。边界、冻结、减速和冲刺仍约束实际位移。
- **同步方案边界**：保留 `connections → RoomManager` 的共享短临界区，先不细化锁。CAS 只保护同房执行，不消除跨房 Monitor 竞争。固定窗口允许边界突发，FIFO 没有完全公平的玩家槽位隔离，拒绝最新输入可能丢掉转向或回中。不能宣称绝不丢操作或稳定 25 TPS。
- **重评条件与证据**：B06/B11 按实际步耗时、输入与广播节奏和持续压力决定是否调参，评审 MOVE 合并或配额隔离。见 [RoomGameLoop][b05-loop]、[B05 学习指南](B05_ROOM_LOOP_GUIDE.md)、H-012、V-017。

### D-012｜多人世界组合实体，保留单机世界接口

- **B06-B（2026-11-14）** B06-B 在 SharedWorld 私有玩家关联上维护精确权威中心。单机 EntityView 的整数语义保留，共享视图提供精确坐标。 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

- **选择及理由**：B06-A 采用新增 `SharedWorld`，不直接扩展唯一 hero 的 `CoreWorld` 或改变 `WorldView` 的单英雄含义。`AbstractDifficultyRules` 绑定旧世界、安装并推进完整规则，不能直接当多人参数对象，也不创建临时单机代理。
- **最小范围与代价**：新类型在纯 Java game-core，仍 `--release 11`；复用已有英雄、尺寸、实体视图，不引入 record 或服务器依赖。显式初始 HP 参数避免本阶段复制难度表；后续确有需要再提取无状态规则能力，当前并未安装完整难度系统。
- **并发约定**：世界访问由外部串行安排；以后修改及复制都在同房执行权内、共享锁外。不可变快照只保证复制后的安全传递。状态所有权不等于完成原子开局、候选回收或运行中清理。
- **证据与重评**：[f60cc68](https://github.com/kun520c/aircraft-war-android/commit/f60cc689fb9d5d87b3914722b9a570e0988806bf) 的 `SharedWorld.create/snapshot` 和 `SharedWorldTest`；详见 [B06-A 源码取舍](B06_A_SHARED_WORLD_GUIDE.md)。代价、22 项领域验证和未验证范围沿用 H-014；B06-B/C/D 与 B07 接线时再复评，不扩大本次范围。

<a id="d013-auth-order"></a>
### D-013｜单实例玩家分段锁覆盖认证提交与房间授权准入

**B06-C** 保留真实事务提交/回滚和清理都在原段锁内的 G03 约定。比较过分别读授权后使用 Binding 复核的方式，选用双方共同持锁，按实际段号排序并去重。候选凭据来自服务端登记，两次查询结束后才取得共享 Monitor。受控测试覆盖任一方先实际提交、开局先发布、普通 Refresh 旧哈希、第二次读取失败和失效回调前后回滚。见 [B06-C 授权与证据](B06_C_MATCH_LIFECYCLE_GUIDE.md)。

- **B06-B（2026-11-14，Draft）** B06-B 用短 Registry 临界区取得提交前失效顺序，沿用同玩家事务边界。可能提交失败时保守失效并要求重新握手，受保护 WAITING 命令仍按持久化状态复核；40 ms 内部循环只查内存 Binding/截止时间，不是对外部数据库变更或多实例的即时保证。 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

- **状态**：2026-11-14 已在生产修复提交 `73bcf0443acfa6cc5da44cc876e1aa22d7fdb946` 实现并验证，G03-S2 审查、到期准入补强及 #22 → #15 → main 集成已完成；编号避开已有 D-011/D-012。
- **决策**：256 段公平 ReentrantLock，认证变更在锁内用 TransactionTemplate 提交/回滚；低频命令在同锁内按 Access 哈希查库，再在 registry→room Monitor 中准入/修改；拒绝 ambient transaction 和嵌套玩家边界。
- **理由**：与当前单 JVM 内存大厅匹配，避免代理事务在方法体解锁后才 commit；避免在全局 Monitor 查库；避免内存改动受之后的外层 DB 提交成败支配。
- **代价和被否决方案**：同段玩家额外等待、每条低频命令一次联查；不采用动态锁 Map、单纯 AOP 前置检查、异步关闭替代授权或 DB 事务包内存修改。完整比较、调用链和源码见 [P-019](#p019-g03-s1)。
- **保证范围**：仅协调当前进程的受支持入口；外部直接 SQL、多实例、成功查询后的外部故障、空闲通知与未来输入消费不作同等保证。后续扩展必须重审，不可把本锁当分布式事务。

### D-014｜单一事件消费者与统一有界串行发送

选择 Spring 管理的一条逻辑消费线程和简单有界发送线程池。内部 FIFO=256、每连接 outbox=256、8 个发送工作线程、待执行任务≤128、保留发送状态连接≤128、投递上下文≤256。每连接最多一个 drain，所有下行共用 seq；快照允许丢失，关键消息失败时关闭。没有引入 MQ 或另一路战斗发送器。

先完成请求认领再退出锁，是为了保持 G03 拒绝优先级和原 seq，同时满足 B06-C 锁外应用服务入口；最终提交仍以双人授权/原 Binding 再验，不能把“锁外执行”理解成“锁外无保护修改”。停机先终止比赛和调度、排空结果消费者，限时等待发送，再关闭连接和发送器。Tomcat 写超时不等于 B09 静默黑洞探测，128/8 是容量配置，不是压测吞吐结论。

### D-015｜复用实体数值，在共享世界内裁定协作与结果

旧 CoreWorld 拥有单英雄模板；选择组合现有实体、工厂、策略和只读难度参数，新增三类小型值/适配对象。拒绝两个世界拼接与复制整个单机流程，保留一个 SharedWorld、一个房间 CAS 和原生命周期。

DASH 用私有 double 状态保留 6 步/25 单位、短无敌和 125 步冷却，取消旧整数原点回跳；这是明确的多人规则适配，不改动单机。得分按最后有效伤害，Boss 贡献按实际 HP。排名资格和数据库成功分开。代价是暂缓多人道具/成长/全敌机种类，需 C05 和真机规则评审。源码及验证见 [B07](B07_SHARED_COOP_BATTLE_GUIDE.md)，个人 NEEDS_LEARNING。

<a id="d016-recovery"></a>
### D-016｜HTTP 轮换后新连接显式恢复，复用原队列和生命周期

选择既有 HTTP Refresh + 新 WS + RESUME，不新增 WS REAUTH 或凭据热替换。代价是多一次握手与短暂不可控窗口；收益是继续复用严格数据库认证与原会话边界，旧授权能够立即失效。Member 加最少状态，原 CAS 非阻塞取得恢复边界，忙则 SERVER_BUSY；避免持共享锁等待游戏步。

恢复快照使用 settledWorld，普通快照仍可丢帧；恢复基线在紧随的自然结果前保留。结果用既有 MatchResult 的 512 条短时缓存，按原会话隔离，不新建持久化表。B10 在循环外设计可靠幂等落库，不能依赖此缓存。完整取舍和六个入口见 [B09 指南](B09_运行中断线恢复与安全续战.md#source-entry)。

**R1 的源码取舍（2026-11-19）。** 原来的 `Control` 同时引用方向、入队时刻和网络 Binding。丢弃旧连接时顺带丢掉了已经生效的方向。现在新输入仍按原 Binding 和 1 秒队列 TTL 复核，采纳后只把方向写入 `PlayerAircraft.moveDirection`。例如，向右已生效时排入向上，若先断线，下一步仍向右。若 DASH 已经开始，先走完它锁定的方向再恢复普通移动。详见 [R1 输入与方向归属](../ARCHITECTURE.md#r1-movement)。

<a id="chapter-5"></a>
## 第五章：简历素材草稿

以下是待本人学习验收的草稿，不是自动授权的“独立完成”陈述。建议项目总述保留：**“两人课程项目；负责 Java 后端，在 Codex 辅助下参与设计、实现和验证，并持续进行源码学习与独立复现。”** 当前开发成果须注明阶段和Draft状态；不要把项目目标标题当成功能清单。

### R-001｜稳定身份、MyBatis 与 MySQL 事务（H-003）

1. **一句话简历表述**：在 Codex 辅助下负责账号持久化，使用 MyBatis Mapper XML、MySQL 唯一约束与 Spring 事务实现稳定玩家身份，并通过真实数据库测试验证并发重名冲突、回滚和时间映射。
2. **详细项目介绍表述**：项目早期访客会话无法承接跨登录身份，因此把永久playerId与登录sessionId分离。username规范化后由唯一键裁决竞争，nickname允许重复；使用Flyway管理版本，显式处理UUID、UTC微秒和nullable字段。当前已实现账号和认证，成绩/榜单仍未实现。
3. **面试官可能追问**：为什么先查再插不够？MyBatis如何加入Spring事务？DATETIME为什么需要UTC约定？应用重启测试和数据库重启测试有何区别？
4. **我需要真正掌握的源码和原理**：[AccountRepository][account] → [Mapper XML][account-xml] → [V1/V2][v1]；AccountRepositoryTest中的并发、回滚、事务可见性与UTC测试；正式注册另走AuthTransactions.register。
5. **还缺少哪些证据才能正式写入简历**：本人独立编写Mapper/并发测试和讲解记录；确认描述限定开发分支。如果声称数据库重启持久化、生产权限或榜单能力，须先补相应实现与实测，当前不能写。

### R-002｜Spring Security 认证闭环（H-004）

1. **一句话简历表述**：在 Codex 辅助下接入 Spring Security，完成注册、密码登录、Bearer身份查询、刷新和退出，使用 Argon2id 保存密码哈希，并统一处理安全链与业务层错误。
2. **详细项目介绍表述**：密码验证经AuthenticationManager和Provider，随后在事务内复核账号状态；Bearer请求由过滤器构建不含秘密的principal。服务不从客户端playerId认领身份，禁用Cookie/Query等认证回退，WebSocket握手复用同一安全链。
3. **面试官可能追问**：STATELESS为什么还有auth_session表？Filter异常为什么不能只靠ControllerAdvice？401和403有何区别？Argon2id与SHA-256各自保护什么？
4. **我需要真正掌握的源码和原理**：[SecurityConfiguration][security]、[PasswordLoginProvider][provider]、[OpaqueTokenAuthenticationFilter][filter]、[AuthErrors][errors]及完整HTTP拒绝测试。
5. **还缺少哪些证据才能正式写入简历**：本人从请求到principal独立跟踪与复现；Android凭据保存/刷新协调、TLS和生产安全验收尚缺，不能宣称已经完成线上账号安全体系。

### R-003｜刷新、撤销和并发事务（H-005）

1. **一句话简历表述**：在 Codex 辅助下实现数据库会话与 Access/Refresh 轮换，通过统一行锁顺序和锁后当前读控制登录、刷新、退出竞争，并验证重放撤销在返回401前已提交。
2. **详细项目介绍表述**：用单账号单会话、版本字段和已消费refresh历史表达生命周期。消费旧凭据、写新凭据及access轮换在一个事务；重放返回拒绝结果，提交后才转HTTP401。严格策略下并发重复refresh最终撤销整个会话，客户端需single-flight；响应丢失需重新密码登录。
3. **面试官可能追问**：加锁为什么还要FOR UPDATE当前读？在事务内抛异常会怎样？一次200为什么仍可能拿到已失效token？旧logout为什么不能撤销新登录？503能否证明事务未提交？
4. **我需要真正掌握的源码和原理**：[AuthTransactions][transactions]、[AuthService.refresh][service]、[AuthMapper.xml][auth-xml]；[并发/故障测试][auth-tx]、[提交失败测试][auth-commit]和P-010～P-012。
5. **还缺少哪些证据才能正式写入简历**：本人独立重放两事务交错并解释最终数据库状态；补并发新登录/旧logout专项测试。提交结果未知和在线WS撤销仍有边界，不得写成“任何并发/断网都绝对安全”。

### R-004｜可信 WebSocket 身份与连接生命周期（H-007）

1. **一句话简历表述**：在 Codex 辅助下实现原生 WebSocket 握手鉴权、单玩家连接替换和严格消息序号校验，通过条件删除防范迟到旧回调误删新连接，并以真实双客户端验证基础通信。
2. **详细项目介绍表述**：握手从Access Token建立身份，消息中的playerId不作为身份输入。新连接替换映射后再关闭旧连接，旧回调只能清自己的session；应用JSON PING/PONG、ERROR与ROOM_STATE有独立下行序号，不能直接复用请求seq。
3. **面试官可能追问**：ConcurrentHashMap的线程安全能保证哪些操作？remove(key,value)为何比get后remove安全？从Map删除是否等于断开网络？Token过期/退出对已连WS有什么影响？
4. **我需要真正掌握的源码和原理**：[ConnectionRegistry][registry]、[Handler][handler]、[Security配置][security]及[真实WS测试][ws-test]；P-013。
5. **还缺少哪些证据才能正式写入简历**：本人独立解释并复现旧回调；“两个客户端”是 JDK 测试客户端，不是 Android 双真机。G03 的 WAITING 授权和 B09 的心跳/失效扫描已具后端证据，Android、WSS、生产容量仍未验收。

### R-005｜双人大厅并发不变量与成员恢复（H-008，辅以H-009/H-010）

1. **一句话简历表述**：在 Codex 辅助下实现双人 WAITING 大厅，以同步临界区维护房间与玩家双索引，通过有序快照和业务锁外发送同步状态，并在本地测试验证30秒成员恢复。
2. **详细项目介绍表述**：同一玩家不能占多个房间，两人竞争最后位置只有一名赢家。成员身份独立于连接，断线暂留位置并取消准备，新连接显式RESUME；房主离开关闭房间，普通成员离开重置房主准备。广播使用每连接有界FIFO和单发送者，双方准备后仍不启动战斗。
3. **面试官可能追问**：两个 Map 为什么要一把业务锁？恢复窗口何时开始？锁外发送如何保序？通知已经出队但 CAS 失败时，谁继续处理消息？队满能否中断正在阻塞的发送？
4. **我需要真正掌握的源码和原理**：[RoomManager][rooms]、[GameRoom][room-model]、[Handler.broadcast/flush][handler]、[RoomManagerTest][room-test]与[RoomBroadcastTest][broadcast-test]；P-014～P-016。
5. **还缺少哪些证据才能正式写入简历**：本人独立复现索引竞争，补同玩家cross-room join专项、Android断网/恢复和真实慢接收测试；若写“完整重连/高并发/共享Boss”，必须先完成对应功能和实测，当前草稿不支持这些表述。

### R-006｜受控授权与双玩家权威移动（H-012～H-015）

1. **候选表述**：在 Codex 辅助下参与单 JVM WebSocket 授权修复的方案讨论与学习，并完成双玩家内部权威移动源码的分项问答；实现与自动化测试主要由 Codex 完成。B06-B 仍为 Draft。
2. **可追溯内容**：G03 用分段锁和 `TransactionTemplate` 约束认证提交与 WAITING 准入；B06-B 在同一 CAS 执行权内使用 FIFO 与持续控制、40 ms 固定步和不可变快照。分别见 [P-019](#p019-g03-s1)、[B06-B 指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。
3. **待验收**：G03 综合口述经反馈修正；B06-B 最终完整项目口述未进行。独立实现、调试和修改均未验证；不得宣称独立完成或已交付生产联机。

**面试优先五题**：P-008（真实chunked阻塞）、P-010（撤销为什么要先提交后报错）、P-011（并发refresh与当前读）、P-013（旧回调与条件删除）、P-014（双索引与抢位）。之后准备P-016（业务锁与发送顺序）及P-001/P-002（Core公开API缺陷）。讲解时先说背景与触发条件，再给不变量、方案、验证，最后主动说明边界。

### R-007｜战斗网络与有界发送（H-016，待个人验收）

候选表述：在 Codex 辅助下完成项目的真实双客户端战斗网络接入，按原 Binding 隔离旧对局投递，使用有界串行 outbox 处理慢连接和最小终止；生产代码及测试主要由 Codex 实施。此素材限定 B06-D 原交付范围；协作 Boss 与完整冲刺后来由 B07 实现，Android 双机和生产高并发仍不能宣称已验收。正式使用前，需独立解释请求认领/双人授权、出队后结束、发送权释放和停止顺序，并复现指南四个学习入口。

### R-008｜真实协作战斗与一次权威结算（H-014/H-017）

- **候选表述**：在 Codex 辅助下复用 Java 核心构建单 JVM 双人共享战场，服务端统一射击、碰撞、Boss 伤害归属和结果；通过真实双 WebSocket 与门闩测试验证一致结果、退出竞争和结束清理。
- **可解释要点**：一个世界与局内 ID、最后一击、CAS/Monitor 职责、已接纳快照与结果资格、DASH 精度。
- **不能宣称**：本人独立完成、Android 双机已验收、分布式架构、生产吞吐、数据库战绩或已经上榜。独立复现、修改和口述之前保持 NEEDS_LEARNING。

<a id="chapter-6"></a>
## 第六章：待补充与待验证事项

### 6.1 功能验收与后续范围（按最新证据维护）

- [x] **V-001 心跳超时（B09 后端完成）**：heartbeatTimeoutMs=30000；真实 WS 保持 TCP 打开、停止合法上行后，由真实定时扫描检测并进入离线窗口。确定性时钟验证精确截止及非法 JSON/seq/payload 不续命；Android 休眠/切网和提示仍归 V-007，真实网络分区见 V-009。
- [ ] **V-002 在线授权撤销与房间提交一致性（部分完成）**：G03-S1/S2 的原 WAITING 门禁和阶段结果保留；B06-B/C/D、B07、B09 已验收当前 JVM 高频输入、方向停止、轮换续战、提交失败及空闲失效扫描。B09 beforeCommit 围住旧 Binding，RESUME 等真实事务结束后重新查库；Logout/新登录/重放/禁用不能恢复原局。外部 SQL、多 JVM、真实提交确认分区及 Android 仍待验收，整项不关闭。
- [ ] **V-003 双人权威战场与 Boss 战**：B06-A 的双玩家世界已合并，B06-B 的内部双人移动仍在 Draft；B06-C 已完成实际内部开局、共享调度、取消与最小清理，B06-D 分支已接真实网络输入、快照和非排名终止下发。B07 分支已接真实共享敌机/子弹/Boss、伤害归属和单次结果，真实 Java 双客户端通过；B09 后端恢复已完成；Android/C07 双机和协议/规则评审仍未完成。单机 CoreWorld 仍保留单英雄语义，不混同 SharedWorld。
- [x] **V-004 RUNNING 恢复（B09、R1）**　离线清除旧队列，保留已生效的普通方向。停止新射击，保留原子弹与伤害。原会话恢复 ROOM_STATE → GAME_STARTED → settledWorld 全量基线；自然结果短时有界领取，超期 RECONNECT_TIMEOUT。真实 HTTP Refresh/心跳 Boss 胜利、旧 Token 拒绝、事务和发送竞态通过；Android 维度仍在 V-007。
- [ ] **V-005 成绩与排行榜**：建表、事务写入、幂等键冲突、SOLO/COOP来源与排名资格、个人历史/离线补传全部单独验收；稳定账号只是前置。
- [ ] **V-006 账号维护功能**：过期会话/refresh历史清理、密码修改/找回等尚无完整实现；清理须兼顾在线生命周期。

<a id="v002-g03"></a>
#### V-002｜G03 专项验收矩阵（保留原证据，补充 B09 边界）

原 G03 的 14 项“全部未验证”矩阵保留在 [修复前文档提交](https://github.com/kun520c/aircraft-war-android/blob/8db6ac038b67b2643735129c50e5b166fe509317/docs/server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#v002-g03)。当前逐方法红绿对应见 [P-019 S1 矩阵](#p019-g03-s1) 和 [S2 到期证据](#p019-g03-s2)，不把原基线通过当成专项证明。以下勾选仅限所述范围，整项 V-002 不关闭。

- [x] **有效授权、玩家隔离与恢复**：原 272 项全部保留，S1 的退出/替换用例核对另一玩家及恢复快照。
- [x] **Access 到期**：精确到期、等玩家锁、等 registry、查库后与 cleanup 中跨期均拒绝；最终准入前有效的调用允许跨期完成，下一条再拒绝。
- [x] **Refresh 轮换**：即使 sessionId/authVersion/expiry 不变，旧 Access 哈希也拒绝；新凭据重新握手。
- [x] **正常退出**：`logoutRejectsOldReadyAndPreservesWaitingRecovery` 拒绝旧 READY、清 ready、保留 WAITING 恢复。
- [x] **新登录**：`newLoginRejectsOldCreateWithoutNewWebSocket` 在尚未建立新 WS 时已经拒绝旧 CREATE。
- [x] **Refresh 重放**：`refreshReplayRevokesConnectionUsingWinningAccess` 拒绝使用刷新赢家 Access 的连接。
- [x] **账号禁用（限定入口）**：协调的 `disablePlayer` 提交并发通过；直接 SQL 已提交状态由下一次查询识别，不保证与应用命令线性化。
- [ ] **数据库故障完整边界**：自有测试 MySQL 停止后查询失败拒绝、确定提交失败回滚已验证；B09 另测 fence 前/后回滚及 KILL 提交连接异常后重新查库恢复；查询成功后的外部故障、真实提交确认分区仍无全局原子性保证。
- [x] **新旧登记竞争**：延迟旧握手不能覆盖有效新连接，cleanup 跨期登记亦拒绝。
- [x] **授权通过后交错 Logout**：`logoutCannotCommitBetweenAcceptedAuthorizationAndRoomMutation` 证明同玩家操作先完成，随后才提交撤销事务。
- [x] **认证事务实际提交**：`roomCommandWaitsForActualLogoutCommitThenRejects` 和 `roomCommandWaitsForEveryAuthMutationCommit` 在提交门禁处受控阻塞；原有真实 SQL 行锁/事务测试保留。
- [x] **迟到旧回调**：`replacementAndLateCallbacksStillPreserveResumedRoom` 保留条件删除/新身份；失败连接离线不依赖物理关闭完成。
- [ ] **排队输入与已采纳方向**：B06-B 已测内部提交/消费与已采纳方向失效停止。B06-C 已验证双方开局准入和内部结果顺序。B06-D 已接高频网络输入并验证限定内存资格；外部 SQL 或其他实例的限时复核继续开放。40 ms 循环只读内存授权。
- [ ] **完整跨端验收**：HTTP/MySQL/WebSocket 及 #16～#20 服务端回归均通过，协议/Android 文档已同步；Android 真机、WSS、负载、多实例仍未执行。

### 6.2 已实现但验证不足

- [ ] **V-007 Android双设备联调与协议评审**：后端JDK双客户端通过不等于Android成功；核实组员协议审核、single-flight、凭据存储、主线程/后台切换和房间状态应用顺序。
- [ ] **V-008 WSS/部署环境**：证书、反向代理、真实远端IP、校园NAT/网络切换、生产数据库TLS与最小权限；未部署，不声称公网可用。
- [ ] **V-009 容量与慢连接（部分完成）**：B06-D 已去除无界 pendingSends，配置并测试 8 个发送线程、128 个待执行任务和128条发送状态上限，Mock 阻塞验证健康连接隔离、关键消息队满关闭和停机。Tomcat 阻塞写超时 2000 ms。B09 已测真实 TCP 连接的应用层静默检测，真实慢 socket/丢包分区、部署负载、内存与吞吐仍需实测，配置上限不能冒充性能收益（H-010/H-016）。
- [ ] **V-010 精确并发场景**：同playerId并发join两个不同房间、并发新登录与旧logout要补专项。当前已有同玩家并发create、延迟旧logout、新登录/旧refresh。B06-D 已用同锁空检查/释放消除正常补提交窗口，门闩测试覆盖在途发送期间入队、结束/替换；长期持续竞争和真实网络负载仍需验证。
- [ ] **V-011 Core平台与容量**：API26真机、D8/R8、JVM/ART轨迹、极端位移/tick/event容量和实机平衡；Java11运行时本身亦未实跑。参照P-020。
- [ ] **V-012 数据库故障边界**：同库重建Spring上下文已测，不是数据库进程重启/崩溃恢复；提交确认不明、网络分区及生产权限还需针对性验证。
- [ ] **V-017 权威摇杆、战斗调度与输入容量（部分完成）**：B06-B 内部通过两人独立移动、径向死区与对角等速、完整矩形钳制、小数/历史快照、截止/回中、FIFO 末条 MOVE、旧连接/授权失效、同一 CAS 下快照和停止前后的并发用例。B06-C 已验证原子开局、调度停止与内部发布顺序。B06-D 真实战斗网络和受控反压已验证，B09 已通过战斗重连，真实压力待 B11；B07 已完成多人碰撞、完整 DASH 和 Boss；多人道具/冻结/减速仍暂缓。Android 真机待 C06/C07。[B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)。

### 6.3 证据与学习待补

- [ ] **V-013 历史服务端红灯制品**：P-007（SQL正则）、P-008（chunk阻塞）、P-009（访客Instant）和P-018（构建/故障测试）有明确历史报告及最终代码，但修复前独立日志/版本未全部找到。若补到，更新原ID；找不到则保持“报告记载”，不编造独立fix SHA。
- [ ] **V-014 原始证据可长期访问**：D01 已将 G03、B06-B 的历史测试日志/XML 和本轮回归证据复制到本机课程目录并生成 SHA-256 清单，详见 [D01 收据](DOCUMENTATION_ALIGNMENT_20261115.md#测试与证据)。原 Core 归档仍在仓库外；这些本地文件不等于可供协作者访问的长期 CI 制品。未来按授权保存去敏、可关联提交的证据，不上传凭据。
- [ ] **V-015 规则与旧文档状态**：普通英雄固定20与Lab1部分表述仍需课程人工确认；M10火力先到期、M11正式射击公式已批准，不能沿用Astra早期未批准结论。Astra的完整模板/HUD缺口已由M09的55c43f3/4e20381处理，不再列为未完成。README/ARCHITECTURE/WORK_SPLIT 的过时阶段文字已在本日路线图建设时同步；课程规则确认仍待完成。
- [ ] **V-016 本人掌握程度（2026-11-16）**：B05 主要生产方法第一轮讲解和部分场景口头复核完成。G03 已通过分项问答，综合口述曾获反馈并修正；B06-B 已通过向量、固定步、FIFO/持续方向、CAS/finally、快照、double/Clamp、超时和 Binding 等分项问答，完整口述待记录。B06-C 已提供[四步源码学习导航](B06_C_MATCH_LIFECYCLE_GUIDE.md#源码学习顺序)，尚待按顺序逐项学习和复现。B06-D 新增[四个学习入口](B06_D_BATTLE_NETWORK_GUIDE.md#四个源码学习入口)，同样未验收。B07 新增[四个主要方法](B07_SHARED_COOP_BATTLE_GUIDE.md#idea-中优先读的四个方法)，B09 新增[六个源码入口](B09_运行中断线恢复与安全续战.md#source-entry)，生产代码和测试主要由 Codex 完成，独立阅读、编码、调试与修改仍待验收。对 H-004/H-005/H-007/H-008/H-011/H-012/H-013/H-014 完成“读源码→不用生成代码重写最小例子→解释反例→保留验证”的学习记录。未核实前保留 NEEDS_LEARNING。READY 也不是独立贡献证明。

<a id="b09-security-recovery"></a>
### B09 历史验收：正常 Refresh 安全续战（沿用 P-019 / V-004）

原 B07 的“Refresh 使旧 Binding 失效并中止整局”已由 B09 修复。旧授权仍失效，但正常轮换可由原会话的新 Access、新 WS 和显式 RESUME 接管同一世界；绝对会话期限、真正撤销和恢复截止仍硬拒绝。H-018/P-028/D-016 记录本轮成果、实际失败和取舍。

[Draft #29](https://github.com/kun520c/aircraft-war-android/pull/29)，代码验收 `966e9669636a4a9310af16bc1751aa27482dda62`，Core 464 / Server 527、失败/错误/跳过全 0。真实 HTTP/MySQL/双 WS 恢复后双方击败 Boss；真实撤销、新登录、重放赢家和禁用均不可绕过。完整证据、原始失败日志位置和个人学习入口见 [B09 单一正式指南](B09_运行中断线恢复与安全续战.md)。Android/生产/跨 JVM 的未验收项不随本轮关闭；B08 OPTIONAL 暂缓，B10 PLANNED。

<a id="chapter-7"></a>
## 第七章：长期更新日志

> 以下按阶段时点保留；早期“下一步 B05/B06/B09”和原测试数字不覆盖页首与第六章的当前结论。

### 2026-11-20｜R5 代码收口与独立验收

P-029 记录 v2 切换后仍保留的大厅内部字段，以及 WebSocket 分派、投影的阅读成本。R5 以 `RoomPhase` 表达内部阶段，按命令和阶段显式分派。V-018 记录 Java 全量回归、真实双客户端、容量与停机、跨端和部署边界。个人源码掌握待组员按学习清单验收。[R5 完整记录](R5_最终验收与Java简洁性审查.md)

### 2026-11-16｜B09 安全恢复与中文导航

B09 后端完成并创建 Draft #29，直接 base B07 #28；新增 H-018/P-028/D-016，更新 V-001/V-004 后端验收及 V-002/003/009/016/017 的剩余边界。最终 Core 464 / Server 527 全绿；原 B07 的 460/491 及全部历史记录保留。新增中文导航，README 显著入口；修正 Git 跟踪表停留 B06-D 的摘要，早期指南加历史提示，无大规模重命名。B08 用户暂缓，B10 待开发，个人 NEEDS_LEARNING 不变。

### 2026-11-16｜B07 共享战斗与权威结果

[Draft PR #28](https://github.com/kun520c/aircraft-war-android/pull/28) 已创建，直接依赖 #27；Core 460 项、Server 491 项完整构建通过，失败/错误/跳过均为 0，阶段 `DONE_DRAFT`，未合并。

扩展 H-014，新增 H-017/P-027/D-015/R-008；V-003/V-017 记录已完成的后端战斗范围，P-019/V-004 正式保留正常 Refresh 安全续战。真实网络与门闩层次、初始编译/碰撞夹具失败及修正见 [B07 指南](B07_SHARED_COOP_BATTLE_GUIDE.md)，未把测试通过等同于本人独立掌握。

### 2026-11-16｜B06-D 网络接线与生命周期

先检索现有 H/P/D/R/V，新增 H-016（真实战斗网络）、P-026（回收后的原 Binding 投递）、D-014（单消费者/统一异步发送）、R-007（待个人验收素材）。沿用 P-016 记录发送与关闭竞态、更新 V-002/003/009/010/016/017；没有重复新增 Android/容量待办。保留实际失败、修复及退化证据，不把后端自测或代理辅助生成视为个人独立掌握。

### 2026-11-12｜首次归档：单机Core至B03-A

- **对应阶段**：M00–M12、访客探索、B02-A1/A2/A3、B02.2-A、B03-A。
- **新增亮点ID**：H-001～H-011，共11条。
- **新增或更新的问题ID**：P-001～P-023，共23条；11条实际Bug、9条设计风险、2条技术选型、1条未解决问题。P条目按复盘主题计数，例如P-004合并终局/初始生命入口，P-006合并相关数值问题；不等同于每次审计的缺陷数量。
- **新增架构决策**：D-001～D-010，共10条；D-009为未来架构目标，不能计作实现。
- **证据来源**：GitHub实时PR #7–#15与main；本地各分支历史、固定SHA生产/测试源码；core-migration各阶段报告、server设计与学习指南、协议/架构/分工；Core原始红绿/回放档案；初次归档时的272/403项JUnit XML。P-021～P-023补齐早期难度原子性、重复Boss及M09架构缺口的历史链。未跟踪Core学习稿不作为权威历史引用。
- **状态变化**：初始登记READY 3条（H-002/H-003/H-006）、NEEDS_LEARNING 6条（H-001/H-004/H-005/H-007/H-008/H-011）、NEEDS_VALIDATION 2条（H-009/H-010）。确认#7/#8实际已合并，#9～#15保持Draft；不把历史“继续Draft”当作现在状态。
- **本次验证**：只读历史与源码、解析既有XML、验证主档案结构/ID/链接/引用目标、检查改动范围和原文件内容保护；未重跑Java、MySQL、Android或部署测试。文档定向空白检查通过；全仓 `git diff --check` 因开工前 `BattleWebSocketHandler.java:49` 的尾随空格失败，该用户改动保留，不计为本次文档缺陷。
- **本次文件范围**：新增本主文档，在README项目文档导航增一条链接；保留原BattleWebSocketHandler.java空白改动、未跟踪CORE_MIGRATION_STUDY_GUIDE.md、课程ZIP和未命名目录。核验期间还观察到该Java文件有新的空白编辑，非本任务写入，继续保留；源码结论固定到HEAD，不依赖脏工作区。未提交或推送，不修改业务源码、测试、SQL和构建配置。
- **仍需补充**：V-001～V-016；优先本人理解与Android联调，其次在线生命周期、专项并发和部署容量证据。

### 2026-11-12｜B03-A 发送设计复核

- **更新条目**：H-010 补充业务锁外发送、每连接限量和发送权交接。P-016 保留设计风险分类，补充通知已被消费时的竞态。D-008、D-010 明确技术选型与实现约束，R-005 更新学习问题。
- **证据与状态**：基于 [PR #15][pr15] / [88267e4][c-88267e4] 核对源码，复核已有 RoomBroadcastTest XML 的 6 项通过记录。此步未重跑测试。H-010 保持 NEEDS_VALIDATION。
- **待验证**：V-009 真实慢连接、总容量和收件人延迟，V-010 发送权交接的精确并发场景。

### 2026-11-12｜B04 状态规则与大厅兼容验证

- **实现证据**：[Draft PR #16](https://github.com/kun520c/aircraft-war-android/pull/16)，生产/测试提交 [31993ba](https://github.com/kun520c/aircraft-war-android/commit/31993ba951ab30656d617c5fa4bf4b265cb2d0c8)；[RoomManager][b04-manager]、[模型测试][b04-model-tests]与[阶段门禁测试][b04-manager-tests]。当前状态机范围 DONE_DRAFT，真实业务接入待 B05/B06，未合并。
- **更新条目**：H-008 的有限状态与一致性设计、P-014 的状态门禁、P-015 的生命周期边界、D-009 的真实开局原则；原稳定 ID 和问题分类保留，无新增“实际 Bug”故事。
- **实际验证**：在 game-server 与 game-core 分别执行 `./gradlew clean test build --no-daemon --console=plain`。服务端 22 suites / 292 tests，Core 38 suites / 403 tests，失败、错误和跳过均 0。新增 15 项 GameRoomLifecycleTest 与 5 项 RoomManagerPhaseTest，包含同对象两线程启动仅一次转换成功；原 272 项认证/大厅/连接/广播测试全部通过。
- **验证层次**：规则测试未经过真实战场初始化。START_GAME 仍未实现，网络只可进入 WAITING 和关闭通知；没有新的 GAME_STARTED 或结算。源码、分支/提交/PR、环境、学习和残余边界统一见[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)和[B04 指南](B04_ROOM_STATE_MACHINE_GUIDE.md)。
- **待办**：真实初始化和原子提交、运行中最小清理、B09 战场恢复及 FINISHED 结果保留策略未完成。H-010 既有模拟并发/队列用例已重跑，但精确交接窗口和真实慢连接压测仍未完成。未验证 Android/双真机、WSS 或个人独立修改能力。

### 2026-11-12｜B04 统一 Monitor 修复

- **发现与分类**：用户学习源码主动发现潜在同步边界问题；沿用 P-014 的设计风险分类，扩展 H-008、D-006。没有新增线上 Bug 条目，没有重建档案或重排 ID。
- **修复**：Manager 内部 commitStart/finishMatch 与成员修改共用 Manager Monitor；模型去除自己的同步锁，并检查所属锁。生产可变房间不暴露，连接锁方向与锁外发送不变。
- **实际执行**：分别在 game-server 与 game-core 执行 `./gradlew clean test build --no-daemon --console=plain`，两者 BUILD SUCCESSFUL。服务端 23 suites / 299 tests、Core 38 suites / 403 tests，失败/错误/跳过均为 0。数量由 XML suite 与 testcase 核对。23 suites 中包含 RoomManagerConcurrencyTest 7 项、GameRoomLifecycleTest 15 项、RoomManagerPhaseTest 5 项及原认证/连接/大厅测试。
- **范围**：测试只验证内部状态提交同步、误用保护和原功能回归；不验证真实初始化、多人世界、GAME_STARTED、SNAPSHOT、结算或资源回收。整体排期不调整，提交/PR 状态见[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b04-lock-boundary)。

### 2026-11-12｜B05 内部输入与步进基础

- **新增与更新**　新增 H-012、H-013、P-024、D-011、V-017，延伸 V-016 的学习范围。沿用 P-014 复核 B04 锁修复，保留其设计风险分类。
- **验证证据**　服务端 25 套件 / 327 项和 Core 38 套件 / 403 项通过，失败、错误和跳过均为 0。新增 `PlayerInputTest`、`RoomGameLoopTest` 各 14 项。命令、环境、XML 位置、分支与提交见[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b05-room-loop)。
- **Git 证据**　生产与测试固定在 [f20d24f][c-f20d24f]，已推送至 [PR #18][pr18]，在 B05 阶段以 Draft 提交，后随 G03-S2 合入 main。待验证事项按 H-012、H-013 和 V-017 继续维护。
- **状态与边界**　可执行的内部输入队列、固定步消费和停止清理已通过验证，两条亮点保留 NEEDS_LEARNING。真实开局、共享世界、生产调度、快照、运行中恢复、容量实测与双设备联调仍待对应阶段。

### 2026-11-14｜B05.1 360° 摇杆方向输入

- **发现与更新**：用户在源码学习中发现目标坐标不符合真实摇杆操作，确认任意角度、首版固定基础速度。更新 H-012、D-011、V-017，H-013 指向当前模型；新增设计问题 P-025，不复制亮点，学习状态仍为 NEEDS_LEARNING。
- **修复与证据**：[2e46e85][c-2e46e85] 的 `PlayerInput`、参数测试、FIFO 夹具与现行协议一致；M00B 输入章节标为已被取代的历史设计。基线为 PR #18 的 `e3d899ad0671412462a3537880f01f2c82ae0a6e`，分支 `refactor/server-joystick-input`，目标 `feature/server-room-loop`，见[PR #19][pr-b05-1]。
- **实际验证**：两模块各执行 `./gradlew clean test build --no-daemon --console=plain`，均 BUILD SUCCESSFUL。服务端 25 suites / 348 项（PlayerInputTest 34、RoomGameLoopTest 15），Core 38 suites / 403 项，失败/错误/跳过均为 0；XML suite 与 testcase 双重计数一致。环境、日志、原始 XML 与工作树说明见[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b05-1-joystick-input)。
- **完成边界**：方向模型、数值/身份/互斥验证、原 B05 回归及 B06 契约已完成。固定速度移动、死区与归一化执行、方向保持/安全停止、同一步轨迹/碰撞及离散动作应用均留在 B06；未发送 GAME_STARTED、SNAPSHOT 或权威坐标，未改 CoreWorld 鼠标语义，未实现 Android UI。

### 2026-11-14｜B05/B05.1 工程边界与学习补录

- 复核 [36665a8](https://github.com/kun520c/aircraft-war-android/commit/36665a860a1cc9ee7eab90156692aca48df0577d) 的实际源码，完善 H-012、H-013、P-024、P-025、D-011、V-017，并补 V-016 学习进度。
- 明确共享 Monitor 竞争、队列与时间语义、提交点及停止顺序；历史测试证据沿用各条固定链接，本次补录本身不构成新压测或个人独立验收。

### 2026-11-14｜B06-A 双玩家世界基础

- **实际成果**：新增 H-014、D-012，更新 V-016/V-017。保持已有稳定 ID，不新增虚构 Bug；本人掌握程度仍待复盘。
- **固定证据**：[实现 f60cc68](https://github.com/kun520c/aircraft-war-android/commit/f60cc689fb9d5d87b3914722b9a570e0988806bf)，Core 39 套件/425 项、服务端 25 套件/348 项，失败/错误/跳过均为 0；源码、命令、环境与 PR 状态见[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b06-a-shared-world)。
- **阶段边界**：B06-A 双玩家世界基础完成，B06-B/C/D 尚未完成，不把领域初始化成功写成正式 RUNNING 发布或可玩的联机战场。

### 2026-11-14｜G03 在线授权安全门禁补录

- **更新条目**：扩充 P-019 与 V-002，未新增重复问题、H 亮点或 D 决策。根因、候选方案、线性化要求、最小复现计划与未验证矩阵见 [P-019](#p019-g03)。本人源码学习保持 `NEEDS_LEARNING`。
- **实际证据**：#14 握手基线已合并；G03 重跑 #15 head 的 20 suites / 272 tests 全通过，只证明原有回归。本次仅补录文档并核对源码、XML 和 PR 状态，没有执行专项红灯、生产修复或修复后安全验证。
- **Git 与交接**：main 核查基线仍为 `af5b00b02c3583f95d582ac5d22646baec62d37c`；#15～#20 安全门禁未通过，均未合并。#9/#10 已说明退役并关闭，#11 保留设计参考。同步 Git 收口记录、开发进度、现有 Android 指南和协议，不以文档更新宣称客户端联调通过。

### 2026-11-14｜G03-S1 生产修复与前后源码证据

- 沿用 P-019，保存 G03 静态审查历史并新增真实修复、方案比较、用户 AOP 思路、固定 SHA 代码节选、红绿测试与 Android 规则。
- 新增 H-015 候选 / D-013，保留个人 `NEEDS_LEARNING` 与 Codex 实施归属；V-002 仅部分完成，不关闭下游/输入/通知未验收项。
- 服务端 293、Core 403 项全通过，失败/错误/跳过均为 0；未合并任何业务 PR，未覆盖原工作区。

### 2026-11-14｜G03-S2 最终审查与顺序集成

- 复现并修复 cleanup 跨过 Token 期限的授权准入问题，6 红 → 7 绿；保持单 JVM/受协调入口边界。
- #22 合入 #15，#15～#20 逐层回归并按 Merge Commit 合入 main，最终 server 376 / Core 425 全通过；详见 [P-019 集成收据](#p019-g03-s2-integration)。
- #21 历史与当前文档协调，未来游戏输入授权/方向停止和 Android 实测仍未验收，原工作区未提交内容保留。

### 维护约定

1. 同一亮点/问题继续沿用H/P/D编号，新增才递增，不重排编号。补充“发现→修复→验证→残余边界”的日期与证据，不覆盖旧结论使时间线消失。
2. 每次先核对远端PR/分支与工作区，记录实现SHA、合并状态和本人贡献范围。固定源码证据优先使用完整SHA，新增行链接须在该SHA核对；移动分支链接仅用于入口。
3. 只有真实失败/缺陷记录才归“实际Bug”；设计风险即使有防范测试，也不改写成已发生事故。技术选型写明记录来源，本次推理与当时决策分开。
4. 验证记录至少包含命令、执行目录、环境、源码提交、suite/testcase与失败/跳过数、原始产物位置；区分本次执行、历史复核、仅报告支持和未执行。测试数量不能跨阶段累加。
5. 学习状态更新需本人可解释/独立复现的证据；功能实现不自动获得READY。简历草稿随真实贡献、合并与验证结果更新，未来计划不得提前写成果。
6. 每条新日志写：日期｜阶段｜新增H-ID｜新增/更新P-ID｜证据来源｜状态变化｜仍待补内容。后续正文引用优先复用本档案和已有指南，避免创建内容重复报告。

### 固定证据链接说明

以下Markdown引用定义是本文件的链接索引，保存真实路径和完整SHA。默认源码基线为88267e4；历史访客与原设计使用各自版本，提交链接指向对应提交。后续维护可追加新的版本引用，不要静默把旧问题的修复证据替换成移动分支。

[core]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java
[rules]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/main/java/edu/hitsz/aircraftwar/core/difficulty/AbstractDifficultyRules.java#L104
[view]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldView.java#L106
[geometry]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/main/java/edu/hitsz/aircraftwar/core/geometry/Geometry.java#L30
[hero]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/HeroAircraft.java
[aircraft]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/AbstractAircraft.java
[replay]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/world/AuditFullReplayTest.java
[isolation]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/InstanceIsolationTest.java
[view-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/world/CoreWorldViewTest.java
[difficulty-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DifficultyAtomicityTest.java
[dynamic-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/DynamicShootCycleIntegrationTest.java
[geometry-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/CollisionRulesTest.java
[terminal-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/world/TerminalWorldTest.java
[clock-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/prop/FireClockBoundaryTest.java
[numeric-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/entity/NumericBoundaryTest.java
[flow-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-core/src/test/java/edu/hitsz/aircraftwar/core/difficulty/GameFlowTemplateTest.java
[account]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/account/AccountRepository.java
[username]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/account/Username.java
[account-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/account/AccountRepositoryTest.java
[migration-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/account/AccountMigrationTest.java
[security]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/SecurityConfiguration.java
[provider]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/PasswordLoginProvider.java
[filter]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/OpaqueTokenAuthenticationFilter.java
[transactions]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthTransactions.java
[service]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthService.java#L87
[reader]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthRequestReader.java#L35
[codec]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/TokenCodec.java
[errors]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthErrors.java
[bounded]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/BoundedPasswordEncoder.java
[limiter]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthRateLimiter.java
[auth-http]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthHttpIntegrationTest.java
[auth-tx]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthTransactionIntegrationTest.java
[auth-validation]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthValidationHttpTest.java
[auth-commit]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthCommitFailureHttpTest.java
[auth-restart]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthRestartHttpTest.java
[auth-primitive]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthPrimitiveTest.java
[auth-limit]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthRateLimitHttpTest.java
[handler]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java
[handler-queue]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L244-L275
[handler-flush]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L277-L317
[handler-outbound]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java#L358-L371
[registry]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionRegistry.java#L43
[rooms]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java
[room-model]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java
[ws-config]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/WebSocketConfig.java
[ws-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/BattleWebSocketIntegrationTest.java
[registry-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/ConnectionRegistryTest.java
[handler-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandlerTest.java
[room-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomManagerTest.java
[broadcast-test]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomBroadcastTest.java
[v1]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/resources/db/migration/V1__create_player_account.sql
[v2]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/resources/db/migration/V2__create_auth_sessions.sql
[account-xml]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/resources/mapper/account/AccountMapper.xml
[auth-xml]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/game-server/src/main/resources/mapper/auth/AuthMapper.xml
[m12]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/core-migration/M12_FINAL_CORE_AUDIT.md
[astra]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/core-migration/ASTRA_CORE_AUDIT_20261111.md
[m00a]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/core-migration/M00A_BASELINE.md
[m00b]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/core-migration/M00B_CONTRACT.md
[m09]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/core-migration/M09_FINALIZATION_REPORT.md
[m11]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/core-migration/M11_RULE_FREEZE_REPORT.md
[a1-guide]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/server/B02_A1_ACCOUNT_PERSISTENCE.md
[auth-guide]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/server/B02_A2_A3_AUTH_GUIDE.md
[auth-design]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/server/ACCOUNT_AUTH_REDESIGN.md
[ws-guide]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/server/B02_2_A_WEBSOCKET_GUIDE.md
[room-guide]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/server/B03_A_ROOM_LOBBY_GUIDE.md
[protocol]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/PROTOCOL.md
[architecture]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/ARCHITECTURE.md
[work-split]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/docs/WORK_SPLIT.md
[legacy-game]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/legacy-desktop/src/edu/hitsz/application/Game.java
[legacy-hero]: https://github.com/kun520c/aircraft-war-android/blob/88267e4aa22d886753e85e1644f8a8635b7d63fc/legacy-desktop/src/edu/hitsz/aircraft/HeroAircraft.java
[old-design]: https://github.com/kun520c/aircraft-war-android/blob/61109615164f256e704b1f301e6326425ca68134/docs/server/ACCOUNT_AUTH_REDESIGN.md
[guest-guide]: https://github.com/kun520c/aircraft-war-android/blob/ce886b247e2c8ee4e53d697a59eb5a25d71f5430/docs/server/B02_1_SOURCE_GUIDE.md
[guest-dto]: https://github.com/kun520c/aircraft-war-android/blob/ce886b247e2c8ee4e53d697a59eb5a25d71f5430/game-server/src/main/java/edu/hitsz/aircraftwar/server/session/IssuedSession.java
[guest-service]: https://github.com/kun520c/aircraft-war-android/blob/ce886b247e2c8ee4e53d697a59eb5a25d71f5430/game-server/src/main/java/edu/hitsz/aircraftwar/server/session/SessionService.java
[guest-store]: https://github.com/kun520c/aircraft-war-android/blob/ce886b247e2c8ee4e53d697a59eb5a25d71f5430/game-server/src/main/java/edu/hitsz/aircraftwar/server/session/InMemorySessionStore.java
[pr7]: https://github.com/kun520c/aircraft-war-android/pull/7
[pr8]: https://github.com/kun520c/aircraft-war-android/pull/8
[pr9]: https://github.com/kun520c/aircraft-war-android/pull/9
[pr10]: https://github.com/kun520c/aircraft-war-android/pull/10
[pr11]: https://github.com/kun520c/aircraft-war-android/pull/11
[pr12]: https://github.com/kun520c/aircraft-war-android/pull/12
[pr13]: https://github.com/kun520c/aircraft-war-android/pull/13
[pr14]: https://github.com/kun520c/aircraft-war-android/pull/14
[pr15]: https://github.com/kun520c/aircraft-war-android/pull/15
[c-f8e08b5]: https://github.com/kun520c/aircraft-war-android/commit/f8e08b564ed9f536a836a1453a9934d9999d0618
[c-55c43f3]: https://github.com/kun520c/aircraft-war-android/commit/55c43f3c71a83efcf6b403cbe1161d4ee94b9193
[c-4e20381]: https://github.com/kun520c/aircraft-war-android/commit/4e20381492c48a5aff7f15c85c60e614616a770c
[c-27eb99c]: https://github.com/kun520c/aircraft-war-android/commit/27eb99c45c4c9bfdd9004b97e3f2e006226102b8
[c-12246f8]: https://github.com/kun520c/aircraft-war-android/commit/12246f8e0182d3af396ac5ee01dd22d50f8248c5
[c-54464b0]: https://github.com/kun520c/aircraft-war-android/commit/54464b0b79a0b187725cb899471b3de4885be24c
[c-a969315]: https://github.com/kun520c/aircraft-war-android/commit/a96931559e1ebff344a1344935b1646ec461973f
[c-49bfc0c]: https://github.com/kun520c/aircraft-war-android/commit/49bfc0c42607e05dfade4df73aceca72edf9737b
[c-3a9a3d4]: https://github.com/kun520c/aircraft-war-android/commit/3a9a3d4dbc9316722057fbb77c4f9cbaff747c44
[c-d5cdf11]: https://github.com/kun520c/aircraft-war-android/commit/d5cdf117c3867a9b8cc69ca376c1572c6eb332b7
[c-33f5442]: https://github.com/kun520c/aircraft-war-android/commit/33f544281d984c251f018ec08a223d1b7dc03297
[c-062d09c]: https://github.com/kun520c/aircraft-war-android/commit/062d09c2ddb10571ae6eaa272a18554d4e5c46ca
[c-c4f7245]: https://github.com/kun520c/aircraft-war-android/commit/c4f7245ea6611301e125e074f3640d7b8fb844ba
[c-24b847f]: https://github.com/kun520c/aircraft-war-android/commit/24b847fb5a9303e6d6956e2b167b274e956a3abf
[c-590170f]: https://github.com/kun520c/aircraft-war-android/commit/590170f19a9c18adc10c4eabcbab5af99a2a5958
[c-7f92120]: https://github.com/kun520c/aircraft-war-android/commit/7f921200812acb9570826c69d81ac251e47daa89
[c-88267e4]: https://github.com/kun520c/aircraft-war-android/commit/88267e4aa22d886753e85e1644f8a8635b7d63fc
[c-2849952]: https://github.com/kun520c/aircraft-war-android/commit/284995256aad242eb5943fd9401e51ae27a0ee1f
[c-6110961]: https://github.com/kun520c/aircraft-war-android/commit/61109615164f256e704b1f301e6326425ca68134
[c-7124539]: https://github.com/kun520c/aircraft-war-android/commit/7124539f094001ff28c4b949549fd6372c4c300c
[c-ce886b2]: https://github.com/kun520c/aircraft-war-android/commit/ce886b247e2c8ee4e53d697a59eb5a25d71f5430

[b04-phase]: https://github.com/kun520c/aircraft-war-android/blob/31993ba951ab30656d617c5fa4bf4b265cb2d0c8/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomPhase.java
[b04-room]: https://github.com/kun520c/aircraft-war-android/blob/31993ba951ab30656d617c5fa4bf4b265cb2d0c8/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java
[b04-manager]: https://github.com/kun520c/aircraft-war-android/blob/31993ba951ab30656d617c5fa4bf4b265cb2d0c8/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java
[b04-model-tests]: https://github.com/kun520c/aircraft-war-android/blob/31993ba951ab30656d617c5fa4bf4b265cb2d0c8/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/GameRoomLifecycleTest.java
[b04-manager-tests]: https://github.com/kun520c/aircraft-war-android/blob/31993ba951ab30656d617c5fa4bf4b265cb2d0c8/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomManagerPhaseTest.java

[lockfix-manager]: https://github.com/kun520c/aircraft-war-android/blob/5d56c792cc7902290c3b2acd88a089ec39016450/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java
[lockfix-room]: https://github.com/kun520c/aircraft-war-android/blob/5d56c792cc7902290c3b2acd88a089ec39016450/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java
[lockfix-tests]: https://github.com/kun520c/aircraft-war-android/blob/5d56c792cc7902290c3b2acd88a089ec39016450/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomManagerConcurrencyTest.java

[b05-input]: https://github.com/kun520c/aircraft-war-android/blob/f20d24fe959d11066127c07c5af8441a6bb55558/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/PlayerInput.java
[b05-loop]: https://github.com/kun520c/aircraft-war-android/blob/f20d24fe959d11066127c07c5af8441a6bb55558/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java
[b05-manager]: https://github.com/kun520c/aircraft-war-android/blob/f20d24fe959d11066127c07c5af8441a6bb55558/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java
[b05-input-tests]: https://github.com/kun520c/aircraft-war-android/blob/f20d24fe959d11066127c07c5af8441a6bb55558/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/PlayerInputTest.java
[b05-tests]: https://github.com/kun520c/aircraft-war-android/blob/f20d24fe959d11066127c07c5af8441a6bb55558/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoopTest.java
[c-f20d24f]: https://github.com/kun520c/aircraft-war-android/commit/f20d24fe959d11066127c07c5af8441a6bb55558
[pr18]: https://github.com/kun520c/aircraft-war-android/pull/18

[b05-1-input]: https://github.com/kun520c/aircraft-war-android/blob/2e46e8529ee48c89bbf5fb6ea30238e77ab9c0c4/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/PlayerInput.java
[b05-1-input-tests]: https://github.com/kun520c/aircraft-war-android/blob/2e46e8529ee48c89bbf5fb6ea30238e77ab9c0c4/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/PlayerInputTest.java
[b05-1-loop-tests]: https://github.com/kun520c/aircraft-war-android/blob/2e46e8529ee48c89bbf5fb6ea30238e77ab9c0c4/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoopTest.java
[c-2e46e85]: https://github.com/kun520c/aircraft-war-android/commit/2e46e8529ee48c89bbf5fb6ea30238e77ab9c0c4
[pr-b05-1]: https://github.com/kun520c/aircraft-war-android/pull/19
