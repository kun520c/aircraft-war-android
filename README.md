<img alt="Android 飞机大战双人协作概念封面插画：两架战机协同迎战空中巨型 Boss（概念插画，非 Android 实机截图）" src="docs/assets/cover-concept.jpg" width="100%" />

<p align="center"><sub>▲ 项目概念封面插画（表达双人实时协作 Boss 战主题，<strong>非 Android 实机运行截图</strong>）</sub></p>

<div align="center">

# Android 飞机大战 · Aircraft War 2026

**哈尔滨工业大学（深圳）《软件构造实践》两人小组课程项目**

[当前进度与分工](#当前进度与团队分工) · [模块边界](#系统架构与模块边界) · [联机协议流程](#双人协作与成绩协议流程) · [核心实现亮点](#核心实现亮点) · [构建与运行](#构建与运行指南) · [文档与任务入口](#按任务查找文档)

</div>

---

## 项目简介

本项目是将桌面端 Java Swing《飞机大战》迁移为 **Android 单机 + 双人实时协作 Boss 战 + 在线排行榜** 的课程工程实践。项目采用三套独立 Gradle 工程与复合构建组织：Android 单机与 Java 服务端共用零依赖的纯 Java 游戏规则核心（`game-core`），Java 后端（`game-server`）维护持久游客身份、双人权威战场与成绩榜单，`android-app` 承载移动端展示、交互与设备适配。

> [!NOTE]
> **当前进展与如实说明（以最新 `main` 与 PR #41 为准）**：
> - **已完成并自动验证**：纯 Java 11 共享核心 `game-core`（49 个源码类、**404 项测试**）、Spring Boot 权威联机后端 `game-server`（持久游客 HTTP v2、双人协作 WebSocket v3、Flyway V1–V4、**102 项 Testcontainers MySQL 测试**），以及 `android-app` 可启动占位页与网络契约层（`GuestAccess` / `BattleLink` / `PendingSolo`，含 **4 项跨工程实连集成测试**）。
> - **正在推进（尚未成为成品画面）**：**Android 正式游戏页面、Canvas/`SurfaceView` 渲染、触控操作、音效、本地 SQLite DAO 排行及联机 UI 从实验二起由客户端负责人开发。** 当前仓库无 Android 正式游戏界面，因此不提供手机游戏截图。

---

## 当前进度与团队分工

本项目为**两人协作课程项目**，贡献归属与评审边界严格以 [课程要求与团队分工](docs/课程要求与团队分工.md) 和 [开发约定](AGENTS.md) 为准：

| 模块 | 当前状态 | 负责与协作边界 |
| --- | --- | --- |
| [`game-core/`](game-core/) | **已完成并验证**（404 用例通过） | **刘坤炀（`kun520c`）**完成桌面规则迁移与单机/双人双引擎实现；共享规则变更由**双方 PR 共同评审** |
| [`game-server/`](game-server/) | **已完成并验证**（102 用例通过） | **刘坤炀（`kun520c`）**维护持久游客、HTTP v2 成绩接口、WS v3 权威战场与 Flyway V1–V4 数据库迁移 |
| [`android-app/`](android-app/) | **启动占位页 + 网络层已交付；正式游戏 UI 待实验二起开发** | **陈珂**负责正式 Android 页面、`SurfaceView` 渲染、触控、音频、本地 SQLite DAO 与真机测试；**刘坤炀**提供工程骨架与网络契约样例 |
| [`legacy-desktop/`](legacy-desktop/) | **只读参照基线**（54 份 Java 源码 + 19 张图 + 6 份音效） | 保留原桌面版用于行为对拍回归与客户端素材/音效迁移，不作为上线产物 |

> **Android 组员接入提示**：请先阅读 [从拉取代码到课程验收](docs/Android开发与接入指南.md)。确认 [PR #41](https://github.com/kun520c/aircraft-war-android/pull/41) 已合并后，从最新 `origin/main` 建立自己的开发分支；实验二至四支持全程离线开发和运行（仅首次下载 SDK 与 Gradle 依赖需联网）。

---

## 系统架构与模块边界

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/architecture-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/architecture-light.svg">
  <img alt="Android 飞机大战三独立 Gradle 工程与双人分工架构图" src="docs/assets/architecture-light.svg" width="100%">
</picture>

三个子工程各自保留独立 Gradle `8.14.3` Wrapper，`android-app` 与 `game-server` 通过 Gradle Composite Build（`includeBuild('../game-core')`）共享同一份规则实现，克隆后须保持同级目录结构。详细边界见 [项目架构与模块边界](docs/项目架构与模块边界.md)。

---

## 双人协作与成绩协议流程

联机采用 **持久游客 HTTP v2** + **权威战斗 WebSocket v3**；两名玩家各自控制一架战机，由服务端按 `40ms` 步进推进共享战场并在终局结算写入排行榜：

```mermaid
sequenceDiagram
    participant C1 as 玩家 A（GuestAccess / BattleLink）
    participant C2 as 玩家 B（GuestAccess / BattleLink）
    participant S as game-server（RoomService 单锁 + 40ms Ticker）
    participant DB as MySQL 8.4（guest_player / match_score）

    C1->>S: POST /api/v2/guests {nickname}
    S->>DB: 存储 guest_player（Token SHA-256）
    S-->>C1: 201 {playerId, nickname, guestToken}
    C1->>S: WS /ws/v3/battle（Authorization: Bearer）
    C1->>S: CREATE → STATE(WAITING, 6位房号)
    C2->>S: WS /ws/v3/battle + JOIN(roomId)
    C1->>S: READY / START（与 C2 READY 后开局）
    loop 每 40ms（GameTicker）
        C1-->>S: MOVE / DASH
        C2-->>S: MOVE / DASH
        S->>S: 锁内推进 SharedWorld 并复制不可变帧
        S-->>C1: 锁外异步写 STATE(RUNNING, 合并普通帧)
        S-->>C2: 锁外异步写 STATE(RUNNING, 合并普通帧)
    end
    Note over S: Boss 击破 / 全员阵亡 / 超时 → STATE(ENDED)
    S->>DB: CoopScoreWriter 锁外按 UUID 顺序加锁原子写入双人战绩
    C1->>S: GET /api/v2/leaderboards & /api/v2/me/matches
    C1->>S: POST /api/v2/scores/solo（离线单机成绩幂等补传 201/200/409）
```

完整 JSON 帧样例、错误码、断线 30 秒自动恢复与同账号连接接管语义见 [通信协议与成绩接口](docs/通信协议与成绩接口.md)。

---

## 核心实现亮点

1. **纯 Java 11 零依赖共享核心（`game-core`）**
   - 完整保留单机三档难度递进、Boss 刷新规则、经验升级、冲刺无敌帧与 8 秒真实火力时长（扣除暂停耗时），并以模板方法、工厂、策略、观察者 4 种模式清晰组织代码。
   - 同时封装单机 `CoreWorld` 与双人权威 `SharedWorld`（`512×768` 逻辑场、`40ms` 步进、确定性随机种子与顺序事件流），零 Swing / Android / Socket / DB 依赖，兼容 Android API 30+。详见 [Core 迁移与源码指南](docs/Core迁移与源码指南.md)。
2. **单业务锁与锁外 I/O 隔离的权威联机后端（`game-server`）**
   - 房间生命周期由 `RoomService` 一把业务锁保护，锁内仅推进 `SharedWorld`、复制公开帧并做非阻塞入队；JSON 编码、Socket 发送（每连接独立写线程与有界队列，支持相邻普通 `RUNNING` 帧合并）以及数据库写入全部移出业务锁外。
   - 支持最多 4 房间并发、30 秒断线重连宽限期、连接接管顺序保障与 `Semaphore(24)` 物理连接上限。详见 [Java 后端源码指南](docs/Java后端源码指南.md)。
3. **持久游客身份、幂等单机补传与双行原子结算**
   - 游客凭据采用 32 字节安全随机 Token，服务端仅存 SHA-256 哈希；HTTP 接口严格校验 JSON 键集与请求体上限。
   - 离线单机成绩通过 `POST /api/v2/scores/solo` 幂等补传（`201` 新建 / `200` 幂等重放 / `409` 冲突）；双人协作终局由 `CoopScoreWriter` 锁外重试，事务内按 `player_id` 顺序执行 `FOR UPDATE` 防死锁并原子落库双人战绩。数据库演进由 Flyway `V1–V4` 管理（UTC 会话校验）。
4. **已验证的桌面基线与客户端网络 SDK**
   - 仓库随附 `legacy-desktop` 原始素材尺寸表（[M00A_SPRITES.csv](docs/core-migration/M00A_SPRITES.csv)）和 30 组几何碰撞对拍夹具（[M00A_COLLISIONS.csv](docs/core-migration/M00A_COLLISIONS.csv)），以及 Android 侧已通过实连集成测试的 [`GuestAccess`](android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/GuestAccess.java)、[`BattleLink`](android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/BattleLink.java) 与 [`PendingSolo`](android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/PendingSolo.java)。

---

## 构建与运行指南

环境要求：**JDK 21**；运行后端测试与本地数据库需 **Docker**（Testcontainers `mysql:8.4.7`）；构建 Android 工程需 **Android Studio Panda + Android SDK 36（`minSdk 30`）**。

```bash
# 1. 构建并测试共享核心（game-core，无需外部依赖）
(cd game-core && ./gradlew clean test build --no-daemon --console=plain)

# 2. 构建并测试联机后端（game-server，自动拉起 Testcontainers MySQL 8.4.7）
(cd game-server && ./gradlew clean test build --no-daemon --console=plain)

# 3. 构建 Android 骨架并执行单元测试与 Lint（指向模拟器宿主 10.0.2.2:8080）
(cd android-app && ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug \
  -PaircraftServerBaseUrl=http://10.0.2.2:8080)
```

<details>
<summary>本地启动隔离 MySQL + game-server 与专项验证命令</summary>

```bash
# 启动隔离 Docker MySQL 8.4.7 并运行 game-server（默认监听 127.0.0.1:8080）
export GAME_DB_USERNAME=aircraft_guest
export GAME_DB_PASSWORD="$(openssl rand -hex 24)"
export MYSQL_PASSWORD="$GAME_DB_PASSWORD"
export MYSQL_ROOT_PASSWORD="$(openssl rand -hex 32)"
course_db=$(docker run -d --rm -p 127.0.0.1::3306 \
  -e MYSQL_DATABASE=aircraft_course -e MYSQL_USER="$GAME_DB_USERNAME" \
  -e MYSQL_PASSWORD -e MYSQL_ROOT_PASSWORD mysql:8.4.7)
course_port=$(docker port "$course_db" 3306/tcp | cut -d: -f2)
export GAME_DB_URL="jdbc:mysql://127.0.0.1:${course_port}/aircraft_course?allowPublicKeyRetrieval=true&useSSL=false"
(cd game-server && ./gradlew bootRun)

# 健康检查：curl -fsS http://127.0.0.1:8080/actuator/health
```

更多专项命令（4 房间并发压测、Android 网络层实连集成测试 `testAndroidQueries`、V3→V4 迁移演练与桌面基线回归）见 [开发环境与运行指南](docs/开发环境与运行指南.md)。

</details>

---

## 按任务查找文档

| 角色 / 场景 | 核心文档入口 | 说明 |
| --- | --- | --- |
| **Android 组员上手（实验二至六）** | [Android 开发与接入指南](docs/Android开发与接入指南.md) | 拉取建分支、占位页验通、渲染/音效/SQLite 示例与联机对接步骤 |
| **课程核对与中期检查** | [课程要求与团队分工](docs/课程要求与团队分工.md) · [Core 迁移与源码指南](docs/Core迁移与源码指南.md) | 对照实验页码、分工责任、两版桌面代码映射与设计模式讲解 |
| **理解工程与本地搭建** | [项目架构与模块边界](docs/项目架构与模块边界.md) · [开发环境与运行指南](docs/开发环境与运行指南.md) | Gradle 复合构建、工具链版本、MySQL 启动与回退演练 |
| **实验五、六联机与后端源码** | [通信协议与成绩接口](docs/通信协议与成绩接口.md) · [Java 后端源码指南](docs/Java后端源码指南.md) | HTTP v2 / WS v3 协议细节、实抓帧样例与 5 条后端核心链路导读 |
| **历史阶段与协作规范** | [历史记录与验收索引](docs/历史记录与验收索引.md) · [项目开发约定](AGENTS.md) | M/B/R 历史收据索引、分支评审约定与 Git/Gitee/AI 日志取证规范 |

> 本仓库当前未配置 GitHub Actions CI；所有测试与验收均在本地隔离环境执行并记录于 PR 与验收索引中。共享规则和协议的修改由双方在 PR 中共同评审。
