# Android 游客接入与双端联调

`android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/` 提供三个普通 Java 类。样例使用 OkHttp、Android 私有目录和 API 26 可用的文件操作。MainActivity 保留组员原启动页。[样例源码](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network)

## 初始化与重连

在工作线程调用 `GuestAccess.open(context, BuildConfig.SERVER_BASE_URL, nickname)`。应用进程内串行创建游客，先将 ID、Token 及所属服务地址写入 noBackupFilesDir 的临时文件、同步并原子改名，再返回可用对象。已有文件按原游客载入。文件损坏、保存失败或服务地址不同会报错。请求提交后丢失响应可能留下无成绩的孤立游客。网络超时或 503 时保留原身份，稍后重试同一操作。401 应提示用户检查原凭据及服务地址。

```java
// 在后台线程执行。listener 将画面更新切回 Android 主线程。
GuestAccess guest = GuestAccess.open(context, BuildConfig.SERVER_BASE_URL, nickname);
JSONObject me = guest.me();
BattleLink battle = new BattleLink(guest, listener);
battle.reconnect();
```

listener.state(message, first) 的 first=true 表示新连接基线。IDLE 展示入口，WAITING 替换成员名单，RUNNING 按完整数据画两架飞机和世界，ENDED 按 matchId 展示一次结果。listener.disconnected() 更新连接提示，网络恢复时对同一个 battle 调用 reconnect()。旧 socket 的回调按实例丢弃。活动期间由页面约每 10 秒发送 PING，离开页面时撤销心跳任务并关闭连接。

```java
// 在相应按钮或摇杆事件中调用。roomId 来自 WAITING。
battle.send("CREATE", new JSONObject().put("difficulty", "MEDIUM"));
// 第二台设备用自己的 BattleLink 调用 JOIN。
battle.send("JOIN", new JSONObject().put("roomId", roomId));
battle.send("READY", new JSONObject().put("roomId", roomId).put("ready", true));
battle.send("START", new JSONObject().put("roomId", roomId)); // 房主
battle.move(0.6, -0.2);
battle.dash();
battle.move(0, 0); // 松开摇杆
battle.send("PING", new JSONObject());
```

send/move/dash 返回 false 表示还未取得首帧、当前场景无法操控或 socket 未接受发送。每条新连接从 seq=1 开始。前后台切换后若恢复 WAITING，要重新准备。恢复 RUNNING 时换上首帧世界，清空旧插值缓存。[协议和错误](通信协议与成绩接口.md)

## 单机成绩和本地归属

1. 没网也可完成单机。结算时生成一次 clientMatchId，将难度、分数、UTC 毫秒和归属写入本地数据库。首次完全离线时 owner 留空，已有游客时写原 playerId。
2. 首次可靠保存新游客后，在本地事务中对未绑定记录执行 `row.bind(guest.playerId)`，保存返回的记录并提交。已有 owner 只允许同一游客继续。应用重启后从本地数据库取回原记录。
3. 后台调用 `guest.upload(boundRow)`，201/200 的 recordId 均可用于本地确认。写入本地确认前崩溃，下一轮复用原 matchId 重传。409 留作冲突，超时和 503 按原记录稍后重试。
4. COOP 用 `GET /api/v2/me/matches?mode=COOP` 找同一 matchId。公开榜单按 mode 和 difficulty 查询。正式页面和本地 Room/SQLite 由客户端组员实现。[归属单测](../android-app/app/src/test/java/edu/hitsz/aircraftwar/android/network/PendingSoloTest.java)

清数据或卸载会丢失未上传记录及本地凭据。已上传成绩仍在 MySQL，新游客用同样昵称创建也只能读取自己的个人历史。旧版待传记录保留原归属。

## 两台设备验收

分别创建游客并交换房间码，核对接回前后的 matchId、双方 HP/分数及 Boss HP。演示同局结束、两份历史、同名游客隔离。再检查触控回中、音效、暂停、切后台、网络恢复、WSS 证书与校园弱网。项目中的 JVM 双 WebSocket 用例与 APK 构建记录见[交付报告](server/2026-11-26-游客后端重构交付报告.md)。
