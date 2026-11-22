# 开发与两机联调指南

[中文文档导航](文档导航.md) · [当前状态](server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。需要 B09 共享战斗/恢复时使用 `feature/b09-running-recovery`（Draft #29），main 尚无 Draft 战斗链；先检查当前目录与 Git 状态，保留已有未提交内容。

## 获取代码与准备环境

仓库为私有。仓库所有者在 GitHub 的 **Settings → Collaborators → Add people** 中邀请已确认的组员 GitHub 用户名，授予正常推送分支和提交 PR 的协作者权限。组员接受邀请并完成 GitHub SSH 或 HTTPS 登录后 Clone。

```sh
git clone https://github.com/kun520c/aircraft-war-android.git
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

服务端测试通过 Testcontainers 自动创建临时 MySQL，不读取开发者业务库；没有 Docker 时测试应失败，不能以跳过或 H2 替代。执行 `bootRun` 前按 A1 导航完成 `ACCOUNT_DB_*` 配置。V1 保持不变，Flyway 追加 V2 创建认证表；应用 DML 账号需对三张业务表拥有 SELECT/INSERT/UPDATE/DELETE，迁移账号单独拥有 DDL 权限。不要对不明来源的业务库试运行。数据库可用时健康检查仍返回 200/UP，数据库不可用时返回 503/DOWN；数据库初始化失败则服务启动失败。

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

完整契约和 JSON 样例见 [认证设计](server/ACCOUNT_AUTH_REDESIGN.md#3-已实现-http-契约)。注册不自动登录；后登录替换旧会话；refresh 必须串行轮换，响应丢失后用密码登录恢复。同名昵称不能认领账号。

在已启动的本机专用开发库上，可以在交互式 Python 中粘贴以下代码，输入一个新的测试 username 和符合 15–64 码点规则的测试密码。凭据只保存在进程内，不出现在命令参数、终端输出或文件中。不要在公开/共享网络明文使用此样例；共享服务使用已配置证书的 HTTPS。

```python
import getpass
import json
import urllib.error
import urllib.request

base = "http://127.0.0.1:8080/api/v1"
username = input("新测试 username: ")
nickname = input("nickname: ")
password = getpass.getpass("测试密码（15–64 码点）: ")

def call(method, path, payload=None, access=None, expected=200):
    headers = {}
    body = None
    if payload is not None:
        body = json.dumps(payload, ensure_ascii=True).encode("utf-8")
        headers["Content-Type"] = "application/json"
    if access is not None:
        headers["Authorization"] = "Bearer " + access
    request = urllib.request.Request(base + path, data=body, headers=headers, method=method)
    try:
        response = urllib.request.urlopen(request, timeout=10)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        content = response.read()
        result = json.loads(content) if content else None
        if response.status != expected:
            code = result.get("code", "UNKNOWN") if isinstance(result, dict) else "UNKNOWN"
            raise RuntimeError(f"HTTP {response.status}: {code}")
        print(method, path, response.status)
        return result

player = call("POST", "/auth/register", {"username": username, "password": password, "nickname": nickname}, expected=201)
tokens = call("POST", "/auth/login", {"username": username, "password": password})
assert call("GET", "/me", access=tokens["accessToken"])["playerId"] == player["playerId"]
tokens = call("POST", "/auth/refresh", {"refreshToken": tokens["refreshToken"]})
call("POST", "/auth/logout", {"refreshToken": tokens["refreshToken"]}, expected=204)
call("GET", "/me", access=tokens["accessToken"], expected=401)
del password, tokens
```

相同 username 重复注册为 409，换新测试名或单独用原密码登录；不要通过改 nickname 创建“同一个玩家”。该手工样例不替代自动化测试。本轮自动化实际使用随机端口嵌入式 Tomcat 与 MySQL 8.4.7 Testcontainers，详见导航中的测试结果。

服务默认开启单进程 IP/账号失败/session 限流和密码运算队列。测试主闭环为隔离并发场景提高部分限额，但 `AuthRateLimitHttpTest` 使用全部默认限额验证真实 HTTP 429、Retry-After 和冷却边界。生产配置没有测试旁路。服务器只信任真实 TCP 对端地址，代理接入应另做明确设计。

## 分支与 Pull Request

```sh
git switch main
git pull --ff-only origin main
git switch -c feature/server-room-lifecycle
# 修改后运行对应模块的测试并提交
git push -u origin HEAD
```

本轮是明确授权的 stacked PR 例外：`feature/server-account-auth` 以 `feature/server-account-persistence` 为 base，避免重复 A1 差异；不自动合并或关闭 #11/#12。其他任务仍按下面的一般流程。

Android 分支可用 `feature/android-canvas`。在 GitHub 创建以 `main` 为 base 的 PR，填写任务编号、变更范围和实际测试结果，由另一位组员审核后合并。两位成员分别验证仓库访问权限。暂时无法访问私有仓库时，可在双方认可的私密渠道交接 Git bundle，保留各自提交与分支。合并后回到 `main` 执行 `git pull --ff-only origin main`，再开始下一项任务。长分支可在当前任务分支执行 `git fetch origin` 和 `git merge origin/main` 同步。

当移动、碰撞、难度、输入或快照需要两端共用时，在 `game-core/` 修改并在 PR 中标明影响。公共接口及协议需双方审核，关联文档、测试和 JSON 样例一同提交。涉及本地 UI 或传输、持久化的改动留在各自模块。

## 本地地址与两台电脑

服务端默认监听 `127.0.0.1:8080`。两台电脑的 `localhost` 分别指向自己。Android 模拟器内的 `localhost` 指向模拟器自身，`10.0.2.2` 才指向该模拟器的宿主机回环地址。

- 同机 Android 模拟器使用 `http://10.0.2.2:8080`。
- 真机和另一台电脑的模拟器使用服务端电脑在两机可达网络上的地址。仅在受信任的调试网络临时将服务端绑定到其 LAN 地址，通过 `SERVER_ADDRESS` 和 `SERVER_PORT` 配置；确认主机防火墙和网络允许该访问。对方先请求 `http://<服务端电脑地址>:8080/actuator/health`。
- 在 `android-app/` 运行 `./gradlew :app:assembleDebug -PaircraftServerBaseUrl=http://10.0.2.2:8080`，或把 `aircraftServerBaseUrl` 放在用户级 Gradle `gradle.properties` 中再同步。构建值为 `BuildConfig.SERVER_BASE_URL`，留给后续网络客户端读取，默认空字符串。地址可被 APK 读出，凭据通过会话传递。Debug 允许本地明文调试，Release 使用 HTTPS/WSS。
- 共享测试服务器部署后，在双方约定的 HTTPS 域名上验证健康检查，Android 使用同一域名，WebSocket 走对应的 WSS 地址。双方记录测试服务的提交版本和协议版本。

模拟器寻址参考：[Android Emulator 网络地址](https://developer.android.com/studio/run/emulator-networking-address)。

## 模拟两名玩家

B07 分支已开放共享战斗网络，main 尚未包含 Draft 依赖链。两个支持 Authorization Header 的原生 WebSocket 客户端使用不同账号，通过 HTTP 注册/登录取得 Access 后各自连接 `ws://127.0.0.1:8080/ws/v1/battle`。共享服务器须使用已验收的 HTTPS/WSS；不要把 Token 放在 URL 或日志。

1. A CREATE_ROOM，B 以返回 roomId JOIN_ROOM；双方分别 READY。上行 seq 各自从 1 开始并严格递增。
2. A START_GAME，roomId 为当前房间，payload={}。双方核对 GAME_STARTED 的真实 matchId、512×768、40 ms。
3. 两端各发 MOVE_INPUT，观察同局 SNAPSHOT 中两架飞机向各自方向移动；松杆发 (0,0)，单次方向超过 250 ms 后停止。比较同 tick 的完整两玩家状态。
4. ACTION_INPUT/DASH 触发真实位移、无敌和冷却；按快照显示。移动时双方自动射击，比对同 tick 的敌机、子弹和 Boss HP，确认两名玩家贡献均增长。
5. 协作击败首个 Boss，双方收到相同 results 和 VICTORY；ranked=false、leaderboardEligible=true。另测主动 LEAVE_ROOM 为 ABORTED、无资格。封闭本局并停止操作，双方可重新建房；旧 matchId 拒绝。
6. 验证 RUNNING 断线、替换及认证撤销会安全终止；失效连接按关闭收尾，健康同伴接结束。当前只有 WAITING 的 30 秒 RESUME，不支持战斗恢复。

自动化真实 HTTP/MySQL/双 WebSocket 的完整入口：在 `game-server/` 执行（依赖齐全可加 --offline）：

```sh
./gradlew test --tests '*BattleNetworkIntegrationTest' --tests '*CoopBattleNetworkIntegrationTest' --no-daemon --console=plain
```

测试自动创建隔离 Testcontainers MySQL，不需要启动个人数据库或 bootRun。`BattleNetworkConcurrencyTest` 是可控 Mock Session 与门闩实验，用于发送阻塞、队列上限、终止顺序及失败，不等同于真实慢 socket 性能测试。B06-C 的 `RoomMatchIntegrationTest` 保留内部授权/调度测试，测试中独占内部事件队列；生产和 B06-D 网络套件使用真实 Spring 消费者。完整日志、XML、源码 SHA 和未测项见 [B06-D 指南](server/B06_D_BATTLE_NETWORK_GUIDE.md)。

Android 真机、设备互通、WSS、部署及真实慢接收负载仍待验证。B07 后端验证见 [B07 指南](server/B07_SHARED_COOP_BATTLE_GUIDE.md)，B09 再验战斗恢复/正常 Refresh 续战，B10 再验榜单。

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
