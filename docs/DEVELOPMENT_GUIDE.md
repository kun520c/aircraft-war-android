# 开发与两机联调指南

当前分支 `feature/b10-score-leaderboard` 来自 `review/r5-final-acceptance` 的 `ab917ce989cc68a80119e65a40c4c47c206a0d4b`。使用账号和成绩 HTTP v1、战斗 WebSocket v2，保留各阶段独立工作树。[Android 可执行请求](ANDROID_BACKEND_INTEGRATION_GUIDE.md#b10-android)

## 获取代码与准备环境

仓库为私有。仓库所有者在 GitHub 的 **Settings → Collaborators → Add people** 中邀请已确认的组员 GitHub 用户名，授予正常推送分支和提交 PR 的协作者权限。组员接受邀请并完成 GitHub SSH 或 HTTPS 登录后 Clone。

```sh
git clone --branch feature/b10-score-leaderboard https://github.com/kun520c/aircraft-war-android.git
cd aircraft-war-android
```

已登记 GitHub SSH 密钥且网络限制 22 端口时，可将 Clone 地址换成 `ssh://git@ssh.github.com:443/kun520c/aircraft-war-android.git`。

- macOS、Windows 和 Linux 都需 Git、JDK 21，以及能访问 Gradle、Maven Central 和对应插件仓库的网络。用 `java -version` 检查命令行 JDK，IDE 中将 Gradle JVM 设为 JDK 21。三个模块均自带 Gradle Wrapper。
- 后端在 IntelliJ IDEA 选择 **Open**，打开 `game-server/` 并按 Gradle 工程导入。启动类是 `GameServerApplication`。账号持久化与认证测试需要 Docker，运行服务需要显式配置专用 MySQL 与迁移凭据，见 [A1 配置与学习导航](server/B02_A1_ACCOUNT_PERSISTENCE.md)。
- Android 在 Android Studio 打开 `android-app/`。在 SDK Manager 安装 Android SDK Platform 36、Build Tools 35.0.0 和 Platform Tools；按需配置 API 26 或以上的模拟器或真机。IDE 会生成本机 `local.properties`，也可通过 `ANDROID_HOME` 指向 SDK。
- 保留相邻的 `game-core/`。首次同步须下载 Gradle 和依赖，服务端与核心构建无需 Android SDK。

后端业务数据库访问统一使用 MyBatis + Mapper + MySQL + Flyway + Spring 事务，官方 `mybatis-spring-boot-starter` 固定 3.0.5，适配当前 Boot 3.5.16。SQL 按业务放在 Mapper XML，明确参数和字段映射；生产业务不直接使用 JdbcTemplate，不引入 MyBatis-Plus。测试可保留 JDBC 对数据库约束、原始时间和事务可见性的独立检查。A2/A3 当时使用的历史开发目录为：`/Users/kun/Documents/University/实验课/软件构造实验/aircraft-war-android`，分支 `feature/server-account-auth`。这不是要求今天切换或覆盖该目录；在自己的目标分支 IDEA Reload Gradle 后阅读源码，[A2/A3 导航](server/B02_A2_A3_AUTH_GUIDE.md) 给出阅读顺序。

## 构建、运行和测试

从仓库根目录运行。服务端命令会保持运行，用另一终端发起健康检查。

服务端测试需要可用的 Docker，Testcontainers 自动创建隔离 MySQL。执行 `bootRun` 前按 A1 导航完成 `ACCOUNT_DB_*` 配置，使用明确的专用开发库。应用数据库账号对 `player_account` 需要 SELECT/INSERT/UPDATE，对 `match_score` 需要 SELECT/INSERT。迁移账号负责 Flyway 历史和 V1/V2/V3 建表，V1/V2 校验和保持原值。数据库可用时健康检查返回 200/UP，运行中数据库不可用时返回 503/DOWN。数据库初始化失败则服务启动失败。

使用 Docker Desktop 时先运行 `docker version` 确认引擎可用。macOS 若缺少默认 socket，可在测试终端根据当前 Docker context 指定 `DOCKER_HOST`，并让容器内的 Ryuk 使用 Docker VM 的 socket。其他 Docker 环境沿用其正常配置。

```sh
export DOCKER_HOST="$(docker context inspect "$(docker context show)" --format '{{.Endpoints.docker.Host}}')"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
```

```sh
(cd game-core && ./gradlew clean build)
(cd game-server && ./gradlew clean build)
(cd game-server && ./gradlew bootRun)
curl --fail http://127.0.0.1:8080/actuator/health
(cd android-app && ./gradlew :app:assembleDebug)
```

健康检查应返回 `{"status":"UP"}`。测试报告在对应模块的 `build/reports/tests/test/index.html`。Android APK 在 `android-app/app/build/outputs/apk/debug/`，也可从 Android Studio 选择设备后运行 `app` 配置。启动页显示共享核心的难度数量。

用 `./gradlew dependencyInsight --dependency game-core --configuration runtimeClasspath`（服务端）或 `./gradlew :app:dependencyInsight --dependency game-core --configuration debugRuntimeClasspath`（Android）检查共享核心是否解析到本地 `project :game-core`。Android 仍需安装 SDK 后才能构建 APK 和启动应用。

Windows PowerShell 在各模块目录运行 `.\gradlew.bat clean build`、`.\gradlew.bat bootRun` 或 `.\gradlew.bat :app:assembleDebug`。健康检查使用 `curl.exe --fail http://127.0.0.1:8080/actuator/health`。

### 桌面回归测试

从 Maven Central 获取 `org.junit.platform:junit-platform-console-standalone:1.11.4` 到工作区之外。以下命令从仓库根目录在 macOS、Linux 或 Git Bash 运行，将 `JUNIT_JAR` 替换为下载文件的绝对路径；Windows Git Bash 的 Java classpath 分隔符使用 `;`。编译产物及测试数据放在临时目录。

```sh
JUNIT_JAR=/path/to/junit-platform-console-standalone-1.11.4.jar
LEGACY_DIR="$PWD/legacy-desktop"
LEGACY_TEST_DIR=$(mktemp -d)
mkdir -p "$LEGACY_TEST_DIR/classes" "$LEGACY_TEST_DIR/tests"
find "$LEGACY_DIR/src/edu" -name '*.java' -print0 |
  xargs -0 javac --release 11 -encoding UTF-8 -d "$LEGACY_TEST_DIR/classes"
find "$LEGACY_DIR/test" -name '*.java' -print0 |
  xargs -0 javac --release 11 -encoding UTF-8 -cp "$JUNIT_JAR:$LEGACY_TEST_DIR/classes" -d "$LEGACY_TEST_DIR/tests"
cp -R "$LEGACY_DIR/src" "$LEGACY_TEST_DIR/src"
(cd "$LEGACY_TEST_DIR" && java -Djava.awt.headless=true -jar "$JUNIT_JAR" execute \
  --class-path "classes:tests" --scan-class-path --fail-if-no-tests)
```

## 正式账号 HTTP 联调

注册成功后需要另行登录。同一账号密码登录会替换旧会话。Token 默认有效两小时，过期后重新登录。手工联调使用专用开发库和测试账号，按 HTTP 样例依次注册、登录、查询 `/me`、退出并复查 401。相同 username 重复注册为 409，已有账号可直接登录。[正式账号 HTTP 样例](PROTOCOL.md#http-联调样例)

从仓库根目录运行账号闭环测试。Java 客户端访问随机端口的 Tomcat，账号在测试创建的 MySQL 8.4.7 容器中，Bearer 由测试进程持有。

```sh
(cd game-server && ./gradlew test --tests '*AuthHttpIntegrationTest.registrationLoginMeAndBearerLogoutRoundTripKeepsIdentity' --no-daemon)
```

服务默认开启单进程 IP 和账号失败限流和密码运算队列。测试主闭环为隔离并发场景提高部分限额，但 `AuthRateLimitHttpTest` 使用全部默认限额验证真实 HTTP 429、Retry-After 和冷却边界。生产配置没有测试旁路。服务器只信任真实 TCP 对端地址，代理接入应另做明确设计。

## 分支与 Pull Request

```sh
git switch main
git pull --ff-only origin main
git switch -c feature/server-room-lifecycle
# 修改后运行对应模块的测试并提交
git push -u origin HEAD
```

上面的命令用于独立任务。依赖未合并功能的任务以已验证的父分支提交为起点，PR base 指向父分支。B10 的 base 为 R5，#23 至 #34 的历史依赖见 Git 跟踪。合并前刷新远端引用，确认 base 是 head 的祖先，再核对 `git log <base SHA>..HEAD` 与 PR 的改动范围。[当前集成顺序](server/GIT_INTEGRATION_TRACKER.md#b11-integration)

PR 写明任务编号、改动和实际测试，由另一位组员审核。两位成员分别验证仓库访问权限。暂时无法访问私有仓库时，可在双方认可的私密渠道交接 Git bundle。独立任务合并后更新本地 `main`，依赖任务按 Git 跟踪记录顺序集成。

当移动、碰撞、难度、输入或快照需要两端共用时，在 `game-core/` 修改并在 PR 中标明影响。公共接口及协议需双方审核，关联文档、测试和 JSON 样例一同提交。涉及本地 UI 或传输、持久化的改动留在各自模块。

## 本地地址与两台电脑

服务端默认监听 `127.0.0.1:8080`。两台电脑的 `localhost` 分别指向自己。Android 模拟器内的 `localhost` 指向模拟器自身，`10.0.2.2` 才指向该模拟器的宿主机回环地址。

- 同机 Android 模拟器使用 `http://10.0.2.2:8080`。
- 真机和另一台电脑的模拟器使用服务端电脑在两机可达网络上的地址。仅在受信任的调试网络临时将服务端绑定到其 LAN 地址，通过 `SERVER_ADDRESS` 和 `SERVER_PORT` 配置；确认主机防火墙和网络允许该访问。对方先请求 `http://<服务端电脑地址>:8080/actuator/health`。
- 在 `android-app/` 运行 `./gradlew :app:assembleDebug -PaircraftServerBaseUrl=http://10.0.2.2:8080`，或把 `aircraftServerBaseUrl` 放在用户级 Gradle `gradle.properties` 中再同步。构建值为 `BuildConfig.SERVER_BASE_URL`，留给后续网络客户端读取，默认空字符串。地址可被 APK 读出，凭据通过会话传递。Debug 允许本地明文调试，Release 使用 HTTPS/WSS。
- 共享测试服务器部署后，在双方约定的 HTTPS 域名上验证健康检查，Android 使用同一域名，WebSocket 走对应的 WSS 地址。双方记录测试服务的提交版本和协议版本。

模拟器寻址参考：[Android Emulator 网络地址](https://developer.android.com/studio/run/emulator-networking-address)。

## 模拟两名玩家

在当前 B10 联调分支启动服务。两个独立测试账号先各自登录，用各自的 Authorization 请求头连接 `ws://127.0.0.1:8080/ws/v2/battle`。A 发 CREATE，B 用返回的房间码 JOIN。双方 READY 后由房主 START。两端首先比较 tick 0 的完整世界，以各自的 seq 发送 MOVE 和 DASH。结束后校验相同 matchId、finalTick 和两人实际分数，再开下一局。断线使用原 Token 新握手，第一条 STATE 给出当前场景，原对局仍在运行或自然结果可领取时返回 RUNNING 或 ENDED。[逐条可解析的消息](server/R4-C_WebSocket_v2_STATE与Android接入.md)

在 game-server 目录执行真实本机双端回归，需要 Docker Desktop 和已缓存的 Gradle 依赖。

```sh
./gradlew test --tests '*CoopBattleNetworkIntegrationTest' --tests '*RecoveryNetworkIntegrationTest' --offline --no-daemon
```

## 阶段完成的文档与证据门禁

每完成一个开发阶段，在提出可审阅的 PR 前，维护者须逐项更新 [后端进度](server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)、[Git 收口](server/GIT_INTEGRATION_TRACKER.md)、[工程档案](server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md)及受影响的协议/Android 文档；不适用的项写明原因。保留历史时点的结论，并在最新入口说明后续变化。

1. 写明范围、正式分支和 `DONE_MERGED` / `DONE_DRAFT` / `IN_PROGRESS` / `PLANNED` / `BLOCKED` / `NEEDS_VALIDATION`；阻塞写解除条件。
2. 核对实际分支、固定提交、PR 的 base/head 和是否合并；分别记录已提交、已合并、已部署、已联调、已实测，不能互相推导。
3. 记录测试代码提交、命令、环境、总数和失败/错误/跳过、日志或 JUnit XML 的位置及哈希；区分历史验证、本轮重跑、未执行和失败，保留中间失败证据。
4. 沿用工程档案 H/P/D/R/V 编号，登记真实亮点、问题、决策和剩余验收；设计风险不得写成生产事故。
5. 对关键修复提供可追溯的 Before/After 源码、复现或测试、原因与方案取舍；无法找到证据时明确注明。
6. 审查协议字段、版本、错误码、示例及 Android 交接；即使客户端无变化也记录是否受影响和双方评审情况。
7. 写出下一阶段的前置条件、未完成事项及安全边界，核对内部方法是否有生产调用者。
8. 记录用户已学习的范围、问答或口述结果、尚待独立实现/调试/修改的验收，以及 Codex 的实际贡献。

单元测试通过不能代替 Android 双设备、WSS、真实部署、负载或多人游戏验收。提交前检查全部受影响 Markdown 的链接、锚点、固定 SHA 和状态一致性，并核对暂存范围；PR 合并或部署后再次更新对应事实。
