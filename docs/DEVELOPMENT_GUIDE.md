# 开发与两机联调指南

状态（2026-11-11）：main 只有服务端健康检查，Core 单机迁移已完成；访客会话在 Draft PR #10，账号认证为[待审重设计提案](server/ACCOUNT_AUTH_REDESIGN.md)，本轮没有实现新接口。下文账号/WebSocket 联调步骤仅在对应实现与审核完成后启用。

## 获取代码与准备环境

仓库为私有。仓库所有者在 GitHub 的 **Settings → Collaborators → Add people** 中邀请已确认的组员 GitHub 用户名，授予正常推送分支和提交 PR 的协作者权限。组员接受邀请并完成 GitHub SSH 或 HTTPS 登录后 Clone。

```sh
git clone https://github.com/kun520c/aircraft-war-android.git
cd aircraft-war-android
```

已登记 GitHub SSH 密钥且网络限制 22 端口时，可将 Clone 地址换成 `ssh://git@ssh.github.com:443/kun520c/aircraft-war-android.git`。

- macOS、Windows 和 Linux 都需 Git、JDK 21，以及能访问 Gradle、Maven Central 和对应插件仓库的网络。用 `java -version` 检查命令行 JDK，IDE 中将 Gradle JVM 设为 JDK 21。三个模块均自带 Gradle Wrapper。
- 后端在 IntelliJ IDEA 选择 **Open**，打开 `game-server/` 并按 Gradle 工程导入。启动类是 `GameServerApplication`。当前 main 骨架不需要 MySQL；独立 Draft #12 的 B02-A1 使用 MyBatis + Mapper + MySQL + Flyway + Spring 事务，官方 Starter 为 3.0.5，测试需要 Docker。Mapper XML 必须明确字段映射与参数绑定，生产业务不得直接使用 JdbcTemplate；不能把迁移运行到已有真实数据库。
- Android 在 Android Studio 打开 `android-app/`。在 SDK Manager 安装 Android SDK Platform 36、Build Tools 35.0.0 和 Platform Tools；按需配置 API 26 或以上的模拟器或真机。IDE 会生成本机 `local.properties`，也可通过 `ANDROID_HOME` 指向 SDK。
- 保留相邻的 `game-core/`。首次同步须下载 Gradle 和依赖，服务端与核心构建无需 Android SDK。

## 构建、运行和测试

从仓库根目录运行。服务端命令会保持运行，用另一终端发起健康检查。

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

## 分支与 Pull Request

```sh
git switch main
git pull --ff-only origin main
git switch -c feature/server-room-lifecycle
# 修改后运行对应模块的测试并提交
git push -u origin HEAD
```

Android 分支可用 `feature/android-canvas`。在 GitHub 创建以 `main` 为 base 的 PR，填写任务编号、变更范围和实际测试结果，由另一位组员审核后合并。两位成员分别验证仓库访问权限。暂时无法访问私有仓库时，可在双方认可的私密渠道交接 Git bundle，保留各自提交与分支。合并后回到 `main` 执行 `git pull --ff-only origin main`，再开始下一项任务。长分支可在当前任务分支执行 `git fetch origin` 和 `git merge origin/main` 同步。

当移动、碰撞、难度、输入或快照需要两端共用时，在 `game-core/` 修改并在 PR 中标明影响。公共接口及协议需双方审核，关联文档、测试和 JSON 样例一同提交。涉及本地 UI 或传输、持久化的改动留在各自模块。

账号设计分支必须直接基于最新 main，设计提交只含 Markdown；不以 Draft #9/#10 为 base，不将其访客 Controller/Store 合入设计 PR。原 PR 及历史报告保持原状，审核后再由负责人按[安全处置计划](server/ACCOUNT_AUTH_REDESIGN.md#124-pr-处置顺序)决定替代/关闭。提交前检查状态、暂存区、相对 main 的全部 diff、提交祖先和文档链接，保留工作树中的其他修改。

## Java 可读性与测试规范

以下规范用于后续新增和实际触及的 Java 文件；架构设计阶段不批量格式化旧代码。

- 在输入校验、数据查询、业务判断、对象创建、数据写入、返回结果等不同逻辑阶段之间留空行。同一完整表达式不为凑空行随意拆散。
- 类、方法和变量名称体现职责。playerId、username、nickname、sessionId、connectionId、matchId 含义不同，不能混用或统称 id。
- 复杂方法按独立职责拆分；不为一两行代码制造多个 helper 或无业务意义的工具类。Java 21 语法以读者能顺着业务流程理解为准，深层 Lambda/Stream/链式调用可改为局部变量和显式步骤。
- 所有新增 Java 注释使用中文，解释规则原因、安全校验、事务/同步边界、时间精度、凭据策略及容易误解的异常处理。普通赋值、getter 不逐行注释；不写“面试时要讲”“老师验收时解释”等非源码内容。
- 测试名称说明验证目标，用空行区分准备、执行、断言。复杂并发测试解释屏障控制的竞争点和允许结果，用可控 Clock 与显式同步，不依赖 sleep 碰运气。
- 可读性调整不得删减安全断言或改变协议。数据/并发/安全改动需真实 MySQL、完整 Security Chain 和定向竞态测试；纯文档修改检查样例、链接和范围即可，不把未运行的 Java 测试写成通过。

## 账号实现后的验证要求

[重设计第 13 节](server/ACCOUNT_AUTH_REDESIGN.md#13-测试与安全验收计划)定义后续 AUTH/WS/DATA/SEC/PERF 验收。账号阶段需要在隔离 MySQL 验证唯一约束和事务，不以 H2 替代锁行为；带完整 Filter Chain 的测试不能只用 standalone MockMvc。真实 HTTP 的 fixed-length/chunked、limit+1 读取和日志脱敏继续保留。

账号密码、Authorization、access/refresh token 不进入日志、测试失败快照或 PR。未来 MySQL 运行与迁移账户分权、配置外置，健康与就绪状态不得隐藏数据库不可用。当前文档没有执行数据库迁移，也没有新认证测试结果。

## 本地地址与两台电脑

服务端默认监听 `127.0.0.1:8080`。两台电脑的 `localhost` 分别指向自己。Android 模拟器内的 `localhost` 指向模拟器自身，`10.0.2.2` 才指向该模拟器的宿主机回环地址。

- 同机 Android 模拟器使用 `http://10.0.2.2:8080`。
- 真机和另一台电脑的模拟器使用服务端电脑在两机可达网络上的地址。仅在受信任的调试网络临时将服务端绑定到其 LAN 地址，通过 `SERVER_ADDRESS` 和 `SERVER_PORT` 配置；确认主机防火墙和网络允许该访问。对方先请求 `http://<服务端电脑地址>:8080/actuator/health`。
- 在 `android-app/` 运行 `./gradlew :app:assembleDebug -PaircraftServerBaseUrl=http://10.0.2.2:8080`，或把 `aircraftServerBaseUrl` 放在用户级 Gradle `gradle.properties` 中再同步。构建值为 `BuildConfig.SERVER_BASE_URL`，留给后续网络客户端读取，默认空字符串。地址可被 APK 读出，凭据通过会话传递。Debug 允许本地明文调试，Release 使用 HTTPS/WSS。
- 共享测试服务器部署后，在双方约定的 HTTPS 域名上验证健康检查，Android 使用同一域名，WebSocket 走对应的 WSS 地址。双方记录测试服务的提交版本和协议版本。

模拟器寻址参考：[Android Emulator 网络地址](https://developer.android.com/studio/run/emulator-networking-address)。

## 模拟两名玩家

双方评审账号、信封和房间样例，且 B02-A1/A2/A3、B02.2 实现后，后端可用 WebSocket 工具测试 B02–B04，Android 可用样例独立开发 A08、A09。先注册两个不同 username 的账号，再各自登录；不要用同一账号登录两次模拟两名玩家，后登录会替换旧会话。两个支持自定义 Header 的客户端分别用自己的 `Authorization: Bearer <accessToken>` 连接 `ws://127.0.0.1:8080/ws/v1/battle`，共享环境使用 WSS。认证 JSON 见[重设计第 6 节](server/ACCOUNT_AUTH_REDESIGN.md#6-http-api-契约提案)，消息见[协议样例](PROTOCOL.md#json-示例)。这些是未来联调步骤，当前 main 尚不能执行。

1. 客户端一发送 `CREATE_ROOM` 并从 `ROOM_STATE` 读取房间码，客户端二以该房间码发送 `JOIN_ROOM`。
2. 两端分别发送 `READY`，房主发送 `START_GAME`。每条连接按本连接的上行 `seq` 递增。
3. B06 就绪后，用 `GAME_STARTED` 给出的 `matchId` 发送移动输入，比对同一 `matchId`、`tick` 的玩家状态及结束结果。B07 就绪后再验证冲刺、共享 Boss、伤害和个人得分。
4. B09 就绪后断开其中一个客户端；access 无效时先 refresh，refresh 无效则以原账号重新密码登录，再握手发送 `RESUME`。确认 playerId 不变，RUNNING 收到房间状态、元数据和全量快照，FINISHED 收到同一份结算。补测旧连接输入/close 回调失效、过期 token 新握手拒绝，以及已认证当前对局不因自然到期中断。

Android 可先用协议 SNAPSHOT 离线模拟渲染。Core 单机已完成不代表 Android 或多人接入完成；联网测试按任务实现情况逐项启用。未登录或网络故障时保留单机玩法，离线成绩按开局账号归属保存，补传不能跨账号；游客成绩初版仅本地保留。
