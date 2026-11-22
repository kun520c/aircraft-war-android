package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.auth.AuthFailure;
import edu.hitsz.aircraftwar.server.auth.AuthTransactions;
import edu.hitsz.aircraftwar.server.auth.OnlineAuthorizationSupport;
import java.time.Duration;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

/** Real HTTP + Testcontainers MySQL + two independent java.net.http.WebSocket connections. */
@Timeout(60)
class BattleNetworkIntegrationTest extends OnlineAuthorizationSupport {
    @Autowired private RoomManager rooms;
    @MockitoSpyBean private RoomMatchService matches;
    @MockitoSpyBean private AuthTransactions auth;
    private final Map<Client, Long> uploads = new IdentityHashMap<>();
    private final Map<Client, Long> downloads = new IdentityHashMap<>();
    private final Map<Client, Map<String, Long>> ticks = new IdentityHashMap<>();
    private final Map<Client, java.util.Set<String>> ended = new IdentityHashMap<>();
    private String testRoom;

    @AfterEach
    void stopMatch() {
        if (testRoom != null) {
            RoomMatch match = rooms.currentMatch(testRoom);
            if (match != null) matches.cancel(match);
        }
    }

    @Override protected JsonNode receive(Client client) throws Exception {
        JsonNode message = super.receive(client);
        long expected = downloads.getOrDefault(client, 0L) + 1;
        assertThat(message.size()).isEqualTo(7);
        assertThat(message.path("seq").asLong()).isEqualTo(expected);
        downloads.put(client, expected);
        assertThat(message.path("playerId").isNull()).isTrue();
        String type = message.path("type").asText();
        String id = message.path("payload").path("matchId").asText();
        var seen = ticks.computeIfAbsent(client, ignored -> new HashMap<>());
        var stopped = ended.computeIfAbsent(client, ignored -> new java.util.HashSet<>());
        if (type.equals("GAME_STARTED")) {
            assertThat(seen).doesNotContainKey(id);
            seen.put(id, 0L);
            assertThat(message.path("payload").path("worldWidth").asInt()).isEqualTo(512);
            assertThat(message.path("payload").path("worldHeight").asInt()).isEqualTo(768);
            assertThat(message.path("payload").path("tickMs").asInt()).isEqualTo(40);
        } else if (type.equals("SNAPSHOT")) {
            assertThat(seen).containsKey(id);
            assertThat(stopped).doesNotContain(id);
            assertThat(message.path("tick").asLong()).isGreaterThan(seen.get(id));
            seen.put(id, message.path("tick").asLong());
            JsonNode data = message.path("payload");
            assertThat(data.path("players")).hasSize(2);
            for (JsonNode player : data.path("players")) {
                assertThat(player.path("score").asInt()).isGreaterThanOrEqualTo(0);
                assertThat(player.path("hp").asInt()).isBetween(0, player.path("maxHp").asInt());
                assertThat(player.path("maxHp").asInt()).isIn(800, 1000, 1200);
                assertThat(player.path("width").asInt()).isEqualTo(100);
                assertThat(player.path("height").asInt()).isEqualTo(83);
            }
            assertThat(data.path("enemies").isArray()).isTrue();
            assertThat(data.path("bullets").isArray()).isTrue();
            assertThat(data.path("props")).isEmpty();
        } else if (type.equals("GAME_ENDED")) {
            assertThat(seen).containsKey(id);
            assertThat(stopped.add(id)).isTrue();
            assertThat(message.path("tick").asLong()).isGreaterThanOrEqualTo(seen.get(id));
            assertThat(message.path("payload").path("ranked").asBoolean()).isFalse();
            assertThat(message.path("payload").path("results")).hasSize(2);
            assertThat(message.path("payload").path("endedAtMs").asLong()).isEqualTo(clock.millis());
        }
        return message;
    }

    @Test
    void twoRealClientsHoldMoveCenterDashLeaveAndStartANewMatch() throws Exception {
        Lobby lobby = lobby(true);
        String id = start(lobby);
        JsonNode first = next(lobby.host, "SNAPSHOT");
        JsonNode other = next(lobby.guest, "SNAPSHOT");
        assertThat(first.path("tick")).isEqualTo(other.path("tick"));
        assertThat(first.path("payload")).isEqualTo(other.path("payload"));
        assertThat(x(first, 0)).isEqualTo(170);
        assertThat(x(first, 1)).isEqualTo(341);
        assertThat(player(first, 0).path("playerId").asText()).isEqualTo(value(lobby.hostTokens, "playerId"));
        assertThat(player(first, 1).path("playerId").asText()).isEqualTo(value(lobby.guestTokens, "playerId"));
        assertThat(player(first, 0).path("entityId").asLong()).isNotEqualTo(player(first, 1).path("entityId").asLong());

        AtomicInteger sqlBoundaryCalls = new AtomicInteger();
        doAnswer(call -> { sqlBoundaryCalls.incrementAndGet(); return call.callRealMethod(); })
                .when(auth).withActiveAccess(any(), any());
        move(lobby.host, id, 0.6, -0.8);
        move(lobby.guest, id, -1, 0);
        JsonNode moved = snapshotUntil(lobby.host, snapshot -> x(snapshot, 0) > 170 && x(snapshot, 1) < 341);
        assertThat(y(moved, 0)).isLessThan(y(first, 0));
        assertThat(y(moved, 1)).isEqualTo(y(first, 1));
        assertThat((x(moved, 0) - 170) / (y(first, 0) - y(moved, 0))).isCloseTo(0.75, within(1e-9));

        move(lobby.host, id, 0, 0);
        move(lobby.guest, id, 0, 0);
        barrier(lobby.host);
        barrier(lobby.guest);
        JsonNode centered = stable(lobby.host, 3);
        send(lobby.host, "ACTION_INPUT", testRoom, "{\"matchId\":\"" + id + "\",\"action\":\"DASH\"}");
        barrier(lobby.host);
        JsonNode dashed = snapshotUntil(lobby.host, snapshot -> y(snapshot, 0) < y(centered, 0));
        assertThat(player(dashed, 0).path("invincible").asBoolean()).isTrue();
        stable(lobby.host, 3);

        move(lobby.host, id, 1, 0);
        JsonNode movingAgain = snapshotUntil(lobby.host, snapshot -> x(snapshot, 0) > x(centered, 0));
        long firstMovingTick = movingAgain.path("tick").asLong();
        JsonNode held = snapshotUntil(lobby.host, frame -> frame.path("tick").asLong() >= firstMovingTick + 8);
        long elapsedSteps = held.path("tick").asLong() - firstMovingTick;
        assertThat(x(held, 0)).isCloseTo(Math.min(462, x(movingAgain, 0) + 9.6 * elapsedSteps), within(1e-8));
        move(lobby.host, id, 0, 0);
        JsonNode released = stable(lobby.host, 3);
        assertThat(x(next(lobby.host, "SNAPSHOT"), 0)).isEqualTo(x(released, 0));
        assertThat(sqlBoundaryCalls).hasValue(0); // Input, idle steps and PING never enter DB authorization.

        send(lobby.guest, "LEAVE_ROOM", testRoom, "{}");
        assertEnd(lobby.host, id, "CANCELLED");
        assertEnd(lobby.guest, id, "CANCELLED");
        assertThat(rooms.currentMatch(testRoom)).isNull();
        await().atMost(Duration.ofSeconds(5)).until(() -> rooms.pendingDeliveries() == 0);
        barrier(lobby.host);
        barrier(lobby.guest);
        createAndJoin(lobby);
        ready(lobby);
        String nextId = start(lobby);
        assertThat(nextId).isNotEqualTo(id);
        move(lobby.host, id, 1, 0);
        assertCode(next(lobby.host, "ERROR"), "INVALID_STATE");
        assertThat(next(lobby.guest, "SNAPSHOT").path("payload").path("matchId").asText()).isEqualTo(nextId);
        send(lobby.host, "LEAVE_ROOM", testRoom, "{}");
        assertEnd(lobby.host, nextId, "CANCELLED");
        assertEnd(lobby.guest, nextId, "CANCELLED");
        send(lobby.host, "CREATE_ROOM", null, "{\"difficulty\":\"EASY\"}");
        assertRoom(next(lobby.host, "ROOM_STATE"), "WAITING", 1);
        send(lobby.guest, "CREATE_ROOM", null, "{\"difficulty\":\"EASY\"}");
        assertRoom(next(lobby.guest, "ROOM_STATE"), "WAITING", 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"alone", "not_ready", "guest", "duplicate"})
    void startAdmissionErrorsNeverCreateASecondWorld(String scenario) throws Exception {
        Lobby lobby = lobby(!scenario.equals("not_ready"));
        if (scenario.equals("alone")) {
            send(lobby.guest, "LEAVE_ROOM", testRoom, "{}");
            next(lobby.guest, "ROOM_STATE"); next(lobby.host, "ROOM_STATE");
        }
        String id = scenario.equals("duplicate") ? start(lobby) : null;
        Client requester = scenario.equals("guest") ? lobby.guest : lobby.host;
        send(requester, "START_GAME", testRoom, "{}");
        assertCode(next(requester, "ERROR"), "INVALID_STATE");
        if (id == null) assertThat(rooms.currentMatch(testRoom)).isNull();
        else assertThat(rooms.currentMatch(testRoom).loop.matchId).isEqualTo(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"matchId\":\"MATCH\",\"axisX\":\"1\",\"axisY\":0}",
            "{\"matchId\":\"MATCH\",\"axisX\":1e309,\"axisY\":0}",
            "{\"matchId\":\"MATCH\",\"axisX\":NaN,\"axisY\":0}",
            "{\"matchId\":\"MATCH\",\"axisX\":Infinity,\"axisY\":0}",
            "{\"matchId\":\"MATCH\",\"axisX\":-1.01,\"axisY\":0}",
            "{\"matchId\":\"MATCH\",\"axisX\":0,\"axisY\":1.01}",
            "{\"matchId\":\"MATCH\",\"axisX\":null,\"axisY\":0}",
            "{\"matchId\":\"MATCH\",\"axisX\":0}",
            "{\"matchId\":\"MATCH\",\"axisX\":0,\"axisY\":0,\"extra\":0}"
    })
    void invalidMovePayloadCannotMoveEitherPlayer(String payload) throws Exception {
        Lobby lobby = lobby(true);
        String id = start(lobby);
        send(lobby.host, "MOVE_INPUT", testRoom, payload.replace("MATCH", id));
        assertCode(next(lobby.host, "ERROR"), "INVALID_INPUT");
        JsonNode snapshot = next(lobby.guest, "SNAPSHOT");
        assertThat(x(snapshot, 0)).isEqualTo(170);
        assertThat(x(snapshot, 1)).isEqualTo(341);
        assertThat(rooms.currentMatch(testRoom).loop.matchId).isEqualTo(id);
    }

    @Test
    void forgedIdentityCrossRoomWrongMatchActionAndReplayAreRejected() throws Exception {
        Lobby lobby = lobby(true);
        String id = start(lobby);
        Client outsider = connect(account("net_outsider"), "");
        send(outsider, "MOVE_INPUT", testRoom, axes(id, 1, 0));
        assertCode(next(outsider, "ERROR"), "INVALID_STATE");
        send(outsider, "LEAVE_ROOM", testRoom, "{}");
        assertCode(next(outsider, "ERROR"), "INVALID_STATE");
        move(lobby.host, "old-match", 1, 0);
        assertCode(next(lobby.host, "ERROR"), "INVALID_STATE");
        send(lobby.host, "MOVE_INPUT", "WrongRoom123", axes(id, 1, 0));
        assertCode(next(lobby.host, "ERROR"), "INVALID_STATE");
        send(lobby.host, "ACTION_INPUT", testRoom, "{\"matchId\":\"" + id + "\",\"action\":\"DASH\",\"axisX\":0}");
        assertCode(next(lobby.host, "ERROR"), "INVALID_INPUT");
        long seq = uploads.merge(lobby.host, 1L, Long::sum);
        String forged = command("MOVE_INPUT", testRoom, seq, axes(id, 1, 0))
                .replace("\"playerId\":null", "\"playerId\":\"" + value(lobby.guestTokens, "playerId") + "\"");
        lobby.host.socket().sendText(forged, true).get(5, TimeUnit.SECONDS);
        assertCode(next(lobby.host, "ERROR"), "INVALID_INPUT");
        barrier(lobby.host);
        lobby.host.socket().sendText(ping(uploads.get(lobby.host)), true).get(5, TimeUnit.SECONDS);
        assertCode(next(lobby.host, "ERROR"), "STALE_SEQ");
        assertThat(rooms.currentMatch(testRoom).loop.matchId).isEqualTo(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"refresh", "logout", "login", "disable", "replay", "replace", "disconnect", "expiry"})
    void networkTerminationFollowsCredentialOrConnectionLoss(String mutation) throws Exception {
        Lobby lobby = lobby(true);
        String id = start(lobby);
        next(lobby.host, "SNAPSHOT"); next(lobby.guest, "SNAPSHOT");
        UUID guestId = UUID.fromString(value(lobby.guestTokens, "playerId"));
        WebSocketSession old = registry.find(guestId);
        Client replacement = null;
        switch (mutation) {
            case "refresh" -> assertThat(refresh(value(lobby.guestTokens, "refreshToken")).statusCode()).isEqualTo(200);
            case "logout" -> assertThat(logout(value(lobby.guestTokens, "refreshToken")).statusCode()).isEqualTo(204);
            case "login" -> login("net_guest");
            case "disable" -> auth.disablePlayer(guestId);
            case "replay" -> {
                String token = value(lobby.guestTokens, "refreshToken");
                assertThat(refresh(token).statusCode()).isEqualTo(200);
                error(refresh(token), 401, "INVALID_REFRESH_TOKEN");
            }
            case "replace" -> replacement = connect(lobby.guestTokens, "");
            case "disconnect" -> lobby.guest.socket().sendClose(1000, "test").get(5, TimeUnit.SECONDS);
            case "expiry" -> clock.set(java.time.Instant.parse(value(lobby.guestTokens, "expiresAt")));
            default -> throw new AssertionError(mutation);
        }
        boolean recoverable = java.util.Set.of("refresh", "replace", "disconnect", "expiry").contains(mutation);
        if (recoverable) {
            RoomMatch running = rooms.currentMatch(testRoom);
            assertThat(running).isNotNull();
            await().atMost(Duration.ofSeconds(5)).until(() -> {
                synchronized (rooms) { return running.room.members.get(guestId).reconnectDeadline != null; }
            });
            java.time.Instant cutoff;
            synchronized (rooms) { cutoff = running.room.members.get(guestId).reconnectDeadline; }
            clock.set(cutoff.minusMillis(1));
            if (!mutation.equals("expiry")) { send(lobby.host, "PING", null, "{}"); next(lobby.host, "PONG"); }
            if (replacement != null) barrier(replacement);
            clock.set(cutoff);
        }
        if (mutation.equals("expiry")) {
            // Both credentials expire at this controlled wall clock: no old business frames are permitted.
            await().atMost(Duration.ofSeconds(5)).until(() -> rooms.currentMatch(testRoom) == null);
        } else {
            assertEnd(lobby.host, id, recoverable ? "RECONNECT_TIMEOUT" : "PARTICIPANT_INELIGIBLE");
        }
        assertThat(rooms.currentMatch(testRoom)).isNull();
        await().atMost(Duration.ofSeconds(5)).until(() -> lobby.guest.socket().isInputClosed());
        if (mutation.equals("expiry"))
            await().atMost(Duration.ofSeconds(5)).until(() -> lobby.host.socket().isInputClosed());
        if (replacement != null) {
            WebSocketSession current = registry.find(guestId);
            handler.afterConnectionClosed(old, CloseStatus.NORMAL);
            assertThat(registry.find(guestId)).isSameAs(current);
            barrier(replacement); // Its first downlink must be PONG, never an old battle event.
            assertThat(downloads.get(replacement)).isEqualTo(2);
            send(replacement, "CREATE_ROOM", null, "{\"difficulty\":\"EASY\"}");
            assertRoom(next(replacement, "ROOM_STATE"), "WAITING", 1);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"refresh", "logout", "login", "disable"})
    void claimedNetworkStartCannotCommitAfterCredentialMutation(String mutation) throws Exception {
        Lobby lobby = lobby(true);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var rejected = new CompletableFuture<AuthFailure.Code>();
        doAnswer(call -> {
            assertThat(Thread.holdsLock(registry) || Thread.holdsLock(rooms)).isFalse();
            auth.requireOutsideAuthorizationBoundary();
            entered.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            try {
                return call.callRealMethod();
            } catch (AuthFailure failure) {
                rejected.complete(failure.code());
                throw failure;
            }
        }).when(matches).start(anyString(), any(WebSocketSession.class), any(ConnectionRegistry.Binding.class));
        send(lobby.host, "START_GAME", testRoom, "{}");
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            switch (mutation) {
                case "refresh" -> assertThat(refresh(value(lobby.guestTokens, "refreshToken")).statusCode()).isEqualTo(200);
                case "logout" -> assertThat(logout(value(lobby.hostTokens, "refreshToken")).statusCode()).isEqualTo(204);
                case "login" -> login("net_host");
                case "disable" -> auth.disablePlayer(UUID.fromString(value(lobby.guestTokens, "playerId")));
                default -> throw new AssertionError(mutation);
            }
        } finally { release.countDown(); }
        assertThat(rejected.get(5, TimeUnit.SECONDS)).isEqualTo(AuthFailure.Code.UNAUTHENTICATED);
        if (mutation.equals("login") || mutation.equals("logout")) {
            // The B09 scanner can close the revoked requester before the refusal frame is sent.
            assertDenialAndClose(lobby.host, "UNAUTHENTICATED", 1008);
        } else {
            assertCode(next(lobby.host, "ERROR"), "UNAUTHENTICATED");
        }
        assertThat(rooms.currentMatch(testRoom)).isNull();
        assertThat(rooms.pendingDeliveries()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"START_GAME", "LEAVE_ROOM"})
    void authorizationRefusalStillPrecedesMalformedBusinessAndSequenceErrors(String type) throws Exception {
        Lobby lobby = lobby(true);
        login("net_host");
        lobby.host.socket().sendText(command(type, "invalid", 0, "{\"extra\":true}"), true).get(5, TimeUnit.SECONDS);
        JsonNode error = next(lobby.host, "ERROR");
        assertCode(error, "UNAUTHENTICATED");
        assertThat(error.path("payload").path("requestSeq").isNull()).isTrue();
        await().atMost(Duration.ofSeconds(5)).until(() -> lobby.host.socket().isInputClosed());
        assertThat(rooms.currentMatch(testRoom)).isNull();
    }

    private Lobby lobby(boolean ready) throws Exception {
        JsonNode hostTokens = account("net_host");
        JsonNode guestTokens = account("net_guest");
        Lobby lobby = new Lobby(connect(hostTokens, ""), connect(guestTokens, ""), hostTokens, guestTokens);
        createAndJoin(lobby);
        if (ready) ready(lobby);
        return lobby;
    }

    private void createAndJoin(Lobby lobby) throws Exception {
        send(lobby.host, "CREATE_ROOM", null, "{\"difficulty\":\"MEDIUM\"}");
        testRoom = next(lobby.host, "ROOM_STATE").path("roomId").asText();
        send(lobby.guest, "JOIN_ROOM", testRoom, "{}");
        next(lobby.guest, "ROOM_STATE"); next(lobby.host, "ROOM_STATE");
    }

    private void ready(Lobby lobby) throws Exception {
        send(lobby.host, "READY", testRoom, "{\"ready\":true}");
        next(lobby.host, "ROOM_STATE"); next(lobby.guest, "ROOM_STATE");
        send(lobby.guest, "READY", testRoom, "{\"ready\":true}");
        next(lobby.guest, "ROOM_STATE"); next(lobby.host, "ROOM_STATE");
    }

    private String start(Lobby lobby) throws Exception {
        send(lobby.host, "START_GAME", testRoom, "{}");
        String id = next(lobby.host, "GAME_STARTED").path("payload").path("matchId").asText();
        assertThat(next(lobby.guest, "GAME_STARTED").path("payload").path("matchId").asText()).isEqualTo(id);
        return id;
    }

    private void send(Client client, String type, String room, String payload) throws Exception {
        long seq = uploads.merge(client, 1L, Long::sum);
        client.socket().sendText(command(type, room, seq, payload), true).get(5, TimeUnit.SECONDS);
    }

    private void move(Client client, String id, double x, double y) throws Exception { send(client, "MOVE_INPUT", testRoom, axes(id, x, y)); }
    private String axes(String id, double x, double y) { return "{\"matchId\":\"" + id + "\",\"axisX\":" + x + ",\"axisY\":" + y + "}"; }
    private void barrier(Client client) throws Exception { send(client, "PING", null, "{}"); next(client, "PONG"); }
    private JsonNode player(JsonNode snapshot, int i) { return snapshot.path("payload").path("players").get(i); }
    private double x(JsonNode snapshot, int i) { return player(snapshot, i).path("x").asDouble(); }
    private double y(JsonNode snapshot, int i) { return player(snapshot, i).path("y").asDouble(); }
    private void assertCode(JsonNode message, String code) { assertThat(message.path("payload").path("code").asText()).isEqualTo(code); }

    private JsonNode next(Client client, String type) throws Exception {
        for (int i = 0; i < 300; i++) {
            JsonNode message = receive(client);
            if (message.path("type").asText().equals(type)) return message;
            assertThat(message.path("type").asText()).isIn("SNAPSHOT", "ROOM_STATE");
        }
        throw new AssertionError("Missing " + type);
    }

    private JsonNode snapshotUntil(Client client, java.util.function.Predicate<JsonNode> condition) throws Exception {
        for (int i = 0; i < 30; i++) {
            JsonNode snapshot = next(client, "SNAPSHOT");
            if (condition.test(snapshot)) return snapshot;
        }
        throw new AssertionError("Expected authoritative movement");
    }

    private JsonNode stable(Client client, int count) throws Exception {
        JsonNode previous = next(client, "SNAPSHOT");
        int equal = 0;
        for (int i = 0; i < 20; i++) {
            JsonNode current = next(client, "SNAPSHOT");
            equal = x(current, 0) == x(previous, 0) && y(current, 0) == y(previous, 0)
                    && x(current, 1) == x(previous, 1) && y(current, 1) == y(previous, 1) ? equal + 1 : 0;
            if (equal == count) return current;
            previous = current;
        }
        throw new AssertionError("Direction did not stop");
    }

    private void assertEnd(Client client, String id, String reason) throws Exception {
        JsonNode message = next(client, "GAME_ENDED");
        assertThat(message.path("payload").path("matchId").asText()).isEqualTo(id);
        assertThat(message.path("payload").path("reason").asText()).isEqualTo(reason);
    }

    private record Lobby(Client host, Client guest, JsonNode hostTokens, JsonNode guestTokens) { }
}
