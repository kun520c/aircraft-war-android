# Android 飞机大战｜Java 实时双人协作游戏

哈尔滨工业大学（深圳）本科《软件构造实践》两人小组项目。我们从 Java Swing 版 AircraftWar 提取游戏规则，让两名玩家能在同一片战场上移动、冲刺、攻击同一个 Boss。Java 服务端推进战斗并结算双方成绩，Android 客户端承担操控和画面呈现。

**Java 后端与共享 Core 已合入 `main`，可从两个测试账号开始联调。Android 目前只有启动页骨架。** 查看规则和架构、接入客户端或复核课程验收，可分别从下面三个入口开始。

[项目架构](docs/项目架构与模块边界.md) · [Android 接入指南](docs/Android接入与双端联调指南.md) · [主线验收报告](docs/server/最终main集成与后端交付报告.md)

## 目前可以运行什么

| 范围 | 当前状态 | 可核对的实现或证据 |
| --- | --- | --- |
| 共享 Core | 已实现单机规则与双玩家世界，Java 11 兼容 | [单机游戏步](game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java) · [共享战场](game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java) |
| Java 后端与账号 | 已实现注册、登录、查询身份和退出，每账号一个有效 Token | [真实 HTTP 账号测试](game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthHttpIntegrationTest.java) |
| 双人房间 | 已实现房间码、双方准备、房主开局与房间回收 | [开局与生命周期测试](game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomMatchIntegrationTest.java) |
| 共享 Boss 与结算 | 已实现双人协作、个人贡献和唯一队伍结果 | [双客户端战斗测试](game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopBattleNetworkIntegrationTest.java) |
| 断线自动恢复 | 已实现原 Token 重新握手，首条 STATE 给出当前场景 | [真实连接恢复测试](game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RecoveryNetworkIntegrationTest.java) |
| 成绩持久化 | 已实现 SOLO 幂等补传和自然结束的 COOP 双人成绩事务 | [双人成绩事务测试](game-server/src/test/java/edu/hitsz/aircraftwar/server/score/CoopScoreTransactionTest.java) |
| 排行榜与个人历史 | 已实现按模式、难度查榜，按账号查询个人记录 | [成绩 HTTP 测试](game-server/src/test/java/edu/hitsz/aircraftwar/server/score/ScoreHttpIntegrationTest.java) |
| Android 客户端 | 工程骨架可引用 Core，启动页展示难度数量。正式游戏待开发 | [MainActivity](android-app/app/src/main/java/edu/hitsz/aircraftwar/android/MainActivity.java) |
| 双真机联调 | 双机画面、WSS 和校园弱网待联合验收 | [实验验收门槛](docs/团队分工与实验验收.md#阶段与实验验收) |

## 一局协作战斗怎样进行

1. 两人分别注册、登录，各自携带 Bearer Token 连接 `/ws/v2/battle`。房主创建房间并分享房间码，另一人加入。
2. 双方准备后，由房主发送 `START`。两端收到同一场比赛 tick 0 的完整状态，服务端每 40 ms 推进一步。
3. 服务端采纳 `MOVE` 后持续沿该方向移动。摇杆回中（Core 中的 `CENTER`）发送 `MOVE`，令 `axisX` 和 `axisY` 都为 0。冲刺发送 `DASH`。普通、困难模式下两人攻击同一个 Boss，简单模式到达时限后，结果记为 `COMPLETED`。
4. 服务端通过 `ENDED` 状态给出队伍结果和个人得分。自然结束后，后台将两人成绩一起写入 MySQL。客户端随后可用 `matchId` 在个人历史中核对，再查看对应榜单。

Android 接下来要实现菜单、Canvas 战场、触控与音频、房间与断线页面、本地成绩和在线同步。单机离线成绩由原账号补传。联机成绩由服务端生成。[客户端开发顺序](docs/Android接入与双端联调指南.md)

## 架构与技术栈

```mermaid
flowchart LR
    A["Android 客户端（工程骨架）"] -.->|"待接入 HTTP v1 / WebSocket v2"| S["Java 服务端"]
    A -->|"Gradle 引用"| C["game-core 共享规则"]
    S -->|"推进共享战场"| C
    S -->|"MyBatis / Flyway"| D[("MySQL 8")]
```

| 模块 | 技术与职责 |
| --- | --- |
| 共享规则 | JDK 21 构建，按 Java 11 编译。单机用 `CoreWorld`，联机用 `SharedWorld`，同一套实体与规则供两端引用。 |
| Java 服务端 | Java 21、Spring Boot、Spring Security、原生 WebSocket。MyBatis 访问 MySQL 8，Flyway 管理数据库迁移。 |
| Android | Android Java，Gradle 复合构建引用相邻 Core。当前 Activity 验证工程接线，渲染与联网属于后续开发。 |
| 构建与测试 | 三套独立 Gradle Wrapper。JUnit 5 验证规则和业务，Testcontainers 启动隔离 MySQL，Java 测试客户端连接真实 HTTP 与 WebSocket。 |

```text
game-core/       平台无关的规则、世界模型及回归测试
game-server/     账号、房间、战斗、成绩接口与数据库迁移
android-app/     Android 工程、启动 Activity 和调试配置
legacy-desktop/  只读的 Swing 源码、测试、UML 和原始素材
docs/            现行协议、源码阅读指南、迁移与验收记录
tools/           复核桌面版几何、碰撞和原始素材的取证脚本
```

## 快速开始

准备 Git、JDK 21 和能运行 Linux 容器的 Docker。运行开发服务另需专用 MySQL 8 库。Android Studio 打开工程时需 SDK Platform 36、Build Tools 35.0.0。私有仓库的组员先用有访问权限的 GitHub 账号认证。

```sh
git clone --branch main https://github.com/kun520c/aircraft-war-android.git
cd aircraft-war-android
(cd game-core && ./gradlew clean test build --no-daemon --console=plain)
# macOS 的 Docker Desktop 若仅提供用户目录下的 socket，在当前终端显式指向它。
if [ "$(uname -s)" = Darwin ] && [ ! -S /var/run/docker.sock ]; then
  export DOCKER_HOST="$(docker context inspect --format '{{.Endpoints.docker.Host}}')"
  export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
fi
(cd game-server && ./gradlew clean test build --no-daemon --console=plain)
```

测试会启动临时 MySQL 8.4.7。运行服务时，请先准备独立开发库、应用账号和 Flyway 迁移账号。以下以本机 `aircraft_war_dev` 为例，在 Bash 或 Zsh 交互终端输入两份密码。应用账号用 `player_account` 的 SELECT/INSERT/UPDATE 和 `match_score` 的 SELECT/INSERT。迁移账号在同一专库创建表、索引、外键并维护 Flyway 历史。[数据库配置与首次启动](docs/开发环境与运行指南.md#mysql-dev)

```sh
export ACCOUNT_DB_URL='jdbc:mysql://127.0.0.1:3306/aircraft_war_dev'
export ACCOUNT_DB_USERNAME='aircraft_app'
export ACCOUNT_DB_MIGRATION_USERNAME='aircraft_migrate'
printf '应用数据库密码 ' && IFS= read -rs ACCOUNT_DB_PASSWORD && printf '\n'
printf '迁移数据库密码 ' && IFS= read -rs ACCOUNT_DB_MIGRATION_PASSWORD && printf '\n'
export ACCOUNT_DB_PASSWORD ACCOUNT_DB_MIGRATION_PASSWORD
(cd game-server && ./gradlew bootRun)
```

另开终端检查数据库和服务的连接。默认监听本机 `127.0.0.1:8080`，正常时返回 HTTP 200 和 `{"status":"UP"}`。

```sh
curl --fail http://127.0.0.1:8080/actuator/health
```

**打开 Android 骨架**　在 Android Studio 选择 **Open** 并打开 `android-app/`，保留相邻的 `game-core/`。Gradle JVM 选择 JDK 21，设备最低 API 26。命令行可在仓库根目录执行 `(cd android-app && ./gradlew :app:assembleDebug)`。Windows 使用各模块的 `gradlew.bat`。[模拟器、真机与服务地址](docs/开发环境与运行指南.md#本地地址与两台电脑)

## 接口速查

| 用途 | 方法与路径 | 使用说明 |
| --- | --- | --- |
| 注册、登录、身份与退出 | `POST /api/v1/auth/register`、`POST /api/v1/auth/login`、`GET /api/v1/me`、`POST /api/v1/auth/logout` | 注册后另行登录。查询身份和退出携带 Bearer。 |
| 房间与战斗 | `GET /ws/v2/battle`（WebSocket 握手） | Bearer 放在请求头。握手后的首条 STATE 决定进入 IDLE、WAITING、RUNNING 或 ENDED。 |
| SOLO 成绩补传 | `POST /api/v1/scores/solo` | 同一账号用相同 `clientMatchId` 和内容重试，首次返回 201，重复返回 200。 |
| 在线排行榜 | `GET /api/v1/leaderboards` | 必填 `mode`、`difficulty`，同一玩家可有多条成绩。 |
| 个人历史 | `GET /api/v1/me/matches` | 按当前账号分页，可选模式和难度。 |

请求字段、错误响应和样例集中维护在[通信协议与成绩接口](docs/通信协议与成绩接口.md)和[双人 v2 实收报文](docs/server/R4-C_WebSocket_v2_STATE与Android接入.md)。

## 测试与验收

2026-11-22 的正式主线验收通过 **Core 465 项、Server 507 项，共 972 项**。失败、错误、跳过均为 0。执行上面的两条 `clean test build` 可复现，JUnit XML 位于各模块的 `build/test-results/test/`。测试覆盖规则回放、双连接战斗、恢复、事务回滚及已提交成绩的跨进程保留。[主线原始验收报告](docs/server/最终main集成与后端交付报告.md) · [精确主线回执](https://github.com/kun520c/aircraft-war-android/pull/37#issuecomment-7076709118)

## 团队与阅读入口

Java 后端负责人维护认证、房间与游戏循环、WebSocket、成绩和数据库。Android 客户端负责人维护界面、输入、渲染、音频和本地同步。两人共同维护 `game-core`、协议和跨端验收。[团队分工与实验验收](docs/团队分工与实验验收.md)

- **学习源码**　从[游戏核心与桌面迁移](docs/core-migration/README.md)看规则如何拆出，再沿[Java 后端源码指南](docs/server/README.md)跟进一次登录、游戏步和成绩事务。
- **接手客户端**　按[Android 接入与双端联调指南](docs/Android接入与双端联调指南.md)运行两账号流程，查字段时使用[现行通信协议](docs/通信协议与成绩接口.md)。
- **查找资料**　[完整中文导航](docs/文档导航.md)按用途整理现行文档、测试收据和历史。旧书签可查[文档路径迁移表](docs/文档路径迁移表.md)。

## 已知限制与后续计划

会话、房间和运行中的战场只存在单 JVM 内存。服务重启后需要重新登录，进行中的对局无法跨进程恢复。COOP 自然结果经有界内存队列异步写库，最多 64 场等待。队满、重试耗尽或事务提交前进程崩溃，都可能丢失尚未保存的成绩。[成绩交付与故障边界](docs/server/B10_成绩与排行榜源码指南.md)

Java 后端已冻结。下一阶段由 Android 实现可玩的客户端，再用两台真机验收 WSS、校园弱网、断线恢复和同场成绩。多阶段 Boss 和联合技能（B08）为暂缓选做项。[开发进度与后续规划](docs/server/后端开发进度与后续规划.md#b08-deferred)
