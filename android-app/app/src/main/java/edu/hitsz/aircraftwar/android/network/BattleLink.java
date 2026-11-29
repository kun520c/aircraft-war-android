package edu.hitsz.aircraftwar.android.network;

import java.util.concurrent.Executor;
import okhttp3.*;
import org.json.*;

/** 同一对象可重连。可传入主线程或其他串行执行器，使过期连接已排队的回调也失效。 */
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
    private long seq;
    private String roomId, matchId, lastEnded;
    private long tick;

    public BattleLink(GuestAccess guest, Listener listener) {
        this(guest, listener, Runnable::run);
    }

    /** callbacks 必须按提交顺序执行，例如 Context.getMainExecutor()。 */
    public BattleLink(GuestAccess guest, Listener listener, Executor callbacks) {
        this.callbacks = callbacks;
        this.guest = guest;
        this.listener = listener;
    }

    public synchronized void reconnect() {
        close();
        first = true;
        seq = 0;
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
                if (!acceptState(message)) return;
                boolean baseline = first;
                first = false;
                listener.state(message, baseline);
            } else if (first) {
                throw new JSONException("缺少首条 STATE");
            } else if ("ERROR".equals(type)) {
                listener.error(message);
            }
        } catch (JSONException invalid) {
            source.close(1002, "Invalid battle frame");
        }
    }

    private boolean acceptState(JSONObject message) throws JSONException {
        String phase = message.getString("phase");
        if ("IDLE".equals(phase) || "WAITING".equals(phase)) {
            if (!first && matchId != null) return false;
            roomId = "WAITING".equals(phase) ? message.getString("roomId") : null;
            matchId = null;
            return true;
        }
        String room = message.getString("roomId");
        String match = message.getString("matchId");
        if (!first && !room.equals(roomId)) return false;
        if ("RUNNING".equals(phase)) {
            long incoming = message.getLong("tick");
            if (match.equals(lastEnded) || (!first && matchId != null && !match.equals(matchId))) return false;
            if (match.equals(matchId) && incoming < tick) return false;
            roomId = room;
            matchId = match;
            tick = incoming;
        } else if ("ENDED".equals(phase)) {
            if (!first && (!match.equals(matchId) || message.getLong("finalTick") < tick)) return false;
            lastEnded = match;
            matchId = null;
            roomId = null;
        } else {
            throw new JSONException("未知阶段");
        }
        return true;
    }

    private synchronized void lost(WebSocket source, int httpStatus, int closeCode) {
        if (source != socket) return;
        socket = null;
        matchId = null;
        listener.disconnected(httpStatus, closeCode);
    }

    public synchronized boolean send(String type, JSONObject fields) throws JSONException {
        if (first || socket == null) return false;
        fields.put("type", type).put("seq", ++seq);
        return socket.send(fields.toString());
    }

    public synchronized boolean move(double x, double y) throws JSONException {
        return matchId != null && send("MOVE", new JSONObject().put("matchId", matchId).put("axisX", x).put("axisY", y));
    }

    public synchronized boolean dash() throws JSONException {
        return matchId != null && send("DASH", new JSONObject().put("matchId", matchId));
    }

    public synchronized void close() {
        if (socket != null) socket.cancel();
        socket = null;
        matchId = null;
    }
}
