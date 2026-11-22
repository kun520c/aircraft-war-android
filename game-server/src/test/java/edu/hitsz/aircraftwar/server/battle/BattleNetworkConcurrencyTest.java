package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import static edu.hitsz.aircraftwar.server.battle.BattleWire.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static org.awaitility.Awaitility.await;

/** Controlled Mock transports; these tests do not claim real socket slow-reader measurements. */
@Timeout(30)
class BattleNetworkConcurrencyTest {
    private final MutableClock clock = new MutableClock();
    private final ConnectionRegistry registry = new ConnectionRegistry();
    private final RoomManager rooms = spy(new RoomManager(clock, registry, event -> { }));
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicLong nanos = new AtomicLong();
    private final MatchTestSupport.ManualScheduler scheduler = new MatchTestSupport.ManualScheduler();
    private final SessionRegistry auth = MatchTestSupport.activeAuthorization();
    private BiFunction<String, List<UUID>, SharedWorld> worlds = (id, ids) -> SharedWorld.create(id, ids, 900);
    private final RoomMatchService matches = spy(new RoomMatchService(registry, rooms, auth, ignored -> { }, scheduler, nanos::get,
            (id, ids) -> worlds.apply(id, ids)));
    private final BattleWebSocketHandler handler = new BattleWebSocketHandler(registry, json, clock, rooms, auth, matches);

    @AfterEach void closeWorkers() { handler.close(); }

    @Test
    void blockedSnapshotDoesNotBlockTicksHealthyPeerOrAnotherRoomAndEndPurgesBacklog() throws Exception {
        // Fixed EASY trajectory survives the 301-step backpressure probe; no combat stubs.
        worlds = (id, ids) -> SharedWorld.create(id, ids, edu.hitsz.aircraftwar.core.Difficulty.EASY, 2);
        Lobby first = lobby();
        RoomMatch match = start(first);
        Gate gate = block(first.guest, "RUNNING");
        try {
            step(match); gate.entered();
            idle(first.host);
            for (int i = 0; i < 300; i++) { step(match); }
            assertThat(match.settledWorld.getTick()).isEqualTo(301);
            assertThat(handler.pendingMessages(first.guest.session)).isOne();
            var slowBox = registry.binding(first.guest.player.playerId()).outbox();
            assertThat(slowBox.skipped()).isEqualTo(299);
            assertThat(handler.writerCount()).isLessThanOrEqualTo(BattleWebSocketHandler.MAX_CONNECTIONS);
            assertThat(first.host.messages).anyMatch(message -> type(message).equals("RUNNING"));
            Lobby second = lobby();
            RoomMatch other = start(second);
            step(other); idle(second.host); idle(second.guest);
            assertThat(second.host.messages).anyMatch(message -> type(message).equals("RUNNING"));

            send(first.guest, "LEAVE", null, "{\"matchId\":\"" + match.loop.matchId + "\"}"); // Must return while its own send remains blocked.
            assertThat(rooms.currentMatch(first.id)).isNull();
            idle(first.host);
            assertThat(types(first.host)).endsWith("ENDED");
            assertThat(handler.pendingMessages(first.guest.session)).isEqualTo(1); // Only the reserved terminal message.
        } finally { gate.open(); }
        idle(first.guest);
        assertThat(types(first.guest)).containsExactly("IDLE", "RUNNING", "RUNNING", "ENDED");
        assertStream(first.host, match.loop.matchId);
        assertStream(first.guest, match.loop.matchId);
    }

    @Test
    void aNewOrdinaryTickStaysAfterAnInterveningControlFrame() throws Exception {
        Lobby lobby = lobby();
        RoomMatch match = start(lobby);
        Gate gate = block(lobby.guest, "PONG");
        try {
            send(lobby.guest, "PING", null, "{}");
            gate.entered();
            step(match);
            send(lobby.guest, "PING", null, "{}");
            step(match);
            step(match);
            assertThat(handler.pendingMessages(lobby.guest.session)).isEqualTo(2);
        } finally { gate.open(); }
        idle(lobby.guest);
        assertThat(types(lobby.guest)).containsExactly("IDLE", "RUNNING", "PONG", "PONG", "RUNNING");
        assertThat(lobby.guest.messages.getLast().required("tick").longValue()).isEqualTo(3);
    }

    @Test
    void queuedSnapshotsCannotPrecedeStartOrFollowEndAndTickMustIncrease() throws Exception {
        Lobby lobby = lobby();
        RoomMatch match = start(lobby);
        step(match); idle(lobby.host);
        var old = match.settledWorld;
        step(match); idle(lobby.host);
        var stale = new RoomGameLoop.TickResult(RoomGameLoop.Status.ADVANCED, old.getTick(), List.of(), 0, 0, old);
        synchronized (registry) { assertThat(rooms.publishSnapshot(match, stale)).isFalse(); }
        assertThat(matches.cancel(match)).isTrue();
        synchronized (registry) { assertThat(rooms.publishSnapshot(match, stale)).isFalse(); }
        idle(lobby.host);
        assertStream(lobby.host, match.loop.matchId);
    }

    @Test
    void delayedOldEventsAndOldCallbacksCannotReachOrRemoveReplacement() throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby);
        step(match);
        Peer replacement = peer(lobby.guest.player);
        handler.afterConnectionClosed(lobby.guest.session, CloseStatus.NORMAL);
        assertThat(registry.find(lobby.guest.player.playerId())).isSameAs(replacement.session);
        step(match); // Replacement detaches control but preserves the same world.

        send(replacement, "PING", null, "{}"); idle(replacement); idle(lobby.host);
        assertThat(types(replacement)).containsExactly("RUNNING", "RUNNING", "PONG");
        assertThat(replacement.messages.getFirst().required("tick").asLong()).isOne();
        assertThat(types(lobby.host)).endsWith("RUNNING");
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        handler.afterConnectionClosed(replacement.session, CloseStatus.NORMAL);
        clock.advance(Duration.ofSeconds(30)); step(match); idle(lobby.host);
        assertThat(types(lobby.host)).endsWith("ENDED");
        assertThat(rooms.currentMatch(lobby.id)).isNull();
    }

    @Test
    void criticalEndOverflowClosesRecipientWhilePeerStillReceivesTerminalEvent() throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby);
        Gate gate = block(lobby.host, "PONG");
        try {
            send(lobby.host, "PING", null, "{}"); gate.entered();
            for (int i = 0; i < BattleWebSocketHandler.MAX_PENDING_MESSAGES; i++) send(lobby.host, "PING", null, "{}");
            assertThat(registry.battleAccess(lobby.host.player.playerId(), lobby.host.session, clock.instant())).isNull();
            matches.cancel(match); idle(lobby.guest);
            assertThat(types(lobby.guest)).endsWith("ENDED");
            assertThat(handler.pendingMessages(lobby.host.session)).isZero();
        } finally { gate.open(); }
        idle(lobby.host);
        assertThat(lobby.host.closed).containsExactly(new CloseStatus(1013, "Send queue full"));
        assertThat(registry.find(lobby.host.player.playerId())).isNull();
        assertThat(types(lobby.host)).doesNotContain("ENDED");
    }

    @Test
    void eightBlockedWritersCannotDelayNinthAndRetiredWriterStillOccupiesSlot() throws Exception {
        List<Lobby> games = new ArrayList<>();
        List<RoomMatch> active = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            Lobby game = lobby();
            games.add(game);
            active.add(start(game));
        }
        var release = new CountDownLatch(1);
        var entered = new CountDownLatch(8);
        List<Long> stepTimes = new ArrayList<>();
        try {
            for (var game : games.subList(0, 4)) {
                for (Peer peer : List.of(game.host, game.guest)) {
                    doAnswer(call -> { noLocks(); entered.countDown(); MatchTestSupport.await(release); return null; })
                            .when(peer.session).sendMessage(any());
                    send(peer, "PING", null, "{}");
                }
            }
            MatchTestSupport.await(entered);
            long begin = System.nanoTime();
            step(active.get(4));
            idle(games.get(4).host);
            long healthyMicros = (System.nanoTime() - begin) / 1000;
            assertThat(games.get(4).host.messages.getLast().path("tick").asLong()).isOne();
            for (int round = 0; round < 5; round++) {
                for (RoomMatch match : active) {
                    long before = System.nanoTime();
                    step(match);
                    stepTimes.add(System.nanoTime() - before);
                }
            }
            assertThat(active).allMatch(match -> match.settledWorld.getTick() >= 5);
            assertThat(handler.writerCount()).isEqualTo(128);
            long liveWriters = Thread.getAllStackTraces().keySet().stream()
                    .filter(thread -> thread.getName().startsWith("battle-writer-")).count();
            assertThat(liveWriters).isGreaterThanOrEqualTo(128);
            var slow = games.getFirst().host;
            var box = registry.binding(slow.player.playerId()).outbox();
            assertThat(box.size()).isOne();
            assertThat(box.skipped()).isGreaterThanOrEqualTo(4);
            stepTimes.sort(Long::compareTo);
            System.out.printf("R4 capacity rooms=64 writers=%d healthyObservedUs=%d stepN=%d stepP95Us=%d stepP99Us=%d heapUsed=%d slowPending=%d slowSkipped=%d%n",
                    handler.peakWriters(), healthyMicros, stepTimes.size(), stepTimes.get(303) / 1000,
                    stepTimes.get(316) / 1000, Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory(),
                    box.size(), box.skipped());
            handler.afterConnectionClosed(slow.session, CloseStatus.NORMAL);
            Peer rejected = peer(null);
            assertThat(rejected.closed).containsExactly(ConnectionOutbox.OVERLOADED);
            assertThat(handler.writerCount()).isEqualTo(128);
        } finally { release.countDown(); }
        idle(games.getFirst().host);
        assertThat(peer(null).closed).isEmpty();
        handler.close();
        assertThat(handler.writerCount()).isZero();
        assertThat(handler.peakWriters()).isEqualTo(128);
        assertThat(scheduler.registrations).allMatch(task -> task.cancellations().get() == 1);
    }

    @Test
    void concurrentClaimedStartsPublishExactlyOneWorldOutsideAuthorizationAndConnectionLocks() throws Exception {
        Lobby lobby = lobby(); Gate building = new Gate(); AtomicBoolean first = new AtomicBoolean(true);
        worlds = (id, ids) -> {
            assertThat(Thread.holdsLock(registry) || Thread.holdsLock(rooms)).isFalse();
            if (first.compareAndSet(true, false)) building.pause();
            return SharedWorld.create(id, ids, 900);
        };
        try (var executor = Executors.newSingleThreadExecutor()) {
            var pending = executor.submit(() -> sendRaw(lobby.host, "START", lobby.id, 1, "{}"));
            try {
                building.entered();
                sendRaw(lobby.host, "START", lobby.id, 2, "{}");
                assertThat(rooms.currentMatch(lobby.id)).isNotNull();
            } finally { building.open(); }
            pending.get(5, TimeUnit.SECONDS);
        }
        RoomMatch match = rooms.currentMatch(lobby.id);
        assertThat(scheduler.registrations).hasSize(2);
        assertThat(scheduler.registrations.stream().mapToInt(item -> item.cancellations().get()).sum()).isOne();
        idle(lobby.host);
        assertThat(types(lobby.host)).containsExactlyInAnyOrder("IDLE", "ERROR", "RUNNING");
        assertThat(lobby.host.messages.stream().filter(msg -> type(msg).equals("ERROR")).findFirst().orElseThrow()
                .path("code").asText()).isEqualTo("INVALID_STATE");
        assertThat(match.state).isEqualTo(RoomMatch.State.ACTIVE);
    }

    @Test
    void rawConnectionSequenceFeedsTheExistingFifoCapacityRateLimitAndExpiryRules() throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby);
        send(lobby.host, "PING", null, "{}"); // seq 2 is intentionally absent from the input FIFO.
        for (int i = 0; i < 64; i++) {
            send(lobby.host, "MOVE", null, axes(match, 1));
            send(lobby.guest, "DASH", null, dash(match));
        }
        assertThat(match.loop.pendingInputs()).isEqualTo(128);
        send(lobby.guest, "DASH", null, dash(match)); idle(lobby.guest);
        assertThat(lobby.guest.messages.getLast().path("code").asText()).isEqualTo("INPUT_QUEUE_FULL");
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40));
        RoomGameLoop.TickResult result = match.loop.tickOnce();
        assertThat(result.inputs()).hasSize(32);
        assertThat(result.inputs().getFirst().seq()).isEqualTo(3);
        assertThat(result.inputs().get(1).type()).isEqualTo(PlayerInput.Type.ACTION_INPUT);
        for (int i = 0; i < 40; i++) send(lobby.host, "MOVE", null, axes(match, 1));
        idle(lobby.host);
        assertThat(lobby.host.messages.getLast().path("code").asText()).isEqualTo("RATE_LIMITED");
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(2));
        result = match.loop.tickOnce();
        assertThat(result.inputs()).isEmpty();
        assertThat(result.discarded()).isEqualTo(32);
    }

    @Test
    void projectionFailureEndsOnlyItsCurrentMatchAndLateReportCannotCancelSuccessor() throws Exception {
        Lobby bad = lobby(), healthy = lobby();
        worlds = (id, ids) -> {
            var world = SharedWorld.create(id, ids, 900);
            if (!ids.contains(bad.host.player.playerId())) return world;
            var observed = spy(world);
            doAnswer(call -> {
                var view = (edu.hitsz.aircraftwar.core.world.SharedWorldView) call.callRealMethod();
                if (view.getTick() == 0) return view;
                var corrupt = spy(view);
                org.mockito.Mockito.doThrow(new IllegalStateException("unprojectable enemies")).when(corrupt).getEnemies();
                return corrupt;
            }).when(observed).snapshot();
            return observed;
        };
        RoomMatch broken = start(bad), other = start(healthy);
        step(broken);
        await().atMost(Duration.ofSeconds(3)).until(() -> rooms.currentMatch(bad.id) == null);
        idle(bad.host); idle(bad.guest);
        assertThat(broken.result.reason()).isEqualTo(MatchResult.EndReason.RESULT_FAILED);
        assertThat(types(bad.host)).endsWith("ENDED");
        step(other); idle(healthy.host);
        assertThat(types(healthy.host)).endsWith("RUNNING");
        String id = rooms.create(bad.host.player, "MEDIUM").roomId();
        rooms.join(bad.guest.player, id);
        rooms.ready(bad.host.player.playerId(), bad.host.session, id, true);
        rooms.ready(bad.guest.player.playerId(), bad.guest.session, id, true);
        RoomMatch next = matches.start(id, bad.host.session);
        matches.projectionFailed(registry.binding(bad.host.player.playerId()), bad.id, broken.loop.matchId);
        assertThat(rooms.currentMatch(id)).isSameAs(next);
    }

    @Test
    void anEncodingErrorRetiresOnlyItsWriterAndTheSameWorldContinues() throws Exception {
        long failingPong = 9999;
        var module = new SimpleModule();
        module.addSerializer(Long.class, new JsonSerializer<>() {
            @Override public void serialize(Long value, JsonGenerator output, SerializerProvider serializers) throws IOException {
                noLocks();
                if (value == failingPong) throw new IOException("controlled encoding failure");
                output.writeNumber(value);
            }
        });
        json.registerModule(module);
        Lobby lobby = lobby();
        RoomMatch match = start(lobby);
        send(lobby.guest, "PING", null, "{}");
        idle(lobby.guest);
        sendRaw(lobby.guest, "PING", null, failingPong, "{}");
        idle(lobby.guest);
        assertThat(lobby.guest.closed).containsExactly(CloseStatus.SERVER_ERROR);
        assertThat(registry.find(lobby.guest.player.playerId())).isNull();
        step(match);
        idle(lobby.host);
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        assertThat(lobby.host.messages.getLast().required("tick").longValue()).isOne();
    }

    @Test
    void sendFailureDetachesOnlyItsPlayerAndLateCallbackLeavesOtherConnectionsUntouched() throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby);
        doAnswer(call -> { noLocks(); throw new IOException("controlled write failure"); }).when(lobby.guest.session).sendMessage(any());
        step(match); idle(lobby.guest);
        assertThat(registry.find(lobby.guest.player.playerId())).isNull();
        step(match); idle(lobby.host);
        assertThat(types(lobby.host)).endsWith("RUNNING");
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        clock.advance(Duration.ofSeconds(30)); step(match); idle(lobby.host);
        assertThat(types(lobby.host)).endsWith("ENDED");
        assertThat(registry.find(lobby.host.player.playerId())).isSameAs(lobby.host.session);
        assertThat(lobby.guest.closed).containsExactly(CloseStatus.SERVER_ERROR);
    }

    @Test
    void shutdownDrainsRealTerminalEventsAndTerminatesWorkersWithoutLeakedTasks() throws Exception {
        Lobby lobby = lobby(); send(lobby.host, "START", lobby.id, "{}");
        await().atMost(Duration.ofSeconds(5)).until(() -> types(lobby.host).contains("RUNNING"));
        handler.close();
        assertThat(types(lobby.host)).endsWith("ENDED");
        assertThat(lobby.host.messages.getLast().path("reason").asText()).isEqualTo("SHUTDOWN");
        assertThat(rooms.currentMatch(lobby.id)).isNull();
        assertThat(handler.writerCount()).isZero();
    }

    @Test
    void worldFailureProducesUnrankedTerminalEventAndDoesNotAffectAnotherRoom() throws Exception {
        AtomicBoolean first = new AtomicBoolean(true);
        worlds = (id, ids) -> {
            SharedWorld world = spy(SharedWorld.create(id, ids, 900));
            if (first.compareAndSet(true, false)) org.mockito.Mockito.doCallRealMethod().doThrow(new IllegalStateException("controlled world failure"))
                    .when(world).snapshot();
            return world;
        };
        Lobby failed = lobby(); RoomMatch broken = start(failed);
        Lobby healthy = lobby(); RoomMatch other = start(healthy);
        step(broken); idle(failed.host);
        assertThat(failed.host.messages.getLast().path("reason").asText()).isEqualTo("STEP_FAILED");
        assertThat(failed.host.messages.getLast().has("ranked")).isFalse();
        step(other); idle(healthy.host);
        assertThat(types(healthy.host)).endsWith("RUNNING");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void claimedLeaveRechecksOriginalBindingBeforeEnding(boolean rebindSameSession) throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby); Gate gate = new Gate();
        doAnswer(call -> { gate.pause(); return call.callRealMethod(); }).when(matches).cancelParticipant(any(), any());
        try (var executor = Executors.newSingleThreadExecutor()) {
            var pending = executor.submit(() -> send(lobby.guest, "LEAVE", null, "{\"matchId\":\"" + match.loop.matchId + "\"}"));
            try {
                gate.entered();
                if (rebindSameSession) registry.replace(new ConnectionRegistry.Binding(lobby.guest.session, lobby.guest.player));
                else registry.invalidateBattleAccess(lobby.guest.player.playerId());
            } finally { gate.open(); }
            pending.get(5, TimeUnit.SECONDS);
        }
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        idle(lobby.guest);
        assertThat(lobby.guest.messages.getLast().path("code").asText()).isEqualTo("INVALID_STATE");
        step(match); idle(lobby.host);
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        assertThat(types(lobby.host)).endsWith("RUNNING");
        if (rebindSameSession) {
            // The original LEAVE and writer are fenced, but the registry still has a current transport.
            assertThat(registry.binding(lobby.guest.player.playerId()).session()).isSameAs(lobby.guest.session);
            registry.remove(lobby.guest.player.playerId(), lobby.guest.session);
            handler.afterConnectionClosed(lobby.guest.session, CloseStatus.NORMAL);
            step(match);
        }
        clock.advance(Duration.ofSeconds(30)); step(match); idle(lobby.host);
        assertThat(lobby.host.messages.getLast().path("reason").asText()).isEqualTo("RECONNECT_TIMEOUT");
        assertThat(types(lobby.guest)).doesNotContain("ENDED");
        if (rebindSameSession) assertThat(lobby.guest.closed).isEmpty();
    }

    @Test
    void shutdownUnblocksStalledWriteAndPreservesHealthyTerminalWithinOneBudget() throws Exception {
        Lobby lobby = lobby(); RoomMatch game = start(lobby);
        var entered = new CountDownLatch(1);
        var closed = new CountDownLatch(1);
        doAnswer(call -> {
            noLocks(); entered.countDown();
            while (closed.getCount() != 0) {
                try { closed.await(); } catch (InterruptedException ignored) { /* mock waits for socket close */ }
            }
            return null;
        }).when(lobby.guest.session).sendMessage(any());
        doAnswer(call -> { noLocks(); lobby.guest.open.set(false); closed.countDown(); return null; })
                .when(lobby.guest.session).close(any());
        step(game); MatchTestSupport.await(entered);
        long begin = System.nanoTime();
        try { handler.close(); } finally { closed.countDown(); }
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin);
        assertThat(elapsed).isLessThan(6000);
        assertThat(handler.writerCount()).isZero();
        assertThat(types(lobby.host)).endsWith("ENDED");
        assertThat(game.result.reason()).isEqualTo(MatchResult.EndReason.SHUTDOWN);
        assertThat(peer(null).closed).containsExactly(ConnectionOutbox.OVERLOADED);
        assertThat(scheduler.registrations.getFirst().cancellations().get()).isOne();
        System.out.printf("R4 shutdown elapsedMs=%d writersAfter=%d%n", elapsed, handler.writerCount());
    }

    @Test void failedInitialDeliveryRetiresBindingAndNextHandshakeRecoversSameMatch() throws Exception {
        Lobby lobby = lobby();
        RoomMatch match = start(lobby);
        var failOnce = new AtomicBoolean(true);
        doAnswer(call -> {
            Object update = call.callRealMethod();
            if (failOnce.getAndSet(false)) throw new IllegalStateException("initial state unavailable");
            return update;
        }).when(rooms).connected(any(), org.mockito.ArgumentMatchers.anyBoolean());
        Peer failed = peer(lobby.host.player); idle(failed);
        assertThat(failed.closed).containsExactly(CloseStatus.SERVER_ERROR);
        assertThat(registry.find(failed.player.playerId())).isNull();
        assertThat(match.room.members.get(failed.player.playerId()).reconnectDeadline).isNotNull();
        Peer current = peer(lobby.host.player); idle(current);
        assertThat(types(current)).containsExactly("RUNNING");
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
    }

    @Test
    void queuedEndKeepsItsOriginalRoomAndPrecedesNextBattleOnTheSameSocket() throws Exception {
        Lobby first = lobby();
        RoomMatch previous = start(first);
        step(previous); idle(first.host); idle(first.guest);
        Gate blocked = block(first.host, "PONG");
        RoomMatch next;
        String nextRoom;
        try {
            send(first.host, "PING", null, "{}"); blocked.entered();
            send(first.guest, "LEAVE", null, "{\"matchId\":\"" + previous.loop.matchId + "\"}");
            assertThat(previous.result.reason()).isEqualTo(MatchResult.EndReason.CANCELLED);
            send(first.guest, "CREATE", null, "{\"difficulty\":\"EASY\"}"); idle(first.guest);
            nextRoom = first.guest.messages.getLast().required("roomId").asText();
            send(first.host, "JOIN", nextRoom, "{}");
            send(first.host, "READY", nextRoom, "{\"ready\":true}");
            send(first.guest, "READY", nextRoom, "{\"ready\":true}");
            send(first.guest, "START", nextRoom, "{}");
            next = rooms.currentMatch(nextRoom);
            assertThat(next).isNotNull();
            assertThat(next.loop.matchId).isNotEqualTo(previous.loop.matchId);
            step(next);
            idle(first.guest);
            assertThat(first.guest.messages.getLast().required("matchId").asText()).isEqualTo(next.loop.matchId);
        } finally { blocked.open(); }
        idle(first.host);
        for (Peer peer : List.of(first.host, first.guest)) {
            var battleFrames = peer.messages.stream().filter(frame ->
                    List.of("RUNNING", "ENDED").contains(type(frame))).toList();
            assertThat(battleFrames).extracting(this::type)
                    .containsExactly("RUNNING", "RUNNING", "ENDED", "RUNNING", "RUNNING");
            assertThat(battleFrames).extracting(frame -> frame.required("roomId").asText())
                    .containsExactly(first.id, first.id, first.id, nextRoom, nextRoom);
            assertThat(battleFrames).extracting(frame -> frame.required("matchId").asText())
                    .containsExactly(previous.loop.matchId, previous.loop.matchId, previous.loop.matchId, next.loop.matchId, next.loop.matchId);
            var newLobby = peer.messages.stream().filter(frame -> type(frame).equals("WAITING")
                    && frame.path("roomId").asText().equals(nextRoom)).findFirst().orElseThrow();
            assertThat(peer.messages.indexOf(battleFrames.get(2))).isLessThan(peer.messages.indexOf(newLobby));
            var ended = battleFrames.get(2);
            assertThat(ended.required("finalTick").asLong()).isEqualTo(previous.result.finalTick());
            assertThat(ended.required("reason").asText()).isEqualTo(previous.result.reason().name());
        }
    }

    @Test
    void severalUnsentEndsPrecedeEveryFollowingLobbyOnTheSameSlowSocket() throws Exception {
        Lobby first = lobby();
        RoomMatch current = start(first);
        Gate slow = block(first.host, "PONG");
        List<RoomMatch> ended = new ArrayList<>();
        try {
            send(first.host, "PING", null, "{}"); slow.entered();
            for (int i = 0; i < 3; i++) {
                step(current);
                send(first.guest, "LEAVE", null, "{\"matchId\":\"" + current.loop.matchId + "\"}");
                ended.add(current);
                send(first.guest, "CREATE", null, "{\"difficulty\":\"EASY\"}"); idle(first.guest);
                String room = first.guest.messages.getLast().required("roomId").asText();
                send(first.host, "JOIN", room, "{}");
                send(first.host, "READY", room, "{\"ready\":true}");
                send(first.guest, "READY", room, "{\"ready\":true}");
                send(first.guest, "START", room, "{}");
                current = rooms.currentMatch(room);
                assertThat(current).isNotNull();
            }
        } finally { slow.open(); }
        for (var peer : List.of(first.host, first.guest)) {
            idle(peer);
            var terminals = peer.messages.stream().filter(msg -> type(msg).equals("ENDED")).toList();
            assertThat(terminals).hasSize(3);
            for (int i = 0; i < ended.size(); i++) {
                var frame = terminals.get(i);
                assertThat(frame.path("matchId").asText()).isEqualTo(ended.get(i).loop.matchId);
                assertThat(frame.path("reason").asText()).isEqualTo("CANCELLED");
                String nextRoom = i + 1 < ended.size() ? ended.get(i + 1).room.roomId : current.room.roomId;
                var waiting = peer.messages.stream().filter(msg -> type(msg).equals("WAITING")
                        && msg.path("roomId").asText().equals(nextRoom)).findFirst().orElseThrow();
                assertThat(peer.messages.indexOf(frame)).isLessThan(peer.messages.indexOf(waiting));
            }
        }
    }

    @Test
    void secondSocketOneSlotShortFailsStartForBothAndSameReadyPlayersCanRetry() throws Exception {
        Lobby game = lobby();
        var slow = block(game.guest, "PONG");
        try {
            send(game.guest, "PING", null, "{}"); slow.entered();
            for (int i = 0; i < 255; i++) send(game.guest, "PING", null, "{}");
            assertThat(handler.pendingMessages(game.guest.session)).isEqualTo(255);
            send(game.host, "START", game.id, "{}"); idle(game.host);
            assertThat(game.host.messages.getLast().path("code").asText()).isEqualTo("SERVER_BUSY");
            assertThat(rooms.currentMatch(game.id)).isNull();
            assertThat(scheduler.registrations.getFirst().cancellations().get()).isOne();
        } finally { slow.open(); }
        idle(game.guest);
        for (var peer : List.of(game.host, game.guest)) assertThat(types(peer)).doesNotContain("RUNNING");
        assertThat(start(game)).isNotNull();
        for (var peer : List.of(game.host, game.guest)) assertThat(types(peer)).endsWith("RUNNING");
    }

    @Test
    void writeFailureAfterTakeoverCannotDetachReplacementOrInterruptItsInputs() throws Exception {
        Lobby lobby = lobby();
        RoomMatch match = start(lobby);
        Gate writing = new Gate();
        doAnswer(call -> {
            noLocks(); writing.pause(); throw new IOException("retired socket write");
        }).when(lobby.guest.session).sendMessage(any());
        Peer replacement;
        try {
            step(match); writing.entered();
            replacement = peer(lobby.guest.player); idle(replacement);
            assertThat(types(replacement)).containsExactly("RUNNING");
            assertThat(replacement.messages.getLast().required("tick").asLong()).isEqualTo(1);
        } finally { writing.open(); }
        idle(lobby.guest);
        assertThat(lobby.guest.closed).containsExactly(CloseStatus.SERVER_ERROR);
        assertThat(registry.find(lobby.guest.player.playerId())).isSameAs(replacement.session);
        var before = match.settledWorld.getPlayers().stream()
                .filter(player -> player.getPlayerId().equals(replacement.player.playerId())).findFirst().orElseThrow();
        send(replacement, "MOVE", null, axes(match, 1));
        step(match); idle(replacement); idle(lobby.host);
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        var after = match.settledWorld.getPlayers().stream()
                .filter(player -> player.getPlayerId().equals(before.getPlayerId())).findFirst().orElseThrow();
        assertThat(after.getX()).isGreaterThan(before.getX());
        var latest = replacement.messages.getLast();
        assertThat(type(latest)).isEqualTo("RUNNING");
        assertThat(latest.required("tick").asLong()).isEqualTo(2);
        assertThat(latest).isEqualTo(lobby.host.messages.getLast());
        assertThat(replacement.closed).isEmpty();
    }

    private Lobby lobby() throws Exception {
        Peer host = peer(null), guest = peer(null);
        String id = rooms.create(host.player, "EASY").roomId();
        rooms.join(guest.player, id);
        rooms.ready(host.player.playerId(), host.session, id, true);
        rooms.ready(guest.player.playerId(), guest.session, id, true);
        idle(host); idle(guest);
        return new Lobby(id, host, guest);
    }
    private RoomMatch start(Lobby lobby) {
        send(lobby.host, "START", lobby.id, "{}"); idle(lobby.host); idle(lobby.guest);
        return rooms.currentMatch(lobby.id);
    }
    private void step(RoomMatch match) {
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40));
        scheduler.registrations.stream().filter(task -> task == match.task).findFirst().orElseThrow().step().run();
    }
    private void idle(Peer peer) { await().pollInterval(Duration.ofMillis(2)).atMost(Duration.ofSeconds(5)).until(() -> handler.senderIdle(peer.session)); }
    private List<String> types(Peer peer) { return peer.messages.stream().map(this::type).toList(); }
    private String type(JsonNode message) { return kind(message); }
    private String axes(RoomMatch match, double x) { return "{\"matchId\":\"" + match.loop.matchId + "\",\"axisX\":" + x + ",\"axisY\":0}"; }
    private String dash(RoomMatch match) { return "{\"matchId\":\"" + match.loop.matchId + "\"}"; }
    private void send(Peer peer, String type, String room, String payload) { sendRaw(peer, type, room, ++peer.seq, payload); }
    private void sendRaw(Peer peer, String type, String room, long seq, String payload) {
        handler.handleTextMessage(peer.session, new TextMessage(BattleWire.command(type, room, seq, payload)));
    }
    private Peer peer(AuthenticatedPlayer existing) throws Exception {
        Peer peer = transport(existing);
        handler.afterConnectionEstablished(peer.session);
        return peer;
    }
    private Peer transport(AuthenticatedPlayer existing) throws Exception {
        var player = existing != null ? existing : new AuthenticatedPlayer(UUID.randomUUID(), "pilot", "玩家", UUID.randomUUID(),
                clock.instant().plusSeconds(900), clock.instant());
        WebSocketSession session = mock(WebSocketSession.class);
        Peer peer = new Peer(player, session);
        when(session.isOpen()).thenAnswer(call -> peer.open.get());
        when(session.getAttributes()).thenReturn(new HashMap<>());
        when(session.getPrincipal()).thenReturn(UsernamePasswordAuthenticationToken.authenticated(player, null, List.of()));
        doAnswer(call -> { noLocks(); peer.messages.add(json.readTree(((TextMessage) call.getArgument(0)).getPayload())); return null; })
                .when(session).sendMessage(any());
        doAnswer(call -> { noLocks(); peer.closed.add(call.getArgument(0)); peer.open.set(false); return null; }).when(session).close(any());
        return peer;
    }
    private Gate block(Peer peer, String type) throws Exception {
        Gate gate = new Gate(); AtomicBoolean once = new AtomicBoolean();
        doAnswer(call -> {
            noLocks(); JsonNode message = json.readTree(((TextMessage) call.getArgument(0)).getPayload());
            if (type(message).equals(type) && once.compareAndSet(false, true)) gate.pause();
            peer.messages.add(message); return null;
        }).when(peer.session).sendMessage(any());
        return gate;
    }
    private void noLocks() { assertThat(Thread.holdsLock(registry) || Thread.holdsLock(rooms)).isFalse(); }
    private void assertStream(Peer peer, String matchId) {
        long tick = -1;
        boolean stopped = false;
        for (JsonNode message : peer.messages) {
            if (!message.path("matchId").asText().equals(matchId)) continue;
            if (kind(message).equals("RUNNING")) {
                assertThat(stopped).isFalse();
                long next = message.required("tick").asLong();
                if (tick < 0) assertThat(next).isZero();
                assertThat(next).isGreaterThan(tick);
                tick = next;
            } else {
                assertThat(kind(message)).isEqualTo("ENDED");
                assertThat(stopped).isFalse();
                assertThat(message.required("finalTick").asLong()).isGreaterThanOrEqualTo(tick);
                stopped = true;
            }
        }
        assertThat(stopped).isTrue();
    }
    private static final class Peer {
        final AuthenticatedPlayer player; final WebSocketSession session;
        final List<JsonNode> messages = new CopyOnWriteArrayList<>(); final List<CloseStatus> closed = new CopyOnWriteArrayList<>();
        final AtomicBoolean open = new AtomicBoolean(true); long seq;
        Peer(AuthenticatedPlayer player, WebSocketSession session) { this.player = player; this.session = session; }
    }
    private record Lobby(String id, Peer host, Peer guest) { }
    private static final class Gate {
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        void pause() { entered.countDown(); MatchTestSupport.await(release); }
        void entered() { MatchTestSupport.await(entered); }
        void open() { release.countDown(); }
    }
}
