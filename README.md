# Android 飞机大战

**[打开中文文档导航：按主题学习源码、核对进度和查找协议](docs/文档导航.md)**

哈尔滨工业大学（深圳）《软件构造实践》两人小组项目。以 Java Swing 版 `AircraftWar-base1.3-readable` 为基线，计划实现 Android 单机、双人实时共享战场与协作 Boss 战、在线排行榜和战绩同步。

**当前状态（2026-11-16，北京时间）。** B09 `DONE_DRAFT`，[Draft PR #29](https://github.com/kun520c/aircraft-war-android/pull/29)，分支 `feature/b09-running-recovery`；直接 base 为 B07 `feature/b07-shared-coop-battle` / `4de13ade736888c506dd02159f7c08b39eaf9043`。已验收代码 `966e9669636a4a9310af16bc1751aa27482dda62`，Core 464 / Server 527 项通过，失败、错误、跳过均为 0。支持静默心跳超时、原会话 RUNNING 恢复及正常 Refresh 安全续战；旧凭据及撤销仍受严格校验。

main 仍为 `10fafc1a225640cb13aeb2120b543ec740f7479f`，包含 B01～B06-A 与 G03，尚无 Draft 战斗链。开放 Draft 依赖：main → #23（B06-B）→ #24（D01）→ #25（D02）→ #26（B06-C）→ #27（B06-D）→ #28（B07）→ #29（B09）。B08 `OPTIONAL`：用户暂缓，等待与 Android 组员商量；B10 `PLANNED`：下一后端阶段为 MySQL 战绩与在线排行榜。Android 联调及本人独立学习仍未验收，`NEEDS_LEARNING` 不变。

实际范围见 [B09 中文源码指南](docs/server/B09_运行中断线恢复与安全续战.md)，当前状态以[长期进度](docs/server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)和 [Git 收据](docs/server/GIT_INTEGRATION_TRACKER.md#b09-integration)为准。课程要求见[项目需求](docs/REQUIREMENTS.md)。

## 工程目录

- `android-app/` — 用 Android Studio 打开。负责移动端 UI、触控、Canvas 渲染、音频和本地成绩。
- `game-server/` — 用 IntelliJ IDEA 打开。负责房间、权威战场、WebSocket、在线排名和 MySQL。
- `game-core/` — 双方共享的纯 Java 11 规则。Android 和服务端通过 Gradle Composite Build 引用同一份源码。
- `legacy-desktop/` — 只读参考，保留原桌面版 Java 源码、测试、PlantUML 和图片、音频。

## 快速开始

使用 JDK 21 运行 Gradle。Android 工程还需 Android SDK Platform 36 与 Build Tools 35.0.0。以下命令从仓库根目录执行，服务端启动后可在另一个终端检查健康状态。

B02-A1 分支统一使用 MyBatis + Mapper + MySQL + Flyway + Spring 事务，官方 MyBatis Starter 为 3.0.5。服务端测试需要 Docker，会自动创建独立 MySQL 测试容器；`bootRun` 需要显式配置专用数据库与迁移账号。配置、实际验证、Mapper 源码学习和安全同步命令见 [A1 账号持久化导航](docs/server/B02_A1_ACCOUNT_PERSISTENCE.md)。B02-A2/A3 正式账号注册、登录、刷新、退出及当前玩家的 Spring Security HTTP 闭环已合入 main。见 [认证设计与实现状态](docs/server/ACCOUNT_AUTH_REDESIGN.md) 和 [A2/A3 源码学习导航](docs/server/B02_A2_A3_AUTH_GUIDE.md)。main 已包含 [WebSocket 基础](docs/server/B02_2_A_WEBSOCKET_GUIDE.md)及 [WAITING 大厅](docs/server/B03_A_ROOM_LOBBY_GUIDE.md)；main 尚未包含 Draft 战斗链，需使用 `feature/b09-running-recovery` 分支运行共享战斗与恢复。READY 本身仍保持 WAITING，由房主明确发送 START_GAME 开局。

```sh
(cd game-core && ./gradlew build)
(cd game-server && ./gradlew build)
(cd game-server && ./gradlew bootRun)
curl --fail http://127.0.0.1:8080/actuator/health
(cd android-app && ./gradlew :app:assembleDebug)
```

Windows 使用各模块的 `gradlew.bat`。请从整个仓库的 Clone 打开模块，以便 Gradle 找到相邻的 `game-core/`。

## 项目文档

- [中文文档导航（全部主题和阶段入口）](docs/文档导航.md)
- [B09 运行中断线恢复与安全续战](docs/server/B09_运行中断线恢复与安全续战.md)

- [Java 后端工程亮点、技术难题与设计决策档案](docs/server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md)
- [Java 后端开发进度、阶段安排与待办跟踪](docs/server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)
- [B05/B05.1 房间输入生产源码指南](docs/server/B05_ROOM_LOOP_GUIDE.md)
- [B06-A 双玩家共享世界生产源码指南](docs/server/B06_A_SHARED_WORLD_GUIDE.md)
- [B06-B 权威移动与安全停止指南（Draft）](docs/server/B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)
- [B06-C 双玩家授权、原子开局与内部调度指南](docs/server/B06_C_MATCH_LIFECYCLE_GUIDE.md)
- [B06-D 战斗网络、异步发送与真实双客户端验证](docs/server/B06_D_BATTLE_NETWORK_GUIDE.md)
- [B07 共享战斗、Boss、DASH、权威结果与源码学习](docs/server/B07_SHARED_COOP_BATTLE_GUIDE.md)
- [D01 文档审计与历史基线（2026-11-15）](docs/server/DOCUMENTATION_ALIGNMENT_20261115.md)
- [B04 房间状态机生产源码学习指南](docs/server/B04_ROOM_STATE_MACHINE_GUIDE.md)
- [课程任务书需求与验收范围](docs/REQUIREMENTS.md)
- [架构与构建](docs/ARCHITECTURE.md)
- [任务分工与验收](docs/WORK_SPLIT.md)
- [联机与排行榜协议草案](docs/PROTOCOL.md)
- [桌面代码迁移计划](docs/MIGRATION_PLAN.md)
- [开发与两机联调指南](docs/DEVELOPMENT_GUIDE.md)
