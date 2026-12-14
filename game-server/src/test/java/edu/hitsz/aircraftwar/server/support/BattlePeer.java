package edu.hitsz.aircraftwar.server.support;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/** 回环网络上的独立 JVM 客户端，每个对象对应一条物理连接。 */
public final class BattlePeer implements WebSocket.Listener, AutoCloseable {
    private final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
    private final StringBuilder partial = new StringBuilder();
    private final ObjectMapper json;
    private final WebSocket socket;
    private final CompletableFuture<Integer> closeCode = new CompletableFuture<>();

    public BattlePeer(HttpClient http, ObjectMapper json, int port, String token) {
        this.json = json;
        socket = http.newWebSocketBuilder().header("Authorization", "Bearer " + token)
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/v3/battle"), this).join();
    }

    @Override public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
        partial.append(data);
        if (last) {
            frames.add(partial.toString());
            partial.setLength(0);
        }
        socket.request(1);
        return null;
    }

    @Override public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
        closeCode.complete(statusCode);
        return null;
    }

    public int awaitClose() throws Exception {
        return closeCode.get(5, TimeUnit.SECONDS);
    }

    public void send(String type, Object... fields) {
        ObjectNode cmd = json.createObjectNode().put("type", type);
        for (int i = 0; i < fields.length; i += 2) cmd.set((String) fields[i], json.valueToTree(fields[i + 1]));
        socket.sendText(cmd.toString(), true).join();
    }

    public JsonNode next() throws Exception {
        String raw = frames.poll(5, TimeUnit.SECONDS);
        assertThat(raw).as("server frame").isNotNull();
        return json.readTree(raw);
    }

    public JsonNode phase(String phase) throws Exception {
        JsonNode frame = next();
        assertThat(frame.required("type").asText()).isEqualTo("STATE");
        assertThat(frame.required("phase").asText()).isEqualTo(phase);
        return frame;
    }

    public String startWith(BattlePeer peer, String difficulty) throws Exception {
        send("CREATE", "difficulty", difficulty);
        String room = phase("WAITING").required("roomId").asText();
        peer.send("JOIN", "roomId", room);
        phase("WAITING"); peer.phase("WAITING");
        send("READY", "roomId", room, "ready", true);
        phase("WAITING"); peer.phase("WAITING");
        peer.send("READY", "roomId", room, "ready", true);
        phase("WAITING"); peer.phase("WAITING");
        send("START", "roomId", room);
        return room;
    }

    @Override public void close() { socket.abort(); }
}
