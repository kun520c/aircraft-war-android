package edu.hitsz.aircraftwar.android.network;

import android.content.Context;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import okhttp3.*;
import org.json.*;

/** 在后台线程调用同步 HTTP 方法。每个安装只保存一对 ID 和 Token。 */
public final class GuestAccess {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final OkHttpClient CLIENT = new OkHttpClient();
    private final HttpUrl base;
    private final String token;
    public final String playerId;

    private GuestAccess(HttpUrl base, String playerId, String token) {
        this.base = base;
        this.playerId = playerId;
        this.token = token;
    }

    public static synchronized GuestAccess open(Context context, String baseUrl, String nickname)
            throws IOException, JSONException {
        HttpUrl base = HttpUrl.get(baseUrl);
        if (!base.username().isEmpty() || !base.password().isEmpty() || base.query() != null || base.fragment() != null) {
            throw new IllegalArgumentException("需要不含凭据和查询参数的服务地址");
        }
        base = base.newBuilder().encodedPath("/").build();
        File directory = context.getNoBackupFilesDir();
        File target = new File(directory, "aircraft-guest");
        if (target.exists()) {
            try (DataInputStream input = new DataInputStream(new FileInputStream(target))) {
                if (!input.readUTF().equals(base.toString())) throw new IOException("保存的游客属于另一服务地址");
                return new GuestAccess(base, input.readUTF(), input.readUTF());
            }
        }
        JSONObject body = new JSONObject().put("nickname", nickname);
        Request request = new Request.Builder().url(base.newBuilder().encodedPath("/api/v2/guests").build())
                .post(RequestBody.create(body.toString(), JSON)).build();
        JSONObject guest = execute(request);
        String id = guest.getString("playerId");
        String token = guest.getString("guestToken");
        File pending = new File(directory, "aircraft-guest.tmp");
        try (FileOutputStream file = new FileOutputStream(pending);
                DataOutputStream output = new DataOutputStream(file)) {
            output.writeUTF(base.toString());
            output.writeUTF(id);
            output.writeUTF(token);
            output.flush();
            file.getFD().sync();
        }
        Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
        return new GuestAccess(base, id, token);
    }

    public JSONObject me() throws IOException, JSONException {
        return execute(authorized("/api/v2/me").build());
    }

    public long upload(PendingSolo row) throws IOException, JSONException {
        if (!playerId.equals(row.owner)) throw new IllegalStateException("成绩尚未绑定或属于另一游客");
        JSONObject body = new JSONObject().put("clientMatchId", row.matchId).put("difficulty", row.difficulty)
                .put("score", row.score).put("finishedAtMs", row.finishedAtMs);
        return execute(authorized("/api/v2/scores/solo").post(RequestBody.create(body.toString(), JSON)).build())
                .getLong("recordId");
    }

    WebSocket connect(WebSocketListener listener) {
        return CLIENT.newWebSocket(authorized("/ws/v3/battle").build(), listener);
    }

    private Request.Builder authorized(String path) {
        return new Request.Builder().url(base.newBuilder().encodedPath(path).build()).header("Authorization", "Bearer " + token);
    }

    private static JSONObject execute(Request request) throws IOException, JSONException {
        try (Response response = CLIENT.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) throw new HttpFailure(response.code());
            return new JSONObject(response.body().string());
        }
    }

    public static final class HttpFailure extends IOException {
        public final int status;
        HttpFailure(int status) {
            super("HTTP " + status);
            this.status = status;
        }
    }
}
