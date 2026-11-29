# Android 接入与双端联调指南

从这里接单机、游客、双人房间和成绩。正式页面由陈珂实现，共享样例位于 [Android network](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network)。查 JSON、状态码和完整报文时打开[通信协议](通信协议与成绩接口.md)。

## 1. 打开工程

在自己的纯英文路径检出仓库。以下命令获取 main。联调尚在评审的功能时，将第二条命令的分支改为对应 PR 的源分支，两端使用同一版本。

```sh
git clone https://github.com/kun520c/aircraft-war-android.git AircraftWar2026
git -C AircraftWar2026 switch main
cd AircraftWar2026/android-app
./gradlew :app:assembleDebug -PaircraftServerBaseUrl=http://10.0.2.2:8080
```

Android Studio Panda 打开 `android-app/`，保留相邻的 `game-core/`。Gradle 使用 JDK 21，Android 源码用 Java 11，安装 SDK Platform 36 和 Build Tools 35.0.0。选 API 30 或更高版本的模拟器或设备。API 26～29 无法安装此版本。首次启动显示工程占位页。Windows 下用 `gradlew.bat`。[工程配置](../android-app/settings.gradle) · [应用配置](../android-app/app/build.gradle)

先启动[本机隔离服务](开发环境与运行指南.md#本地隔离启动)。模拟器访问宿主回环用 `10.0.2.2`，两台真机使用共同可达的主机和端口。Studio 构建可在本地 Gradle 属性中设置 `aircraftServerBaseUrl`。只填 HTTP(S) 源站，如 `http://10.0.2.2:8080`。默认地址为空，离线单机无需访问服务。debug 允许本地明文，release 使用 HTTPS/WSS。

## 2. 从触控到单机结算

菜单的值使用 `Difficulty.EASY / MEDIUM / HARD`。一局创建一个世界和一份规则，在第一步前安装。将下例放在游戏循环所在类旁，引入 Core 的 `Difficulty`、`LogicField`、`difficulty.AbstractDifficultyRules`、`world.*`、`entity.EntityKind` 和 Android 样例的 `PendingSolo`。

```java
final class SoloRound {
    final CoreWorld world = new CoreWorld();
    final Difficulty difficulty;
    PendingSolo result;

    SoloRound(Difficulty selected) {
        difficulty = selected;
        world.useDifficulty(AbstractDifficultyRules.create(selected));
    }

    // 在游戏线程处理触摸。w、h 与 px、py 都采用同一 SurfaceView 的像素坐标。
    void drag(float px, float py, int w, int h) {
        if (w <= 0 || h <= 0) return;
        float scale = Math.min(w / (float) LogicField.WIDTH, h / (float) LogicField.HEIGHT);
        float left = (w - LogicField.WIDTH * scale) / 2;
        float top = (h - LogicField.HEIGHT * scale) / 2;
        world.moveHero((px - left) / scale, (py - top) / scale);
    }

    WorldView advance(String playerIdOrNull) {
        WorldView frame = world.step();
        if (frame.isGameOver() && result == null) {
            result = new PendingSolo(java.util.UUID.randomUUID().toString(), difficulty.name(),
                    frame.getScore(), System.currentTimeMillis(), playerIdOrNull);
        }
        return frame;
    }
}
```

- **线程与输入**。Activity 交付难度、触控和按钮意图，SurfaceView 的子线程独占世界，每个 `LogicField.STEP_MILLIS`（40 ms）推进一个活动步。拖动调用 `drag`，按下冲刺键调用 `world.startDash()`。单机冲刺向上，普通移动输入是英雄中心的绝对逻辑坐标。越界、暂停、终局和冲刺中的拖动会被忽略。暂停和恢复分别调用 `world.setPaused(true/false)`。切后台前让世界处理暂停，销毁 Surface 时停止并等待渲染线程退出，恢复时重新计时。暂停期间不补跑步数。火力道具按扣除暂停时间的 8 个实际秒计时。
- **每步只取一次结果**。开局可用 `world.view()` 画静止帧。活动中使用 `advance` 返回的同一份不可变 `WorldView` 来处理事件和绘制。如果一次绘制前计算多步，每一步先消费事件，最后一帧用于绘制。`view()` 用于查看当前状态，事件列表为空。终局后的 `step()` 冻结 tick，事件也为空。[世界与输入](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java) · [Android 编译和行为用例](../android-app/app/src/test/java/edu/hitsz/aircraftwar/android/SoloContractTest.java)

### 渲染、音效与 HUD

`EntityView` 的 `getLocationX/Y()` 为中心。以左上角为原点，先将 Canvas 平移到上述 `left, top`，再等比缩放。贴图左上为 `(x - width / 2f, y - height / 2f)`，按逻辑宽高绘制。按 `getKind()` 选择素材，枚举覆盖英雄、五种敌机、两种子弹和五种道具。按需读取 `isValid/isFrozen/isSlowed`。单机实体视图只含值，逐帧替换。尺寸、中心和碰撞由 Core 定义。[实体与尺寸](../game-core/src/main/java/edu/hitsz/aircraftwar/core/entity/EntityKind.java)

```java
WorldView frame = round.advance(playerIdOrNull);
EntityView hero = frame.getHero();
int hp = hero.getHp(), maxHp = hero.getMaxHp();
HeroStatusView hud = frame.getHeroStatus();
int level = hud.getLevel(), xp = hud.getExperience(), target = hud.getExperienceToNextLevel();
int cooldown = hud.getCooldownTicks(), cooldownTotal = hud.getCooldownDuration();
for (WorldEvent event : frame.getEvents()) {
    if (event.getType() == WorldEventType.PROP_COLLECTED && event.getPropKind() == EntityKind.BOMB_SUPPLY) continue;
    onWorldEvent.accept(event.getType()); // 页面提供 Consumer<WorldEventType>，按音乐开关播放
}
```

- 绘制 `getEnemies()`、`getHeroBullets()`、`getEnemyBullets()`、`getProps()` 和英雄。单机活 Boss 已在敌机列表中，`getBoss()` 供单独读血条，可为 null。实体 HP/maxHp 适用于飞机，power 适用于子弹。英雄攻击力读 HUD 的 `getPower()`，冲刺与无敌读 `getDashTicks()/getDashDuration()`、`isDashing()/isInvincible()`。经验的 target 是本级完整阈值。得分取 `frame.getScore()`。[快照字段](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldView.java) · [英雄 HUD](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/HeroStatusView.java)
- `BULLET_HIT / BOMB / PROP_COLLECTED / GAME_OVER` 对应双方子弹命中、爆炸、普通拾取、结束音效。致命敌弹依次发出 BULLET_HIT、GAME_OVER。炸弹拾取同时产生 BOMB 与带 BOMB_SUPPLY 的 PROP_COLLECTED，示例只播放爆炸。`BOSS_SPAWN / BOSS_DEFEATED` 用于切换 Boss 与普通背景音乐。顺序消费单步事件，重复投递同一快照时用局内 `eventId` 去重。单机击毁 Boss 后可继续游戏，英雄死亡时以 `isGameOver()` 和最终分数结算。先将 `round.result` 持久化，再切结算页，重画页面沿用同一局记录。[事件枚举](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldEventType.java)

## 3. 恢复游客并进入双人房间

`GuestAccess.open`、`me`、`upload`、两个榜单查询都在工作线程运行。首次 open 使用昵称创建游客，把服务源站、playerId、凭据同步写入私有临时文件并原子改名，再返回可用对象。再次 open 优先恢复该文件，传入新昵称也沿用原身份。`me()` 可向服务端确认。清数据或卸载会丢失凭据。地址变化、文件损坏、401 或服务不可达时保留原归属，创建新游客需要明确的用户选择。[GuestAccess](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/GuestAccess.java)

```java
GuestAccess guest = GuestAccess.open(context, BuildConfig.SERVER_BASE_URL, nickname);
JSONObject me = guest.me();
BattleLink battle = new BattleLink(guest, listener, context.getMainExecutor());
battle.reconnect();
```

Activity 提供一个 `BattleLink.Listener`。三参构造把回调按顺序派到主线程，实际交付时核对 socket，可直接更新控件。渲染线程只读页面发布的完整最新状态。保留的两参构造在 OkHttp 回调线程交付。不要在回调里等待数据库、网络或游戏线程。[BattleLink](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/BattleLink.java)

- `state(message, first)` 的 first 是这条物理连接的首份完整 STATE。先用它重建页面，再开放按钮。IDLE 建房或加入。WAITING 整份替换成员，根据 `hostPlayerId` 和本机 `playerId` 决定是否显示开始。RUNNING 绘制服务端给的两架飞机、敌机、子弹和独立的 boss 字段。终局按 `matchId` 展示一次，重连首帧也可能直接是 ENDED。
- 对同一个 `battle` 调用 `reconnect()`，使用同一游客，清空旧插值和输入。WAITING 恢复后重新准备。RUNNING 恢复后按首帧接着绘制，相同 tick 的在线状态也可更新。网络失败按退避重试，握手 401 核对身份，1008 接管时避免两个页面互相抢连。可在保留无参 `disconnected()` 的同时覆写 `disconnected(int httpStatus, int closeCode)` 区分握手拒绝、已建连接关闭和网络中断，未取得的码为 0。当前页面持有一个连接，离开时先取消本页定时任务，再 `close()`。
- `error(message)` 按 `code/requestSeq` 提示或纠正操作。样例自动递增 seq，过滤旧 socket、倒退的同局 tick 和不相符的战斗帧。收到 PONG 后样例无需通知页面。服务端保留席位和短期终局的期限见[重连协议](通信协议与成绩接口.md#恢复顺序与成绩确认)。

示例使用 Android 的 org.json 类型。后台捕获 `GuestAccess.HttpFailure` 可读取 `status`，其余 IOException 处理连接与存储失败，JSONException 处理结构错误。下列调用按界面事件分别触发。host、peer 分别属于两台设备，roomId 从 WAITING 读取，matchId 从 RUNNING 读取。send 返回 true 表示本地已排队，等下行状态确认操作结果。

```java
host.send("CREATE", new JSONObject().put("difficulty", "MEDIUM"));
peer.send("JOIN", new JSONObject().put("roomId", roomId));
host.send("READY", new JSONObject().put("roomId", roomId).put("ready", true));
peer.send("READY", new JSONObject().put("roomId", roomId).put("ready", true));
host.send("START", new JSONObject().put("roomId", roomId)); // 收到两人均在线且已准备的名单
peer.move(0.6, -0.2);   // RUNNING 的摇杆方向
peer.dash();
peer.move(0, 0);        // 松手回中
peer.send("PING", new JSONObject()); // 页面活动期间约每 10 秒一次
peer.send("LEAVE", new JSONObject().put("matchId", matchId)); // 大厅退出只带 roomId
```

联机由服务端自动射击和算分，客户端按 `ownerPlayerId` 给玩家弹着色。离开页面时仅关闭 socket 会进入恢复宽限。玩家主动退局时先发 LEAVE，等 IDLE/ENDED 再关闭。[双样例实连用例](../tools/android-query-test/BattleLinkIntegrationTest.java)

## 4. 保存、补传与查询成绩

结算时通过本地 SQLite DAO 以同一 clientMatchId 插入一次，保存难度、分数、完成时间、展示名、owner、同步状态和回执。首次完全离线时 owner 可空，已保存游客则立即记原 playerId。离线也能查看、排序和删除本地榜。DAO 和页面由客户端组员实现。

```java
PendingSolo bound = row.bind(guest.playerId); // 本地事务中保存返回值并提交
long recordId = guest.upload(bound);         // 后台上传，成功后本地事务保存回执
JSONArray board = GuestAccess.leaderboard(BuildConfig.SERVER_BASE_URL, "COOP", "MEDIUM", 0, 20);
JSONArray history = guest.history("COOP", null, 0, 20);
```

- 未绑定记录只绑定一次。保存归属成功后才开始上传，超时、503、进程中断或回执写入前崩溃，均从 DAO 用原键、原四字段、原游客重试。首次 201 和重放 200 都返回同一个 recordId。409 保留冲突供核对，400 修正无效数据，401 检查原身份。切换身份不得搬走已绑定成绩。公开榜单可在创建游客前直接调用。[PendingSolo](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/PendingSolo.java) · [查询实连用例](../tools/android-query-test/GuestQueryIntegrationTest.java)
- COOP 的 ENDED 先展示结算。自然终局由服务端异步入库，查本人历史的 **COOP + 同一 matchId** 才显示已同步。按页查询至命中或末页，暂未查到可稍后刷新。ABORTED 展示中止原因。客户端只上传 SOLO。

## 5. 两端联调顺序

1. 分别恢复或创建两位游客，确认公开 ID 不同。房主建房，另一台输入六位房间码。准备、开局，核对双方看到同一 matchId、双方 HP/得分和共享 Boss HP。
2. 一端断网后在宽限内重新连接，核对首帧、队友在线状态、摇杆回中与冲刺。另开一局验证主动离开、超时或自然结束。自然结束后分别查询两份个人历史。
3. 断网完成单机，在重启后读本地榜并补传。再次上传，核对同一个 recordId 与榜单记录。正式触控、音乐开关、音效、Surface 生命周期与 SQLite 重启持久化需用组员的正式页面验收。[课程和组员交接](团队分工与实验验收.md)
