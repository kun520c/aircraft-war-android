package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.*;

import static edu.hitsz.aircraftwar.server.battle.BattleWire.kind;
import static edu.hitsz.aircraftwar.server.battle.MatchTestSupport.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Deterministic memory/transport tests. The HTTP/MySQL/socket proof is a separate integration suite. */
@Timeout(20)
class RunningRecoveryTest {
    private final MutableClock clock = new MutableClock();
    private final ConnectionRegistry registry = new ConnectionRegistry();
    private final RoomManager rooms = new RoomManager(clock, registry, event -> { });
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicLong nanos = new AtomicLong();
    private final ManualScheduler scheduler = new ManualScheduler();
    private final SessionRegistry auth = activeAuthorization();
    private RoomMatchService.WorldFactory worlds = (id, ids, difficulty) -> SharedWorld.create(id, ids, difficulty, 2);
    private final RoomMatchService matches = new RoomMatchService(registry, rooms, auth, ignored -> { }, scheduler, nanos::get,
            (id, ids, difficulty) -> worlds.create(id, ids, difficulty));
    private final BattleWebSocketHandler handler = new BattleWebSocketHandler(registry, json, clock, rooms, auth, matches);

    @AfterEach void stop() { matches.close(); handler.close(); }

    @Test void legalPingRenewsActivityButDetectionStartsAnIndependentWaitingGrace() throws Exception {
        Peer a = peer(null);
        String room = rooms.create(a.player, "MEDIUM").roomId();
        clock.advance(Duration.ofSeconds(29)); send(a, "PING", null, "{}"); idle();
        assertThat(types(a)).containsExactly("IDLE", "PONG");
        clock.advance(Duration.ofMillis(29_999)); handler.cleanExpiredRooms(); idle();
        assertThat(a.open).isTrue();
        clock.advance(Duration.ofMillis(1)); handler.cleanExpiredRooms(); idle();
        assertThat(a.open).isFalse();
        clock.advance(Duration.ofMillis(29_999));
        Peer next = peer(a.player); idle();
        assertThat(types(next)).containsExactly("WAITING");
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
        send(battle.a, "MOVE", null, axes(battle.match, 1, 0));
        clock.advance(Duration.ofMillis(29_999)); send(battle.b, "PING", null, "{}");
        handler.cleanExpiredRooms(); assertThat(battle.a.open).isTrue();
        clock.advance(Duration.ofMillis(1)); handler.cleanExpiredRooms(); idle();
        assertThat(battle.a.open).isFalse(); assertThat(battle.b.open).isTrue();
        assertThat(battle.match.loop.pendingInputs()).isZero();
        send(battle.b, "MOVE", null, axes(battle.match, -1, 0));
        advance(battle.match); idle();
        assertThat(battle.match.settledWorld.getPlayers().get(0).getX()).isEqualTo(170);
        assertThat(battle.match.settledWorld.getPlayers().get(1).getX()).isCloseTo(331.4, within(1e-8));
        assertThat(rooms.currentMatch(battle.room)).isSameAs(battle.match);
        assertThat(battle.match.room.members.get(battle.a.player.playerId()).reconnectDeadline)
                .isEqualTo(clock.instant().plusSeconds(30));
    }

    @Test void recoveryTransfersOriginalWorldAndRejectsQueuedOldSnapshotsAndInputs() throws Exception {
        Battle battle = battle();
        var oldBinding = registry.binding(battle.a.player.playerId());
        send(battle.a, "MOVE", null, axes(battle.match, 0, -1));
        advance(battle.match); var oldView = battle.match.settledWorld;
        send(battle.a, "MOVE", null, axes(battle.match, 1, 0));
        send(battle.a, "DASH", null, "{\"matchId\":\"" + battle.match.loop.matchId + "\"}");
        assertThat(battle.match.loop.pendingInputs()).isEqualTo(2);
        handler.afterConnectionClosed(battle.a.socket, CloseStatus.NORMAL);
        assertThat(battle.match.loop.pendingInputs()).isZero();
        for (int i = 0; i < 22; i++) advance(battle.match);
        SharedWorldView accepted = battle.match.settledWorld;
        var offline = accepted.getPlayers().get(0);
        assertThat(offline.getX()).isEqualTo(170);
        assertThat(offline.getY()).isCloseTo(685 - 23 * 9.6, within(1e-8));
        Peer replacement = peer(battle.a.player);
        idle();
        assertThat(types(replacement)).containsExactly("RUNNING");
        JsonNode full = replacement.messages.getLast();
        assertThat(full.path("tick").asLong()).isEqualTo(23);
        assertThat(full).isEqualTo(json.readTree(json.writeValueAsBytes(
                BattleNetworkDto.project(new BattleFrame.Running(battle.room, "MEDIUM", accepted, Set.of(battle.a.player.playerId(), battle.b.player.playerId()), true)))));
        assertThat(registry.find(battle.a.player.playerId())).isSameAs(replacement.socket);
        var stale = new RoomGameLoop.TickResult(RoomGameLoop.Status.ADVANCED, oldView.getTick(), List.of(), 0, 0, oldView);
        synchronized (registry) { assertThat(rooms.publishSnapshot(battle.match, stale)).isFalse(); }
        idle();
        assertThat(types(replacement)).containsExactly("RUNNING");
        send(replacement, "MOVE", null, axes(battle.match, -1, 0));
        assertThatThrownBy(() -> battle.match.loop.submit(PlayerInput.move(battle.room, battle.match.loop.matchId,
                oldBinding, 99, 1, 0))).isInstanceOfSatisfying(RoomManager.RoomException.class,
                        failure -> assertThat(failure.code).isEqualTo("INVALID_STATE"));
        assertThatThrownBy(() -> battle.match.loop.submit(PlayerInput.dash(battle.room, battle.match.loop.matchId,
                oldBinding, 100))).isInstanceOfSatisfying(RoomManager.RoomException.class,
                        failure -> assertThat(failure.code).isEqualTo("INVALID_STATE"));
        handler.afterConnectionClosed(battle.a.socket, CloseStatus.NORMAL);
        advance(battle.match); idle();
        assertThat(replacement.messages.getLast().path("tick").asLong()).isEqualTo(24);
        var resumed = battle.match.settledWorld.getPlayers().get(0);
        assertThat(resumed.getX()).isCloseTo(160.4, within(1e-8));
        assertThat(resumed.getY()).isCloseTo(offline.getY(), within(1e-8));
        assertThat(resumed.getDashTicks()).isZero();
        idle();
        assertThat(types(replacement)).containsExactly("RUNNING", "RUNNING");
    }

    @Test void recoveryBeforeFirstStepUsesInitialImmutableSnapshot() throws Exception {
        Battle battle = battle();
        Peer replacement = peer(battle.a.player);
        idle();
        assertThat(types(replacement)).containsExactly("RUNNING");
        assertThat(replacement.messages.getLast().path("tick").asLong()).isZero();
        assertThat(replacement.messages.getLast().path("players")).hasSize(2);
        assertThat(battle.match.settledWorld.getTick()).isZero();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void repeatedReplacementCannotExtendGraceAndExactDeadlineEndsOnlyOnce(boolean rejectedStart) throws Exception {
        Battle battle = battle();
        handler.afterConnectionClosed(battle.a.socket, CloseStatus.NORMAL);
        Instant deadline = battle.match.room.members.get(battle.a.player.playerId()).reconnectDeadline;
        clock.advance(Duration.ofSeconds(20));
        Peer first = peer(battle.a.player); idle();
        assertThat(types(first)).containsExactly("RUNNING");
        if (rejectedStart) {
            send(first, "START", battle.room, "{}"); idle();
            assertThat(first.messages.getLast().path("code").asText()).isEqualTo("INVALID_STATE");
        }
        handler.afterConnectionClosed(first.socket, CloseStatus.NORMAL);
        assertThat(battle.match.room.members.get(battle.a.player.playerId()).reconnectDeadline).isEqualTo(deadline);
        clock.advance(Duration.ofSeconds(10));
        Peer second = peer(battle.a.player); idle();
        assertThat(types(second)).containsExactly("IDLE");
        advance(battle.match); idle();
        assertThat(battle.match.result.reason()).isEqualTo(MatchResult.EndReason.RECONNECT_TIMEOUT);
        assertThat(battle.match.result.outcome()).isEqualTo(MatchResult.Outcome.ABORTED);
        assertThat(battle.match.result.leaderboardEligible()).isFalse();
        MatchResult result = battle.match.result;
        advance(battle.match); handler.afterConnectionClosed(first.socket, CloseStatus.NORMAL);
        assertThat(matches.cancel(battle.match)).isFalse();
        assertThat(battle.match.result).isSameAs(result);
        assertThat(types(battle.b).stream().filter("ENDED"::equals)).hasSize(1);
        assertThat(((Registration) battle.match.task).cancellations().get()).isOne();
        rooms.create(second.player, "EASY"); rooms.create(battle.b.player, "EASY");
    }

    @Test
    void sameAccountWithDifferentLoginCannotInheritBattle() throws Exception {
        Battle battle = battle(); AuthenticatedPlayer old = battle.a.player;
        var other = new AuthenticatedPlayer(old.playerId(), old.username(), old.nickname(),
                UUID.randomUUID(), old.expiresAt(), old.createdAt());
        Peer replacement = peer(other); idle();
        assertThat(types(replacement)).containsExactly("IDLE");
        advance(battle.match);
        assertThat(battle.match.result.reason()).isEqualTo(MatchResult.EndReason.PARTICIPANT_INELIGIBLE);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void handshakeDuringComputationOrBeforeCommitStartsAtLastAcceptedTick(boolean beforeAcceptance) throws Exception {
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
        send(battle.a, "MOVE", null, axes(battle.match, 1, 0));
        try (var executor = Executors.newSingleThreadExecutor()) {
            nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40));
            Future<RoomGameLoop.TickResult> tick = executor.submit(battle.match.loop::tickOnce);
            RoomGameLoop.TickResult calculated = null;
            if (beforeAcceptance) calculated = tick.get(5, TimeUnit.SECONDS); else await(computing);
            Peer replacement = peer(battle.a.player);
            try {
                idle();
                assertThat(types(replacement)).containsExactly("RUNNING");
                assertThat(replacement.messages.getLast().path("tick").asLong()).isZero();
                assertThat(battle.match.settledWorld.getTick()).isZero();
            } finally { release.countDown(); }
            if (calculated == null) calculated = tick.get(5, TimeUnit.SECONDS);
            synchronized (registry) { rooms.completeStep(battle.match, calculated); }
            idle();
            assertThat(replacement.messages.getLast().path("tick").asLong()).isOne();
            assertThat(battle.match.settledWorld.getPlayers().get(0).getX()).isCloseTo(179.6, within(1e-8));
            advance(battle.match);
            assertThat(battle.match.settledWorld.getPlayers().get(0).getX()).isCloseTo(189.2, within(1e-8));
        }
    }

    @Test void naturalResultCanBeClaimedByOriginalSessionButExpiresAndNeverPollutesNextRoom() throws Exception {
        worlds = (id, ids, difficulty) -> SharedWorld.create(id, ids, Difficulty.EASY, 2, 500, 1);
        Battle battle = battle();
        handler.afterConnectionClosed(battle.a.socket, CloseStatus.NORMAL);
        advance(battle.match); idle();
        assertThat(battle.match.result.reason()).isEqualTo(MatchResult.EndReason.TIME_LIMIT);
        Peer replacement = peer(battle.a.player); idle();
        assertThat(types(replacement)).containsExactly("ENDED");
        assertThat(replacement.messages.getFirst()).isEqualTo(battle.b.messages.getLast());
        assertThat(rooms.retainedResultCount()).isEqualTo(2);
        rooms.create(replacement.player, "EASY");
        assertThat(rooms.retainedResultCount()).isOne();
        Peer nextRoom = peer(battle.a.player); idle();
        assertThat(types(nextRoom)).containsExactly("WAITING");
        clock.advance(Duration.ofSeconds(30)); rooms.expireDisconnected();
        assertThat(rooms.retainedResultCount()).isZero();
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void queuedRecoveryBaselinePrecedesNaturalEndButCannotSurviveReplacement(boolean replaceAgain) throws Exception {
        worlds = (id, ids, difficulty) -> SharedWorld.create(id, ids, Difficulty.EASY, 2, 500, 1);
        Battle battle = battle();
        Peer replacement = transport(battle.a.player);
        CountDownLatch sending = new CountDownLatch(1), release = new CountDownLatch(1);
        doAnswer(call -> {
            JsonNode frame = json.readTree(((TextMessage) call.getArgument(0)).getPayload());
            if (kind(frame).equals("RUNNING")) { sending.countDown(); await(release); }
            replacement.messages.add(frame); return null;
        }).when(replacement.socket).sendMessage(any());
        Peer finalConnection = null;
        try {
            handler.afterConnectionEstablished(replacement.socket); await(sending);
            advance(battle.match);
            if (replaceAgain) finalConnection = peer(battle.a.player); // End committed, END queued on the original socket.

            assertThat(types(battle.b)).as("healthy peer may drain independently").doesNotContain("ERROR");
        } finally { release.countDown(); }
        idle();
        if (replaceAgain) {
            assertThat(types(replacement)).containsExactly("RUNNING"); // Only the previously admitted send can finish.
            assertThat(types(finalConnection)).containsExactly("ENDED");
        } else {
            assertThat(types(replacement)).containsExactly("RUNNING", "ENDED");
            assertThat(replacement.messages.get(0).path("tick").asLong()).isZero();
            assertThat(replacement.messages.get(1).path("finalTick").asLong()).isOne();
        }
    }

    @Test void originalSessionDeadlineCannotBecomeAnotherRecoverableAccessExpiry() throws Exception {
        Battle battle = battle();
        clock.set(battle.a.player.expiresAt());
        advance(battle.match); idle();
        assertThat(battle.match.result.reason()).isEqualTo(MatchResult.EndReason.PARTICIPANT_INELIGIBLE);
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
        }
        assertThat(rooms.retainedResultCount()).isEqualTo(RoomManager.RESULT_CAPACITY);
        Lobby evicted = first;
        assertThat(rooms.retainedEnd(evicted.host().player())).isNull();
        assertThat(rooms.retainedEnd(last.host().player()).result().reason()).isEqualTo(MatchResult.EndReason.TIME_LIMIT);
        Runnable cancel;
        synchronized (registry) { cancel = rooms.sessionRevoked(last.host().id()); }
        cancel.run();
        Lobby revoked = last;
        assertThat(rooms.retainedEnd(revoked.host().player())).isNull();
        clock.advance(Duration.ofSeconds(30)); rooms.expireDisconnected();
        assertThat(rooms.retainedResultCount()).isZero();
    }

    @Test void handshakeDuringWinningBossHitGetsAcceptedBaselineThenTheOnlyFinalResult() throws Exception {
        CountDownLatch winningHit = new CountDownLatch(1), commit = new CountDownLatch(1);
        worlds = (id, ids, difficulty) -> {
            SharedWorld world = spy(aimedAtBoss(id, ids, difficulty));
            doAnswer(call -> {
                SharedWorldView view = (SharedWorldView) call.callRealMethod();
                if (view.getEndReason() == SharedWorldView.EndReason.BOSS_DEFEATED) {
                    winningHit.countDown(); await(commit);
                }
                return view;
            }).when(world).snapshot();
            return world;
        };
        Battle battle = battle();
        Peer replacement;
        try (var worker = Executors.newSingleThreadExecutor()) {
            var steps = worker.submit(() -> {
                for (int i = 0; i < 200 && battle.match.state == RoomMatch.State.ACTIVE; i++) advance(battle.match);
            });
            try {
                await(winningHit);
                handler.afterConnectionClosed(battle.a.socket, CloseStatus.NORMAL);
                replacement = peer(battle.a.player); idle();
                assertThat(types(replacement)).containsExactly("RUNNING");
                assertThat(replacement.messages.getLast().path("tick").asLong()).isEqualTo(battle.match.settledWorld.getTick());
            } finally { commit.countDown(); }
            steps.get(5, TimeUnit.SECONDS);
        }
        idle();
        assertThat(types(replacement)).containsExactly("RUNNING", "ENDED");
        assertThat(replacement.messages.getLast()).isEqualTo(battle.b.messages.getLast());
        assertThat(battle.match.result.reason()).isEqualTo(MatchResult.EndReason.BOSS_DEFEATED);
        assertThat(rooms.retainedEnd(replacement.player).result()).isSameAs(battle.match.result);
        assertThat(((Registration) battle.match.task).cancellations().get()).isOne();
    }

    @Test void simultaneousHandshakesLeaveOnlyOneControllerAndOneWorld() throws Exception {
        Battle battle = battle();
        Peer left = transport(battle.a.player), right = transport(battle.a.player);
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var futures = List.of(left, right).stream().map(peer -> workers.submit(() -> {
                ready.countDown(); await(start);
                handler.afterConnectionEstablished(peer.socket);
            })).toList();
            await(ready); start.countDown();
            for (var future : futures) future.get(5, TimeUnit.SECONDS);
        }
        idle();
        Peer current = registry.find(left.player.playerId()) == left.socket ? left : right;
        Peer other = current == left ? right : left;
        assertThat(types(current)).containsExactly("RUNNING");
        assertThat(other.open.get()).isFalse();
        send(other, "MOVE", null, axes(battle.match, 1, 0));
        handler.afterConnectionClosed(other.socket, CloseStatus.NORMAL);
        assertThat(battle.match.loop.pendingInputs()).isZero();
        send(current, "MOVE", null, axes(battle.match, -1, 0));
        advance(battle.match);
        assertThat(battle.match.settledWorld.getPlayers().getFirst().getX()).isCloseTo(160.4, within(1e-8));
        assertThat(rooms.currentMatch(battle.room)).isSameAs(battle.match);
    }

    @ParameterizedTest @ValueSource(ints = {2, 7, 14})
    void reconnectKeepsTheCurrentDashInvincibilityOrCooldownPhase(int tick) throws Exception {
        Battle battle = battle();
        send(battle.a, "MOVE", null, axes(battle.match, 1, 0));
        send(battle.a, "DASH", null, "{\"matchId\":\"" + battle.match.loop.matchId + "\"}");
        advance(battle.match);
        handler.afterConnectionClosed(battle.a.socket, CloseStatus.NORMAL);
        for (int i = 1; i < tick; i++) advance(battle.match);
        var accepted = battle.match.settledWorld;
        var pilot = accepted.getPlayers().getFirst();
        Peer replacement = peer(battle.a.player); idle();
        JsonNode recovered = replacement.messages.getLast().path("players").get(0);
        assertThat(recovered.path("dashTicks").asInt()).isEqualTo(pilot.getDashTicks());
        assertThat(recovered.path("invincibleTicks").asInt()).isEqualTo(pilot.getInvincibleTicks());
        assertThat(recovered.path("cooldownTicks").asInt()).isEqualTo(pilot.getCooldownTicks());
        String activeCounter = tick == 2 ? "dashTicks" : tick == 7 ? "invincibleTicks" : "cooldownTicks";
        assertThat(recovered.path(activeCounter).asInt()).isPositive();
        assertThat(recovered.required("dashTicks").asInt() > 0 || recovered.required("invincibleTicks").asInt() > 0).isEqualTo(pilot.isInvincible());
        assertThat(recovered.path("x").asDouble()).isEqualTo(pilot.getX());
        assertThat(recovered.path("hp").asInt()).isEqualTo(pilot.getAircraft().getHp());
        send(replacement, "MOVE", null, axes(battle.match, 0, 0));
        advance(battle.match);
        var next = battle.match.settledWorld.getPlayers().getFirst();
        if (tick == 2) {
            assertThat(next.getDashTicks()).isEqualTo(pilot.getDashTicks() - 1);
            assertThat(next.getX()).isGreaterThan(pilot.getX());
        } else {
            assertThat(next.getX()).isEqualTo(pilot.getX());
            if (tick == 7) assertThat(next.getInvincibleTicks()).isEqualTo(pilot.getInvincibleTicks() - 1);
            else assertThat(next.getCooldownTicks()).isEqualTo(pilot.getCooldownTicks() - 1);
        }
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void heartbeatAndCloseNotifyPeerOfOneOutage(boolean heartbeatFirst) throws Exception {
        Battle battle = battle();
        clock.advance(Duration.ofSeconds(29));
        send(battle.b, "PING", null, "{}"); idle();
        clock.advance(Duration.ofSeconds(1));
        if (heartbeatFirst) handler.cleanExpiredRooms();
        handler.afterConnectionClosed(battle.a.socket, CloseStatus.NORMAL);
        handler.cleanExpiredRooms(); idle();
        advance(battle.match); idle();
        assertThat(battle.b.messages.getLast().required("players").get(0).required("online").asBoolean()).isFalse();
        assertThat(battle.match.room.members.get(battle.a.player.playerId()).reconnectDeadline)
                .isEqualTo(clock.instant().plusSeconds(30));
    }

    @Test void oneStateBuildsTheSceneAndSocketGenerationsFenceTicksAndResults() throws Exception {
        worlds = (id, ids, difficulty) -> SharedWorld.create(id, ids, difficulty, 2, 21, 1500);
        Battle battle = battle();
        var screen = new BattleStateClient();
        var old = screen.open();
        var opening = battle.a.messages.getLast();
        assertThat(screen.accept(old, opening)).isTrue();
        assertThat(screen.world.tick()).isZero();
        assertThat(screen.world.boss()).isNull();
        for (int i = 0; i < 21; i++) advance(battle.match);
        idle();
        var full = battle.a.messages.getLast();
        assertThat(screen.accept(old, full)).isTrue();
        assertThat(screen.world.tick()).isEqualTo(21);
        assertThat(screen.accept(old, full)).isFalse();
        var sameScene = screen.world;
        var current = screen.open();
        assertThat(screen.accept(old, full)).isFalse();
        assertThat(screen.accept(current, opening)).isFalse();
        assertThat(screen.accept(current, full)).isTrue();
        assertThat(screen.world).isEqualTo(sameScene);
        var view = battle.match.settledWorld;
        assertThat(screen.world.field()).isEqualTo(new BattleStateClient.Field(512, 768));
        assertThat(screen.world.tickMs()).isEqualTo(40);
        assertThat(screen.world.players()).hasSize(2);
        for (int i = 0; i < 2; i++) {
            var p = view.getPlayers().get(i); var aircraft = p.getAircraft();
            assertThat(screen.world.players().get(i)).isEqualTo(new BattleStateClient.Pilot(p.getPlayerId(),
                    p.getEntityId(), p.getX(), p.getY(), aircraft.getWidth(), aircraft.getHeight(), aircraft.getHp(),
                    aircraft.getMaxHp(), aircraft.isValid(), p.getScore(), p.getBossDamage(), p.getDashTicks(),
                    p.getInvincibleTicks(), p.getCooldownTicks(), true));
        }
        assertThat(screen.world.enemies()).isNotEmpty().containsExactlyElementsOf(
                view.getEnemies().stream().map(RunningRecoveryTest::enemy).toList());
        assertThat(screen.world.boss()).isEqualTo(enemy(view.getBoss()));
        assertThat(screen.world.bullets()).isNotEmpty().containsExactlyElementsOf(view.getBullets().stream().map(b -> {
            var e = b.getEntity();
            return new BattleStateClient.Bullet(b.getEntityId(), e.getKind().name(), b.getOwnerPlayerId(),
                    e.getLocationX(), e.getLocationY(), e.getWidth(), e.getHeight(), e.getPower(), e.isValid());
        }).toList());
        System.out.println("R4 sampleRunning " + full);
        assertThat(matches.cancel(battle.match)).isTrue();
        idle();
        var end = battle.a.messages.getLast();
        assertThat(screen.accept(current, end)).isTrue();
        assertThat(screen.result.players()).hasSize(2);
        assertThat(screen.accept(current, end)).isFalse();
        assertThat(screen.accept(current, full)).isFalse();
        assertThat(screen.accept(screen.open(), end)).isTrue();
        assertThat(screen.resultCount()).isOne();
        long latest = screen.open();
        var conflict = end.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) conflict).put("finalTick", 0);
        assertThatThrownBy(() -> screen.accept(latest, conflict)).isInstanceOf(java.io.IOException.class);
        send(battle.a, "CREATE", null, "{\"difficulty\":\"HARD\"}"); idle();
        var waiting = battle.a.messages.getLast();
        assertThat(screen.accept(latest, waiting)).isTrue();
        assertThat(screen.accept(latest, end)).isFalse();
        assertThat(screen.accept(latest, full)).isFalse();
        assertThat(screen.accept(old, opening)).isFalse();
        var lateTick = full.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) lateTick).put("tick", 9999);
        assertThat(screen.accept(latest, lateTick)).isFalse();
        String nextRoom = waiting.required("roomId").asText();
        rooms.join(battle.b.player, nextRoom);
        rooms.ready(battle.a.player.playerId(), battle.a.socket, nextRoom, true);
        rooms.ready(battle.b.player.playerId(), battle.b.socket, nextRoom, true);
        var nextMatch = matches.start(nextRoom, battle.a.socket);
        idle();
        assertThat(screen.accept(latest, battle.a.messages.getLast())).isTrue();
        assertThat(screen.world.matchId().toString()).isEqualTo(nextMatch.loop.matchId);
        assertThat(screen.world.tick()).isZero();
        assertThat(screen.accept(latest, lateTick)).isFalse();
        assertThat(screen.accept(latest, end)).isFalse();
        assertThat(screen.world.roomId()).isEqualTo(nextRoom);
    }

    private static BattleStateClient.Enemy enemy(edu.hitsz.aircraftwar.core.world.SharedEntityView tracked) {
        var e = tracked.getEntity();
        return new BattleStateClient.Enemy(tracked.getEntityId(), e.getKind().name(), e.getLocationX(),
                e.getLocationY(), e.getWidth(), e.getHeight(), e.getHp(), e.getMaxHp(), e.isValid());
    }

    private Battle battle() throws Exception {
        Peer a = peer(null), b = peer(null);
        String room = rooms.create(a.player, "MEDIUM").roomId();
        rooms.join(b.player, room);
        rooms.ready(a.player.playerId(), a.socket, room, true); rooms.ready(b.player.playerId(), b.socket, room, true);
        RoomMatch match = matches.start(room, a.socket); idle();
        return new Battle(room, a, b, match);
    }

    private Peer peer(AuthenticatedPlayer existing) throws Exception {
        Peer peer = transport(existing);
        handler.afterConnectionEstablished(peer.socket);
        return peer;
    }

    private Peer transport(AuthenticatedPlayer existing) throws Exception {
        var player = existing != null ? existing : new AuthenticatedPlayer(UUID.randomUUID(), "pilot", "玩家",
                UUID.randomUUID(), clock.instant().plusSeconds(900), clock.instant());
        Peer peer = new Peer(player, mock(WebSocketSession.class));
        when(peer.socket.isOpen()).thenAnswer(call -> peer.open.get());
        when(peer.socket.getAttributes()).thenReturn(new HashMap<>());
        when(peer.socket.getPrincipal()).thenReturn(UsernamePasswordAuthenticationToken.authenticated(player, null, List.of()));
        doAnswer(call -> { assertThat(Thread.holdsLock(registry) || Thread.holdsLock(rooms)).isFalse();
            peer.messages.add(json.readTree(((TextMessage) call.getArgument(0)).getPayload())); return null;
        }).when(peer.socket).sendMessage(any());
        doAnswer(call -> { peer.open.set(false); return null; }).when(peer.socket).close(any());
        peers.add(peer);
        return peer;
    }

    private void advance(RoomMatch match) { nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40)); ((Registration) match.task).step().run(); }
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private void idle() { org.awaitility.Awaitility.await().pollInterval(Duration.ofMillis(5)).atMost(Duration.ofSeconds(5))
            .until(() -> peers.stream().allMatch(peer -> handler.senderIdle(peer.socket))); }
    private List<String> types(Peer peer) { return peer.messages.stream().map(node -> kind(node)).toList(); }
    private void send(Peer peer, String type, String room, String payload) { handler.handleTextMessage(peer.socket, frame(type, room, ++peer.seq, payload)); }
    private TextMessage frame(String type, String room, long seq, String payload) {
        return new TextMessage(BattleWire.command(type, room, seq, payload));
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
