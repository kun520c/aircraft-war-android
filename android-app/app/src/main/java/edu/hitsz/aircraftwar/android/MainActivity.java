package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 主菜单页。
 *
 * <p>实验二时这里直接进游戏（默认中等）；实验三改成先选难度；
 * 实验四再加一个「排行榜」入口。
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
        hint.setText("软件构造实践 · 飞机大战");
        hint.setTextColor(Color.GRAY);
        hint.setTextSize(16f);
        hint.setGravity(Gravity.CENTER);
        root.addView(hint, wrap());

        Button start = new Button(this);
        start.setText("开始游戏");
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 实验三：先进入难度选择页，由它带着参数跳转到游戏页
                startActivity(new Intent(MainActivity.this, DifficultyActivity.class));
            }
        });
        root.addView(start, wrap());

        Button ranking = new Button(this);
        ranking.setText("排行榜");
        ranking.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 实验四：本地 SQLite 排行榜
                startActivity(new Intent(MainActivity.this, RankingActivity.class));
            }
        });
        root.addView(ranking, wrap());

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
