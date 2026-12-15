package edu.hitsz.aircraftwar.android.online;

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

import org.json.JSONArray;
import org.json.JSONObject;

import edu.hitsz.aircraftwar.android.MainActivity;
import edu.hitsz.aircraftwar.android.R;

/**
 * 联机结算页：展示 ENDED 状态。
 *
 * <p>ENDED 的字段含义（docs/通信协议与成绩接口.md）：
 * <ul>
 *   <li>outcome：VICTORY / DEFEAT / COMPLETED / ABORTED；</li>
 *   <li>reason：BOSS_DEFEATED / ALL_PLAYERS_DOWN / TIME_LIMIT / LEFT / RECONNECT_TIMEOUT / STEP_FAILED / SHUTDOWN；</li>
 *   <li>leaderboardEligible：只有自然终局（不中止）的成绩才入在线榜。</li>
 * </ul>
 */
public final class OnlineResultActivity extends Activity {

    public static final String EXTRA_STATE = "extra_state";
    public static final String EXTRA_ME = "extra_me";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_online_result);

        TextView title = findViewById(R.id.tv_result_title);
        TextView reason = findViewById(R.id.tv_result_reason);
        TextView scores = findViewById(R.id.tv_result_scores);
        TextView eligible = findViewById(R.id.tv_result_eligible);

        String raw = getIntent().getStringExtra(EXTRA_STATE);
        String me = getIntent().getStringExtra(EXTRA_ME);
        String outcome = "";
        String why = "";
        String difficulty = "";
        String matchId = "";
        boolean listed = false;
        try {
            JSONObject state = new JSONObject(raw == null ? "{}" : raw);
            outcome = state.optString("outcome");
            why = state.optString("reason");
            listed = state.optBoolean("leaderboardEligible");
            difficulty = state.optString("difficulty", "");
            matchId = state.optString("matchId", "");
            StringBuilder sb = new StringBuilder();
            JSONArray players = state.optJSONArray("players");
            if (players != null) {
                for (int i = 0; i < players.length(); i++) {
                    JSONObject p = players.optJSONObject(i);
                    if (p == null) {
                        continue;
                    }
                    sb.append(me != null && me.equals(p.optString("playerId")) ? "你" : "队友")
                            .append("：").append(p.optInt("score")).append(" 分\n");
                }
            }
            scores.setText(sb.toString().trim());
            reason.setText("结束原因：" + reasonLabel(why) + "（" + why + "）");
        } catch (Exception failure) {
            reason.setText("结算数据解析失败");
        }

        title.setText(outcomeLabel(outcome));
        title.setTextColor("VICTORY".equals(outcome) ? 0xFFFFD54F
                : "DEFEAT".equals(outcome) ? 0xFFFF5252 : Color.WHITE);
        eligible.setText(listed ? "本局已计入在线排行榜" : "本局为中止/不计入排行榜");

        // 记住刚打的难度：下次从主菜单进「在线排行榜」默认就是它
        final String playedDifficulty = difficulty;
        final String playedMatchId = matchId;
        if (!playedDifficulty.isEmpty()) {
            getSharedPreferences(OnlineRankActivity.PREFS, MODE_PRIVATE).edit()
                    .putString(OnlineRankActivity.KEY_LAST_MODE, "COOP")
                    .putString(OnlineRankActivity.KEY_LAST_DIFFICULTY, playedDifficulty)
                    .apply();
        }

        ((Button) findViewById(R.id.btn_result_lobby)).setOnClickListener(v -> {
            startActivity(new Intent(this, OnlineLobbyActivity.class));
            finish();
        });
        ((Button) findViewById(R.id.btn_result_rank)).setOnClickListener(v -> {
            // 带着刚打完的难度/本局 matchId 去排行榜：自动选中对应榜单并等待异步成绩落库
            Intent rank = new Intent(this, OnlineRankActivity.class);
            rank.putExtra(OnlineRankActivity.EXTRA_MODE, "COOP");
            if (!playedDifficulty.isEmpty()) {
                rank.putExtra(OnlineRankActivity.EXTRA_DIFFICULTY, playedDifficulty);
            }
            if (!playedMatchId.isEmpty()) {
                rank.putExtra(OnlineRankActivity.EXTRA_MATCH_ID, playedMatchId);
            }
            startActivity(rank);
            finish();
        });
        ((Button) findViewById(R.id.btn_result_home)).setOnClickListener(v -> {
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
            finish();
        });
    }

    private static String outcomeLabel(String outcome) {
        switch (outcome == null ? "" : outcome) {
            case "VICTORY":
                return "胜利";
            case "DEFEAT":
                return "失败";
            case "COMPLETED":
                return "完成";
            case "ABORTED":
                return "对局中止";
            default:
                return "对局结束";
        }
    }

    private static String reasonLabel(String reason) {
        switch (reason == null ? "" : reason) {
            case "BOSS_DEFEATED":
                return "击败 Boss";
            case "ALL_PLAYERS_DOWN":
                return "两名玩家全部阵亡";
            case "TIME_LIMIT":
                return "简单模式限时结束";
            case "LEFT":
                return "有玩家中途退出";
            case "RECONNECT_TIMEOUT":
                return "掉线未在宽限期内重连";
            case "STEP_FAILED":
                return "服务端推进异常";
            case "SHUTDOWN":
                return "服务端关闭";
            default:
                return "未知原因";
        }
    }
}
