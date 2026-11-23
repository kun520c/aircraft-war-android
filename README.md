# Android 飞机大战

**[打开中文文档导航：按主题学习源码、核对进度和查找协议](docs/文档导航.md)**

哈尔滨工业大学（深圳）《软件构造实践》两人小组项目。以 Java Swing 版 `AircraftWar-base1.3-readable` 为基线，计划实现 Android 单机、双人实时共享战场与协作 Boss 战、在线排行榜和战绩同步。

**Java 后端已集成到 `main`（2026-11-22）。** Android 组员从 `main` 开发。账号和成绩使用 HTTP v1，权威双人战场使用 WebSocket v2。独立主线构建通过Core 465 项、Server 507 项，失败、错误和跳过均为 0。Android 目前只有工程骨架，双真机、WSS 和校园网络留待联调。[交付报告](docs/server/最终main集成与后端交付报告.md) · [Android 配置与请求样例](docs/Android接入与双端联调指南.md)

**联机移动。** 游戏步采纳的 MOVE 持续生效，松杆发送 `MOVE(0,0)` 回中。断线清除待处理输入，飞机继续沿最近生效的方向移动。

从[移动与断线规则](docs/通信协议与成绩接口.md#r1-movement)了解客户端行为，从[架构说明](docs/项目架构与模块边界.md#r1-movement)跟进源码。提交和完整测试结果见 [R1 Git 收据](docs/server/GitHub分支集成与历史记录.md#r1-integration)。

## 工程目录

- `android-app/` — 用 Android Studio 打开。负责移动端 UI、触控、Canvas 渲染、音频和本地成绩。
- `game-server/` — 用 IntelliJ IDEA 打开。负责账号、房间、WebSocket 和权威战场。提供成绩写入、在线排名和个人历史。
- `game-core/` — 双方共享的纯 Java 11 规则。Android 和服务端通过 Gradle Composite Build 引用同一份源码。
- `legacy-desktop/` — 只读参考，保留原桌面版 Java 源码、测试、PlantUML 和图片、音频。

## 快速开始

从 `main` 克隆完整仓库，使用 JDK 21 运行 Gradle。Android 工程还需 Android SDK Platform 36 与 Build Tools 35.0.0。以下命令从仓库根目录执行，服务端启动后可在另一个终端检查健康状态。

服务端通过 MyBatis、MySQL、Flyway 和 Spring 事务保存账号和成绩。测试会自动创建隔离 MySQL 容器，启动服务需要显式提供开发库和迁移账号。两位玩家各自注册并登录后建房，双方 READY，由房主发送 START。配置见 [A1 账号持久化导航](docs/server/B02-A1_玩家账号与MyBatis持久化.md)，当前认证源码与测试见 [R2 单 Token](docs/server/R2_单Token认证.md)。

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

- [Java 后端工程亮点、技术难题与设计决策档案](docs/server/后端工程实践与问题复盘.md)
- [Java 后端开发进度、阶段安排与待办跟踪](docs/server/后端开发进度与后续规划.md)
- [B05/B05.1 房间输入生产源码指南](docs/server/B05_房间游戏循环与摇杆输入.md)
- [B06-A 双玩家共享世界生产源码指南](docs/server/B06-A_双玩家共享战场与不可变快照.md)
- [B06-B 权威移动与安全停止阶段指南](docs/server/B06-B_权威摇杆移动与安全停止规则.md)
- [B06-C 双玩家授权、原子开局与内部调度指南](docs/server/B06-C_双玩家原子开局与对局调度.md)
- [B06-D 战斗网络、异步发送与真实双客户端验证](docs/server/B06-D_战斗WebSocket与异步投递.md)
- [B07 共享战斗、Boss、DASH、权威结果与源码学习](docs/server/B07_双人协作Boss战与权威结算.md)
- [D01 文档审计与历史基线（2026-11-15）](docs/server/D01_全仓文档审计与阶段状态核对.md)
- [B04 房间状态机生产源码学习指南](docs/server/B04_房间状态机与并发控制.md)
- [课程任务书需求与验收范围](docs/课程需求与验收范围.md)
- [架构与构建](docs/项目架构与模块边界.md)
- [任务分工与验收](docs/团队分工与实验验收.md)
- [WebSocket v2 联机协议与成绩 REST](docs/通信协议与成绩接口.md)
- [桌面代码迁移计划](docs/桌面版迁移计划.md)
- [开发与两机联调指南](docs/开发环境与运行指南.md)
