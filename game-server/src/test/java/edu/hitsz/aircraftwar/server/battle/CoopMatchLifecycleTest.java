package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static edu.hitsz.aircraftwar.server.battle.MatchTestSupport.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 内部并发门闩与容量证明；真实 socket 主链在 CoopBattleNetworkIntegrationTest。 */
@Timeout(20)
class CoopMatchLifecycleTest {
    private final MutableClock clock = new MutableClock();
    private final ConnectionRegistry connections = new ConnectionRegistry();
    private final RoomManager rooms = new RoomManager(clock, connections, event -> { });
    private final ManualScheduler scheduler = new ManualScheduler();
    private final AtomicLong nanos = new AtomicLong();

    @ParameterizedTest @ValueSource(strings = {"leave_first", "win_before_leave", "revoke_first", "win_before_revoke"})
    void naturalBossVictoryAndLeaveOrRevocationHaveOnlyOneWinner(String scenario) throws Exception {
        boolean leaveFirst = scenario.endsWith("_first");
        boolean revocation = scenario.contains("revoke");
        var lobby = readyRoom(rooms, connections, clock, "MEDIUM");
        CountDownLatch terminalCopy = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicReference<SharedWorldView> winningStep = new AtomicReference<>();
        var service = new RoomMatchService(connections, rooms, activeAuthorization(), ignored -> { }, scheduler, nanos::get,
                (id, ids, difficulty) -> {
                    SharedWorld world = aimedAtBoss(id, ids, difficulty);
                    SharedWorld observed = spy(world);
                    doAnswer(call -> {
                        SharedWorldView snapshot = (SharedWorldView) call.callRealMethod();
                        if (snapshot.getEndReason() == SharedWorldView.EndReason.BOSS_DEFEATED) {
                            assertThat(Thread.holdsLock(rooms) || Thread.holdsLock(connections)).isFalse();
                            winningStep.set(snapshot); terminalCopy.countDown(); await(release);
                        }
                        return snapshot;
                    }).when(observed).snapshot();
                    return observed;
                });
        RoomMatch match = service.start(lobby.id(), lobby.host().socket());
        try (var executor = Executors.newSingleThreadExecutor()) {
            var running = executor.submit(() -> {
                for (int i = 0; i < 200 && match.state == RoomMatch.State.ACTIVE; i++) advance(match);
            });
            try {
                await(terminalCopy);
                assertThat(winningStep.get().getBoss().getEntity().getHp()).isZero();
                assertThat(match.loop.tickOnce().status()).isEqualTo(RoomGameLoop.Status.BUSY);
                if (leaveFirst) {
                    if (revocation) revoke(lobby.host().id());
                    else service.cancelParticipant(match, connections.binding(lobby.host().id()));
                }
            } finally { release.countDown(); }
            running.get(5, TimeUnit.SECONDS);
        }
        var result = match.result;
        if (revocation && !leaveFirst) revoke(lobby.host().id());
        assertThat(result.reason()).isEqualTo(leaveFirst ? (revocation ? MatchResult.EndReason.PARTICIPANT_INELIGIBLE : MatchResult.EndReason.CANCELLED)
                : MatchResult.EndReason.BOSS_DEFEATED);
        assertThat(result.leaderboardEligible()).isEqualTo(!leaveFirst);
        if (leaveFirst) {
            assertThat(result.finalTick()).isLessThan(winningStep.get().getTick());
            assertThat(result.players().stream().mapToInt(MatchResult.PlayerResult::bossDamage).sum()).isLessThan(180);
        } else {
            assertThat(result.finalTick()).isEqualTo(winningStep.get().getTick());
            assertThat(result.players().stream().mapToInt(MatchResult.PlayerResult::bossDamage).sum()).isEqualTo(180);
            assertThatThrownBy(() -> service.cancelParticipant(match, connections.binding(lobby.host().id())))
                    .isInstanceOf(RoomManager.RoomException.class);
        }
        assertThat(service.cancel(match)).isFalse();
        advance(match);
        assertThat(match.result).isSameAs(result);
        assertThat(match.loop.isStopped()).isTrue();
        assertThat(((Registration) match.task).cancellations().get()).isOne();
        List<BattleFrame> events = drain(lobby.guest().box());
        assertThat(events.stream().filter(event -> event instanceof BattleFrame.Ended)).hasSize(1);
        assertThat(events.getLast()).isInstanceOfSatisfying(BattleFrame.Ended.class, ended -> assertThat(ended.result()).isSameAs(result));
        assertThat(rooms.currentMatch(lobby.id())).isNull();
        rooms.create(lobby.host().player(), "EASY");
        rooms.create(lobby.guest().player(), "EASY");
    }

    @Test void saturatedSnapshotQueueRetainsActualBossScoresBeforeRoomCleanup() {
        var lobby = readyRoom(rooms, connections, clock, "MEDIUM");
        var service = new RoomMatchService(connections, rooms, activeAuthorization(), ignored -> { }, scheduler, nanos::get,
                (id, ids, difficulty) -> SharedWorld.create(id, ids, difficulty, 2));
        RoomMatch match = service.start(lobby.id(), lobby.host().socket());
        for (var box : List.of(lobby.host().box(), lobby.guest().box())) {
            while (box.size() < ConnectionOutbox.CAPACITY - 1) box.offer(new BattleFrame.Pong(1, 0));
        }
        long[] seq = {0, 0};
        for (int i = 0; i < 500 && match.state == RoomMatch.State.ACTIVE; i++) {
            if (match.settledWorld != null) {
                for (int p = 0; p < 2; p++) {
                    var player = match.settledWorld.getPlayers().get(p);
                    for (var enemy : match.settledWorld.getEnemies()) {
                        if (Math.abs(enemy.getEntity().getLocationX() - player.getX()) < 115
                                && enemy.getEntity().getLocationY() > player.getY() - 150) {
                            var binding = connections.binding(player.getPlayerId());
                            match.loop.submit(PlayerInput.move(lobby.id(), match.loop.matchId, binding, ++seq[p], player.getX() < 256 ? 1 : -1, 0));
                            match.loop.submit(PlayerInput.dash(lobby.id(), match.loop.matchId, binding, ++seq[p]));
                            match.loop.submit(PlayerInput.move(lobby.id(), match.loop.matchId, binding, ++seq[p], 0, 0));
                            break;
                        }
                    }
                }
            }
            advance(match);
        }
        assertThat(match.result.reason()).isEqualTo(MatchResult.EndReason.BOSS_DEFEATED);
        assertThat(match.result.players().stream().mapToInt(MatchResult.PlayerResult::score).sum()).isGreaterThanOrEqualTo(100);
        assertThat(match.result.players().stream().mapToInt(MatchResult.PlayerResult::bossDamage).sum()).isEqualTo(180);
        assertThatThrownBy(() -> match.result.players().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(rooms.currentMatch(lobby.id())).isNull();
        List<BattleFrame> events = drain(lobby.guest().box());
        assertThat(events).hasSize(ConnectionOutbox.CAPACITY);
        assertThat(events).noneMatch(item -> item instanceof BattleFrame.Running running && !running.baseline());
        assertThat(lobby.host().box().skipped()).isEqualTo(match.result.finalTick());
        assertThat(drain(lobby.host().box()).getLast()).isEqualTo(events.getLast());
        assertThat(events.getLast()).isInstanceOfSatisfying(BattleFrame.Ended.class, ended -> assertThat(ended.result()).isSameAs(match.result));
        assertThat(events.stream().filter(event -> event instanceof BattleFrame.Ended)).hasSize(1);
    }

    private void revoke(java.util.UUID player) {
        Runnable cancel;
        synchronized (connections) {
            connections.invalidateBattleAccess(player);
            cancel = rooms.sessionRevoked(player);
        }
        cancel.run();
    }

    private void advance(RoomMatch match) {
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40));
        ((Registration) match.task).step().run();
    }
    private List<BattleFrame> drain(ConnectionOutbox box) {
        List<BattleFrame> events = new ArrayList<>();
        BattleFrame event;
        while ((event = box.poll()) != null) events.add(event);
        return events;
    }
}
