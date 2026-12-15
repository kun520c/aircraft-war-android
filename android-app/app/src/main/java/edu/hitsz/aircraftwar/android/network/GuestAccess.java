package edu.hitsz.aircraftwar.android.network;

import android.content.Context;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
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
        HttpUrl base = serverUrl(baseUrl);
        File directory = context.getNoBackupFilesDir();
        File target = new File(directory, "aircraft-guest");
        if (target.exists()) {
            try (DataInputStream input = new DataInputStream(new FileInputStream(target))) {
                if (!input.readUTF().equals(base.toString())) throw new IOException("保存的游客属于另一服务地址");
                String id = input.readUTF();
                String savedToken = input.readUTF();
                try {
                    if (!UUID.fromString(id).toString().equals(id) || !savedToken.matches("[A-Za-z0-9_-]{43}")
                            || input.read() != -1) throw new IOException("保存的游客凭据损坏");
                } catch (IllegalArgumentException invalidId) {
                    throw new IOException("保存的游客 ID 无效");
                }
                return new GuestAccess(base, id, savedToken);
            }
        }
        JSONObject body = new JSONObject().put("nickname", nickname);
        Request request = new Request.Builder().url(base.newBuilder().encodedPath("/api/v2/guests").build())
                .post(RequestBody.create(body.toString(), JSON)).build();
        JSONObject guest = new JSONObject(execute(request));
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
        return new JSONObject(execute(authorized("/api/v2/me").build()));
    }

    /** 名称系统：修改当前游客昵称。返回服务端确认后的 {playerId, nickname}。 */
    public JSONObject updateNickname(String nickname) throws IOException, JSONException {
        JSONObject body = new JSONObject().put("nickname", nickname);
        Request request = authorized("/api/v2/me/nickname")
                .put(RequestBody.create(body.toString(), JSON)).build();
        return new JSONObject(execute(request));
    }

    public long upload(PendingSolo row) throws IOException, JSONException {
        if (!playerId.equals(row.owner)) throw new IllegalStateException("成绩尚未绑定或属于另一游客");
        JSONObject body = new JSONObject().put("clientMatchId", row.matchId).put("difficulty", row.difficulty)
                .put("score", row.score).put("finishedAtMs", row.finishedAtMs);
        Request request = authorized("/api/v2/scores/solo").post(RequestBody.create(body.toString(), JSON)).build();
        return new JSONObject(execute(request)).getLong("recordId");
    }

    /** 游客创建前也可以在后台查询公开榜。 */
    public static JSONArray leaderboard(String baseUrl, String mode, String difficulty, int page, int size)
            throws IOException, JSONException {
        if (mode == null || difficulty == null) throw new IllegalArgumentException("榜单需要模式和难度");
        HttpUrl url = scoresUrl(serverUrl(baseUrl), "/api/v2/leaderboards", mode, difficulty, page, size);
        return new JSONArray(execute(new Request.Builder().url(url).build()));
    }

    /** mode 和 difficulty 可传 null，按保存的游客身份查询。 */
    public JSONArray history(String mode, String difficulty, int page, int size) throws IOException, JSONException {
        HttpUrl url = scoresUrl(base, "/api/v2/me/matches", mode, difficulty, page, size);
        return new JSONArray(execute(authorized(url).build()));
    }

    private static HttpUrl serverUrl(String baseUrl) {
        HttpUrl base = HttpUrl.get(baseUrl);
        if (!base.username().isEmpty() || !base.password().isEmpty() || !"/".equals(base.encodedPath())
                || base.query() != null || base.fragment() != null) {
            throw new IllegalArgumentException("服务地址只填写 HTTP(S) 协议、主机和端口");
        }
        return base;
    }

    private static HttpUrl scoresUrl(HttpUrl base, String path, String mode, String difficulty, int page, int size) {
        HttpUrl.Builder url = base.newBuilder().encodedPath(path);
        if (mode != null) url.addQueryParameter("mode", mode);
        if (difficulty != null) url.addQueryParameter("difficulty", difficulty);
        return url.addQueryParameter("page", String.valueOf(page)).addQueryParameter("size", String.valueOf(size)).build();
    }

    WebSocket connect(WebSocketListener listener) {
        return CLIENT.newWebSocket(authorized("/ws/v3/battle").build(), listener);
    }

    private Request.Builder authorized(String path) {
        return authorized(base.newBuilder().encodedPath(path).build());
    }

    private Request.Builder authorized(HttpUrl url) {
        return new Request.Builder().url(url).header("Authorization", "Bearer " + token);
    }

    private static String execute(Request request) throws IOException {
        try (Response response = CLIENT.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) throw new HttpFailure(response.code());
            return response.body().string();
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
