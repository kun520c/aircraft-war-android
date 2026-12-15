package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;

import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 实验三、四：难度选择页。
 *
 * <p>要讲清楚的三件事：
 * <ol>
 *   <li><b>静态布局</b>：界面写在 {@code res/layout/activity_difficulty.xml}；</li>
 *   <li><b>页面跳转传参</b>：用 {@link Intent#putExtra} 把难度、音乐开关、玩家昵称传给 {@link SoloGameActivity}；</li>
 *   <li><b>控件事件</b>：使用"基于监听"的事件模型（setOnClickListener）。</li>
 * </ol>
 *
 * <p>昵称来自名称系统 {@link NameStore}（在主菜单「修改昵称」里改），本页只展示，不再输入。
 */
public final class DifficultyActivity extends Activity {

    private Switch soundSwitch;
    private TextView playerNameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_difficulty);

        soundSwitch = findViewById(R.id.switch_sound);
        playerNameView = findViewById(R.id.tv_player_name);
        playerNameView.setText("玩家：" + NameStore.get(this));

        bindDifficulty(R.id.button_easy, Difficulty.EASY);
        bindDifficulty(R.id.button_medium, Difficulty.MEDIUM);
        bindDifficulty(R.id.button_hard, Difficulty.HARD);

        Button back = findViewById(R.id.button_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
    }

    private void bindDifficulty(int viewId, final Difficulty difficulty) {
        Button button = findViewById(viewId);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startGame(difficulty);
            }
        });
    }

    private void startGame(Difficulty difficulty) {
        Intent intent = new Intent(this, SoloGameActivity.class);
        intent.putExtra(SoloGameActivity.EXTRA_DIFFICULTY, difficulty.name());
        intent.putExtra(SoloGameActivity.EXTRA_SOUND_ENABLED, soundSwitch.isChecked());
        intent.putExtra(SoloGameActivity.EXTRA_PLAYER_NAME, NameStore.get(this));
        startActivity(intent);
    }
}
