package edu.hitsz.aircraftwar.android.network;

import java.util.concurrent.Executor;
import okhttp3.*;
import org.json.*;

/** 每次连接从 IDLE 开始。由界面决定创建或加入哪间房，断线后重新开局。 */
public final class BattleLink {
    public interface Listener {
        void state(JSONObject message, boolean first);
        void disconnected();
        /** 0 表示未取得该状态。保留无参回调以兼容已有监听器。 */
        default void disconnected(int httpStatus, int closeCode) { disconnected(); }
        void error(JSONObject message);
    }

    private final GuestAccess guest;
    private final Listener listener;
    private final Executor callbacks;
    private WebSocket socket;
    private boolean first;
    private String matchId;

    public BattleLink(GuestAccess guest, Listener listener) {
        this(guest, listener, Runnable::run);
    }

    /** callbacks 必须按提交顺序执行，例如 Context.getMainExecutor()。 */
    public BattleLink(GuestAccess guest, Listener listener, Executor callbacks) {
        this.callbacks = callbacks;
        this.guest = guest;
        this.listener = listener;
    }

    public synchronized void connect() {
        if (socket != null) return;
        first = true;
        socket = guest.connect(new WebSocketListener() {
            @Override public void onMessage(WebSocket source, String text) {
                callbacks.execute(() -> receive(source, text));
            }

            @Override public void onFailure(WebSocket source, Throwable failure, Response response) {
                int status = response == null ? 0 : response.code();
                callbacks.execute(() -> lost(source, status, 0));
            }

            @Override public void onClosing(WebSocket source, int code, String reason) {
                source.close(1000, null);
            }

            @Override public void onClosed(WebSocket source, int code, String reason) {
                callbacks.execute(() -> lost(source, 0, code));
            }
        });
    }

    private synchronized void receive(WebSocket source, String text) {
        if (source != socket) return;
        try {
            JSONObject message = new JSONObject(text);
            String type = message.getString("type");
            if ("STATE".equals(type)) {
                // 只有 RUNNING 允许移动和冲刺，收到 ENDED 后清除本局编号。
                matchId = "RUNNING".equals(message.getString("phase")) ? message.getString("matchId") : null;
                boolean initial = first;
                first = false;
                listener.state(message, initial);
            } else if ("ERROR".equals(type)) {
                listener.error(message);
            }
        } catch (JSONException invalid) {
            source.close(1002, "Invalid battle frame");
        }
    }

    private synchronized void lost(WebSocket source, int httpStatus, int closeCode) {
        if (source != socket) return;
        socket = null;
        matchId = null;
        listener.disconnected(httpStatus, closeCode);
    }

    public synchronized boolean send(String type, JSONObject fields) throws JSONException {
        if (first || socket == null) return false;
        fields.put("type", type);
        return socket.send(fields.toString());
    }

    public synchronized boolean move(double x, double y) throws JSONException {
        return matchId != null && send("MOVE", new JSONObject().put("matchId", matchId).put("axisX", x).put("axisY", y));
    }

    public synchronized boolean dash() throws JSONException {
        return matchId != null && send("DASH", new JSONObject().put("matchId", matchId));
    }

    public synchronized void close() {
        if (socket != null) socket.close(1000, null);
        socket = null;
        matchId = null;
    }
}
