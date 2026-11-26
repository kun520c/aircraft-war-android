package edu.hitsz.aircraftwar.android.network;

import java.io.IOException;
import okhttp3.*;
import org.json.*;

/** 同一对象可 reconnect；监听者收到的回调位于网络线程，渲染由 Activity 切回 UI 线程。 */
public final class BattleLink {
    public interface Listener {
        void state(JSONObject message, boolean first);
        void disconnected();
        void error(JSONObject message);
    }

    private final GuestAccess guest;
    private final Listener listener;
    private WebSocket socket;
    private boolean first;
    private long seq;
    private String roomId, matchId, lastEnded;
    private long tick;

    public BattleLink(GuestAccess guest, Listener listener) {
        this.guest = guest;
        this.listener = listener;
    }

    public synchronized void reconnect() {
        close();
        first = true;
        seq = 0;
        socket = guest.connect(new WebSocketListener() {
            @Override public void onMessage(WebSocket source, String text) {
                synchronized (BattleLink.this) {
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
            }
            @Override public void onFailure(WebSocket source, Throwable failure, Response response) { lost(source); }
            @Override public void onClosing(WebSocket source, int code, String reason) { source.close(code, null); }
            @Override public void onClosed(WebSocket source, int code, String reason) { lost(source); }
        });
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

    private synchronized void lost(WebSocket source) {
        if (source != socket) return;
        socket = null;
        matchId = null;
        listener.disconnected();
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
