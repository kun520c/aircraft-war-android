# Android 飞机大战

**[打开中文文档导航：按主题学习源码、核对进度和查找协议](docs/文档导航.md)**

哈尔滨工业大学（深圳）《软件构造实践》两人小组项目。以 Java Swing 版 `AircraftWar-base1.3-readable` 为基线，计划实现 Android 单机、双人实时共享战场与协作 Boss 战、在线排行榜和战绩同步。

**Java 后端交付（2026-11-22）**　`feature/b10-score-leaderboard` 从 R5 Draft #34 接入 MySQL 成绩。离线单机记录可重试，联机自然结算后两名玩家的成绩在同一事务保存。Android 可使用账号 HTTP v1、战斗 WebSocket v2、分类榜单和个人历史。Android 正式客户端尚未开始开发。当前 `main` 仍为 B06-A/G03，公共 Core 与 C05 待双方审核。[本次独立复验与分支审计](docs/server/Java后端最终整理与GitHub集成审计.md) · [B11 完整收据](docs/server/B11_Java后端最终验收.md) · [Android 接口与可执行请求](docs/ANDROID_BACKEND_INTEGRATION_GUIDE.md#b10-android) · [Draft #35](https://github.com/kun520c/aircraft-war-android/pull/35)

**R1 移动规则**　R1 已在 `refactor/r1-movement-recovery` 实现，直接基线为 B09 的 `59b07c1`。游戏步采纳的 MOVE 持续生效，松杆回中后停车。掉线会清除待处理操作，飞机继续沿最后已生效的方向移动。见 [R1 Draft PR #30](https://github.com/kun520c/aircraft-war-android/pull/30)。

从[移动与断线规则](docs/PROTOCOL.md#r1-movement)了解客户端行为，从[架构说明](docs/ARCHITECTURE.md#r1-movement)跟进源码。提交和完整测试结果见 [R1 Git 收据](docs/server/GIT_INTEGRATION_TRACKER.md#r1-integration)。

## 工程目录

- `android-app/` — 用 Android Studio 打开。负责移动端 UI、触控、Canvas 渲染、音频和本地成绩。
- `game-server/` — 用 IntelliJ IDEA 打开。负责账号、房间、WebSocket 和权威战场。提供成绩写入、在线排名和个人历史。
- `game-core/` — 双方共享的纯 Java 11 规则。Android 和服务端通过 Gradle Composite Build 引用同一份源码。
- `legacy-desktop/` — 只读参考，保留原桌面版 Java 源码、测试、PlantUML 和图片、音频。

## 快速开始

使用 JDK 21 运行 Gradle。Android 工程还需 Android SDK Platform 36 与 Build Tools 35.0.0。以下命令从仓库根目录执行，服务端启动后可在另一个终端检查健康状态。

服务端通过 MyBatis、MySQL、Flyway 和 Spring 事务保存账号和成绩。测试会自动创建隔离 MySQL 容器，启动服务需要显式提供开发库和迁移账号。两位玩家各自注册并登录后建房，双方 READY，由房主发送 START。配置见 [A1 账号持久化导航](docs/server/B02_A1_ACCOUNT_PERSISTENCE.md)，当前认证源码与测试见 [R2 单 Token](docs/server/R2_单Token认证.md)。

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
- [历史 B09 运行中断线恢复与安全续战](docs/server/B09_运行中断线恢复与安全续战.md)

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
- [WebSocket v2 联机协议与成绩 REST](docs/PROTOCOL.md)
- [桌面代码迁移计划](docs/MIGRATION_PLAN.md)
- [开发与两机联调指南](docs/DEVELOPMENT_GUIDE.md)
