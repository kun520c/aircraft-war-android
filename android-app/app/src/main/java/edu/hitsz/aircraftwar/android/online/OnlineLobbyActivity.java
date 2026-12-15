package edu.hitsz.aircraftwar.android.online;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import edu.hitsz.aircraftwar.android.BuildConfig;
import edu.hitsz.aircraftwar.android.NameStore;
import edu.hitsz.aircraftwar.android.R;
import edu.hitsz.aircraftwar.android.network.BattleLink;
import edu.hitsz.aircraftwar.android.network.GuestAccess;
import edu.hitsz.aircraftwar.android.score.SqliteScoreDao;

/**
 * 实验五：联机大厅 + 双人共享战场（同一个 Activity、同一条 WebSocket）。
 *
 * <p><b>为什么不能拆成两个 Activity</b>：新版协议规定「每个游客只允许一条活动连接，
 * 新连接从 IDLE 开始；掉线即结束房间」。如果收到 RUNNING 后关掉大厅连接再跳到一个
 * 新 Activity 重新握手，服务端会按掉线处理、房间直接解散。所以大厅与战斗必须共用
 * 这一条 {@link BattleLink}：收到 RUNNING 时只做 {@code setContentView(battleView)}。
 *
 * <p>状态机：IDLE → WAITING → RUNNING → ENDED；掉线后再次 {@code connect()} 从大厅重来。
 */
public final class OnlineLobbyActivity extends Activity implements BattleLink.Listener, OnlineBattleView.Controller {

    private static final String PREFS_NAME = "player";
    private static final String KEY_NICKNAME = "nickname";
    private static final String DEFAULT_NICKNAME = "玩家";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final String[] difficultyNames = {"简单", "普通", "困难"};
    private final String[] difficultyValues = {"EASY", "MEDIUM", "HARD"};

    private View lobbyRoot;
    private TextView statusView, roomView, membersView, uploadView;
    private LinearLayout idlePanel, waitingPanel;
    private Button readyButton, startButton, reconnectButton, createButton, joinButton, leaveButton;
    private EditText roomInput;
    private Spinner difficultySpinner;

    private GuestAccess guest;
    private BattleLink link;
    private String roomId;
    private String matchId;
    private boolean myReady;
    private boolean connected;
    private boolean destroyed;
    private boolean battleMode;
    private OnlineBattleView battleView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        lobbyRoot = getLayoutInflater().inflate(R.layout.activity_online_lobby, null);
        setContentView(lobbyRoot);

        statusView = findViewById(R.id.tv_online_status);
        roomView = findViewById(R.id.tv_room);
        membersView = findViewById(R.id.tv_members);
        uploadView = findViewById(R.id.tv_upload);
        idlePanel = findViewById(R.id.panel_idle);
        waitingPanel = findViewById(R.id.panel_waiting);
        readyButton = findViewById(R.id.btn_ready);
        startButton = findViewById(R.id.btn_start);
        reconnectButton = findViewById(R.id.btn_reconnect);
        createButton = findViewById(R.id.btn_create);
        joinButton = findViewById(R.id.btn_join);
        leaveButton = findViewById(R.id.btn_leave);
        roomInput = findViewById(R.id.edit_room);
        difficultySpinner = findViewById(R.id.spinner_difficulty);

        ArrayAdapter<String> difficultyAdapter = new ArrayAdapter<>(this,
                R.layout.item_spinner_white, difficultyNames);
        difficultyAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        difficultySpinner.setAdapter(difficultyAdapter);

        createButton.setOnClickListener(v -> send("CREATE", difficultyObject()));
        joinButton.setOnClickListener(v -> {
            String code = roomInput.getText().toString().trim();
            if (TextUtils.isEmpty(code)) {
                toast("请输入房号");
                return;
            }
            JSONObject fields = new JSONObject();
            try {
                fields.put("roomId", code);
            } catch (JSONException ignored) {
            }
            send("JOIN", fields);
        });
        readyButton.setOnClickListener(v -> {
            if (roomId == null) {
                return;
            }
            JSONObject fields = new JSONObject();
            try {
                fields.put("roomId", roomId).put("ready", !myReady);
            } catch (JSONException ignored) {
            }
            send("READY", fields);
        });
        startButton.setOnClickListener(v -> {
            if (roomId == null) {
                return;
            }
            JSONObject fields = new JSONObject();
            try {
                fields.put("roomId", roomId);
            } catch (JSONException ignored) {
            }
            send("START", fields);
        });
        leaveButton.setOnClickListener(v -> {
            if (roomId == null) {
                return;
            }
            JSONObject fields = new JSONObject();
            try {
                fields.put("roomId", roomId);
            } catch (JSONException ignored) {
            }
            send("LEAVE", fields);
        });
        reconnectButton.setOnClickListener(v -> connectLink());
        findViewById(R.id.btn_online_back).setOnClickListener(v -> finish());

        statusView.setText("正在连接服务器…");
        connectGuest();
    }

    private JSONObject difficultyObject() {
        JSONObject fields = new JSONObject();
        try {
            fields.put("difficulty", difficultyValues[difficultySpinner.getSelectedItemPosition()]);
        } catch (JSONException ignored) {
        }
        return fields;
    }

    // ---------------------------------------------------------- 游客与连接

    private void connectGuest() {
        final String baseUrl = BuildConfig.SERVER_BASE_URL;
        if (TextUtils.isEmpty(baseUrl)) {
            statusView.setText("未配置服务器地址：请用 -PaircraftServerBaseUrl=… 构建（模拟器用 http://10.0.2.2:8080）");
            return;
        }
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        final String nickname = NameStore.get(this);
        io.execute(() -> {
            try {
                final GuestAccess opened = GuestAccess.open(getApplicationContext(), baseUrl, nickname);
                try {
                    // 名称系统：进大厅时把本地昵称同步到服务端（改名页没联网时在这里补一次，幂等）
                    opened.updateNickname(nickname);
                } catch (Exception ignored) {
                    // 同步失败不阻塞连接；下次进大厅还会再试
                }
                runOnUiThread(() -> onGuestReady(opened));
            } catch (Exception failure) {
                runOnUiThread(() -> statusView.setText("连接失败：" + failure.getMessage()));
            }
        });
    }

    private void onGuestReady(GuestAccess opened) {
        guest = opened;
        link = new BattleLink(opened, this, getMainExecutor());
        connectLink();
        uploadPending();
    }

    private void connectLink() {
        connected = false;
        statusView.setText("正在连接…");
        reconnectButton.setVisibility(View.GONE);
        if (link != null) {
            link.connect();
        }
    }

    private void uploadPending() {
        final GuestAccess g = guest;
        io.execute(() -> {
            ScoreUploader.Result result = ScoreUploader.uploadPending(new SqliteScoreDao(this), g);
            runOnUiThread(() -> uploadView.setText(result.failed == 0
                    ? "离线成绩补传：成功 " + result.uploaded + " 条"
                    : "离线成绩补传：成功 " + result.uploaded + " 条，失败 " + result.failed + " 条（下次再试）"));
        });
    }

    private void send(String type, JSONObject fields) {
        if (link == null || !connected) {
            toast("尚未连接");
            return;
        }
        try {
            if (!link.send(type, fields)) {
                toast("连接尚未就绪");
            }
        } catch (JSONException ignored) {
        }
    }

    // ---------------------------------------------------------- BattleLink.Listener

    @Override
    public void state(JSONObject message, boolean first) {
        connected = true;
        reconnectButton.setVisibility(View.GONE);
        String phase = message.optString("phase");
        if ("IDLE".equals(phase)) {
            leaveBattleUi();
            roomId = null;
            matchId = null;
            myReady = false;
            idlePanel.setVisibility(View.VISIBLE);
            waitingPanel.setVisibility(View.GONE);
            statusView.setText("空闲 · 可创建或加入房间");
        } else if ("WAITING".equals(phase)) {
            leaveBattleUi();
            roomId = message.optString("roomId");
            matchId = null;
            idlePanel.setVisibility(View.GONE);
            waitingPanel.setVisibility(View.VISIBLE);
            renderWaiting(message);
        } else if ("RUNNING".equals(phase)) {
            matchId = message.optString("matchId");
            enterBattle(message);
        } else if ("ENDED".equals(phase)) {
            closeLink();
            Intent intent = new Intent(this, OnlineResultActivity.class);
            intent.putExtra(OnlineResultActivity.EXTRA_STATE, message.toString());
            intent.putExtra(OnlineResultActivity.EXTRA_ME, guest == null ? null : guest.playerId);
            startActivity(intent);
            finish();
        }
    }

    private void enterBattle(JSONObject message) {
        if (!battleMode) {
            battleMode = true;
            battleView = new OnlineBattleView(this, guest == null ? null : guest.playerId, this);
            setContentView(battleView);
        }
        battleView.setFrame(BattleFrame.parse(message));
    }

    /** 从战斗画面切回大厅界面（掉线 / 被退回 IDLE 时）。 */
    private void leaveBattleUi() {
        if (!battleMode) {
            return;
        }
        battleMode = false;
        if (battleView != null) {
            battleView.release();
            battleView = null;
        }
        setContentView(lobbyRoot);
        statusView = lobbyRoot.findViewById(R.id.tv_online_status);
        roomView = lobbyRoot.findViewById(R.id.tv_room);
        membersView = lobbyRoot.findViewById(R.id.tv_members);
        uploadView = lobbyRoot.findViewById(R.id.tv_upload);
        idlePanel = lobbyRoot.findViewById(R.id.panel_idle);
        waitingPanel = lobbyRoot.findViewById(R.id.panel_waiting);
        readyButton = lobbyRoot.findViewById(R.id.btn_ready);
        startButton = lobbyRoot.findViewById(R.id.btn_start);
        reconnectButton = lobbyRoot.findViewById(R.id.btn_reconnect);
        createButton = lobbyRoot.findViewById(R.id.btn_create);
        joinButton = lobbyRoot.findViewById(R.id.btn_join);
        leaveButton = lobbyRoot.findViewById(R.id.btn_leave);
        roomInput = lobbyRoot.findViewById(R.id.edit_room);
        difficultySpinner = lobbyRoot.findViewById(R.id.spinner_difficulty);
        bindActions();
    }

    private void bindActions() {
        createButton.setOnClickListener(v -> send("CREATE", difficultyObject()));
        joinButton.setOnClickListener(v -> {
            String code = roomInput.getText().toString().trim();
            if (TextUtils.isEmpty(code)) {
                toast("请输入房号");
                return;
            }
            JSONObject fields = new JSONObject();
            try {
                fields.put("roomId", code);
            } catch (JSONException ignored) {
            }
            send("JOIN", fields);
        });
        readyButton.setOnClickListener(v -> {
            if (roomId == null) return;
            JSONObject fields = new JSONObject();
            try {
                fields.put("roomId", roomId).put("ready", !myReady);
            } catch (JSONException ignored) {
            }
            send("READY", fields);
        });
        startButton.setOnClickListener(v -> {
            if (roomId == null) return;
            JSONObject fields = new JSONObject();
            try {
                fields.put("roomId", roomId);
            } catch (JSONException ignored) {
            }
            send("START", fields);
        });
        leaveButton.setOnClickListener(v -> {
            if (roomId == null) return;
            JSONObject fields = new JSONObject();
            try {
                fields.put("roomId", roomId);
            } catch (JSONException ignored) {
            }
            send("LEAVE", fields);
        });
        reconnectButton.setOnClickListener(v -> connectLink());
    }

    private void renderWaiting(JSONObject message) {
        String host = message.optString("hostPlayerId");
        statusView.setText("等待中 · 房间 " + roomId);
        roomView.setText("房号：" + roomId);
        JSONArray members = message.optJSONArray("members");
        StringBuilder sb = new StringBuilder();
        boolean allReady = true;
        int count = 0;
        myReady = false;
        if (members != null) {
            for (int i = 0; i < members.length(); i++) {
                JSONObject m = members.optJSONObject(i);
                if (m == null) continue;
                count++;
                String id = m.optString("playerId");
                boolean ready = m.optBoolean("ready");
                boolean online = m.optBoolean("online");
                boolean me = guest != null && guest.playerId.equals(id);
                if (me) myReady = ready;
                allReady &= ready && online;
                if (sb.length() > 0) sb.append('\n');
                sb.append(me ? "▶ " : "   ").append(m.optString("nickname"))
                        .append(id.equals(host) ? "（房主）" : "")
                        .append(ready ? " · 已准备" : " · 未准备")
                        .append(online ? "" : " · 离线");
            }
        }
        membersView.setText(sb.toString());
        boolean isHost = guest != null && guest.playerId.equals(host);
        readyButton.setText(myReady ? "取消准备" : "准备");
        startButton.setVisibility(isHost ? View.VISIBLE : View.GONE);
        startButton.setEnabled(isHost && count == 2 && allReady);
        startButton.setAlpha(isHost && count == 2 && allReady ? 1f : 0.4f);
    }

    @Override
    public void disconnected(int httpStatus, int closeCode) {
        connected = false;
        if (destroyed) {
            return;
        }
        String why = httpStatus != 0 ? "HTTP " + httpStatus : (closeCode != 0 ? "关闭码 " + closeCode : "网络中断");
        leaveBattleUi();
        matchId = null;
        roomId = null;
        statusView.setText("连接已断开（" + why + "）· 点击重新连接从大厅开始");
        reconnectButton.setVisibility(View.VISIBLE);
        idlePanel.setVisibility(View.VISIBLE);
        waitingPanel.setVisibility(View.GONE);
    }

    @Override
    public void disconnected() {
        disconnected(0, 0);
    }

    @Override
    public void error(JSONObject message) {
        tearDownBattleUi();
        String code = message.optString("code");
        String text = message.optString("message");
        toast("操作失败：" + code + " " + text);
    }

    private void tearDownBattleUi() {
        if (battleMode) {
            leaveBattleUi();
        }
    }

    // ---------------------------------------------------------- 战场输入回调

    @Override
    public void move(float axisX, float axisY) {
        if (link == null) return;
        try {
            link.move(axisX, axisY);
        } catch (JSONException ignored) {
        }
    }

    @Override
    public void dash() {
        if (link == null) return;
        try {
            link.dash();
        } catch (JSONException ignored) {
        }
    }

    // ---------------------------------------------------------- 返回键 / 生命周期

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (battleMode) {
                leaveRoomOrMatch();
                closeLink();
                finish();
                return true;
            }
            if (roomId != null) {
                JSONObject fields = new JSONObject();
                try {
                    fields.put("roomId", roomId);
                } catch (JSONException ignored) {
                }
                send("LEAVE", fields);
                closeLink();
                finish();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (battleMode) {
            leaveRoomOrMatch();
            closeLink();
            finish();
            return;
        }
        if (roomId != null) {
            JSONObject fields = new JSONObject();
            try {
                fields.put("roomId", roomId);
            } catch (JSONException ignored) {
            }
            send("LEAVE", fields);
            closeLink();
            finish();
            return;
        }
        super.onBackPressed();
    }

    /** 对局中按返回：按协议发 LEAVE（带 matchId），双方收到 LEFT / ABORTED。 */
    private void leaveRoomOrMatch() {
        if (matchId == null || link == null) return;
        JSONObject fields = new JSONObject();
        try {
            fields.put("matchId", matchId);
        } catch (JSONException ignored) {
        }
        try {
            link.send("LEAVE", fields);
        } catch (JSONException ignored) {
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 切后台时松手，避免角色一直朝一个方向飞
        if (battleMode && link != null) {
            try {
                link.move(0, 0);
            } catch (JSONException ignored) {
            }
        }
    }

    private void closeLink() {
        connected = false;
        if (link != null) {
            link.close();
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        closeLink();
        if (battleView != null) {
            battleView.release();
            battleView = null;
        }
        io.shutdownNow();
        super.onDestroy();
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
