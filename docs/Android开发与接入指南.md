# Android 开发与接入指南

你的起点是能启动的 `MainActivity` 占位页。Core 已经负责生成、射击、移动、碰撞、计分、升级、道具、冲刺、难度和终局。先做可以断网运行的单机，再做声音和本地榜。实验五开始才需要 HTTP、WebSocket 和 MySQL。[占位页源码](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/MainActivity.java) · [课程页码与分工](课程要求与团队分工.md)

## 拿到工程并第一次运行

1. 把 GitHub 用户名发给仓库负责人。负责人在私有仓库的 Settings → Collaborators 邀请你。用接受邀请的同一账户登录，打开仓库首页确认可见。HTTPS 拉取时使用 Git Credential Manager 的浏览器登录，或先运行 `gh auth login`、`gh auth setup-git`。[项目仓库](https://github.com/kun520c/aircraft-war-android)
2. 确认最新 `main` 已合入本轮实验四 SQLite 恢复与 Core 简化 PR（显示 **Merged**）后，再从 `main` 建自己的 Android 开发分支。如果本机已经克隆过仓库，先检查 `git status --short --branch`，确认自己的本地修改已妥善保留，再执行 `git switch main`、`git pull --ff-only origin main`，最后从最新 `main` 建或切回开发分支 `feature/android-course-client`。
3. 安装 Git、JDK 21、Android Studio Panda。Studio 的 SDK Manager 安装 Android SDK Platform 36、Build Tools 35.0.0、Platform-Tools、Emulator。Device Manager 建 API 30 或以上的设备，Windows x64 用 x86_64 系统镜像，Apple Silicon 用 arm64-v8a。真机开启开发者选项和 USB 调试并接受授权。优先留一次 API 30 实测。检查 `git --version`、`java -version`。

**Windows PowerShell**，在空的目标路径克隆。

```powershell
New-Item -ItemType Directory -Force C:\dev | Out-Null
Set-Location C:\dev
git clone https://github.com/kun520c/aircraft-war-android.git AircraftWar2026
Set-Location AircraftWar2026
git switch main
git pull --ff-only origin main
git switch -c feature/android-course-client
Set-Location android-app
.\gradlew.bat --version
.\gradlew.bat :app:assembleDebug
```

**macOS**，在终端执行。

```sh
mkdir -p ~/Developer/projects
cd ~/Developer/projects
git clone https://github.com/kun520c/aircraft-war-android.git AircraftWar2026
cd AircraftWar2026
git switch main
git pull --ff-only origin main
git switch -c feature/android-course-client
cd android-app
./gradlew --version
./gradlew :app:assembleDebug
```

Studio 选择 **Open → 克隆目录里的 android-app**，把 Gradle JDK 设为 21，让 Sync 完成。根工程名是 AircraftWar2026。`includeBuild('../game-core')` 从同级源码解析游戏依赖，整仓的相对目录要保留。用仓库的 Gradle 8.14.3 Wrapper；应用 Java 目标为 11、compile/target SDK 为 36、minSdk 为 30。选择已启动设备和 `app` 配置，点 Run。预期出现显示难度数量的占位页。之后在这个入口开发。[settings.gradle](../android-app/settings.gradle) · [应用配置](../android-app/app/build.gradle) · [Wrapper 配置](../android-app/gradle/wrapper/gradle-wrapper.properties)

也可以在 `android-app` 目录通过命令安装和启动。先在 Studio 启动一台模拟器或连接一部真机。下面示例用 SDK 默认安装路径；自定义安装以 SDK Manager 中的 Android SDK Location 为准。

```powershell
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
.\gradlew.bat :app:installDebug
& $adb shell am start -n edu.hitsz.aircraftwar.android/.MainActivity
```

```sh
adb_bin="$HOME/Library/Android/sdk/platform-tools/adb"
"$adb_bin" devices
./gradlew :app:installDebug
"$adb_bin" shell am start -n edu.hitsz.aircraftwar.android/.MainActivity
```

## 实验二的四次可运行提交

**不要重复编写 Core 已完成的游戏规则**：敌机/Boss 生成、三档难度递进、弹道射击策略、碰撞判定、血量伤害、炸弹/冰冻/回血/8 秒火力道具、经验升级、冲刺冷却、暂停与终局判断均已在 `game-core` 的 `CoreWorld` 中实现并通过 404 项测试。Android 客户端只需创建 `CoreWorld`、绑定难度、每 40 ms 调用 `step()`、把触控坐标换算后交给 `moveHero`、把 `WorldView` 画到 `Canvas` 上并处理暂停/恢复与终局跳转。

课件第 4～6、19～26 页给出四步和分界，第 22 页用于现场验收。每次完成真实改动、运行和记录后提交。已有空壳的历史归原作者；自己可以把占位页改为可进入游戏的简洁启动布局，作为第一项实际改动。

1. **空壳。** 验证编译、安装、冷启动。记下设备/API、提交和 Logcat 中的实际结果。
2. **图片。** 从桌面素材选择背景、英雄机、敌机、子弹、道具和 Boss，放入 `app/src/main/res/drawable`；例如 `elitePlus.png` 改为 `elite_plus.png`。用 `BitmapFactory.decodeResource(getResources(), R.drawable.hero)` 等按资源 ID 加载并缓存，用 Canvas 显示一张静态图。文件名用小写字母、数字和下划线。[桌面素材](../legacy-desktop/src/images)
3. **游戏循环。** 游戏页面承载 `SurfaceView`，实现 `SurfaceHolder.Callback`。Surface 可用后起一个游戏子线程，`lockCanvas()` 后绘制，在 `finally` 中对已取得的 Canvas 调用 `unlockCanvasAndPost()`。先实现背景滚动和飞机、子弹可见。进出三次，退出后绘制日志应停止，再进入只有一个绘制线程。
4. **交互与规则。** 把触点换算为逻辑中心，向 Core 交付移动或冲刺，读取下一步快照。现场展示拖动、自动射击、命中消失并加分、敌机出界清除、机身碰撞与终局。换一个宽高比，确认画面和触点一致。[单机行为测试](../game-core/src/test/java/edu/hitsz/aircraftwar/core/world/GameFlowIntegrationTest.java)

### 单机世界与输入

以下 `SoloRound` 是可放入客户端的 Java 示例。每局建一个实例。只在游戏线程中操作它。主线程的触控回调将坐标、尺寸和动作复制进命令队列，在下一步前执行 `round.drag(...)` 或 `round.world.startDash()`。旋转或重新布局后使用新尺寸。

```java
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.difficulty.AbstractDifficultyRules;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.WorldView;
import edu.hitsz.aircraftwar.android.network.PendingSolo;
import java.util.UUID;

final class SoloRound {
    final CoreWorld world = new CoreWorld();
    final Difficulty difficulty;
    PendingSolo result;

    SoloRound(Difficulty selected) {
        difficulty = selected;
        world.useDifficulty(AbstractDifficultyRules.create(selected));
    }

    void drag(float px, float py, int width, int height) {
        if (width <= 0 || height <= 0) return;
        float scale = Math.min(width / (float) LogicField.WIDTH, height / (float) LogicField.HEIGHT);
        float left = (width - LogicField.WIDTH * scale) / 2;
        float top = (height - LogicField.HEIGHT * scale) / 2;
        world.moveHero((px - left) / scale, (py - top) / scale);
    }

    WorldView step(String ownerOrNull) {
        WorldView frame = world.step();
        if (frame.isGameOver() && result == null) {
            result = new PendingSolo(UUID.randomUUID().toString(), difficulty.name(),
                    frame.getScore(), System.currentTimeMillis(), ownerOrNull);
        }
        return frame;
    }
}
```

地图是 512×768。输入和绘制采用相同的缩放、居中留边和左上原点。`moveHero` 接收绝对中心，整次忽略越界输入。冲刺期间 Core 管理位移和冷却。开局 `world.view()` 可画静止帧，活动步使用 `world.step()` 返回的同一份快照。`view()` 的事件列表为空。[世界与输入](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/CoreWorld.java) · [菜单三档用例](../android-app/app/src/test/java/edu/hitsz/aircraftwar/android/SoloContractTest.java)

### 40 ms 循环与生命周期

下面是游戏线程方法。`applyInput` 排空本局输入队列，`onEvent` 在消费时分配音效，`paint` 完成一帧绘制。`acceptResult` 把稳定的结果交给持久化任务。`active`、`paused` 由可跨线程读取的标志提供，`ownerOrNull` 用开局时本机已有的游客归属，完全离线可为空。

```java
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.world.WorldEvent;
import edu.hitsz.aircraftwar.core.world.WorldView;
import edu.hitsz.aircraftwar.android.network.PendingSolo;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class SoloLoop {
    static void run(SoloRound round, String ownerOrNull, BooleanSupplier active,
                    BooleanSupplier paused, Runnable applyInput, Consumer<WorldEvent> onEvent,
                    Consumer<WorldView> paint, Consumer<PendingSolo> acceptResult) {
        long stepNs = TimeUnit.MILLISECONDS.toNanos(LogicField.STEP_MILLIS);
        long next = System.nanoTime();
        try {
            while (active.getAsBoolean()) {
                round.world.setPaused(paused.getAsBoolean());
                applyInput.run();
                WorldView frame = round.step(ownerOrNull);
                for (WorldEvent event : frame.getEvents()) onEvent.accept(event);
                if (frame.isGameOver()) acceptResult.accept(round.result);
                paint.accept(frame);
                if (frame.isGameOver()) break;
                next += stepNs;
                long now = System.nanoTime();
                if (next <= now) next = now + stepNs;
                TimeUnit.NANOSECONDS.sleep(next - now);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } finally {
            round.world.setPaused(true);
        }
    }
}
```

`onPause` 或 `surfaceDestroyed` 使本次循环退出，唤醒睡眠线程并等待退出后再让旧 Surface 失效。工作线程的绘制、音效派发和结算回调均须能结束，避免反向等待界面线程。只有 Activity 已恢复且新 Surface 可用才创建下一条线程；继续原局时传回同一 `SoloRound`，清过期触点，重新计时。菜单暂停通过 `setPaused(true/false)` 生效。此示例每轮至多一步，慢帧会降低墙钟推进速度；后台经过的时间不追帧。Core 按有效实际时间处理 8 秒火力，暂停应及时交付。重绘历史快照只画图，本步事件只消费一次。[固定步长](../game-core/src/main/java/edu/hitsz/aircraftwar/core/LogicField.java)

### 用快照画出滚动背景、敌机和子弹

`draw` 收到同一个 Surface 的 Canvas、已缓存的背景 Bitmap 和 `EntityKind → Bitmap` 素材表。素材表应覆盖 13 类实体。进入页面先解码，循环只画缓存。逻辑宽高使用快照值，飞机按中心定位。背景沿 tick 滚动，暂停后背景也停住。

```java
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.world.EntityView;
import edu.hitsz.aircraftwar.core.world.WorldView;
import java.util.Map;

final class SoloRenderer {
    private final RectF dst = new RectF();

    void draw(Canvas canvas, WorldView frame, Bitmap background, Map<EntityKind, Bitmap> sprites) {
        int w = LogicField.WIDTH, h = LogicField.HEIGHT;
        float scale = Math.min(canvas.getWidth() / (float) w, canvas.getHeight() / (float) h);
        canvas.drawColor(Color.BLACK);
        int saved = canvas.save();
        try {
            canvas.translate((canvas.getWidth() - w * scale) / 2, (canvas.getHeight() - h * scale) / 2);
            canvas.scale(scale, scale);
            canvas.clipRect(0, 0, w, h);
            int scroll = frame.getTick() % h;
            dst.set(0, scroll - h, w, scroll);
            canvas.drawBitmap(background, null, dst, null);
            dst.set(0, scroll, w, scroll + h);
            canvas.drawBitmap(background, null, dst, null);
            for (EntityView e : frame.getProps()) sprite(canvas, e, sprites);
            for (EntityView e : frame.getEnemies()) sprite(canvas, e, sprites);
            for (EntityView e : frame.getEnemyBullets()) sprite(canvas, e, sprites);
            for (EntityView e : frame.getHeroBullets()) sprite(canvas, e, sprites);
            sprite(canvas, frame.getHero(), sprites);
        } finally {
            canvas.restoreToCount(saved);
        }
    }

    private void sprite(Canvas canvas, EntityView e, Map<EntityKind, Bitmap> sprites) {
        if (!e.isValid()) return;
        float x = e.getLocationX() - e.getWidth() / 2f;
        float y = e.getLocationY() - e.getHeight() / 2f;
        dst.set(x, y, x + e.getWidth(), y + e.getHeight());
        canvas.drawBitmap(sprites.get(e.getKind()), null, dst, null);
    }
}
```

单机活 Boss 已在 `getEnemies()` 中绘制，`getBoss()` 可单独读血条且可能为空。得分用 `getScore()`，英雄血量用 `getHero().getHp()`，等级、经验、冲刺和冷却从 `getHeroStatus()` 读。[WorldView](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldView.java) · [HUD](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/HeroStatusView.java)

## 实验三的界面与声音

按实验三第 2～3、17～23、28～32 页做难度菜单、音乐开关、游戏页和结束跳转。选项分别传 `Difficulty.EASY / MEDIUM / HARD`。普通背景和 Boss 背景同一时间只播一首，用 MediaPlayer 管理其暂停、恢复和释放，把短音效预加载进 SoundPool。触控、游戏线程与音频生命周期分别管理，切后台停播，返回按当前开关和是否有活 Boss 恢复。子线程将终局交付主线程，通过 Handler 或 `runOnUiThread` 只跳转一次。[原声音素材](../legacy-desktop/src/videos)

`SoloLoop` 对每个 `WorldEvent` 调用一次回调。下面的适配器接收页面提供的短音效和两种 BGM 操作；由音频管理器按当前开关执行。

```java
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.world.WorldEvent;
import edu.hitsz.aircraftwar.core.world.WorldEventType;
import java.util.function.Consumer;

final class SoloAudio {
    static void consume(WorldEvent event, Consumer<WorldEventType> playEffect,
                        Runnable ordinaryMusic, Runnable bossMusic) {
        switch (event.getType()) {
            case BOSS_SPAWN: bossMusic.run(); break;
            case BOSS_DEFEATED: ordinaryMusic.run(); break;
            case PROP_COLLECTED:
                if (event.getPropKind() != EntityKind.BOMB_SUPPLY) playEffect.accept(event.getType());
                break;
            default: playEffect.accept(event.getType());
        }
    }
}
```

`BULLET_HIT` 对应双方子弹命中，`PROP_COLLECTED` 对应普通拾取，`GAME_OVER` 对应结束。炸弹拾取还会发 `BOMB`，可选爆炸音独立播放。对同一帧有多个消费者时，音频按局内 `eventId` 去重。中期演示三个难度能进入对应游戏、静音/开音、普通/Boss 切歌、命中/拾取/结束实听；退场后音乐和线程均停止。单机击败 Boss 后可继续，英雄死亡才结算。[事件类型](../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/WorldEventType.java)

## 实验四的 SQLite 排行榜

实验四完全离线完成，无需启动 `game-server` 或 MySQL。按秋季《实验4.pdf》第 2～16 页的要求，本实验由 Android 组员（陈珂）独立负责设计、开发、验收和中期现场讲解；Core 侧只负责游戏计分、终局判断与最终分数输出。

### 1. 从 Core 终局快照获取最终分数

- Core 在 `WorldView` 中提供 `isGameOver()` 和 `getScore()`。英雄死亡时 `frame.isGameOver()` 首次为 `true`，此时的 `frame.getScore()` 即为本局最终分数，后续再次 `step()` 或 `view()` 分数不再变化。
- 参考上文 `SoloRound.step` 与 `SoloLoop.run`：在首次观测到 `frame.isGameOver()` 时采集最终分数，连同开局菜单选定的难度 `difficulty.name()`、完成时间（如 `System.currentTimeMillis()` 或可读时间字符串）以及单局生成的唯一键 `matchId` 交给本地持久化流程，保证同一终局重绘或重复回调只保存一次。

### 2. 自行设计成绩数据模型与 SQLiteOpenHelper

- 对照《实验4.pdf》第 11、14～15 页和桌面版 `ScoreRecord`：你需要自行设计本地成绩实体类（例如记录编号、玩家名、分数、难度、时间等）和 SQLite 表结构，并编写继承自 `SQLiteOpenHelper` 的帮助类：
  - 重写 `onCreate(SQLiteDatabase db)` 执行建表 SQL；
  - 重写 `onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion)` 处理表结构升级；
  - 通过 `getWritableDatabase()` / `getReadableDatabase()` 获取数据库连接，数据库 `.db` 文件自动存放在应用沙箱 `data/data/<应用包名>/databases/`（不要硬编码路径）。
- 若计划在实验五、六直接复用该本地表做离线成绩补传，建议在表结构中一并预留对局唯一键（如 `client_match_id` 主键或唯一约束）、`owner`（游客归属）和 `server_record_id`（服务端回执 ID）。

下面保留一份最小可编译的建表与防重写入示例，仅作接入参考；**正式的表结构、实体类、SQLiteOpenHelper、DAO 接口与实现均由你自行设计与编写**：

```java
import android.database.sqlite.SQLiteDatabase;
import edu.hitsz.aircraftwar.android.network.PendingSolo;

final class LocalScores {
    static void create(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE local_solo (client_match_id TEXT PRIMARY KEY NOT NULL, " +
                "display_name TEXT NOT NULL, difficulty TEXT NOT NULL, score INTEGER NOT NULL, " +
                "finished_at_ms INTEGER NOT NULL, owner TEXT, server_record_id INTEGER)");
    }

    static void saveOnce(SQLiteDatabase db, PendingSolo result, String name) {
        db.execSQL("INSERT INTO local_solo (client_match_id, display_name, difficulty, score, " +
                "finished_at_ms, owner) SELECT ?, ?, ?, ?, ?, ? WHERE NOT EXISTS " +
                "(SELECT 1 FROM local_solo WHERE client_match_id = ?)",
                new Object[]{result.matchId, name, result.difficulty, result.score,
                        result.finishedAtMs, result.owner, result.matchId});
    }
}
```

### 3. 通过 DAO 模式实现保存、查询、排序和删除

- 对照《实验4.pdf》第 11、14、16 页和桌面版 DAO：定义统一的成绩 DAO 接口（与具体存储方式解耦），由 SQLite 实现类封装 `SQLiteOpenHelper` 和全部 SQL 操作，Activity 与 Adapter 只调用 DAO 接口。[桌面 DAO 对照](../legacy-desktop/src/edu/hitsz/dao) · [PendingSolo](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/PendingSolo.java)
- 按课件第 16 页实现核心 CRUD：
  - **保存（增）**：使用 `ContentValues` 配合 `insert(...)`（或带唯一约束的防重插入）写入单条成绩，检查返回值确认落库成功；批量写入可使用 `beginTransaction() → setTransactionSuccessful() → endTransaction()`。
  - **查询与排序（查）**：使用 `query(...)` 并在 `orderBy` 参数传入 `"score DESC"`（同分可追加完成时间与主键稳定排序），遍历 `Cursor` 构造列表后务必调用 `cursor.close()` 释放资源。
  - **删除（删）**：使用 `delete(table, whereClause, whereArgs)`，条件使用 `?` 占位符传参（如 `"_id=?"` 或 `"client_match_id=?"`）避免 SQL 注入。
- 数据库读写放在后台工作线程完成，成功后再切回主线程更新 UI；写入失败时保留原对局键和结果以便重试。

### 4. 用 ListView 与自定义 Adapter 展示并刷新排行榜

- 对照《实验4.pdf》第 4～10 页开发排行榜页面与单行 item 布局（展示排名、姓名/昵称、分数与行末删除按钮，可按课件高亮第一名）。
- 编写继承自 `BaseAdapter` 的自定义 Adapter，重写 `getCount()`、`getItem()`、`getItemId()` 和 `getView()`；在 `getView()` 中使用 `convertView` 复用机制和静态内部类 `ViewHolder` 缓存行控件，避免重复 `findViewById`。
- 在行内删除按钮点击事件中先调用 DAO 删除数据库记录，再同步移除或重新加载内存数据源，并在主线程调用 `adapter.notifyDataSetChanged()` 即时刷新列表（包括重新计算名次）。

### 5. 持久化与现场验收核对

- **离线端到端验收**：全程断网（不启动任何后端服务）完成至少两局不同分数的单机游戏，确认排行榜按分数降序显示；彻底杀掉应用进程后重新打开，核对历史成绩依然保留；点击删除其中一条记录，确认页面立即刷新；再次杀进程并重启应用，确认已删记录不再出现、其余记录完整保留。也可用 Android Studio 的 **View → Tool Windows → Device Explorer** 查看沙箱 `databases/` 目录下的 `.db` 文件（《实验4.pdf》第 13、15 页）。
- **中期现场讲解分工**：实验四的现场讲解由陈珂独立准备，需能结合自己的代码说明 SQLite 表结构、`SQLiteOpenHelper` 创建与升级、DAO 接口与实现、增删查排序方法，以及 `ListView + BaseAdapter`（含 `ViewHolder` 和 `notifyDataSetChanged`）的刷新链路。到这一步，前四次课程内容已有完整离线端到端演示路径。

## 过程提交、同步与课程材料

以下 Git 命令从仓库根目录执行，Windows 和 macOS 相同。在 Android 分支上提交，先检查暂存清单是否只包含这次需要的客户端文件。Core 或协议确需变更，与后端负责人在同一个 PR 说明调用影响。提交信息写本次真实改动；下面的提交说明只适用于实际完成该步时。

```sh
git status --short --branch
git add -- android-app/app/src
git diff --cached --stat
git commit -m "实验二：加载背景和飞机图片并显示静态画面"
git fetch origin
git merge origin/main
git push -u origin feature/android-course-client
```

在 GitHub 选择 Compare & pull request，base 用 `main`、compare 用 `feature/android-course-client`。也可运行 `gh pr create --base main --head feature/android-course-client --web`。后续在同一分支 `git fetch origin`、`git merge origin/main`，解决冲突后构建，再 `git push`。合并前由组员交叉检查。多人共用工作时保留原始提交和作者。

课程要求把过程代码提交 Gitee，结题报告截图所有提交日志。在团队获准的课程仓库执行；在 PowerShell 或终端，把下面的英文示例地址替换成老师或队伍提供的实际私有仓库地址。首次先检查现有远端及 Gitee 已有提交，保留双方分支历史。

```sh
git remote -v
git remote add gitee https://gitee.com/YOUR_TEAM/YOUR_COURSE_REPO.git
git fetch gitee
git push gitee HEAD:refs/heads/feature/android-course-client
git log --all --graph --decorate --oneline
```

按课堂要求在 Gitee 保留过程分支、合入课程指定分支并截全日志。每次求助 AI，当次记日期、任务、原本方案、提问、采纳或舍弃、本人修改、实测及提交号。已有工程的起点可引用原提交，已完成动作按真实作者和日期记录。

## 实验五、六再接联网

服务端与数据库由后端负责人维护。先按运行指南启动隔离服务，客户端 debug 构建设置 `aircraftServerBaseUrl`，模拟器用 `http://10.0.2.2:8080`，真机用可达的局域网源站，release 使用 HTTPS/WSS。Windows 可以直接用已启动的团队开发服务；本机隔离服务的 Shell 命令可在具备 Docker 的 Bash 环境运行。网络请求放工作线程。[运行指南](开发环境与运行指南.md) · [HTTP v2 / WS v3 权威报文与错误码](通信协议与成绩接口.md)

1. **游客。** 在工作线程调用 `GuestAccess.open(context, baseUrl, nickname)`，使用其私有持久化凭据，`me()` 核对同一游客。公开榜单可匿名查。换服务地址、401 或数据损坏时，明确提示并保留原归属。[GuestAccess](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/GuestAccess.java)
2. **房间。** `new BattleLink(guest, listener, context.getMainExecutor())` 串行交付页面回调。`reconnect()` 先调用 `close()` 取消这个实例的旧 socket，再建立新连接。新握手失败时该客户端已经断开。服务端 `RoomService.open` 的保护针对另一条仍健康的连接，只有新连接首帧入队成功才交出控制权。首份 STATE 到达后再允许操作，按 CREATE、JOIN、READY、START 的下行确认推进。[BattleLink](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network/BattleLink.java) · [服务端接管时序](Java后端源码指南.md)
3. **共享战场。** RUNNING 完整帧整份替换，按 `playerId` 着色，普通敌机和独立 `boss` 分别绘制。客户端只交 `move(x,y)` 方向和 `dash()`，松手 `move(0,0)`；同一 matchId 的权威 tick、HP、得分和结算来自服务端。掉线后按首帧重建，WAITING 重新准备，自愿退出发送 LEAVE 后再关闭。每个页面只持有一个活动连接。[双客户端实连样例](../tools/android-query-test/BattleLinkIntegrationTest.java)
4. **在线榜与个人历史。** `GuestAccess.leaderboard(baseUrl, "COOP", "MEDIUM", 0, 20)` 查公开榜，`guest.history("COOP", null, 0, 20)` 分页查本人。同一自然终局双方历史均找到该 `matchId` 后才确认落库。中止只展示原因。[查询样例](../tools/android-query-test/GuestQueryIntegrationTest.java)
5. **离线补传。** 本地未绑定的 SOLO 用 `row.bind(guest.playerId)` 返回值先入 DAO 事务，再 `guest.upload(bound)`。超时、503 或回执未存时复用原游客、原键和原内容。首次 201、重放 200 取得同一 `recordId`，409 保留冲突。COOP 由服务端入库。最终用两台设备核对同一 Boss、断线恢复和两条本人历史，再断网打一局验证本地榜、重启与幂等补传。[网络样例源码](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/network) · [协议](通信协议与成绩接口.md)
