package edu.hitsz.aircraftwar.android.online;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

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
 *
 * <p>从结算页进来时（{@link #EXTRA_DIFFICULTY}/{@link #EXTRA_MODE}/{@link #EXTRA_MATCH_ID}）：
 * 自动选中刚打完的模式与难度；因为服务端是<b>异步</b>写库，刚结束那一下榜单可能还没更新，
 * 页面会自动重试刷新几次直到看到本局 matchId（或超时）。上次选择也会记住，
 * 从主菜单进来时默认就是上次玩的难度。
 */
public final class OnlineRankActivity extends Activity {

    public static final String EXTRA_MODE = "extra_rank_mode";
    public static final String EXTRA_DIFFICULTY = "extra_rank_difficulty";
    public static final String EXTRA_MATCH_ID = "extra_rank_match_id";

    public static final String PREFS = "online_rank";
    public static final String KEY_LAST_MODE = "last_mode";
    public static final String KEY_LAST_DIFFICULTY = "last_difficulty";
    private static final int MAX_RETRY = 5;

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
    private boolean destroyed = false;

    /** 刚打完的那一局：榜单里还没看到它就自动重试刷新。 */
    private String pendingMatchId;
    private String pendingMode;
    private String pendingDifficulty;
    private int retryCount = 0;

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

        // 预选：从结算页来 → 用刚打完的模式/难度；否则用上次选择（默认双人榜 + 普通）。
        Intent intent = getIntent();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String wantMode = intent.getStringExtra(EXTRA_MODE);
        String wantDifficulty = intent.getStringExtra(EXTRA_DIFFICULTY);
        if (wantMode == null) {
            wantMode = prefs.getString(KEY_LAST_MODE, "COOP");
        }
        if (wantDifficulty == null) {
            wantDifficulty = prefs.getString(KEY_LAST_DIFFICULTY, "MEDIUM");
        }
        modeSpinner.setSelection(indexOf(modeValues, wantMode, 1));
        difficultySpinner.setSelection(indexOf(difficultyValues, wantDifficulty, 1));

        pendingMatchId = intent.getStringExtra(EXTRA_MATCH_ID);
        pendingMode = modeValues[modeSpinner.getSelectedItemPosition()];
        pendingDifficulty = difficultyValues[difficultySpinner.getSelectedItemPosition()];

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

    private static int indexOf(String[] values, String value, int fallback) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) {
                return i;
            }
        }
        return fallback;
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
        if (destroyed || loading) {
            return;
        }
        loading = true;
        statusView.setText("加载中…");
        final String baseUrl = BuildConfig.SERVER_BASE_URL;
        final String mode = modeValues[modeSpinner.getSelectedItemPosition()];
        final String difficulty = difficultyValues[difficultySpinner.getSelectedItemPosition()];
        final boolean history = historyMode;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_LAST_MODE, mode)
                .putString(KEY_LAST_DIFFICULTY, difficulty)
                .apply();

        io.execute(() -> {
            try {
                final JSONArray rows;
                if (history) {
                    SharedPreferences prefs = getSharedPreferences("player", MODE_PRIVATE);
                    GuestAccess guest = GuestAccess.open(getApplicationContext(), baseUrl,
                            prefs.getString("nickname", "玩家"));
                    rows = guest.history(mode, difficulty, 0, 20);
                } else {
                    rows = GuestAccess.leaderboard(baseUrl, mode, difficulty, 0, 20);
                }
                runOnUiThread(() -> onLoaded(history, mode, difficulty, rows));
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    loading = false;
                    statusView.setText("加载失败：" + failure.getMessage());
                });
            }
        });
    }

    private void onLoaded(boolean history, String mode, String difficulty, JSONArray rows) {
        if (destroyed) {
            return;
        }
        loading = false;
        adapter.setItems(rows);
        adapter.notifyDataSetChanged();

        // 刚结束的对局：服务端异步写库，可能还没出现在榜里 → 自动再刷几次
        boolean waitingForNewScore = !history && pendingMatchId != null
                && pendingMode.equals(mode) && pendingDifficulty.equals(difficulty);
        if (waitingForNewScore && containsMatch(rows, pendingMatchId)) {
            pendingMatchId = null;
            waitingForNewScore = false;
        }
        if (waitingForNewScore && retryCount < MAX_RETRY) {
            retryCount++;
            statusView.setText("本局成绩正在写入服务器，自动刷新 " + retryCount + "/" + MAX_RETRY + " …");
            statusView.postDelayed(this::load, 1000);
        } else {
            statusView.setText(rows.length() == 0 ? "暂无记录" : "共 " + rows.length() + " 条");
        }
    }

    private static boolean containsMatch(JSONArray rows, String matchId) {
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && matchId.equals(row.optString("matchId"))) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        io.shutdownNow();
        super.onDestroy();
    }
}
