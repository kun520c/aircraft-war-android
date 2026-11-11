# 开发与两机联调指南

## 获取代码与准备环境

仓库为私有。仓库所有者在 GitHub 的 **Settings → Collaborators → Add people** 中邀请已确认的组员 GitHub 用户名，授予正常推送分支和提交 PR 的协作者权限。组员接受邀请并完成 GitHub SSH 或 HTTPS 登录后 Clone。

```sh
git clone https://github.com/kun520c/aircraft-war-android.git
cd aircraft-war-android
```

已登记 GitHub SSH 密钥且网络限制 22 端口时，可将 Clone 地址换成 `ssh://git@ssh.github.com:443/kun520c/aircraft-war-android.git`。

- macOS、Windows 和 Linux 都需 Git、JDK 21，以及能访问 Gradle、Maven Central 和对应插件仓库的网络。用 `java -version` 检查命令行 JDK，IDE 中将 Gradle JVM 设为 JDK 21。三个模块均自带 Gradle Wrapper。
- 后端在 IntelliJ IDEA 选择 **Open**，打开 `game-server/` 并按 Gradle 工程导入。启动类是 `GameServerApplication`。本阶段不需要运行 MySQL。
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

## 本地地址与两台电脑

服务端默认监听 `127.0.0.1:8080`。两台电脑的 `localhost` 分别指向自己。Android 模拟器内的 `localhost` 指向模拟器自身，`10.0.2.2` 才指向该模拟器的宿主机回环地址。

- 同机 Android 模拟器使用 `http://10.0.2.2:8080`。
- 真机和另一台电脑的模拟器使用服务端电脑在两机可达网络上的地址。仅在受信任的调试网络临时将服务端绑定到其 LAN 地址，通过 `SERVER_ADDRESS` 和 `SERVER_PORT` 配置；确认主机防火墙和网络允许该访问。对方先请求 `http://<服务端电脑地址>:8080/actuator/health`。
- 在 `android-app/` 运行 `./gradlew :app:assembleDebug -PaircraftServerBaseUrl=http://10.0.2.2:8080`，或把 `aircraftServerBaseUrl` 放在用户级 Gradle `gradle.properties` 中再同步。构建值为 `BuildConfig.SERVER_BASE_URL`，留给后续网络客户端读取，默认空字符串。地址可被 APK 读出，凭据通过会话传递。Debug 允许本地明文调试，Release 使用 HTTPS/WSS。
- 共享测试服务器部署后，在双方约定的 HTTPS 域名上验证健康检查，Android 使用同一域名，WebSocket 走对应的 WSS 地址。双方记录测试服务的提交版本和协议版本。

模拟器寻址参考：[Android Emulator 网络地址](https://developer.android.com/studio/run/emulator-networking-address)。

## 模拟两名玩家

C05a 的[会话契约与 HTTP 样例](PROTOCOL.md#c05a-访客会话契约提案)已有 B02.1 后端实现，对外用法见[接入说明](server/B02_1_INTEGRATION.md)，源码与测试见[学习导航](server/B02_1_SOURCE_GUIDE.md)。后端已认可既有规则，补充改稿仍待 Android 审核及双方最终确认；后端现已获准基于待审契约先行开发 B02.1，使用独立 Draft stacked PR，不自动合并。开发验收按 [B02.1 测试矩阵](PROTOCOL.md#b021-开发验收测试矩阵)逐项记录结果，覆盖请求结构、1024/1025 实际字节边界、昵称、HTTP、时间及并发容量。字节上限需覆盖 UTF-8、缺少长度声明和分块传输，不能用 Java 字符数代替；初始 10,000 会话配置不表示已经压测。B02.1 验收后再进入 B02.2。以下 WebSocket 与房间步骤是后续联调流程，健康检查通过不代表这些接口已存在。

双方评审 C05 的会话、信封和房间样例后，后端可以先用 WebSocket 工具测试 B02–B04，Android 可以用样例独立开发 A08、A09。第一轮真实联调在这些接口及 Android 客户端就绪、设备能访问健康检查后开始。通过两次 `POST /api/v1/sessions` 分别获取会话，打开两个支持自定义 Header 的 WebSocket 测试客户端，每个客户端使用自己的 `Authorization: Bearer <accessToken>` 连接 `ws://127.0.0.1:8080/ws/v1/battle`。共享测试服务器使用 WSS。消息格式见[协议草案](PROTOCOL.md#json-示例)。

1. 客户端一发送 `CREATE_ROOM` 并从 `ROOM_STATE` 读取房间码，客户端二以该房间码发送 `JOIN_ROOM`。
2. 两端分别发送 `READY`，房主发送 `START_GAME`。每条连接按本连接的上行 `seq` 递增。
3. B06 就绪后，用 `GAME_STARTED` 给出的 `matchId` 发送移动输入，比对同一 `matchId`、`tick` 的玩家状态及结束结果。B07 就绪后再验证冲刺、共享 Boss、伤害和个人得分。
4. B09 就绪后断开其中一个客户端；原 token 尚有效时可据此建立新连接，已经过期时必须使用 B02.2/B09 后续单独设计并经双方审核的续签/恢复凭据路径，不能直接放行旧 token。鉴权后发送 `RESUME`，确认进行中对局收到房间状态、对局元数据和全量快照，已结束对局收到同一份结算。

token 到期本身不强制中断已经认证的进行中 WebSocket 对局，但过期 token 不得用于新连接鉴权。B02.1 只负责 token 创建、校验与回收，不实现连接到期处置或续签；续签和断线恢复凭据尚无已确认接口，以上流程不能作为这些能力已实现的证明。

可先将协议里的 `SNAPSHOT` JSON 作为离线模拟数据开发渲染。Core 单机迁移已完成，服务端当前有健康检查和会话接口；WebSocket 等联网测试按上述任务完成情况逐项启用，迁移历史报告不作为当前联网能力的证明。
