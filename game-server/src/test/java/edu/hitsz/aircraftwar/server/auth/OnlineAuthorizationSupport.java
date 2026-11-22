package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.battle.BattleWebSocketHandler;
import edu.hitsz.aircraftwar.server.battle.ConnectionRegistry;
import edu.hitsz.aircraftwar.server.battle.RoomManager;
import java.net.URI;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import static edu.hitsz.aircraftwar.server.battle.BattleWire.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.awaitility.Awaitility.await;

public abstract class OnlineAuthorizationSupport extends AuthHttpTestSupport {
    @Autowired protected ConnectionRegistry registry;
    @Autowired protected BattleWebSocketHandler handler;
    @Autowired private RoomManager authorizationRooms;
    protected final List<Client> clients = new ArrayList<>();
    protected final List<UUID> players = new ArrayList<>();

    @AfterEach
    void closeConnections() throws Exception {
        for (Client client : clients) {
            client.socket().abort();
        }
        for (UUID player : players) {
            var session = registry.find(player);
            if (session != null) handler.afterConnectionClosed(session, CloseStatus.NORMAL);
        }
    }

    protected void denied(Client client, String command, String code, int closeCode) throws Exception {
        var ownership = roomOwnership();
        try {
            client.socket.sendText(command, true).get(5, TimeUnit.SECONDS);
        } catch (ExecutionException closedFirst) {
            // B09's scanner may close a revoked connection before this attempted write.
            assertThat(code).isEqualTo("UNAUTHENTICATED");
            assertThat(closedFirst.getCause()).isInstanceOf(java.io.IOException.class);
        }
        assertDenialAndClose(client, code, closeCode);
        assertThat(roomOwnership()).as("rejected room commands cannot change either player's ownership").isEqualTo(ownership);
    }

    protected void assertDenialAndClose(Client client, String code, int closeCode) throws Exception {
        assertThat(client.listener().closed.get(5, TimeUnit.SECONDS)).isEqualTo(closeCode);
        int errors = 0;
        String text;
        while ((text = client.listener().messages.poll()) != null) {
            JsonNode reply = json.readTree(text);
            assertThat(kind(reply)).isEqualTo("ERROR");
            assertThat(reply.path("code").asText()).isEqualTo(code);
            errors++;
        }
        if (!code.equals("UNAUTHENTICATED")) assertThat(errors).isOne();
    }

    @SuppressWarnings("unchecked")
    private java.util.Map<UUID, String> roomOwnership() {
        synchronized (authorizationRooms) {
            return java.util.Map.copyOf((java.util.Map<UUID, String>)
                    org.springframework.test.util.ReflectionTestUtils.getField(authorizationRooms, "playerRooms"));
        }
    }

    protected void assertRoom(JsonNode message, String state, int members) {
        assertThat(kind(message)).isEqualTo(state);
        if (state.equals("IDLE")) {
            assertThat(message.size()).isEqualTo(2);
            return;
        }
        assertThat(message.size()).isEqualTo(6);
        assertThat(message.required("roomId").asText()).matches("[A-Za-z0-9_-]{12}");
        assertThat(message.required("difficulty").asText()).isIn("EASY", "MEDIUM", "HARD");
        assertThat(message.required("members")).hasSize(members);
        assertThat(message.has("matchId")).isFalse();
    }

    protected static String command(String type, String roomId, long seq, String fields) {
        return edu.hitsz.aircraftwar.server.battle.BattleWire.command(type, roomId, seq, fields);
    }

    protected JsonNode account(String username) throws Exception {
        JsonNode registered = register(username);
        players.add(UUID.fromString(value(registered, "playerId")));
        return login(username);
    }

    protected Client connect(JsonNode login, String query) throws Exception {
        Client client = openSocket(login, query);
        JsonNode idle = receive(client);
        assertRoom(idle, "IDLE", 0);
        return client;
    }

    protected Client openSocket(JsonNode login, String query) throws Exception {
        UUID playerId = UUID.fromString(value(login, "playerId"));
        WebSocketSession previous = registry.find(playerId);
        Client client = openTransport(login, query);
        await().atMost(Duration.ofSeconds(5)).until(() -> registry.find(playerId) != null
                && registry.find(playerId) != previous);
        return client;
    }

    protected Client openTransport(JsonNode login, String query) throws Exception {
        Inbox listener = new Inbox();
        WebSocket socket = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + value(login, "accessToken"))
                .buildAsync(uri(query), listener).get(10, TimeUnit.SECONDS);
        Client client = new Client(socket, listener);
        clients.add(client);
        return client;
    }

    protected void rejected401(String query, String... headers) throws Exception {
        WebSocket.Builder builder = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5));
        for (int index = 0; index < headers.length; index += 2) {
            builder.header(headers[index], headers[index + 1]);
        }
        try {
            WebSocket unexpected = builder.buildAsync(uri(query), new Inbox()).get(10, TimeUnit.SECONDS);
            unexpected.abort();
            fail("Unauthenticated handshake unexpectedly succeeded");
        } catch (ExecutionException rejected) {
            assertThat(rejected.getCause()).isInstanceOf(WebSocketHandshakeException.class);
            var response = ((WebSocketHandshakeException) rejected.getCause()).getResponse();
            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
            assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
        }
    }

    protected URI uri(String query) {
        return URI.create("ws://127.0.0.1:" + port + "/ws/v2/battle" + query);
    }

    protected JsonNode exchange(Client client, String text) throws Exception {
        client.socket.sendText(text, true).get(5, TimeUnit.SECONDS);
        return receive(client);
    }

    protected JsonNode receive(Client client) throws Exception {
        String text = client.listener.messages.poll(5, TimeUnit.SECONDS);
        assertThat(text).as("server text message").isNotNull();
        return json.readTree(text);
    }

    protected void assertPong(JsonNode frame, long requestSeq) {
        assertThat(kind(frame)).isEqualTo("PONG");
        assertThat(frame.size()).isEqualTo(3);
        assertThat(frame.required("requestSeq").longValue()).isEqualTo(requestSeq);
        assertThat(frame.required("serverTimeMs").longValue()).isEqualTo(clock.millis());
    }

    protected void assertError(JsonNode frame, String code, Long requestSeq) {
        assertThat(kind(frame)).isEqualTo("ERROR");
        assertThat(frame.required("code").asText()).isEqualTo(code);
        assertThat(frame.required("message").isTextual()).isTrue();
        assertThat(frame.has("requestSeq")).isEqualTo(requestSeq != null);
        if (requestSeq != null) assertThat(frame.required("requestSeq").longValue()).isEqualTo(requestSeq);
    }

    protected static String ping(long seq) { return command("PING", null, seq, "{}"); }

    protected record Client(WebSocket socket, Inbox listener) {
    }

    protected static final class Inbox implements WebSocket.Listener {
        protected final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        protected final CompletableFuture<Integer> closed = new CompletableFuture<>();
        protected final StringBuilder partial = new StringBuilder();

        @Override
        public void onOpen(WebSocket socket) {
            socket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            partial.append(data);
            if (last) {
                messages.add(partial.toString());
                partial.setLength(0);
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int status, String reason) {
            closed.complete(status);
            return null;
        }

        @Override
        public void onError(WebSocket socket, Throwable error) {
            closed.completeExceptionally(error);
        }
    }
}
