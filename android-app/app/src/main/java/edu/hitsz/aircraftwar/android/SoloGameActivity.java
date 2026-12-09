package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.WindowManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import edu.hitsz.aircraftwar.android.game.SoloRound;
import edu.hitsz.aircraftwar.android.music.GameAudio;
import edu.hitsz.aircraftwar.android.network.PendingSolo;
import edu.hitsz.aircraftwar.android.score.ScoreRecord;
import edu.hitsz.aircraftwar.android.score.SqliteScoreDao;
import edu.hitsz.aircraftwar.android.view.SoloGameView;
import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 单机游戏页。
 *
 * <p>{@link SoloRound} 由 Activity 持有，不跟着 Surface 走 —— Surface 重建时游戏继续，
 * 不会因为切后台再回来就重开一局。
 *
 * <p>实验三：接收难度、音乐开关，持有 {@link GameAudio}。
 * <p>实验四：终局时把成绩写进 SQLite，然后跳到排行榜页。
 */
public final class SoloGameActivity extends Activity implements SoloGameView.Listener {

    /** 难度选择页通过这个 key 传 {@code Difficulty.name()}。 */
    public static final String EXTRA_DIFFICULTY = "extra_difficulty";
    /** 难度选择页通过这个 key 传音乐开关（boolean）。 */
    public static final String EXTRA_SOUND_ENABLED = "extra_sound_enabled";
    /** 难度选择页通过这个 key 传玩家昵称。 */
    public static final String EXTRA_PLAYER_NAME = "extra_player_name";

    /** 数据库写盘用单线程池：不占主线程，也不会并发写同一个表。 */
    private final ExecutorService dbExecutor = Executors.newSingleThreadExecutor();

    private SoloRound round;
    private GameAudio audio;
    private SoloGameView gameView;
    private SqliteScoreDao scoreDao;
    private String playerName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        playerName = getIntent().getStringExtra(EXTRA_PLAYER_NAME);
        if (TextUtils.isEmpty(playerName)) {
            playerName = "玩家";
        }

        scoreDao = new SqliteScoreDao(this);
        round = new SoloRound(readDifficulty());
        audio = new GameAudio(this, readSoundEnabled());
        gameView = new SoloGameView(this, round, audio, this);
        setContentView(gameView);

        // 进入页面就开始播普通 BGM（Boss 出场时由事件切换到 Boss BGM）
        audio.start();
    }

    private Difficulty readDifficulty() {
        String name = getIntent().getStringExtra(EXTRA_DIFFICULTY);
        if (name != null) {
            try {
                return Difficulty.valueOf(name);
            } catch (IllegalArgumentException ignored) {
                // 传了非法值就退回中等，不让页面直接崩
            }
        }
        return Difficulty.MEDIUM;
    }

    private boolean readSoundEnabled() {
        // 默认开声音；只有明确传了 false 才静音
        return getIntent().getBooleanExtra(EXTRA_SOUND_ENABLED, true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        gameView.onResume();
        audio.onResume();
    }

    @Override
    protected void onPause() {
        // 先停游戏线程，再停音频
        gameView.onPause();
        audio.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        gameView.release();
        audio.release();
        dbExecutor.shutdown();
        super.onDestroy();
    }

    /**
     * 终局：先落库，再跳排行榜。
     *
     * <p>由 {@link SoloGameView} 用 Handler 递到主线程，保证只调用一次。
     * 写库放到后台线程（磁盘 I/O 不能占主线程），写完再回主线程跳页面。
     */
    @Override
    public void onGameOver(PendingSolo result) {
        if (result == null) {
            finish();
            return;
        }

        final ScoreRecord record = ScoreRecord.create(
                result.matchId,
                playerName,
                result.difficulty,
                result.score,
                result.finishedAtMs,
                result.owner);

        dbExecutor.execute(new Runnable() {
            @Override
            public void run() {
                // client_match_id 有唯一约束，重复回调不会写出两行
                scoreDao.insert(record);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        startActivity(new Intent(SoloGameActivity.this, RankingActivity.class));
                        finish();
                    }
                });
            }
        });
    }
}
