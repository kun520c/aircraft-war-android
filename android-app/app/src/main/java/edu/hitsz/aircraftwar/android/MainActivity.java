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

import edu.hitsz.aircraftwar.android.online.OnlineLobbyActivity;
import edu.hitsz.aircraftwar.android.online.OnlineRankActivity;

/**
 * 主菜单页。
 *
 * <p>实验二直接进游戏；实验三改成先选难度；实验四加本地排行榜；
 * 实验五加「联机对战」和「在线排行榜」；之后加「修改昵称」（名称系统）。
 */
public class MainActivity extends Activity {

    private TextView playerView;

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
        root.addView(title, wrap(0));

        playerView = new TextView(this);
        playerView.setTextColor(0xFFFFD54F);
        playerView.setTextSize(16f);
        playerView.setGravity(Gravity.CENTER);
        root.addView(playerView, wrap(8));

        addButton(root, "单机闯关", DifficultyActivity.class);
        addButton(root, "联机对战", OnlineLobbyActivity.class);
        addButton(root, "本地排行榜", RankingActivity.class);
        addButton(root, "在线排行榜", OnlineRankActivity.class);
        addButton(root, "修改昵称", NameActivity.class);

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从「修改昵称」返回后立刻刷新显示
        playerView.setText("玩家：" + NameStore.get(this));
    }

    private void addButton(LinearLayout root, String label, final Class<?> target) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, target));
            }
        });
        root.addView(button, wrap(18));
    }

    private static LinearLayout.LayoutParams wrap(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = topMargin;
        params.gravity = Gravity.CENTER_HORIZONTAL;
        return params;
    }
}
