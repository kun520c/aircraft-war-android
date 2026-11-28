# Android 游客接入与双端联调

`android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/` 提供三个普通 Java 类。样例使用 OkHttp、Android 私有目录和 API 26 可用的文件操作。MainActivity 保留组员原启动页。[样例源码](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network)

## 初始化与重连

在 `android-app/` 构建时传入服务的 HTTP 或 HTTPS 地址，例如模拟器使用 `./gradlew :app:assembleDebug -PaircraftServerBaseUrl=http://10.0.2.2:8080`。未设置时 `BuildConfig.SERVER_BASE_URL` 为空。两台真机应使用各自可达的同一服务地址，正式环境使用 HTTPS，OkHttp 在该地址建立 WSS。[启动与地址配置](开发环境与运行指南.md)

在工作线程调用 `GuestAccess.open(context, BuildConfig.SERVER_BASE_URL, nickname)`。应用进程内串行创建游客，先将 ID、Token 及所属服务地址写入 noBackupFilesDir 的临时文件、同步并原子改名，再返回可用对象。已有文件按原游客载入。文件损坏、保存失败或服务地址不同会报错。请求提交后丢失响应可能留下无成绩的孤立游客。网络超时或 503 时保留原身份，稍后重试同一操作。401 应提示用户检查原凭据及服务地址。

```java
// 在后台线程执行。listener 将画面更新切回 Android 主线程。
GuestAccess guest = GuestAccess.open(context, BuildConfig.SERVER_BASE_URL, nickname);
JSONObject me = guest.me();
BattleLink battle = new BattleLink(guest, listener);
battle.reconnect();
```

`listener.state(message, first)` 的 first=true 表示已收到该连接的首条完整 STATE。IDLE 展示入口，WAITING 替换成员名单，RUNNING 按完整数据画两架飞机和世界，ENDED 按 matchId 展示一次结果。`listener.disconnected()` 更新连接提示。掉线恢复时对同一个 battle 调用 reconnect()。该方法会先取消本对象先前持有的 socket，旧回调按实例丢弃。活动期间由页面约每 10 秒发送 PING，离开页面时撤销心跳任务并关闭连接。

下例的 `host` 和 `peer` 分别位于房主、队友两台设备，各自持有自己的 BattleLink。每段由对应设备收到状态后触发。

```java
// 房主收到 IDLE 后建房。把 WAITING 中的 roomId 告诉队友。
host.send("CREATE", new JSONObject().put("difficulty", "MEDIUM"));
// 队友收到自己的 IDLE、拿到房间码后加入。
peer.send("JOIN", new JSONObject().put("roomId", roomId));
// 双方各自在 WAITING 中点准备，房主看到两人均在线且 ready 后点开始。
host.send("READY", new JSONObject().put("roomId", roomId).put("ready", true));
peer.send("READY", new JSONObject().put("roomId", roomId).put("ready", true));
host.send("START", new JSONObject().put("roomId", roomId));
// 收到 RUNNING 后，两台设备各自发送本机输入。
peer.move(0.6, -0.2);
peer.dash();
peer.move(0, 0); // 松开摇杆
```

`send` 返回 true 表示本地 socket 已接受发送，服务端仍可返回 ERROR。`move` 和 `dash` 还要求本机已有活动 matchId。每条新连接从 seq=1 开始。前后台切换后若恢复 WAITING，要重新准备。恢复 RUNNING 时换上首帧世界，清空旧插值缓存。[协议和错误](通信协议与成绩接口.md)

## 公开榜与本人历史

在后台执行查询，页面自行将结果切回 UI 线程。首次启动可以直接请求匿名榜单。个人历史使用已保存的游客对象。

```java
JSONArray board = GuestAccess.leaderboard(BuildConfig.SERVER_BASE_URL, "COOP", "MEDIUM", 0, 20);
GuestAccess guest = GuestAccess.open(context, BuildConfig.SERVER_BASE_URL, nickname);
JSONArray recent = guest.history(null, null, 0, 20);
JSONArray winsAndLosses = guest.history("COOP", "MEDIUM", 1, 20);
```

公开榜必填 mode、difficulty。历史的两个过滤条件都可省略。页码从 0 到 10000，每页 1～100 条，两者均返回顶层数组，末页之后用 `length() == 0` 判断。捕获 `GuestAccess.HttpFailure` 可读取 `status`，例如 401 检查原凭据与服务地址，400 检查参数。页面无需接触 token。心跳、生命周期及本地待传记录仍由页面和存储层管理。[实际查询与隔离服务测试](../tools/android-query-test/GuestQueryIntegrationTest.java)

## 共享 Core 与 API 26

普通单机直接推进 Core。每 750 个有效步延长英雄射击周期，首次从 20 步变为 21 步，同时敌机从 20 步变为 19 步。暂停会停住单机计数。普通 COOP 也使用这一规则，两名玩家各自累计射击步数。联机页面直接绘制 `STATE.bullets`，通过 `ownerPlayerId` 识别玩家弹。这样首帧恢复和长局都会显示服务端实际发出的子弹。[射击边界与封顶](课程需求与验收范围.md)

Android 和共享 Core 的编译目标都是 Java 11，设备端可调用的方法取决于 Android API。共享世界校验 matchId 使用 `String.codePoints()`，Android 从 API 24 起提供此方法。快照用防御性复制和只读列表。游客样例保存凭据用到 `File.toPath()` 和 `Files.move()`，两者从 API 26 起提供。本工程的 minSdk 为 26。Server 测试使用的 JDK 21 和 `java.net.http` 只在 JVM 上运行。[String API](https://developer.android.com/reference/java/lang/String#codePoints()) · [File API](https://developer.android.com/reference/java/io/File#toPath()) · [Files API](https://developer.android.com/reference/java/nio/file/Files#move(java.nio.file.Path,%20java.nio.file.Path,%20java.nio.file.CopyOption...))

## 单机成绩和本地归属

1. 没网也可完成单机。结算时生成一次 clientMatchId，将难度、分数、UTC 毫秒和归属写入本地数据库。首次完全离线时 owner 留空，已有游客时写原 playerId。
2. 首次可靠保存新游客后，在本地事务中对未绑定记录执行 `row.bind(guest.playerId)`，保存返回的记录并提交。已有 owner 只允许同一游客继续。应用重启后从本地数据库取回原记录。
3. 后台调用 `guest.upload(boundRow)`，201/200 的 recordId 均可用于本地确认。写入本地确认前崩溃，下一轮复用原 matchId 重传。409 留作冲突，超时和 503 按原记录稍后重试。
4. COOP 用 `GET /api/v2/me/matches?mode=COOP` 找同一 matchId。公开榜单按 mode 和 difficulty 查询。正式页面和本地 Room/SQLite 由客户端组员实现。[归属单测](../android-app/app/src/test/java/edu/hitsz/aircraftwar/android/network/PendingSoloTest.java)

清数据或卸载会丢失未上传记录及本地凭据。已上传成绩仍在 MySQL，新游客用同样昵称创建也只能读取自己的个人历史。旧版待传记录保留原归属。

## 两台设备验收

分别创建游客并交换房间码，核对接回前后的 matchId、双方 HP/分数及 Boss HP。演示同局结束、两份历史、同名游客隔离。再检查触控回中、音效、暂停、切后台、网络恢复、WSS 证书与校园弱网。项目中的 JVM 双 WebSocket 用例与 APK 构建记录见[交付报告](server/2026-11-26-游客后端重构交付报告.md)。
