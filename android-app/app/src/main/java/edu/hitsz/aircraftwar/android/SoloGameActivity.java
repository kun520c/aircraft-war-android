package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Toast;

import edu.hitsz.aircraftwar.android.game.SoloRound;
import edu.hitsz.aircraftwar.android.network.PendingSolo;
import edu.hitsz.aircraftwar.android.view.SoloGameView;
import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 单机游戏页。
 *
 * <p>{@link SoloRound} 由 Activity 持有，不跟着 Surface 走 —— Surface 重建时游戏继续，
 * 不会因为切后台再回来就重开一局。
 */
public final class SoloGameActivity extends Activity implements SoloGameView.Listener {

    /** 实验三的难度菜单通过这个 key 传 {@code Difficulty.name()}。 */
    public static final String EXTRA_DIFFICULTY = "extra_difficulty";

    private SoloRound round;
    private SoloGameView gameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        round = new SoloRound(readDifficulty());
        gameView = new SoloGameView(this, round, this);
        setContentView(gameView);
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

    @Override
    protected void onResume() {
        super.onResume();
        gameView.onResume();
    }

    @Override
    protected void onPause() {
        gameView.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        gameView.release();
        super.onDestroy();
    }

    /** 主线程回调，由 {@link SoloGameView} 用 Handler 递过来，保证只调用一次。 */
    @Override
    public void onGameOver(PendingSolo result) {
        // 实验四在这里把 result 交给 SQLite DAO 落库；实验二先提示分数并退出
        int score = result == null ? 0 : result.score;
        Toast.makeText(this, "本局结束，得分 " + score, Toast.LENGTH_LONG).show();
        finish();
    }
}
