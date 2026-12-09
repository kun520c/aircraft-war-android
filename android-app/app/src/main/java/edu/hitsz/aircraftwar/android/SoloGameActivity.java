package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Toast;

import edu.hitsz.aircraftwar.android.game.SoloRound;
import edu.hitsz.aircraftwar.android.music.GameAudio;
import edu.hitsz.aircraftwar.android.network.PendingSolo;
import edu.hitsz.aircraftwar.android.view.SoloGameView;
import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 单机游戏页。
 *
 * <p>{@link SoloRound} 由 Activity 持有，不跟着 Surface 走 —— Surface 重建时游戏继续，
 * 不会因为切后台再回来就重开一局。
 *
 * <p>实验三新增：接收难度选择页传来的两个参数（难度、音乐开关），
 * 并持有 {@link GameAudio} 负责整局的音乐与音效生命周期。
 */
public final class SoloGameActivity extends Activity implements SoloGameView.Listener {

    /** 难度选择页通过这个 key 传 {@code Difficulty.name()}。 */
    public static final String EXTRA_DIFFICULTY = "extra_difficulty";
    /** 难度选择页通过这个 key 传音乐开关（boolean）。 */
    public static final String EXTRA_SOUND_ENABLED = "extra_sound_enabled";

    private SoloRound round;
    private GameAudio audio;
    private SoloGameView gameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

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
        super.onDestroy();
    }

    /** 主线程回调，由 {@link SoloGameView} 用 Handler 递过来，保证只调用一次。 */
    @Override
    public void onGameOver(PendingSolo result) {
        // 实验四在这里把 result 交给 SQLite DAO 落库并跳转排行榜；实验三先提示分数并退出
        int score = result == null ? 0 : result.score;
        Toast.makeText(this, "本局结束，得分 " + score, Toast.LENGTH_LONG).show();
        finish();
    }
}
