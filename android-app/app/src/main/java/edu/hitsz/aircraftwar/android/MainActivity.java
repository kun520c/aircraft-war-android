package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 启动页。实验二先用一个「开始游戏」按钮进入单机战场；
 * 实验三会把它换成三档难度选择 + 音乐开关 + 排行榜入口（届时改用 res/layout 的 XML 布局）。
 */
public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.BLACK);

        TextView title = new TextView(this);
        title.setText(getString(R.string.app_name));
        title.setTextColor(Color.WHITE);
        title.setTextSize(32f);
        title.setGravity(Gravity.CENTER);
        root.addView(title, wrap());

        TextView hint = new TextView(this);
        hint.setText("实验二 · 单机战场");
        hint.setTextColor(Color.GRAY);
        hint.setTextSize(16f);
        hint.setGravity(Gravity.CENTER);
        root.addView(hint, wrap());

        Button start = new Button(this);
        start.setText("开始游戏");
        start.setOnClickListener(view -> {
            Intent intent = new Intent(this, SoloGameActivity.class);
            intent.putExtra(SoloGameActivity.EXTRA_DIFFICULTY, Difficulty.MEDIUM.name());
            startActivity(intent);
        });
        root.addView(start, wrap());

        setContentView(root);
    }

    private static LinearLayout.LayoutParams wrap() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = 24;
        params.gravity = Gravity.CENTER_HORIZONTAL;
        return params;
    }
}
