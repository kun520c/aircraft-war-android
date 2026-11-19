package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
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
    private final RoomMatchService matches = spy(new RoomMatchService(registry, rooms, auth, scheduler, nanos::get,
            (id, ids) -> worlds.apply(id, ids)));
    private final BattleWebSocketHandler handler = new BattleWebSocketHandler(registry, json, clock, rooms, auth, matches);
    private final MatchEventDispatcher dispatcher = new MatchEventDispatcher(rooms, matches, handler, json);

    @AfterEach void closeWorkers() { dispatcher.stop(); }

    @Test
    void blockedSnapshotDoesNotBlockTicksHealthyPeerOrAnotherRoomAndEndPurgesBacklog() throws Exception {
        // Fixed EASY trajectory survives the 301-step backpressure probe; no combat stubs.
        worlds = (id, ids) -> SharedWorld.create(id, ids, edu.hitsz.aircraftwar.core.Difficulty.EASY, 2);
        Lobby first = lobby();
        RoomMatch match = start(first);
        Gate gate = block(first.guest, "SNAPSHOT");
        try {
            step(match); dispatchNext(); gate.entered();
            idle(first.host);
            for (int i = 0; i < 300; i++) { step(match); dispatchNext(); }
            assertThat(match.settledWorld.getTick()).isEqualTo(301);
            assertThat(handler.pendingMessages(first.guest.session)).isLessThanOrEqualTo(255);
            assertThat(handler.pendingSendTasks()).isLessThanOrEqualTo(BattleWebSocketHandler.MAX_CONNECTIONS);
            assertThat(first.host.messages).anyMatch(message -> type(message).equals("SNAPSHOT"));
            Lobby second = lobby();
            RoomMatch other = start(second);
            step(other); dispatchNext(); idle(second.host); idle(second.guest);
            assertThat(second.host.messages).anyMatch(message -> type(message).equals("SNAPSHOT"));

            send(first.guest, "LEAVE_ROOM", first.id, "{}"); // Must return while its own send remains blocked.
            assertThat(rooms.currentMatch(first.id)).isNull();
            dispatchNext(); idle(first.host);
            assertThat(types(first.host)).endsWith("GAME_ENDED");
            assertThat(handler.pendingMessages(first.guest.session)).isEqualTo(1); // Only the reserved terminal message.
        } finally { gate.open(); }
        idle(first.guest);
        assertThat(types(first.guest)).containsExactly("IDLE", "GAME_STARTED", "SNAPSHOT", "GAME_ENDED");
        assertStream(first.host, match.loop.matchId);
        assertStream(first.guest, match.loop.matchId);
    }

    @Test
    void dequeuedSnapshotCannotEnterOutboxAfterInternalEndEvenBeforeTerminalDispatch() throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby);
        step(match);
        MatchEvent stale = poll();
        RoomManager.MatchDelivery context = rooms.delivery(match.loop.matchId);
        assertThat(matches.cancel(match)).isTrue();
        assertThat(context.ended).isTrue();
        handler.deliver(context, stale, BattleNetworkDto.from(stale, json));
        idle(lobby.host); idle(lobby.guest); // Terminal has not been dispatched: isolate the internal end fence.
        dispatchNext(); idle(lobby.host); idle(lobby.guest);
        assertThat(types(lobby.host)).containsExactly("IDLE", "GAME_STARTED", "GAME_ENDED");
        dispatcher.dispatch(stale);
        idle(lobby.host);
        assertThat(types(lobby.host)).containsExactly("IDLE", "GAME_STARTED", "GAME_ENDED");
        assertThat(rooms.pendingDeliveries()).isZero();
    }

    @Test
    void queuedSnapshotsCannotPrecedeStartOrFollowEndAndTickMustIncrease() throws Exception {
        Lobby lobby = lobby();
        send(lobby.host, "START_GAME", lobby.id, "{}");
        RoomMatch match = rooms.currentMatch(lobby.id);
        MatchEvent started = poll();
        step(match); MatchEvent first = poll();
        RoomManager.MatchDelivery context = rooms.delivery(match.loop.matchId);
        dispatcher.dispatch(first); // Snapshot without network start has no send entitlement.
        assertThat(handler.pendingMessages(lobby.host.session)).isZero();
        dispatcher.dispatch(started);
        dispatcher.dispatch(first);
        step(match); MatchEvent second = poll(); dispatcher.dispatch(second);
        dispatcher.dispatch(first); // A late lower tick is rejected.
        idle(lobby.host);
        assertThat(types(lobby.host)).containsExactly("IDLE", "GAME_STARTED", "SNAPSHOT", "SNAPSHOT");
        assertThat(matches.cancel(match)).isTrue(); dispatchNext(); idle(lobby.host);
        handler.deliver(context, second, BattleNetworkDto.from(second, json));
        assertStream(lobby.host, match.loop.matchId);
    }

    @Test
    void delayedOldEventsAndOldCallbacksCannotReachOrRemoveReplacement() throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby);
        step(match); MatchEvent delayed = poll();
        Peer replacement = peer(lobby.guest.player);
        handler.afterConnectionClosed(lobby.guest.session, CloseStatus.NORMAL);
        assertThat(registry.find(lobby.guest.player.playerId())).isSameAs(replacement.session);
        step(match); // Replacement detaches control but preserves the same world.
        dispatcher.dispatch(delayed); dispatchNext();
        send(replacement, "PING", null, "{}"); idle(replacement); idle(lobby.host);
        assertThat(types(replacement)).containsExactly("ROOM_STATE", "GAME_STARTED", "SNAPSHOT", "SNAPSHOT", "PONG");
        assertThat(replacement.messages.getFirst().path("seq").asLong()).isOne();
        assertThat(types(lobby.host)).endsWith("SNAPSHOT");
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        handler.afterConnectionClosed(replacement.session, CloseStatus.NORMAL);
        clock.advance(Duration.ofSeconds(30)); step(match); dispatchNext(); idle(lobby.host);
        assertThat(types(lobby.host)).endsWith("GAME_ENDED");
        assertThat(rooms.currentMatch(lobby.id)).isNull();
    }

    @Test
    void criticalEndOverflowClosesRecipientWhilePeerStillReceivesTerminalEvent() throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby);
        Gate gate = block(lobby.host, "PONG");
        try {
            send(lobby.host, "PING", null, "{}"); gate.entered();
            for (int i = 0; i < BattleWebSocketHandler.MAX_PENDING_MESSAGES; i++) send(lobby.host, "PING", null, "{}");
            assertThat(handler.pendingMessages(lobby.host.session)).isEqualTo(256);
            matches.cancel(match); dispatchNext(); idle(lobby.guest);
            assertThat(types(lobby.guest)).endsWith("GAME_ENDED");
            assertThat(handler.pendingMessages(lobby.host.session)).isOne();
        } finally { gate.open(); }
        idle(lobby.host);
        assertThat(lobby.host.closed).containsExactly(new CloseStatus(1013, "Send queue full"));
        assertThat(registry.find(lobby.host.player.playerId())).isNull();
        assertThat(types(lobby.host)).doesNotContain("GAME_ENDED");
    }

    @Test
    void globalTasksAreBoundedAndRepeatedEnqueuesDoNotCreateDuplicatePendingTasks() throws Exception {
        CountDownLatch allSending = new CountDownLatch(BattleWebSocketHandler.SEND_WORKERS);
        CountDownLatch release = new CountDownLatch(1);
        List<Peer> peers = new ArrayList<>();
        try {
            for (int i = 0; i < BattleWebSocketHandler.MAX_CONNECTIONS; i++) {
                Peer peer = transport(null); peers.add(peer);
                doAnswer(call -> {
                    noLocks(); allSending.countDown();
                    assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                    return null;
                }).when(peer.session).sendMessage(any());
                handler.afterConnectionEstablished(peer.session);
            }
            assertThat(allSending.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(handler.activeSendTasks()).isEqualTo(8);
            assertThat(handler.pendingSendTasks()).isEqualTo(120);
            for (Peer peer : peers) for (int i = 0; i < 4; i++) send(peer, "PING", null, "{}");
            assertThat(handler.pendingSendTasks()).isEqualTo(120);
            Peer rejected = peer(null);
            assertThat(rejected.closed).containsExactly(new CloseStatus(1013, "Send queue full"));
            assertThat(registry.find(rejected.player.playerId())).isNull();
        } finally { release.countDown(); }
        handler.close();
        assertThat(handler.sendersTerminated()).isTrue();
        assertThat(handler.pendingSendTasks()).isZero();
        assertThat(handler.activeSendTasks()).isZero();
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
            var pending = executor.submit(() -> sendRaw(lobby.host, "START_GAME", lobby.id, 1, "{}"));
            try {
                building.entered();
                sendRaw(lobby.host, "START_GAME", lobby.id, 2, "{}");
                assertThat(rooms.currentMatch(lobby.id)).isNotNull();
            } finally { building.open(); }
            pending.get(5, TimeUnit.SECONDS);
        }
        RoomMatch match = rooms.currentMatch(lobby.id);
        assertThat(scheduler.registrations).hasSize(2);
        assertThat(scheduler.registrations.stream().mapToInt(item -> item.cancellations().get()).sum()).isOne();
        dispatchNext(); assertThat(MatchTestSupport.poll(rooms)).isNull(); idle(lobby.host);
        assertThat(types(lobby.host)).containsExactlyInAnyOrder("IDLE", "ERROR", "GAME_STARTED");
        assertThat(lobby.host.messages.stream().filter(msg -> type(msg).equals("ERROR")).findFirst().orElseThrow()
                .path("payload").path("code").asText()).isEqualTo("INVALID_STATE");
        assertThat(match.state).isEqualTo(RoomMatch.State.ACTIVE);
    }

    @Test
    void rawConnectionSequenceFeedsTheExistingFifoCapacityRateLimitAndExpiryRules() throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby);
        send(lobby.host, "PING", null, "{}"); // seq 2 is intentionally absent from the input FIFO.
        for (int i = 0; i < 64; i++) {
            send(lobby.host, "MOVE_INPUT", lobby.id, axes(match, 1));
            send(lobby.guest, "ACTION_INPUT", lobby.id, dash(match));
        }
        assertThat(match.loop.pendingInputs()).isEqualTo(128);
        send(lobby.guest, "ACTION_INPUT", lobby.id, dash(match)); idle(lobby.guest);
        assertThat(lobby.guest.messages.getLast().path("payload").path("code").asText()).isEqualTo("INPUT_QUEUE_FULL");
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40));
        RoomGameLoop.TickResult result = match.loop.tickOnce();
        assertThat(result.inputs()).hasSize(32);
        assertThat(result.inputs().getFirst().seq()).isEqualTo(3);
        assertThat(result.inputs().get(1).type()).isEqualTo(PlayerInput.Type.ACTION_INPUT);
        for (int i = 0; i < 40; i++) send(lobby.host, "MOVE_INPUT", lobby.id, axes(match, 1));
        idle(lobby.host);
        assertThat(lobby.host.messages.getLast().path("payload").path("code").asText()).isEqualTo("RATE_LIMITED");
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(2));
        result = match.loop.tickOnce();
        assertThat(result.inputs()).isEmpty();
        assertThat(result.discarded()).isEqualTo(32);
    }

    @Test
    void projectionFailureEndsOnlyAffectedMatchAndTheRealConsumerContinues() throws Exception {
        ObjectMapper projection = spy(new ObjectMapper());
        AtomicBoolean fail = new AtomicBoolean(true);
        doAnswer(call -> {
            if (call.getArgument(0).getClass().getSimpleName().equals("Snapshot") && fail.compareAndSet(true, false))
                throw new IllegalStateException("controlled projection failure");
            return call.callRealMethod();
        }).when(projection).valueToTree(any());
        MatchEventDispatcher actualConsumer = new MatchEventDispatcher(rooms, matches, handler, projection);
        actualConsumer.start();
        try {
            Lobby first = lobby(); send(first.host, "START_GAME", first.id, "{}");
            RoomMatch match = rooms.currentMatch(first.id);
            await().atMost(Duration.ofSeconds(5)).until(() -> types(first.host).contains("GAME_STARTED"));
            step(match);
            await().atMost(Duration.ofSeconds(5)).until(() -> rooms.currentMatch(first.id) == null);
            await().atMost(Duration.ofSeconds(5)).until(() -> rooms.pendingDeliveries() == 0);
            assertThat(actualConsumer.isRunning()).isTrue();
            Lobby next = lobby(); send(next.host, "START_GAME", next.id, "{}");
            step(rooms.currentMatch(next.id));
            await().atMost(Duration.ofSeconds(5)).until(() -> types(next.host).contains("SNAPSHOT"));
        } finally { actualConsumer.stop(); }
        assertThat(handler.sendersTerminated()).isTrue();
        assertThat(rooms.pendingDeliveries()).isZero();
    }

    @Test
    void sendFailureDetachesOnlyItsPlayerAndLateCallbackLeavesOtherConnectionsUntouched() throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby);
        doAnswer(call -> { noLocks(); throw new IOException("controlled write failure"); }).when(lobby.guest.session).sendMessage(any());
        step(match); dispatchNext(); idle(lobby.guest);
        assertThat(registry.find(lobby.guest.player.playerId())).isNull();
        step(match); dispatchNext(); idle(lobby.host);
        assertThat(types(lobby.host)).endsWith("SNAPSHOT");
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        clock.advance(Duration.ofSeconds(30)); step(match); dispatchNext(); idle(lobby.host);
        assertThat(types(lobby.host)).endsWith("GAME_ENDED");
        assertThat(registry.find(lobby.host.player.playerId())).isSameAs(lobby.host.session);
        assertThat(lobby.guest.closed).containsExactly(CloseStatus.SERVER_ERROR);
    }

    @Test
    void shutdownDrainsRealTerminalEventsAndTerminatesWorkersWithoutLeakedTasks() throws Exception {
        dispatcher.start();
        Lobby lobby = lobby(); send(lobby.host, "START_GAME", lobby.id, "{}");
        await().atMost(Duration.ofSeconds(5)).until(() -> types(lobby.host).contains("GAME_STARTED"));
        dispatcher.stop();
        assertThat(types(lobby.host)).endsWith("GAME_ENDED");
        assertThat(lobby.host.messages.getLast().path("payload").path("reason").asText()).isEqualTo("SHUTDOWN");
        assertThat(rooms.currentMatch(lobby.id)).isNull();
        assertThat(rooms.pendingDeliveries()).isZero();
        assertThat(handler.sendersTerminated()).isTrue();
        assertThat(handler.pendingSendTasks()).isZero();
        assertThat(dispatcher.isRunning()).isFalse();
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
        step(broken); dispatchNext(); idle(failed.host);
        assertThat(failed.host.messages.getLast().path("payload").path("reason").asText()).isEqualTo("STEP_FAILED");
        assertThat(failed.host.messages.getLast().path("payload").path("ranked").asBoolean()).isFalse();
        step(other); dispatchNext(); idle(healthy.host);
        assertThat(types(healthy.host)).endsWith("SNAPSHOT");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void claimedLeaveRechecksOriginalBindingBeforeEnding(boolean rebindSameSession) throws Exception {
        Lobby lobby = lobby(); RoomMatch match = start(lobby); Gate gate = new Gate();
        doAnswer(call -> { gate.pause(); return call.callRealMethod(); }).when(matches).cancelParticipant(any(), any());
        try (var executor = Executors.newSingleThreadExecutor()) {
            var pending = executor.submit(() -> send(lobby.guest, "LEAVE_ROOM", lobby.id, "{}"));
            try {
                gate.entered();
                if (rebindSameSession) registry.replace(new ConnectionRegistry.Binding(lobby.guest.session, lobby.guest.player));
                else registry.invalidateBattleAccess(lobby.guest.player.playerId());
            } finally { gate.open(); }
            pending.get(5, TimeUnit.SECONDS);
        }
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        idle(lobby.guest);
        assertThat(lobby.guest.messages.getLast().path("payload").path("code").asText()).isEqualTo("INVALID_STATE");
        step(match); dispatchNext(); idle(lobby.host);
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        assertThat(types(lobby.host)).endsWith("SNAPSHOT");
        if (rebindSameSession) {
            // The original LEAVE and Flight are fenced, but the registry still has a current transport.
            assertThat(registry.binding(lobby.guest.player.playerId()).session()).isSameAs(lobby.guest.session);
            handler.afterConnectionClosed(lobby.guest.session, CloseStatus.NORMAL);
        }
        clock.advance(Duration.ofSeconds(30)); step(match); dispatchNext(); idle(lobby.host);
        assertThat(lobby.host.messages.getLast().path("payload").path("reason").asText()).isEqualTo("RECONNECT_TIMEOUT");
        assertThat(types(lobby.guest)).doesNotContain("GAME_ENDED");
        if (rebindSameSession) assertThat(lobby.guest.closed).isEmpty();
    }

    @Test
    void unexpectedConsumerFailureFailsClosedWithNoRestartSpinOrRetainedContexts() throws Exception {
        Lobby lobby = lobby(); start(lobby);
        org.mockito.Mockito.doThrow(new IllegalStateException("controlled queue consumer failure"))
                .when(rooms).nextMatchEvent(org.mockito.ArgumentMatchers.anyLong(), any());
        dispatcher.start();
        await().atMost(Duration.ofSeconds(5)).until(() -> !dispatcher.isRunning());
        assertThat(rooms.currentMatch(lobby.id)).isNull();
        assertThat(rooms.pendingDeliveries()).isZero();
        assertThat(handler.sendersTerminated()).isTrue();
        dispatcher.start();
        assertThat(dispatcher.isRunning()).isFalse();
    }

    @Test void failedInitialDeliveryRetiresBindingAndNextHandshakeRecoversSameMatch() throws Exception {
        Lobby lobby = lobby();
        RoomMatch match = start(lobby);
        var failOnce = new AtomicBoolean(true);
        doAnswer(call -> {
            Object update = call.callRealMethod();
            if (failOnce.getAndSet(false)) throw new IllegalStateException("initial state unavailable");
            return update;
        }).when(rooms).connected(any(), org.mockito.ArgumentMatchers.anyBoolean(), any());
        Peer failed = peer(lobby.host.player); idle(failed);
        assertThat(failed.closed).containsExactly(CloseStatus.SERVER_ERROR);
        assertThat(registry.find(failed.player.playerId())).isNull();
        assertThat(match.room.members.get(failed.player.playerId()).reconnectDeadline).isNotNull();
        Peer current = peer(lobby.host.player); idle(current);
        assertThat(types(current)).containsExactly("ROOM_STATE", "GAME_STARTED", "SNAPSHOT");
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
    }

    @Test
    void queuedEndKeepsItsOriginalRoomAndPrecedesNextBattleOnTheSameSocket() throws Exception {
        Lobby first = lobby();
        RoomMatch previous = start(first);
        step(previous); dispatchNext(); idle(first.host); idle(first.guest);
        Gate blocked = block(first.host, "PONG");
        RoomMatch next;
        String nextRoom;
        try {
            send(first.host, "PING", null, "{}"); blocked.entered();
            send(first.guest, "LEAVE_ROOM", first.id, "{}");
            assertThat(previous.result.reason()).isEqualTo(MatchEvent.EndReason.CANCELLED);
            send(first.guest, "CREATE_ROOM", null, "{\"difficulty\":\"EASY\"}"); idle(first.guest);
            nextRoom = first.guest.messages.getLast().required("roomId").asText();
            send(first.host, "JOIN_ROOM", nextRoom, "{}");
            send(first.host, "READY", nextRoom, "{\"ready\":true}");
            send(first.guest, "READY", nextRoom, "{\"ready\":true}");
            send(first.guest, "START_GAME", nextRoom, "{}");
            next = rooms.currentMatch(nextRoom);
            assertThat(next).isNotNull();
            assertThat(next.loop.matchId).isNotEqualTo(previous.loop.matchId);
            step(next);
            dispatchNext(); dispatchNext(); dispatchNext(); idle(first.guest);
            assertThat(first.guest.messages.getLast().required("payload").required("matchId").asText()).isEqualTo(next.loop.matchId);
        } finally { blocked.open(); }
        idle(first.host);
        for (Peer peer : List.of(first.host, first.guest)) {
            var battleFrames = peer.messages.stream().filter(frame ->
                    List.of("GAME_STARTED", "SNAPSHOT", "GAME_ENDED").contains(type(frame))).toList();
            assertThat(battleFrames).extracting(this::type)
                    .containsExactly("GAME_STARTED", "SNAPSHOT", "GAME_ENDED", "GAME_STARTED", "SNAPSHOT");
            assertThat(battleFrames).extracting(frame -> frame.required("roomId").asText())
                    .containsExactly(first.id, first.id, first.id, nextRoom, nextRoom);
            assertThat(battleFrames).extracting(frame -> frame.required("payload").required("matchId").asText())
                    .containsExactly(previous.loop.matchId, previous.loop.matchId, previous.loop.matchId, next.loop.matchId, next.loop.matchId);
            var ended = battleFrames.get(2).required("payload");
            assertThat(ended.required("finalTick").asLong()).isEqualTo(previous.result.finalTick());
            assertThat(ended.required("reason").asText()).isEqualTo(previous.result.reason().name());
        }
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
            step(match); dispatchNext(); writing.entered();
            replacement = peer(lobby.guest.player); idle(replacement);
            assertThat(types(replacement)).containsExactly("ROOM_STATE", "GAME_STARTED", "SNAPSHOT");
            assertThat(replacement.messages.getLast().required("tick").asLong()).isEqualTo(1);
        } finally { writing.open(); }
        idle(lobby.guest);
        assertThat(lobby.guest.closed).containsExactly(CloseStatus.SERVER_ERROR);
        assertThat(registry.find(lobby.guest.player.playerId())).isSameAs(replacement.session);
        var before = match.settledWorld.getPlayers().stream()
                .filter(player -> player.getPlayerId().equals(replacement.player.playerId())).findFirst().orElseThrow();
        send(replacement, "MOVE_INPUT", lobby.id, axes(match, 1));
        step(match); dispatchNext(); idle(replacement); idle(lobby.host);
        assertThat(rooms.currentMatch(lobby.id)).isSameAs(match);
        var after = match.settledWorld.getPlayers().stream()
                .filter(player -> player.getPlayerId().equals(before.getPlayerId())).findFirst().orElseThrow();
        assertThat(after.getX()).isGreaterThan(before.getX());
        var latest = replacement.messages.getLast();
        assertThat(type(latest)).isEqualTo("SNAPSHOT");
        assertThat(latest.required("tick").asLong()).isEqualTo(2);
        assertThat(latest.required("payload")).isEqualTo(lobby.host.messages.getLast().required("payload"));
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
        send(lobby.host, "START_GAME", lobby.id, "{}"); dispatchNext(); idle(lobby.host); idle(lobby.guest);
        return rooms.currentMatch(lobby.id);
    }
    private void step(RoomMatch match) {
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40));
        scheduler.registrations.stream().filter(task -> task == match.task).findFirst().orElseThrow().step().run();
    }
    private MatchEvent poll() { MatchEvent event = MatchTestSupport.poll(rooms); assertThat(event).isNotNull(); return event; }
    private void dispatchNext() { dispatcher.dispatch(poll()); }
    private void idle(Peer peer) { await().atMost(Duration.ofSeconds(5)).until(() -> handler.senderIdle(peer.session)); }
    private List<String> types(Peer peer) { return peer.messages.stream().map(this::type).toList(); }
    private String type(JsonNode message) { return message.path("type").asText(); }
    private String axes(RoomMatch match, double x) { return "{\"matchId\":\"" + match.loop.matchId + "\",\"axisX\":" + x + ",\"axisY\":0}"; }
    private String dash(RoomMatch match) { return "{\"matchId\":\"" + match.loop.matchId + "\",\"action\":\"DASH\"}"; }
    private void send(Peer peer, String type, String room, String payload) { sendRaw(peer, type, room, ++peer.seq, payload); }
    private void sendRaw(Peer peer, String type, String room, long seq, String payload) {
        handler.handleTextMessage(peer.session, new TextMessage("{\"version\":1,\"type\":\"" + type + "\",\"roomId\":"
                + (room == null ? "null" : "\"" + room + "\"") + ",\"playerId\":null,\"seq\":" + seq + ",\"tick\":null,\"payload\":" + payload + "}"));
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
        long seq = 0, tick = 0; boolean started = false, stopped = false;
        for (JsonNode message : peer.messages) {
            assertThat(message.path("seq").asLong()).isEqualTo(++seq);
            if (!message.path("payload").path("matchId").asText().equals(matchId)) continue;
            switch (type(message)) {
                case "GAME_STARTED" -> { assertThat(started).isFalse(); started = true; }
                case "SNAPSHOT" -> { assertThat(started && !stopped).isTrue(); assertThat(message.path("tick").asLong()).isGreaterThan(tick); tick = message.path("tick").asLong(); }
                case "GAME_ENDED" -> { assertThat(started && !stopped).isTrue(); stopped = true; }
                default -> throw new AssertionError(type(message));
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
