package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Switch;

import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 实验三、四：难度选择页。
 *
 * <p>要讲清楚的三件事：
 * <ol>
 *   <li><b>静态布局</b>：界面写在 {@code res/layout/activity_difficulty.xml}，
 *       代码里只 findViewById 和绑事件，做到"界面与逻辑分离"；</li>
 *   <li><b>页面跳转传参</b>：用 {@link Intent#putExtra} 把难度枚举名、音乐开关、
 *       玩家昵称传给 {@link SoloGameActivity}，目标页在 onCreate 里读回来；</li>
 *   <li><b>控件事件</b>：使用"基于监听"的事件模型（setOnClickListener）。</li>
 * </ol>
 *
 * <p>昵称用 {@link SharedPreferences} 记住，下次进来自动填上次用过的名字 ——
 * 这是"少量配置用键值对存储"的典型场景（与排行榜的结构化数据用 SQLite 形成对比）。
 */
public final class DifficultyActivity extends Activity {

    private static final String PREFS_NAME = "player";
    private static final String KEY_NICKNAME = "nickname";
    private static final String DEFAULT_NICKNAME = "玩家";

    private Switch soundSwitch;
    private EditText nameInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_difficulty);

        soundSwitch = findViewById(R.id.switch_sound);
        nameInput = findViewById(R.id.edit_name);

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        nameInput.setText(prefs.getString(KEY_NICKNAME, DEFAULT_NICKNAME));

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

    /**
     * 跳转到游戏页，并通过 Intent 携带三个参数。
     *
     * <p>难度用枚举名（EASY / MEDIUM / HARD）而不是序号，避免以后调整枚举顺序时
     * 两边的约定错位。
     */
    private void startGame(Difficulty difficulty) {
        String nickname = readNickname();

        Intent intent = new Intent(this, SoloGameActivity.class);
        intent.putExtra(SoloGameActivity.EXTRA_DIFFICULTY, difficulty.name());
        intent.putExtra(SoloGameActivity.EXTRA_SOUND_ENABLED, soundSwitch.isChecked());
        intent.putExtra(SoloGameActivity.EXTRA_PLAYER_NAME, nickname);
        startActivity(intent);
    }

    /** 读昵称：去空格，空的就退回默认值，并记住这次用的名字。 */
    private String readNickname() {
        String nickname = nameInput.getText().toString().trim();
        if (TextUtils.isEmpty(nickname)) {
            nickname = DEFAULT_NICKNAME;
        }
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_NICKNAME, nickname)
                .apply();
        return nickname;
    }
}
