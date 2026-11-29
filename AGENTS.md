# 项目开发约定

- 目标为 Android 飞机大战、双人实时协作 Boss 战、在线排行榜与战绩同步。实验五按本组任务书实现协作 Boss，后续如有明确要求玩家间竞技的实验原文，再据此更新验收范围。
- Java 后端负责人维护 `game-server/`。Android 负责人维护正式界面、触控、音频、本地成绩与设备测试。双方共同审查 `game-core/` 和版本化协议。[团队分工](docs/团队分工与实验验收.md)
- 三个 Gradle 工程独立构建。Core 使用 Java 11 和 Android API 30 可用的库方法，保持平台无关。保留单机难度、碰撞、火力、升级、冲刺与暂停等规则。`legacy-desktop/` 供只读对照。
- 现行身份为持久游客。HTTP 使用 v2，战斗 WS 使用 v3。共享字段或规则变化同步到协议、客户端样例和业务测试，由双方在 PR 审查。[现行协议](docs/通信协议与成绩接口.md)
- 房间状态由 RoomService 的一把业务锁保护。锁内推进 Core、复制公开帧、非阻塞入队。JSON 编码、socket I/O、等待线程和 SQL 在锁外。
- 从核实后的 `origin/main` 建独立分支，保留其他人的未提交改动。提交前检查暂存内容，PR 记录基线、实测结果与待联调项。合并由评审者决定。
- Flyway 已发布的 V1—V4 保持原样。构建和演练使用新建的专用库或停写备份副本。显式配置数据库。凭据、真实玩家资料、IDE/SDK 配置、数据库副本及构建产物留在本地。[运行与回退](docs/开发环境与运行指南.md)
- 课程配置为 Android Studio Panda、Java、AircraftWar2026、minSdk 30。实验二至四按 SurfaceView 子线程、音效、SQLite DAO 验收，过程 Git/Gitee 与 AI 日志保留真实记录。[课程原页与分工](docs/课程需求与验收范围.md)
- M/B/R 阶段是旧版本的设计与收据。查阅旧协议、冻结指标和正式账号源码时使用对应历史提交。[历史基线](https://github.com/kun520c/aircraft-war-android/tree/488e92c973b7c7c43ec701b8ad448bce40e68c53)
