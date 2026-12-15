package edu.hitsz.aircraftwar.android.online;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import edu.hitsz.aircraftwar.android.BuildConfig;
import edu.hitsz.aircraftwar.android.R;
import edu.hitsz.aircraftwar.android.network.GuestAccess;

/**
 * 在线排行榜 & 个人历史（实验五第二项网络功能）。
 *
 * <p>公开榜走 {@code GET /api/v2/leaderboards}（无需登录，匿名可看）；
 * 我的历史走 {@code GET /api/v2/me/matches}（需要游客 Bearer 凭据）。
 * 两者返回的 JSON 字段一样，都由 {@link OnlineScoreAdapter} 展示。
 */
public final class OnlineRankActivity extends Activity {

    private final String[] modeNames = {"单人榜", "双人榜"};
    private final String[] modeValues = {"SOLO", "COOP"};
    private final String[] difficultyNames = {"简单", "普通", "困难"};
    private final String[] difficultyValues = {"EASY", "MEDIUM", "HARD"};

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private OnlineScoreAdapter adapter;
    private Spinner modeSpinner, difficultySpinner;
    private TextView statusView;
    private ListView listView;
    private Button publicButton, mineButton;
    private boolean historyMode = false;
    private boolean loading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_online_rank);

        modeSpinner = findViewById(R.id.spinner_mode);
        difficultySpinner = findViewById(R.id.spinner_difficulty_online);
        statusView = findViewById(R.id.tv_online_rank_status);
        listView = findViewById(R.id.lv_online_rank);
        publicButton = findViewById(R.id.btn_public_rank);
        mineButton = findViewById(R.id.btn_my_history);

        ArrayAdapter<String> modeAdapter = new ArrayAdapter<>(this, R.layout.item_spinner_white, modeNames);
        modeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        modeSpinner.setAdapter(modeAdapter);
        ArrayAdapter<String> difficultyAdapter = new ArrayAdapter<>(this, R.layout.item_spinner_white, difficultyNames);
        difficultyAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        difficultySpinner.setAdapter(difficultyAdapter);
        modeSpinner.setSelection(1);   // 默认双人榜
        difficultySpinner.setSelection(1);   // 默认普通难度

        adapter = new OnlineScoreAdapter(this);
        listView.setAdapter(adapter);

        publicButton.setOnClickListener(v -> switchMode(false));
        mineButton.setOnClickListener(v -> switchMode(true));
        findViewById(R.id.btn_online_rank_refresh).setOnClickListener(v -> load());
        findViewById(R.id.btn_online_rank_back).setOnClickListener(v -> finish());

        // 切换模式/难度后自动重新加载，不需要再点刷新
        android.widget.AdapterView.OnItemSelectedListener onChange =
                new android.widget.AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                        load();
                    }

                    @Override
                    public void onNothingSelected(android.widget.AdapterView<?> parent) {
                    }
                };
        modeSpinner.setOnItemSelectedListener(onChange);
        difficultySpinner.setOnItemSelectedListener(onChange);
        switchMode(false);
    }

    private void switchMode(boolean history) {
        historyMode = history;
        publicButton.setEnabled(history);
        mineButton.setEnabled(!history);
        publicButton.setAlpha(history ? 1f : 0.5f);
        mineButton.setAlpha(history ? 0.5f : 1f);
        load();
    }

    private void load() {
        if (loading) {
            return;
        }
        loading = true;
        statusView.setText("加载中…");
        final String baseUrl = BuildConfig.SERVER_BASE_URL;
        final String mode = modeValues[modeSpinner.getSelectedItemPosition()];
        final String difficulty = difficultyValues[difficultySpinner.getSelectedItemPosition()];
        final boolean history = historyMode;

        io.execute(() -> {
            try {
                final JSONArray rows;
                if (history) {
                    SharedPreferences prefs = getSharedPreferences("player", Context.MODE_PRIVATE);
                    GuestAccess guest = GuestAccess.open(getApplicationContext(), baseUrl,
                            prefs.getString("nickname", "玩家"));
                    rows = guest.history(mode, difficulty, 0, 20);
                } else {
                    rows = GuestAccess.leaderboard(baseUrl, mode, difficulty, 0, 20);
                }
                runOnUiThread(() -> {
                    loading = false;
                    adapter.setItems(rows);
                    adapter.notifyDataSetChanged();
                    statusView.setText(rows.length() == 0 ? "暂无记录" : "共 " + rows.length() + " 条");
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    loading = false;
                    statusView.setText("加载失败：" + failure.getMessage());
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}
