package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.battle.BattleWebSocketHandler;
import edu.hitsz.aircraftwar.server.battle.ConnectionRegistry;
import java.net.URI;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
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
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.awaitility.Awaitility.await;

// 放在 auth 测试包中，直接复用原有真实 HTTP + MySQL 容器基础设施。
class BattleWebSocketIntegrationTest extends AuthHttpTestSupport {

    @Autowired
    private ConnectionRegistry registry;

    @Autowired
    private BattleWebSocketHandler handler;

    private final List<Client> clients = new ArrayList<>();
    private final List<UUID> players = new ArrayList<>();

    @AfterEach
    void closeAllTestConnections() throws Exception {
        for (Client client : clients) {
            if (!client.socket.isOutputClosed()) {
                client.socket.sendClose(WebSocket.NORMAL_CLOSURE, "test complete").get(5, TimeUnit.SECONDS);
            }
            client.listener.closed.get(5, TimeUnit.SECONDS);
        }
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            for (UUID player : players) {
                assertThat(registry.find(player)).isNull();
            }
        });
    }

    @Test
    void twoAccountsUseRealLoginTokensAndIndependentConnections() throws Exception {
        JsonNode firstLogin = account("PilotOne");
        JsonNode secondLogin = account("PilotTwo");
        UUID firstId = UUID.fromString(value(firstLogin, "playerId"));
        UUID secondId = UUID.fromString(value(secondLogin, "playerId"));
        Client first = connect(firstLogin, "?playerId=" + secondId);
        Client second = connect(secondLogin, "");

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(registry.find(firstId)).isNotNull();
            assertThat(registry.find(secondId)).isNotNull().isNotSameAs(registry.find(firstId));
        });
        Authentication authentication = (Authentication) registry.find(firstId).getPrincipal();
        assertThat(((AuthenticatedPlayer) authentication.getPrincipal()).playerId()).isEqualTo(firstId);

        CompletableFuture<WebSocket> firstSend = first.socket.sendText(ping(1), true);
        CompletableFuture<WebSocket> secondSend = second.socket.sendText(ping(1), true);
        CompletableFuture.allOf(firstSend, secondSend).get(5, TimeUnit.SECONDS);
        assertPong(receive(first), 1, 1);
        assertPong(receive(second), 1, 1);

        first.socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
        first.listener.closed.get(5, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(registry.find(firstId)).isNull());
        assertPong(exchange(second, ping(2)), 2, 2);
    }

    @Test
    void missingInvalidQueryCookieRefreshBasicAndDuplicateTokensAreRejected() throws Exception {
        JsonNode login = account("HeaderPilot");
        String access = value(login, "accessToken");
        rejected401("");
        rejected401("", "Authorization", "Bearer invalid");
        rejected401("", "Authorization", "Bearer aw_at_" + "A".repeat(43));
        rejected401("?accessToken=" + access + "&playerId=" + value(login, "playerId"));
        rejected401("", "Cookie", "accessToken=" + access);
        rejected401("", "Authorization", "Basic " + access);
        rejected401("", "Authorization", "Bearer " + value(login, "refreshToken"));
        rejected401("", "Authorization", "Bearer " + access, "Authorization", "Bearer " + access);
        // 失败的握手不建立注册关系，也不破坏仍有效的凭据。
        assertThat(registry.find(players.getFirst())).isNull();
        assertPong(exchange(connect(login, ""), ping(1)), 1, 1);
    }

    @Test
    void tokenAtExactExpiryIsRejectedByRealHandshake() throws Exception {
        JsonNode login = account("ExpiryPilot");
        clock.set(java.time.Instant.parse(value(login, "expiresAt")));
        rejected401("", "Authorization", "Bearer " + value(login, "accessToken"));
    }

    @Test
    void logoutRevokedTokenCannotHandshake() throws Exception {
        JsonNode login = account("LogoutPilot");
        assertThat(logout(value(login, "refreshToken")).statusCode()).isEqualTo(204);
        rejected401("", "Authorization", "Bearer " + value(login, "accessToken"));
    }

    @Test
    void rotatedAccessAndReplayedRefreshCannotHandshake() throws Exception {
        JsonNode login = account("RotatePilot");
        var refreshed = refresh(value(login, "refreshToken"));
        assertThat(refreshed.statusCode()).isEqualTo(200);
        JsonNode rotated = json.readTree(refreshed.body());
        rejected401("", "Authorization", "Bearer " + value(login, "accessToken"));
        assertThat(refresh(value(login, "refreshToken")).statusCode()).isEqualTo(401);
        rejected401("", "Authorization", "Bearer " + value(rotated, "accessToken"));
    }

    @Test
    void newPasswordLoginInvalidatesOldAccessAndDisabledAccountIsRejected() throws Exception {
        JsonNode oldLogin = account("ReloginPilot");
        JsonNode newLogin = login("ReloginPilot");
        rejected401("", "Authorization", "Bearer " + value(oldLogin, "accessToken"));
        jdbc.update("UPDATE player_account SET status = 'DISABLED' WHERE player_id = ?",
                value(newLogin, "playerId"));
        rejected401("", "Authorization", "Bearer " + value(newLogin, "accessToken"));
    }

    @Test
    void reconnectClosesOldSocketAndDelayedCallbacksCannotRemoveNewSocket() throws Exception {
        JsonNode login = account("ReconnectPilot");
        UUID id = players.getFirst();
        Client old = connect(login, "");
        assertPong(exchange(old, ping(1)), 1, 1);
        WebSocketSession oldServerSession = registry.find(id);

        Client replacement = connect(login, "");
        assertThat(old.listener.closed.get(5, TimeUnit.SECONDS)).isEqualTo(1008);
        assertPong(exchange(replacement, ping(1)), 1, 1);
        WebSocketSession newServerSession = registry.find(id);
        assertThat(newServerSession).isNotSameAs(oldServerSession);

        handler.afterConnectionClosed(oldServerSession, CloseStatus.NORMAL);
        handler.handleTransportError(oldServerSession, new java.io.IOException("delayed old error"));
        assertThat(registry.find(id)).isSameAs(newServerSession);
        assertPong(exchange(replacement, ping(2)), 2, 2);
    }

    @Test
    void invalidStaleAndUnsupportedMessagesHaveExplicitSequencedErrors() throws Exception {
        Client client = connect(account("SequencePilot"), "");
        assertError(exchange(client, ping(2)), "INVALID_INPUT", 2L, 1);
        assertPong(exchange(client, ping(1)), 1, 2);
        assertError(exchange(client, ping(1)), "STALE_SEQ", 1L, 3);
        assertError(exchange(client, ping(2).replace("PING", "UNKNOWN")), "INVALID_INPUT", 2L, 4);
        assertError(exchange(client, ping(2)), "STALE_SEQ", 2L, 5);
        assertError(exchange(client, ping(3).replace("PING", "CREATE_ROOM")), "INVALID_INPUT", 3L, 6);
        assertError(exchange(client, ping(4).replace("PING", "RESUME")), "INVALID_INPUT", 4L, 7);
        assertPong(exchange(client, ping(9_007_199_254_740_991L)), 9_007_199_254_740_991L, 8);
        assertError(exchange(client, ping(9_007_199_254_740_992L)), "INVALID_INPUT", null, 9);
    }

    @ParameterizedTest
    @MethodSource("invalidMessages")
    void malformedInputDoesNotBecomePingAndConnectionCanRecover(String request) throws Exception {
        Client client = connect(account("InvalidPilot"), "");
        JsonNode error = exchange(client, request);
        assertThat(error.path("type").asText()).isEqualTo("ERROR");
        assertThat(error.path("payload").path("code").asText()).isEqualTo("INVALID_INPUT");
        assertThat(error.path("seq").longValue()).isEqualTo(1);
        // 某些合法信封会消耗 seq=1；先完成/重试 1，再用 2 验证恢复。
        exchange(client, ping(1));
        assertPong(exchange(client, ping(2)), 2, 3);
    }

    static Stream<String> invalidMessages() {
        String valid = ping(1);
        return Stream.of("", "{", "null", "[]", "{}", valid + valid,
                valid.replace("\"version\":1", "\"version\":1,\"version\":1"),
                valid.replace("\"version\":1", "\"version\":\"1\""),
                valid.replace("\"seq\":1", "\"seq\":0"),
                valid.replace("\"seq\":1", "\"seq\":-1"),
                valid.replace("\"seq\":1", "\"seq\":1.5"),
                valid.replace("\"seq\":1", "\"seq\":\"1\""),
                valid.replace("\"seq\":1", "\"seq\":999999999999999999999"),
                valid.replace("\"seq\":1,", ""),
                valid.replace("\"tick\":null,", ""),
                valid.replace("\"playerId\":null", "\"playerId\":\"forged-player\""),
                valid.replace("\"roomId\":null", "\"roomId\":\"fake-room\""),
                valid.replace("\"tick\":null", "\"tick\":0"),
                valid.replace("\"payload\":{}", "\"payload\":null"),
                valid.replace("\"payload\":{}", "\"payload\":{\"extra\":true}"),
                valid.replace("\"payload\":{}", "\"payload\":{\"x\":{\"x\":{\"x\":{}}}}"),
                valid.replace("\"type\":\"PING\"", "\"type\":null"),
                valid.replace("\"version\":1", "\"extra\":true,\"version\":1"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2", "999999999999999999999"})
    void incompatibleVersionReturnsErrorThenCloses(String version) throws Exception {
        Client client = connect(account("VersionPilot"), "");
        assertError(exchange(client, ping(1).replace("\"version\":1", "\"version\":" + version)),
                "UNSUPPORTED_VERSION", 1L, 1);
        assertThat(client.listener.closed.get(5, TimeUnit.SECONDS)).isEqualTo(1008);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void oversizedTextClosesWith1009IncludingMultibyteInput(boolean multibyte) throws Exception {
        Client client = connect(account("SizePilot"), "");
        String payload = multibyte ? "中".repeat(1400) : "x".repeat(4097);
        client.socket.sendText(payload, true).get(5, TimeUnit.SECONDS);
        assertThat(client.listener.closed.get(5, TimeUnit.SECONDS)).isEqualTo(1009);
    }

    @Test
    void fragmentedPingAtExactByteLimitIsAccepted() throws Exception {
        Client client = connect(account("FragmentPilot"), "");
        String ping = ping(1);
        String padded = ping + " ".repeat(BattleWebSocketHandler.MAX_TEXT_BYTES - ping.length());
        client.socket.sendText(padded.substring(0, 2000), false).get(5, TimeUnit.SECONDS);
        client.socket.sendText(padded.substring(2000), true).get(5, TimeUnit.SECONDS);
        assertPong(receive(client), 1, 1);
    }

    @Test
    void binaryApplicationMessageIsRejected() throws Exception {
        Client client = connect(account("BinaryPilot"), "");
        client.socket.sendBinary(ByteBuffer.wrap(new byte[] {1, 2}), true).get(5, TimeUnit.SECONDS);
        assertThat(client.listener.closed.get(5, TimeUnit.SECONDS)).isEqualTo(1003);
    }

    private JsonNode account(String username) throws Exception {
        JsonNode registered = register(username);
        players.add(UUID.fromString(value(registered, "playerId")));
        return login(username);
    }

    private Client connect(JsonNode login, String query) throws Exception {
        Inbox listener = new Inbox();
        WebSocket socket = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + value(login, "accessToken"))
                .buildAsync(uri(query), listener).get(10, TimeUnit.SECONDS);
        Client client = new Client(socket, listener);
        clients.add(client);
        return client;
    }

    private void rejected401(String query, String... headers) throws Exception {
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

    private URI uri(String query) {
        return URI.create("ws://127.0.0.1:" + port + "/ws/v1/battle" + query);
    }

    private JsonNode exchange(Client client, String text) throws Exception {
        client.socket.sendText(text, true).get(5, TimeUnit.SECONDS);
        return receive(client);
    }

    private JsonNode receive(Client client) throws Exception {
        String text = client.listener.messages.poll(5, TimeUnit.SECONDS);
        assertThat(text).as("server text message").isNotNull();
        return json.readTree(text);
    }

    private void assertPong(JsonNode pong, long requestSeq, long serverSeq) {
        assertThat(pong.size()).isEqualTo(7);
        assertThat(pong.path("version").intValue()).isEqualTo(1);
        assertThat(pong.path("type").asText()).isEqualTo("PONG");
        assertThat(pong.path("roomId").isNull()).isTrue();
        assertThat(pong.path("playerId").isNull()).isTrue();
        assertThat(pong.path("tick").isNull()).isTrue();
        assertThat(pong.path("seq").longValue()).isEqualTo(serverSeq);
        assertThat(pong.path("payload").size()).isEqualTo(2);
        assertThat(pong.path("payload").path("requestSeq").longValue()).isEqualTo(requestSeq);
        assertThat(pong.path("payload").path("serverTimeMs").longValue()).isEqualTo(clock.millis());
    }

    private void assertError(JsonNode error, String code, Long requestSeq, long serverSeq) {
        assertThat(error.path("type").asText()).isEqualTo("ERROR");
        assertThat(error.path("seq").longValue()).isEqualTo(serverSeq);
        assertThat(error.path("payload").path("code").asText()).isEqualTo(code);
        assertThat(error.path("payload").path("message").isTextual()).isTrue();
        JsonNode actualSeq = error.path("payload").path("requestSeq");
        if (requestSeq == null) {
            assertThat(actualSeq.isNull()).isTrue();
        } else {
            assertThat(actualSeq.longValue()).isEqualTo(requestSeq);
        }
    }

    private static String ping(long seq) {
        return "{\"version\":1,\"type\":\"PING\",\"roomId\":null,\"playerId\":null,\"seq\":"
                + seq + ",\"tick\":null,\"payload\":{}}";
    }

    private record Client(WebSocket socket, Inbox listener) {
    }

    private static final class Inbox implements WebSocket.Listener {
        private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final CompletableFuture<Integer> closed = new CompletableFuture<>();
        private final StringBuilder partial = new StringBuilder();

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
