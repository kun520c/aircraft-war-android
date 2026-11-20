package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.battle.BattleWebSocketHandler;
import java.net.URI;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.Authentication;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import static edu.hitsz.aircraftwar.server.battle.BattleWire.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// 放在 auth 测试包中，直接复用原有真实 HTTP + MySQL 容器基础设施。
class BattleWebSocketIntegrationTest extends OnlineAuthorizationSupport {

    @AfterEach
    void closeAllTestConnections() throws Exception {
        for (Client client : clients) {
            if (!client.socket().isOutputClosed()) {
                client.socket().sendClose(WebSocket.NORMAL_CLOSURE, "test complete").get(5, TimeUnit.SECONDS);
            }
            client.listener().closed.get(5, TimeUnit.SECONDS);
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

        CompletableFuture<WebSocket> firstSend = first.socket().sendText(ping(1), true);
        CompletableFuture<WebSocket> secondSend = second.socket().sendText(ping(1), true);
        CompletableFuture.allOf(firstSend, secondSend).get(5, TimeUnit.SECONDS);
        assertPong(receive(first), 1);
        assertPong(receive(second), 1);

        first.socket().sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
        first.listener().closed.get(5, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(registry.find(firstId)).isNull());
        assertPong(exchange(second, ping(2)), 2);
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
        rejected401("", "Authorization", "Bearer aw_rt_" + "A".repeat(43));
        rejected401("", "Authorization", "Bearer " + access, "Authorization", "Bearer " + access);
        // 失败的握手不建立注册关系，也不破坏仍有效的凭据。
        assertThat(registry.find(players.getFirst())).isNull();
        assertPong(exchange(connect(login, ""), ping(1)), 1);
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
        assertThat(logout(value(login, "accessToken")).statusCode()).isEqualTo(204);
        rejected401("", "Authorization", "Bearer " + value(login, "accessToken"));
    }

    @Test
    void newPasswordLoginInvalidatesOldAccessAndDisabledAccountIsRejected() throws Exception {
        JsonNode oldLogin = account("ReloginPilot");
        JsonNode newLogin = login("ReloginPilot");
        rejected401("", "Authorization", "Bearer " + value(oldLogin, "accessToken"));
        sessions.disablePlayer(UUID.fromString(value(newLogin, "playerId")));
        rejected401("", "Authorization", "Bearer " + value(newLogin, "accessToken"));
    }

    @Test
    void reconnectClosesOldSocketAndDelayedCallbacksCannotRemoveNewSocket() throws Exception {
        JsonNode login = account("ReconnectPilot");
        UUID id = players.getFirst();
        Client old = connect(login, "");
        assertPong(exchange(old, ping(1)), 1);
        WebSocketSession oldServerSession = registry.find(id);

        Client replacement = connect(login, "");
        assertThat(old.listener().closed.get(5, TimeUnit.SECONDS)).isEqualTo(1008);
        assertPong(exchange(replacement, ping(1)), 1);
        WebSocketSession newServerSession = registry.find(id);
        assertThat(newServerSession).isNotSameAs(oldServerSession);

        handler.afterConnectionClosed(oldServerSession, CloseStatus.NORMAL);
        handler.handleTransportError(oldServerSession, new java.io.IOException("delayed old error"));
        assertThat(registry.find(id)).isSameAs(newServerSession);
        assertPong(exchange(replacement, ping(2)), 2);
    }

    @Test
    void invalidStaleAndUnsupportedMessagesHaveExplicitSequencedErrors() throws Exception {
        Client client = connect(account("SequencePilot"), "");
        assertError(exchange(client, ping(2)), "INVALID_INPUT", 2L);
        assertPong(exchange(client, ping(1)), 1);
        assertError(exchange(client, ping(1)), "STALE_SEQ", 1L);
        assertError(exchange(client, ping(2).replace("PING", "UNKNOWN")), "INVALID_INPUT", 2L);
        assertError(exchange(client, ping(2)), "STALE_SEQ", 2L);
        assertError(exchange(client, ping(3).replace("PING", "CREATE")), "INVALID_INPUT", 3L);
        assertError(exchange(client, ping(4).replace("PING", "RESUME")), "INVALID_INPUT", 4L);
        assertPong(exchange(client, ping(9_007_199_254_740_991L)), 9_007_199_254_740_991L);
        assertError(exchange(client, ping(9_007_199_254_740_992L)), "INVALID_INPUT", null);
    }

    @ParameterizedTest
    @MethodSource("invalidMessages")
    void malformedInputDoesNotBecomePingAndConnectionCanRecover(String request) throws Exception {
        Client client = connect(account("InvalidPilot"), "");
        JsonNode error = exchange(client, request);
        assertThat(kind(error)).isEqualTo("ERROR");
        assertThat(error.path("code").asText()).isEqualTo("INVALID_INPUT");
        // 某些合法信封会消耗 seq=1；先完成/重试 1，再用 2 验证恢复。
        exchange(client, ping(1));
        assertPong(exchange(client, ping(2)), 2);
    }

    static Stream<String> invalidMessages() {
        String valid = ping(1);
        return Stream.of("", "{", "null", "[]", "{}", valid + valid,
                "{\"type\":\"PING\",\"seq\":1,\"seq\":1}", "{\"type\":\"PING\",\"type\":\"READY\",\"seq\":1}",
                valid.replace("\"seq\":1", "\"seq\":0"), valid.replace("\"seq\":1", "\"seq\":-1"),
                valid.replace("\"seq\":1", "\"seq\":1.5"), valid.replace("\"seq\":1", "\"seq\":\"1\""),
                valid.replace("\"seq\":1", "\"seq\":999999999999999999999"),
                "{\"type\":\"PING\"}", "{\"seq\":1}", "{\"type\":null,\"seq\":1}",
                valid.replace("}", ",\"playerId\":\"forged\"}"), valid.replace("}", ",\"roomId\":null}"),
                valid.replace("}", ",\"tick\":0}"), valid.replace("}", ",\"payload\":{}}"),
                valid.replace("}", ",\"x\":{\"a\":{\"b\":{\"c\":{\"d\":1}}}}}"),
                valid.replace("}", ",\"version\":2}"), valid.replace("}", ",\"token\":\"fake\"}"));
    }

    @Test
    void oldPathRejectsEvenAnAuthenticatedWebSocketUpgrade() throws Exception {
        var login = account("VersionPilot");
        var opening = http.newWebSocketBuilder().header("Authorization", "Bearer " + value(login, "accessToken"))
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/v1/battle"), new Inbox());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> opening.get(5, TimeUnit.SECONDS))
                .cause().isInstanceOfSatisfying(WebSocketHandshakeException.class,
                        denied -> assertThat(denied.getResponse().statusCode()).isEqualTo(403));
        assertThat(registry.find(players.getFirst())).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void oversizedTextClosesWith1009IncludingMultibyteInput(boolean multibyte) throws Exception {
        Client client = connect(account("SizePilot"), "");
        String payload = multibyte ? "中".repeat(1400) : "x".repeat(4097);
        client.socket().sendText(payload, true).get(5, TimeUnit.SECONDS);
        assertThat(client.listener().closed.get(5, TimeUnit.SECONDS)).isEqualTo(1009);
    }

    @Test
    void fragmentedPingAtExactByteLimitIsAccepted() throws Exception {
        Client client = connect(account("FragmentPilot"), "");
        String ping = ping(1);
        String padded = ping + " ".repeat(BattleWebSocketHandler.MAX_TEXT_BYTES - ping.length());
        client.socket().sendText(padded.substring(0, 2000), false).get(5, TimeUnit.SECONDS);
        client.socket().sendText(padded.substring(2000), true).get(5, TimeUnit.SECONDS);
        assertPong(receive(client), 1);
    }

    @Test
    void binaryApplicationMessageIsRejected() throws Exception {
        Client client = connect(account("BinaryPilot"), "");
        client.socket().sendBinary(ByteBuffer.wrap(new byte[] {1, 2}), true).get(5, TimeUnit.SECONDS);
        assertThat(client.listener().closed.get(5, TimeUnit.SECONDS)).isEqualTo(1003);
    }

    @Test
    void roomLobbySupportsCreateJoinReadyLeaveAndCloseWithRealAccounts() throws Exception {
        Client host = connect(account("RoomHost"), "");
        Client guest = connect(account("RoomGuest"), "");
        Client third = connect(account("RoomThird"), "");
        JsonNode created = exchange(host, command("CREATE", null, 1, "{\"difficulty\":\"MEDIUM\"}"));
        String room = created.path("roomId").asText();
        assertRoom(created, "WAITING", 1);
        assertThat(created.properties()).extracting(Map.Entry::getKey)
                .containsExactlyInAnyOrder("type", "phase", "roomId", "difficulty", "hostPlayerId", "members");
        assertThat(created.path("hostPlayerId").asText()).isEqualTo(players.getFirst().toString());
        JsonNode hostMember = created.required("members").get(0);
        assertThat(hostMember.properties()).extracting(Map.Entry::getKey)
                .containsExactlyInAnyOrder("playerId", "nickname", "ready", "online");
        assertThat(hostMember.required("nickname").asText()).isEqualTo("同名玩家");
        assertRoom(exchange(guest, command("JOIN", room, 1, "{}")), "WAITING", 2);
        assertRoom(receive(host), "WAITING", 2);
        assertError(exchange(third, command("JOIN", room, 1, "{}")), "ROOM_FULL", 1L);
        assertError(exchange(third, command("READY", room, 2, "{\"ready\":true}")), "NOT_IN_ROOM", 2L);
        assertError(exchange(third, command("LEAVE", room, 3, "{}")), "NOT_IN_ROOM", 3L);
        assertError(exchange(guest, command("CREATE", null, 2, "{\"difficulty\":\"EASY\"}")),
                "INVALID_STATE", 2L);
        assertRoom(exchange(host, command("READY", room, 2, "{\"ready\":true}")), "WAITING", 2);
        receive(guest);
        JsonNode bothReady = exchange(guest, command("READY", room, 3, "{\"ready\":true}"));
        assertRoom(bothReady, "WAITING", 2);
        assertThat(bothReady.path("members")).allMatch(member -> member.path("ready").asBoolean());
        assertRoom(receive(host), "WAITING", 2);
        assertError(exchange(host, command("START", room, 3, "{\"extra\":true}")), "INVALID_INPUT", 3L);
        assertRoom(exchange(guest, command("LEAVE", room, 4, "{}")), "IDLE", 0);
        JsonNode hostAlone = receive(host);
        assertThat(hostAlone.path("members").get(0).path("ready").asBoolean()).isFalse();
        assertRoom(exchange(third, command("JOIN", room, 4, "{}")), "WAITING", 2);
        receive(host);
        assertRoom(exchange(host, command("LEAVE", room, 4, "{}")), "IDLE", 0);
        assertRoom(receive(third), "IDLE", 0);
        assertError(exchange(third, command("JOIN", room, 5, "{}")), "INVALID_STATE", 5L);
        assertRoom(exchange(third, command("CREATE", null, 6, "{\"difficulty\":\"HARD\"}")), "WAITING", 1);
        assertPong(exchange(guest, ping(5)), 5);
    }

    @Test
    void disconnectedRoomMemberResumesAndDelayedOldCallbacksAreHarmless() throws Exception {
        Client host = connect(account("ResumeHost"), "");
        JsonNode guestLogin = account("ResumeGuest");
        Client guest = connect(guestLogin, "");
        String room = exchange(host, command("CREATE", null, 1, "{\"difficulty\":\"EASY\"}"))
                .path("roomId").asText();
        exchange(guest, command("JOIN", room, 1, "{}"));
        receive(host);
        UUID guestId = players.get(1);
        WebSocketSession old = registry.find(guestId);
        guest.socket().sendClose(WebSocket.NORMAL_CLOSURE, "network gone").get(5, TimeUnit.SECONDS);
        guest.listener().closed.get(5, TimeUnit.SECONDS);
        JsonNode offline = receive(host);
        assertThat(offline.path("members").get(1).path("online").asBoolean()).isFalse();
        assertPong(exchange(host, ping(2)), 2);
        Client replacement = openSocket(guestLogin, "");
        JsonNode resumed = receive(replacement);
        assertRoom(resumed, "WAITING", 2);
        assertThat(resumed.path("members")).allMatch(member -> member.path("online").asBoolean());
        receive(host);
        handler.afterConnectionClosed(old, CloseStatus.NORMAL);
        handler.handleTransportError(old, new java.io.IOException("delayed"));
        assertRoom(exchange(replacement, command("READY", room, 1, "{\"ready\":true}")), "WAITING", 2);
        JsonNode ready = receive(host);
        assertThat(ready.path("members").get(1).path("online").asBoolean()).isTrue();
        assertPong(exchange(replacement, ping(2)), 2);
    }

    @Test
    void liveReplacementPreservesHostReadyAndPeerSeesNoOfflineTransition() throws Exception {
        JsonNode hostLogin = account("ReplaceHost");
        Client host = connect(hostLogin, "");
        Client guest = connect(account("ReplaceGuest"), "");
        String room = exchange(host, command("CREATE", null, 1, "{\"difficulty\":\"MEDIUM\"}"))
                .path("roomId").asText();
        exchange(guest, command("JOIN", room, 1, "{}"));
        receive(host);
        exchange(host, command("READY", room, 2, "{\"ready\":true}")); receive(guest);
        WebSocketSession old = registry.find(players.getFirst());
        Client replacement = openSocket(hostLogin, "");
        assertThat(host.listener().closed.get(5, TimeUnit.SECONDS)).isEqualTo(1008);
        JsonNode recovered = receive(replacement);
        assertRoom(recovered, "WAITING", 2);
        assertThat(recovered.path("hostPlayerId").asText()).isEqualTo(value(hostLogin, "playerId"));
        assertThat(recovered.path("members").get(0).path("ready").asBoolean()).isTrue();
        assertPong(exchange(guest, ping(2)), 2);
        handler.handleMessage(old, new org.springframework.web.socket.TextMessage(command("LEAVE", room, 2, "{}")));
        handler.afterConnectionClosed(old, CloseStatus.NORMAL);
        assertRoom(exchange(guest, command("READY", room, 3, "{\"ready\":true}")), "WAITING", 2);
        assertThat(receive(replacement).path("members").get(0).path("online").asBoolean()).isTrue();
    }

    @Test
    void scheduledGuestExpiryReleasesSeatWithoutRequestAtDeadline() throws Exception {
        Client host = connect(account("ExpiryRoomHost"), "");
        JsonNode guestLogin = account("ExpiryRoomGuest");
        Client guest = connect(guestLogin, "");
        String room = exchange(host, command("CREATE", null, 1, "{\"difficulty\":\"EASY\"}"))
                .path("roomId").asText();
        exchange(guest, command("JOIN", room, 1, "{}"));
        receive(host);
        exchange(host, command("READY", room, 2, "{\"ready\":true}"));
        receive(guest);
        guest.socket().sendClose(WebSocket.NORMAL_CLOSURE, "gone").get(5, TimeUnit.SECONDS);
        receive(host);
        clock.advance(Duration.ofSeconds(29));
        assertThat(kind(exchange(host, command("PING", null, 3, "{}")))).isEqualTo("PONG");
        clock.advance(Duration.ofSeconds(1));
        JsonNode expired = receive(host); // 等待真正的 @Scheduled 回调，而不是手动调用清理方法。
        assertRoom(expired, "WAITING", 1);
        assertThat(expired.path("members").get(0).path("ready").asBoolean()).isFalse();
        Client replacement = connect(guestLogin, "");
        assertRoom(exchange(replacement, command("JOIN", room, 1, "{}")), "WAITING", 2);
        receive(host);
    }

    @Test
    void scheduledHostExpiryClosesRoomAndReleasesOnlineGuest() throws Exception {
        JsonNode hostLogin = account("ExpiryHostOwner");
        Client host = connect(hostLogin, "");
        Client guest = connect(account("ExpiryHostGuest"), "");
        String room = exchange(host, command("CREATE", null, 1, "{\"difficulty\":\"HARD\"}"))
                .path("roomId").asText();
        exchange(guest, command("JOIN", room, 1, "{}"));
        receive(host);
        host.socket().sendClose(WebSocket.NORMAL_CLOSURE, "gone").get(5, TimeUnit.SECONDS);
        receive(guest);
        clock.advance(Duration.ofSeconds(29));
        assertThat(kind(exchange(guest, command("PING", null, 2, "{}")))).isEqualTo("PONG");
        clock.advance(Duration.ofSeconds(1));
        assertRoom(receive(guest), "IDLE", 0);
        assertRoom(exchange(guest, command("CREATE", null, 3, "{\"difficulty\":\"EASY\"}")), "WAITING", 1);
        Client replacement = connect(hostLogin, "");
    }

    @Test
    void roomCommandsRejectWrongTypesFieldsAndRoomTargets() throws Exception {
        Client host = connect(account("StrictRoomHost"), "");
        String room = exchange(host, command("CREATE", null, 1, "{\"difficulty\":\"EASY\"}"))
                .path("roomId").asText();
        long seq = 2;
        for (String payload : List.of("{}", "{\"ready\":null}", "{\"ready\":\"true\"}",
                "{\"ready\":1}", "{\"ready\":true,\"playerId\":\"forged\"}")) {
            assertError(exchange(host, command("READY", room, seq, payload)), "INVALID_INPUT", seq);
            seq++;
        }
        assertError(exchange(host, command("READY", "AAAAAAAAAAAA", seq, "{\"ready\":true}")), "NOT_IN_ROOM", seq);
        seq++;
        assertError(exchange(host, command("JOIN", room, seq, "{}")), "INVALID_STATE", seq);
        seq++;
        assertRoom(exchange(host, command("READY", room, seq, "{\"ready\":true}")), "WAITING", 1);
    }

}
