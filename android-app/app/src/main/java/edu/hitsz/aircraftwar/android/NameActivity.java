package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import edu.hitsz.aircraftwar.android.network.GuestAccess;
import edu.hitsz.aircraftwar.android.score.SqliteScoreDao;

/**
 * 名称系统：修改自己的昵称。
 *
 * <p>保存时做三件事：
 * <ol>
 *   <li>通过 {@link NameStore} 校验（规则与服务端一致）并写入 SharedPreferences；</li>
 *   <li>把本地历史成绩的 display_name 一起改名（"所有玩家名称以该名称为准"）；</li>
 *   <li>调服务端 {@code PUT /api/v2/me/nickname} 改游客昵称 —— 在线榜/历史 JOIN guest_player 实时读昵称，
 *       所以以前的在线成绩也会跟着显示新名字。网络失败只保存本地，进联机大厅时会再自动同步。</li>
 * </ol>
 */
public final class NameActivity extends Activity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private EditText input;
    private TextView current;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_name);

        input = findViewById(R.id.edit_nickname);
        current = findViewById(R.id.tv_current_name);

        String name = NameStore.get(this);
        current.setText("当前昵称：" + name);
        input.setText(name);
        input.setSelection(name.length());

        ((Button) findViewById(R.id.btn_name_back)).setOnClickListener(v -> finish());
        ((Button) findViewById(R.id.btn_save_name)).setOnClickListener(v -> save());
    }

    private void save() {
        final String name = NameStore.normalize(input.getText().toString());
        if (name == null) {
            Toast.makeText(this,
                    "昵称须为 1–20 个汉字、英文字母、数字或下划线（不能有空格和表情）",
                    Toast.LENGTH_LONG).show();
            return;
        }

        NameStore.save(this, name);
        current.setText("当前昵称：" + name);
        input.setText(name);

        io.execute(() -> {
            final int renamed = new SqliteScoreDao(this).renameAll(name);
            boolean synced = false;
            try {
                GuestAccess guest = GuestAccess.open(getApplicationContext(),
                        BuildConfig.SERVER_BASE_URL, name);
                guest.updateNickname(name);
                synced = true;
            } catch (Exception ignored) {
                // 没联网 / 没配服务器：只保存本地，进联机大厅时会再同步一次
            }
            final boolean ok = synced;
            runOnUiThread(() -> {
                Toast.makeText(this, ok
                                ? "昵称已保存并同步到服务器（本地 " + renamed + " 条成绩已改名）"
                                : "昵称已保存到本机（联网后进联机大厅会自动同步）",
                        Toast.LENGTH_LONG).show();
                finish();
            });
        });
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}
