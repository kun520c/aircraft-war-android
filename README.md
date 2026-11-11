# Android 飞机大战

哈尔滨工业大学（深圳）《软件构造实践》两人小组项目。以 Java Swing 版 `AircraftWar-base1.3-readable` 为基线，计划实现 Android 单机、双人实时共享战场与协作 Boss 战、在线排行榜和战绩同步。

main 已包含 Android 启动页、Spring Boot 健康检查及完成单机迁移验收的 Java 11 game-core。访客会话仅在未合并的 Draft PR #10；正式账号与 Spring Security 的[重设计方案](docs/server/ACCOUNT_AUTH_REDESIGN.md)仍待审，main 尚无账号数据库实现，A1 持久化在独立 Draft #12 验证。课程需求见[项目需求](docs/REQUIREMENTS.md)，后端近期顺序见[账号调整后的交付计划](docs/WORK_SPLIT.md#账号调整后的近期顺序)，课程验收门槛见[阶段与实验验收](docs/WORK_SPLIT.md#阶段与实验验收)。

2026-11-11 技术决定：业务数据库访问统一采用 MyBatis + Mapper + MySQL + Flyway + Spring 事务，官方 MyBatis Starter 为 3.0.5。A1 在独立 [Draft PR #12](https://github.com/kun520c/aircraft-war-android/pull/12) 验证，main 尚未包含此实现；本设计分支只更新文档，不冻结公共协议或提前进入注册登录阶段。

## 工程目录

- `android-app/` — 用 Android Studio 打开。负责移动端 UI、触控、Canvas 渲染、音频和本地成绩。
- `game-server/` — 用 IntelliJ IDEA 打开。负责房间、权威战场、WebSocket、在线排名和 MySQL。
- `game-core/` — 双方共享的纯 Java 11 规则。Android 和服务端通过 Gradle Composite Build 引用同一份源码。
- `legacy-desktop/` — 只读参考，保留原桌面版 Java 源码、测试、PlantUML 和图片、音频。

## 快速开始

使用 JDK 21 运行 Gradle。Android 工程还需 Android SDK Platform 36 与 Build Tools 35.0.0。以下命令从仓库根目录执行，服务端启动后可在另一个终端检查健康状态。

```sh
(cd game-core && ./gradlew build)
(cd game-server && ./gradlew build)
(cd game-server && ./gradlew bootRun)
curl --fail http://127.0.0.1:8080/actuator/health
(cd android-app && ./gradlew :app:assembleDebug)
```

Windows 使用各模块的 `gradlew.bat`。请从整个仓库的 Clone 打开模块，以便 Gradle 找到相邻的 `game-core/`。

## 项目文档

- [课程任务书需求与验收范围](docs/REQUIREMENTS.md)
- [架构与构建](docs/ARCHITECTURE.md)
- [任务分工与验收](docs/WORK_SPLIT.md)
- [联机与排行榜协议草案](docs/PROTOCOL.md)
- [玩家账号与 Spring Security 重设计提案](docs/server/ACCOUNT_AUTH_REDESIGN.md)
- [桌面代码迁移计划](docs/MIGRATION_PLAN.md)
- [开发与两机联调指南](docs/DEVELOPMENT_GUIDE.md)
