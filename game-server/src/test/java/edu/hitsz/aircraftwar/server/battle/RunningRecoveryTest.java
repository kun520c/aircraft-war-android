package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import edu.hitsz.aircraftwar.server.auth.AuthTransactions;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.*;

import static edu.hitsz.aircraftwar.server.battle.MatchTestSupport.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Deterministic memory/transport tests. The HTTP/MySQL/socket proof is a separate integration suite. */
@Timeout(20)
class RunningRecoveryTest {
    private final MutableClock clock = new MutableClock();
    private final ConnectionRegistry registry = new ConnectionRegistry();
    private final RoomManager rooms = new RoomManager(clock);
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicLong nanos = new AtomicLong();
    private final ManualScheduler scheduler = new ManualScheduler();
    private final AuthTransactions auth = activeAuthorization();
    private RoomMatchService.WorldFactory worlds = (id, ids, difficulty) -> SharedWorld.create(id, ids, difficulty, 2);
    private final RoomMatchService matches = new RoomMatchService(registry, rooms, auth, scheduler, nanos::get,
            (id, ids, difficulty) -> worlds.create(id, ids, difficulty));
    private final BattleWebSocketHandler handler = new BattleWebSocketHandler(registry, json, clock, rooms, auth, matches);
    private final MatchEventDispatcher dispatcher = new MatchEventDispatcher(rooms, matches, handler, json);

    RunningRecoveryTest() {
        doAnswer(call -> {
            assertThat(Thread.holdsLock(registry) || Thread.holdsLock(rooms)).isFalse();
            call.<Consumer<Instant>>getArgument(1).accept(call.<AuthenticatedPlayer>getArgument(0).accessExpiresAt());
            return null;
        }).when(auth).withActiveAccess(any(), any());
    }

    @AfterEach void stop() { matches.close(); dispatch(); handler.close(); }

    @Test void legalPingRenewsActivityButDetectionStartsAnIndependentWaitingGrace() throws Exception {
        Peer a = peer(null);
        String room = rooms.create(a.player, a.socket, "MEDIUM").roomId();
        clock.advance(Duration.ofSeconds(29)); send(a, "PING", null, "{}"); idle();
        assertThat(types(a)).containsExactly("PONG");
        clock.advance(Duration.ofMillis(29_999)); handler.cleanExpiredRooms(); idle();
        assertThat(a.open).isTrue();
        clock.advance(Duration.ofMillis(1)); handler.cleanExpiredRooms(); idle();
        assertThat(a.open).isFalse();
        clock.advance(Duration.ofMillis(29_999));
        Peer next = peer(a.player); send(next, "RESUME", room, "{}"); idle();
        assertThat(types(next)).containsExactly("ROOM_STATE");
        assertThat(next.messages.getFirst().path("payload").path("heartbeatTimeoutMs").asInt()).isEqualTo(30_000);
        handler.afterConnectionClosed(a.socket, CloseStatus.NORMAL);
        assertThat(registry.find(a.player.playerId())).isSameAs(next.socket);
    }

    @ParameterizedTest @ValueSource(strings = {"json", "stale", "payload", "unknown", "unauthorized"})
    void invalidOrUnauthorizedTrafficCannotExtendHeartbeat(String fault) throws Exception {
        Peer a = peer(null); send(a, "PING", null, "{}"); idle();
        clock.advance(Duration.ofSeconds(29));
        switch (fault) {
            case "json" -> handler.handleTextMessage(a.socket, new TextMessage("{"));
            case "stale" -> handler.handleTextMessage(a.socket, frame("PING", null, 1, "{}"));
            case "payload" -> send(a, "PING", null, "{\"bogus\":true}");
            case "unknown" -> send(a, "UNKNOWN", null, "{}");
            case "unauthorized" -> { registry.invalidateBattleAccess(a.player.playerId()); send(a, "PING", null, "{}"); }
            default -> throw new AssertionError();
        }
        clock.advance(Duration.ofSeconds(1)); handler.cleanExpiredRooms(); idle();
        assertThat(a.open).isFalse();
        assertThat(registry.find(a.player.playerId())).isNull();
    }

    @Test void runningHeartbeatDisconnectsAtBoundaryWhileTeammateAndWorldContinue() throws Exception {
        Battle battle = battle();
        send(battle.a, "MOVE_INPUT", battle.room, axes(battle.match, 1, 0));
        clock.advance(Duration.ofMillis(29_999)); send(battle.b, "PING", null, "{}");
        handler.cleanExpiredRooms(); assertThat(battle.a.open).isTrue();
        clock.advance(Duration.ofMillis(1)); handler.cleanExpiredRooms(); idle();
        assertThat(battle.a.open).isFalse(); assertThat(battle.b.open).isTrue();
        assertThat(battle.match.loop.pendingInputs()).isZero();
        send(battle.b, "MOVE_INPUT", battle.room, axes(battle.match, -1, 0));
        advance(battle.match); dispatch(); idle();
        assertThat(battle.match.settledWorld.getPlayers().get(0).getX()).isEqualTo(170);
        assertThat(battle.match.settledWorld.getPlayers().get(1).getX()).isCloseTo(331.4, within(1e-8));
        assertThat(rooms.currentMatch(battle.room)).isSameAs(battle.match);
        assertThat(battle.match.room.members.get(battle.a.player.playerId()).reconnectDeadline)
                .isEqualTo(clock.instant().plusSeconds(30));
    }

    @Test void recoveryTransfersOriginalWorldAndRejectsQueuedOldSnapshotsAndInputs() throws Exception {
        Battle battle = battle();
        send(battle.a, "MOVE_INPUT", battle.room, axes(battle.match, 0, -1));
        advance(battle.match); MatchEvent delayed = poll(rooms);
        send(battle.a, "MOVE_INPUT", battle.room, axes(battle.match, 1, 0));
        send(battle.a, "ACTION_INPUT", battle.room, "{\"matchId\":\"" + battle.match.loop.matchId + "\",\"action\":\"DASH\"}");
        assertThat(battle.match.loop.pendingInputs()).isEqualTo(2);
        handler.afterConnectionClosed(battle.a.socket, CloseStatus.NORMAL);
        assertThat(battle.match.loop.pendingInputs()).isZero();
        for (int i = 0; i < 22; i++) advance(battle.match);
        SharedWorldView accepted = battle.match.settledWorld;
        var offline = accepted.getPlayers().get(0);
        assertThat(offline.getX()).isEqualTo(170);
        assertThat(offline.getY()).isCloseTo(685 - 23 * 9.6, within(1e-8));
        Peer replacement = peer(battle.a.player);
        send(replacement, "RESUME", battle.room, "{}"); idle();
        assertThat(types(replacement)).containsExactly("ROOM_STATE", "GAME_STARTED", "SNAPSHOT");
        JsonNode full = replacement.messages.getLast();
        assertThat(full.path("tick").asLong()).isEqualTo(23);
        assertThat(full.path("payload")).isEqualTo(json.readTree(BattleNetworkDto.from(
                new MatchEvent.Snapshot(battle.room, battle.match.loop.matchId, 23, accepted), json).payload().toString()));
        assertThat(battle.match.participants.getFirst().session()).isSameAs(replacement.socket);
        dispatcher.dispatch(delayed); dispatch(); idle();
        assertThat(types(replacement)).containsExactly("ROOM_STATE", "GAME_STARTED", "SNAPSHOT");
        send(replacement, "MOVE_INPUT", battle.room, axes(battle.match, -1, 0));
        UUID id = battle.a.player.playerId();
        assertThatThrownBy(() -> battle.match.loop.submit(PlayerInput.move(battle.room, battle.match.loop.matchId,
                id, battle.a.socket, 99, 1, 0))).isInstanceOfSatisfying(RoomManager.RoomException.class,
                        failure -> assertThat(failure.code).isEqualTo("INVALID_STATE"));
        assertThatThrownBy(() -> battle.match.loop.submit(PlayerInput.dash(battle.room, battle.match.loop.matchId,
                id, battle.a.socket, 100))).isInstanceOfSatisfying(RoomManager.RoomException.class,
                        failure -> assertThat(failure.code).isEqualTo("INVALID_STATE"));
        handler.afterConnectionClosed(battle.a.socket, CloseStatus.NORMAL);
        advance(battle.match); dispatch(); idle();
        assertThat(replacement.messages.getLast().path("tick").asLong()).isEqualTo(24);
        var resumed = battle.match.settledWorld.getPlayers().get(0);
        assertThat(resumed.getX()).isCloseTo(160.4, within(1e-8));
        assertThat(resumed.getY()).isCloseTo(offline.getY(), within(1e-8));
        assertThat(resumed.getDashTicks()).isZero();
        send(replacement, "RESUME", battle.room, "{}"); idle();
        assertThat(types(replacement).subList(4, 7)).containsExactly("ROOM_STATE", "GAME_STARTED", "SNAPSHOT");
        assertThat(battle.match.settledWorld).isNotNull();
        for (int i = 0; i < replacement.messages.size(); i++) assertThat(replacement.messages.get(i).path("seq").asLong()).isEqualTo(i + 1);
    }

    @Test void recoveryBeforeFirstStepUsesInitialImmutableSnapshot() throws Exception {
        Battle battle = battle();
        Peer replacement = peer(battle.a.player);
        send(replacement, "RESUME", battle.room, "{}"); idle();
        assertThat(types(replacement)).containsExactly("ROOM_STATE", "GAME_STARTED", "SNAPSHOT");
        assertThat(replacement.messages.getLast().path("tick").asLong()).isZero();
        assertThat(replacement.messages.getLast().path("payload").path("players")).hasSize(2);
        assertThat(battle.match.settledWorld.getTick()).isZero();
    }

    @Test void repeatedReplacementCannotExtendGraceAndExactDeadlineEndsOnlyOnce() throws Exception {
        Battle battle = battle();
        Peer first = peer(battle.a.player);
        Instant deadline = battle.match.room.members.get(battle.a.player.playerId()).reconnectDeadline;
        clock.advance(Duration.ofSeconds(29)); Peer second = peer(battle.a.player);
        assertThat(battle.match.room.members.get(battle.a.player.playerId()).reconnectDeadline).isEqualTo(deadline);
        clock.advance(Duration.ofSeconds(1));
        send(second, "RESUME", battle.room, "{}"); idle();
        assertThat(second.messages.getLast().path("payload").path("code").asText()).isEqualTo("RESUME_EXPIRED");
        advance(battle.match); dispatch(); idle();
        assertThat(battle.match.result.reason()).isEqualTo(MatchEvent.EndReason.RECONNECT_TIMEOUT);
        assertThat(battle.match.result.outcome()).isEqualTo(MatchResult.Outcome.ABORTED);
        assertThat(battle.match.result.leaderboardEligible()).isFalse();
        MatchResult result = battle.match.result;
        advance(battle.match); handler.afterConnectionClosed(first.socket, CloseStatus.NORMAL);
        assertThat(matches.cancel(battle.match)).isFalse();
        assertThat(battle.match.result).isSameAs(result);
        assertThat(types(battle.b).stream().filter("GAME_ENDED"::equals)).hasSize(1);
        assertThat(rooms.pendingDeliveries()).isZero();
        assertThat(((Registration) battle.match.task).cancellations().get()).isOne();
        rooms.create(second.player, second.socket, "EASY"); rooms.create(battle.b.player, battle.b.socket, "EASY");
    }

    @ParameterizedTest @ValueSource(strings = {"session", "version"})
    void sameAccountWithDifferentLoginCannotInheritBattle(String changed) throws Exception {
        Battle battle = battle(); AuthenticatedPlayer old = battle.a.player;
        var other = new AuthenticatedPlayer(old.playerId(), old.username(), old.nickname(),
                changed.equals("session") ? UUID.randomUUID() : old.sessionId(),
                changed.equals("version") ? old.authVersion() + 1 : old.authVersion(), old.accessExpiresAt(),
                old.sessionExpiresAt(), old.createdAt(), old.accessHash());
        Peer replacement = peer(other); send(replacement, "RESUME", battle.room, "{}"); idle();
        assertThat(replacement.messages.getLast().path("payload").path("code").asText()).isEqualTo("RESUME_EXPIRED");
        advance(battle.match); dispatch();
        assertThat(battle.match.result.reason()).isEqualTo(MatchEvent.EndReason.PARTICIPANT_INELIGIBLE);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void recoveryWaitsForComputationAndForItsAcceptedImmutableState(boolean beforeAcceptance) throws Exception {
        CountDownLatch computing = new CountDownLatch(1), release = new CountDownLatch(1);
        worlds = (id, ids, difficulty) -> {
            SharedWorld world = spy(SharedWorld.create(id, ids, difficulty, 2));
            doAnswer(call -> {
                SharedWorldView snapshot = (SharedWorldView) call.callRealMethod();
                if (snapshot.getTick() > 0 && !beforeAcceptance) { computing.countDown(); await(release); }
                return snapshot;
            }).when(world).snapshot();
            return world;
        };
        Battle battle = battle();
        send(battle.a, "MOVE_INPUT", battle.room, axes(battle.match, 1, 0));
        try (var executor = Executors.newSingleThreadExecutor()) {
            nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40));
            Future<RoomGameLoop.TickResult> tick = executor.submit(battle.match.loop::tickOnce);
            RoomGameLoop.TickResult calculated = null;
            if (beforeAcceptance) calculated = tick.get(5, TimeUnit.SECONDS); else await(computing);
            Peer replacement = peer(battle.a.player);
            try {
                send(replacement, "RESUME", battle.room, "{}"); idle();
                assertThat(replacement.messages.getLast().path("payload").path("code").asText()).isEqualTo("SERVER_BUSY");
                assertThat(battle.match.settledWorld.getTick()).isZero();
            } finally { release.countDown(); }
            if (calculated == null) calculated = tick.get(5, TimeUnit.SECONDS);
            rooms.completeStep(battle.match, calculated);
            send(replacement, "RESUME", battle.room, "{}"); idle();
            assertThat(replacement.messages.getLast().path("tick").asLong()).isOne();
            assertThat(battle.match.settledWorld.getPlayers().get(0).getX()).isCloseTo(179.6, within(1e-8));
            advance(battle.match);
            assertThat(battle.match.settledWorld.getPlayers().get(0).getX()).isCloseTo(189.2, within(1e-8));
        }
    }

    @Test void naturalResultCanBeClaimedByOriginalSessionButExpiresAndNeverPollutesNextRoom() throws Exception {
        worlds = (id, ids, difficulty) -> SharedWorld.create(id, ids, Difficulty.EASY, 2, 500, 1);
        Battle battle = battle(); Peer replacement = peer(battle.a.player);
        advance(battle.match); dispatch(); idle();
        assertThat(battle.match.result.reason()).isEqualTo(MatchEvent.EndReason.TIME_LIMIT);
        send(replacement, "RESUME", battle.room, "{}"); idle();
        assertThat(types(replacement)).containsExactly("GAME_ENDED");
        assertThat(replacement.messages.getFirst().path("payload")).isEqualTo(battle.b.messages.getLast().path("payload"));
        assertThat(rooms.retainedResultCount()).isEqualTo(2);
        rooms.create(replacement.player, replacement.socket, "EASY");
        assertThat(rooms.retainedResultCount()).isOne();
        send(replacement, "RESUME", battle.room, "{}"); idle();
        assertThat(replacement.messages.getLast().path("payload").path("code").asText()).isEqualTo("RESUME_EXPIRED");
        clock.advance(Duration.ofSeconds(30)); rooms.expireDisconnected();
        assertThat(rooms.retainedResultCount()).isZero();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void queuedRecoveryBaselinePrecedesNaturalEndButCannotSurviveReplacement(boolean replaceAgain) throws Exception {
        worlds = (id, ids, difficulty) -> SharedWorld.create(id, ids, Difficulty.EASY, 2, 500, 1);
        Battle battle = battle();
        Peer replacement = peer(battle.a.player);
        CountDownLatch sending = new CountDownLatch(1), release = new CountDownLatch(1);
        doAnswer(call -> {
            JsonNode frame = json.readTree(((TextMessage) call.getArgument(0)).getPayload());
            if (frame.path("type").asText().equals("PONG")) { sending.countDown(); await(release); }
            replacement.messages.add(frame); return null;
        }).when(replacement.socket).sendMessage(any());
        Peer finalConnection = null;
        try {
            send(replacement, "PING", null, "{}"); await(sending);
            send(replacement, "RESUME", battle.room, "{}");
            if (replaceAgain) finalConnection = peer(battle.a.player);
            advance(battle.match); dispatch();
        } finally { release.countDown(); }
        idle();
        if (replaceAgain) {
            assertThat(types(replacement)).containsExactly("PONG"); // Only the previously admitted send can finish.
            send(finalConnection, "RESUME", battle.room, "{}"); idle();
            assertThat(types(finalConnection)).containsExactly("GAME_ENDED");
        } else {
            assertThat(types(replacement)).containsExactly("PONG", "ROOM_STATE", "GAME_STARTED", "SNAPSHOT", "GAME_ENDED");
            assertThat(replacement.messages.get(3).path("tick").asLong()).isZero();
            assertThat(replacement.messages.get(4).path("tick").asLong()).isOne();
        }
    }

    @Test void originalSessionDeadlineCannotBecomeAnotherRecoverableAccessExpiry() throws Exception {
        Battle battle = battle();
        clock.set(battle.a.player.sessionExpiresAt());
        advance(battle.match); dispatch(); idle();
        assertThat(battle.match.result.reason()).isEqualTo(MatchEvent.EndReason.PARTICIPANT_INELIGIBLE);
        assertThat(battle.match.result.outcome()).isEqualTo(MatchResult.Outcome.ABORTED);
        assertThat(rooms.retainedResultCount()).isZero();
    }

    @Test void retainedResultsAreBoundedAndRevocationRemovesOfflineClaim() {
        worlds = (id, ids, difficulty) -> SharedWorld.create(id, ids, Difficulty.EASY, 2, 500, 1);
        Lobby first = null, last = null;
        for (int i = 0; i < RoomManager.RESULT_CAPACITY / 2 + 1; i++) {
            Lobby lobby = readyRoom(rooms, registry, clock, "EASY");
            if (first == null) first = lobby;
            last = lobby;
            RoomMatch match = matches.start(lobby.id(), lobby.host().socket());
            advance(match);
            while (poll(rooms) != null) { }
            rooms.releaseDelivery(match.loop.matchId);
        }
        assertThat(rooms.retainedResultCount()).isEqualTo(RoomManager.RESULT_CAPACITY);
        Lobby evicted = first;
        assertThatThrownBy(() -> rooms.resumeResult(evicted.host().player(), evicted.id())).isInstanceOf(RoomManager.RoomException.class);
        assertThat(rooms.resumeResult(last.host().player(), last.id()).reason()).isEqualTo(MatchEvent.EndReason.TIME_LIMIT);
        rooms.authorizationCompleted(last.host().id(), true).run();
        Lobby revoked = last;
        assertThatThrownBy(() -> rooms.resumeResult(revoked.host().player(), revoked.id())).isInstanceOf(RoomManager.RoomException.class);
        clock.advance(Duration.ofSeconds(30)); rooms.expireDisconnected();
        assertThat(rooms.retainedResultCount()).isZero();
    }

    private Battle battle() throws Exception {
        Peer a = peer(null), b = peer(null);
        String room = rooms.create(a.player, a.socket, "MEDIUM").roomId();
        rooms.join(b.player, b.socket, room);
        rooms.ready(a.player.playerId(), a.socket, room, true); rooms.ready(b.player.playerId(), b.socket, room, true);
        RoomMatch match = matches.start(room, a.socket); dispatch(); idle();
        return new Battle(room, a, b, match);
    }

    private Peer peer(AuthenticatedPlayer existing) throws Exception {
        var player = existing != null ? existing : new AuthenticatedPlayer(UUID.randomUUID(), "pilot", "玩家",
                UUID.randomUUID(), 1, clock.instant().plusSeconds(900), clock.instant().plusSeconds(604800), clock.instant(), new byte[32]);
        Peer peer = new Peer(player, mock(WebSocketSession.class));
        when(peer.socket.isOpen()).thenAnswer(call -> peer.open.get());
        when(peer.socket.getAttributes()).thenReturn(new HashMap<>());
        when(peer.socket.getPrincipal()).thenReturn(UsernamePasswordAuthenticationToken.authenticated(player, null, List.of()));
        doAnswer(call -> { assertThat(Thread.holdsLock(registry) || Thread.holdsLock(rooms)).isFalse();
            peer.messages.add(json.readTree(((TextMessage) call.getArgument(0)).getPayload())); return null;
        }).when(peer.socket).sendMessage(any());
        doAnswer(call -> { peer.open.set(false); return null; }).when(peer.socket).close(any());
        handler.afterConnectionEstablished(peer.socket);
        return peer;
    }

    private void advance(RoomMatch match) { nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40)); ((Registration) match.task).step().run(); }
    private void dispatch() { MatchEvent event; while ((event = poll(rooms)) != null) dispatcher.dispatch(event); }
    private void idle() { handler.awaitDrained(5000); }
    private List<String> types(Peer peer) { return peer.messages.stream().map(node -> node.path("type").asText()).toList(); }
    private void send(Peer peer, String type, String room, String payload) { handler.handleTextMessage(peer.socket, frame(type, room, ++peer.seq, payload)); }
    private TextMessage frame(String type, String room, long seq, String payload) {
        return new TextMessage("{\"version\":1,\"type\":\"" + type + "\",\"roomId\":" + (room == null ? "null" : "\"" + room + "\"")
                + ",\"playerId\":null,\"seq\":" + seq + ",\"tick\":null,\"payload\":" + payload + "}");
    }
    private String axes(RoomMatch match, double x, double y) { return "{\"matchId\":\"" + match.loop.matchId + "\",\"axisX\":" + x + ",\"axisY\":" + y + "}"; }
    private record Battle(String room, Peer a, Peer b, RoomMatch match) { }
    private static final class Peer {
        final AuthenticatedPlayer player;
        final WebSocketSession socket;
        final AtomicBoolean open = new AtomicBoolean(true);
        final List<JsonNode> messages = new CopyOnWriteArrayList<>();
        long seq;
        Peer(AuthenticatedPlayer player, WebSocketSession socket) { this.player = player; this.socket = socket; }
    }
}
