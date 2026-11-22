package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import edu.hitsz.aircraftwar.server.battle.MatchResult.EndReason;
import edu.hitsz.aircraftwar.server.battle.MatchTestSupport.Registration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import static edu.hitsz.aircraftwar.server.battle.MatchTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

@Timeout(25)
class RoomMatchLifecycleTest {
    private static final BiFunction<String, List<UUID>, SharedWorld> WORLDS =
            (id, ids) -> SharedWorld.create(id, ids, 900);
    private final MutableClock clock = new MutableClock();
    private final ConnectionRegistry connections = new ConnectionRegistry();
    private final RoomManager rooms = spy(new RoomManager(clock, connections, event -> { }));
    private final AtomicLong nanos = new AtomicLong();
    private final ManualScheduler scheduler = new ManualScheduler();

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void endingOrShuttingDownWhileAnAdmittedSnapshotIsInFlightFencesItsReturn(boolean shutdown) throws Exception {
        Lobby lobby = readyRoom(rooms, connections, clock, "EASY");
        CountDownLatch copying = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var service = service((id, ids) -> {
            var world = spy(SharedWorld.create(id, ids, 900));
            doAnswer(call -> {
                var view = call.callRealMethod();
                assertThat(Thread.holdsLock(rooms) || Thread.holdsLock(connections)).isFalse();
                if (((edu.hitsz.aircraftwar.core.world.SharedWorldView) view).getTick() > 0) {
                    copying.countDown();
                    await(release);
                }
                return view;
            }).when(world).snapshot();
            return world;
        });
        RoomMatch match = service.start(lobby.id(), lobby.host().socket());
        assertStarted(lobby, match);
        var task = task(match);

        try (var executor = Executors.newFixedThreadPool(2)) {
            advance();
            var inFlight = executor.submit(task.step());
            try {
                await(copying);
                var ended = executor.submit(() -> {
                    if (shutdown) service.close();
                    else assertThat(service.finish(match)).isTrue();
                });
                ended.get(5, TimeUnit.SECONDS);
                assertClosed(lobby, match, shutdown ? EndReason.SHUTDOWN : EndReason.COMPLETED, 0);
                assertThat(inFlight.isDone()).isFalse();
                assertThat(service.cancel(match)).isFalse();
                assertBothCanCreate(lobby);
            } finally {
                release.countDown();
            }
            inFlight.get(5, TimeUnit.SECONDS);
        }
        task.step().run();
        assertThat(task.cancellations().get()).isOne();
        assertThat(lobby.host().box().poll()).isNull();
        assertThat(match.loop.tickOnce().tick()).isOne();
    }

    @Test
    void lateResultWithAPreviouslySuccessfulCurrentCheckCannotPassTheEnqueueBoundary() throws Exception {
        Lobby lobby = readyRoom(rooms, connections, clock, "EASY");
        var service = service(WORLDS);
        var match = service.start(lobby.id(), lobby.host().socket());
        assertStarted(lobby, match);
        CountDownLatch initialCheck = new CountDownLatch(1);
        CountDownLatch allowAdmission = new CountDownLatch(1);
        advance();

        try (var executor = Executors.newSingleThreadExecutor()) {
            var staleAdmission = executor.submit(() -> {
                var result = match.loop.tickOnce();
                assertThat(result.status()).isEqualTo(RoomGameLoop.Status.ADVANCED);
                assertThat(rooms.isCurrentLoop(match.loop)).isTrue();
                initialCheck.countDown();
                await(allowAdmission);
                synchronized (connections) { return rooms.publishSnapshot(match, result); }
            });
            try {
                await(initialCheck);
                assertThat(service.finish(match)).isTrue();
            } finally {
                allowAdmission.countDown();
            }
            assertThat(staleAdmission.get(5, TimeUnit.SECONDS)).isFalse();
        }
        assertClosed(lobby, match, EndReason.COMPLETED, 0);
        assertThat(lobby.host().box().poll()).isNull();
    }

    @Test
    void admittingTickTwoFirstRejectsAnOlderResultAndNeverEnqueuesAfterEnd() {
        Lobby lobby = readyRoom(rooms, connections, clock, "EASY");
        var service = service(WORLDS);
        var match = service.start(lobby.id(), lobby.host().socket());
        advance();
        var one = match.loop.tickOnce();
        advance();
        var two = match.loop.tickOnce();

        synchronized (connections) {
            assertThat(rooms.publishSnapshot(match, two)).isTrue();
            assertThat(rooms.publishSnapshot(match, one)).isFalse();
        }
        assertThat(service.finish(match)).isTrue();
        synchronized (connections) { assertThat(rooms.publishSnapshot(match, two)).isFalse(); }
        assertStarted(lobby, match);
        assertThat(match.settledWorld).isSameAs(two.snapshot());
        assertClosed(lobby, match, EndReason.COMPLETED, 2);
        assertThat(lobby.host().box().poll()).isNull();

        String newRoom = rooms.create(lobby.host().player(), "MEDIUM").roomId();
        rooms.join(lobby.guest().player(), newRoom);
        rooms.ready(lobby.host().id(), lobby.host().socket(), newRoom, true);
        rooms.ready(lobby.guest().id(), lobby.guest().socket(), newRoom, true);
        var successor = service.start(newRoom, lobby.host().socket());
        task(match).step().run();
        assertThat(service.cancel(match)).isFalse();
        assertThat(rooms.currentMatch(newRoom)).isSameAs(successor);
        assertThat(task(successor).cancellations().get()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"remove", "replace", "binding", "expiry", "closed", "detached"})
    void transportLossWithNoInputsKeepsWorldThenTimesOutAndReleasesBothIndexes(String fault) {
        Lobby lobby = readyRoom(rooms, connections, clock, "EASY");
        var service = service(WORLDS);
        var match = service.start(lobby.id(), lobby.host().socket());
        assertStarted(lobby, match);
        var guest = lobby.guest();
        switch (fault) {
            case "remove" -> connections.remove(guest.id(), guest.socket());
            case "replace" -> connections.replace(new ConnectionRegistry.Binding(openSocket(), guest.player()));
            case "binding" -> connections.invalidateBattleAccess(guest.id());
            case "expiry" -> clock.set(guest.player().expiresAt());
            case "closed" -> when(guest.socket().isOpen()).thenReturn(false);
            case "detached" -> MatchTestSupport.disconnect(rooms, connections, guest.id(), guest.socket());
            default -> throw new AssertionError(fault);
        }

        advance();
        task(match).step().run();
        if (fault.equals("expiry")) {
            assertClosed(lobby, match, EndReason.PARTICIPANT_INELIGIBLE, 0);
            assertThat(lobby.host().box().poll()).isNull();
            assertBothCanCreate(lobby);
            return;
        }
        assertThat(rooms.currentMatch(lobby.id())).isSameAs(match);
        assertThat(lobby.host().box().poll()).isInstanceOf(BattleFrame.Running.class);
        assertThat(match.settledWorld.getTick()).isOne();
        if (fault.equals("replace")) {
            var resumed = rooms.connected(connections.binding(guest.id()), true);
            assertThat(resumed.roomId()).isEqualTo(lobby.id());
            assertThat(resumed.state().phase()).isEqualTo(RoomPhase.RUNNING);
            assertThat(rooms.currentMatch(resumed.roomId())).isSameAs(match);
            assertThat(resumed.recipients()).containsExactly(connections.find(guest.id()));
            MatchTestSupport.disconnect(rooms, connections, guest.id(), connections.find(guest.id()));
        }
        clock.advance(java.time.Duration.ofSeconds(30));
        advance(); task(match).step().run();
        assertClosed(lobby, match, EndReason.RECONNECT_TIMEOUT, 1);
        assertThat(match.result.leaderboardEligible()).isFalse();
        assertThat(lobby.host().box().poll()).isNull();
        assertBothCanCreate(lobby);
    }

    @ParameterizedTest
    @ValueSource(strings = {"move", "snapshot", "result"})
    void failedWorldStepOrResultAdmissionStopsOnlyItsRoom(String fault) {
        Lobby failing = readyRoom(rooms, connections, clock, "EASY");
        Lobby healthy = readyRoom(rooms, connections, clock, "EASY");
        var service = service((id, ids) -> {
            var world = SharedWorld.create(id, ids, 900);
            if (!ids.contains(failing.host().id())) return world;
            var observed = spy(world);
            if (fault.equals("move")) {
                doAnswer(call -> {
                    call.callRealMethod();
                    throw new IllegalStateException("fault after world mutation");
                }).when(observed).movePlayer(any(), any());
            }
            if (fault.equals("snapshot")) {
                org.mockito.Mockito.doCallRealMethod().doThrow(new IllegalStateException("copy failed")).when(observed).snapshot();
            }
            return observed;
        });
        var failed = service.start(failing.id(), failing.host().socket());
        var other = service.start(healthy.id(), healthy.host().socket());
        assertStarted(failing, failed);
        assertStarted(healthy, other);
        if (fault.equals("result")) {
            doThrow(new IllegalStateException("inlet failed")).when(rooms).publishSnapshot(org.mockito.Mockito.eq(failed), any());
        }
        failed.loop.submit(PlayerInput.move(failing.id(), failed.loop.matchId, connections.binding(failing.host().id()), 1, 1, 0));
        failed.loop.submit(PlayerInput.dash(failing.id(), failed.loop.matchId, connections.binding(failing.guest().id()), 1));

        advance();
        task(failed).step().run();
        task(other).step().run();
        assertClosed(failing, failed, fault.equals("result") ? EndReason.RESULT_FAILED : EndReason.STEP_FAILED, 0);
        assertThat(healthy.host().box().poll()).isInstanceOfSatisfying(BattleFrame.Running.class, event -> {
            assertThat(event.roomId()).isEqualTo(healthy.id());
            assertThat(event.tick()).isOne();
        });
        assertThat(task(other).cancellations().get()).isZero();
        assertThat(rooms.currentMatch(healthy.id())).isSameAs(other);
        advance();
        task(failed).step().run();
        task(other).step().run();
        assertThat(healthy.host().box().poll()).isInstanceOfSatisfying(BattleFrame.Running.class, event ->
                assertThat(event.tick()).isEqualTo(2));
        assertThat(healthy.host().box().poll()).isNull();
    }

    @Test
    void fullSecondOutboxRollsBackOpeningWithoutChangingEitherReadySeat() {
        Lobby lobby = readyRoom(rooms, connections, clock, "EASY");
        var service = service(WORLDS);
        var guest = lobby.guest().box();
        var barrier = new BattleFrame.Pong(1, 0);
        for (int i = 0; i < ConnectionOutbox.CAPACITY - 1; i++) guest.offer(barrier);
        assertThatThrownBy(() -> service.start(lobby.id(), lobby.host().socket()))
                .isInstanceOf(RejectedExecutionException.class);
        assertThat(lobby.host().box().size()).isZero();
        assertThat(guest.size()).isEqualTo(255);
        assertThat(rooms.currentMatch(lobby.id())).isNull();
        assertThat(rooms.captureStart(lobby.id(), lobby.host().socket()).participants()).hasSize(2);
        assertThat(scheduler.registrations.getFirst().cancellations().get()).isOne();
        for (int i = 0; i < 255; i++) assertThat(guest.poll()).isSameAs(barrier);
        var retry = service.start(lobby.id(), lobby.host().socket());
        assertStarted(lobby, retry);
        assertThat(guest.poll()).isEqualTo(rooms.runningFrame(retry, true));
    }

    @Test
    void actualExecutorCapacityRejectsACandidateAndCancellationReturnsItsSlot() throws Exception {
        Lobby first = readyRoom(rooms, connections, clock, "EASY");
        Lobby next = readyRoom(rooms, connections, clock, "MEDIUM");
        MatchScheduler actual = new MatchScheduler(2, 1);
        var pool = (ScheduledThreadPoolExecutor) ReflectionTestUtils.getField(actual, "executor");
        try (var service = new RoomMatchService(connections, rooms, activeAuthorization(), ignored -> { }, actual,
                nanos::get, WORLDS)) {
            var match = service.start(first.id(), first.host().socket());
            assertStarted(first, match);
            assertThatThrownBy(() -> service.start(next.id(), next.host().socket()))
                    .isInstanceOf(RejectedExecutionException.class).hasMessageContaining("task capacity");
            assertThat(rooms.currentMatch(next.id())).isNull();
            assertThat(service.cancel(match)).isTrue();
            assertThat(first.host().box().poll()).isInstanceOf(BattleFrame.Ended.class);
            var newer = service.start(next.id(), next.host().socket());
            assertStarted(next, newer);
            advance();
            var step = next(next.host());
            assertThat(step).isInstanceOfSatisfying(BattleFrame.Running.class, event ->
                    assertThat(event.tick()).isOne());
            service.close();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
            assertThat(pool.getQueue()).isEmpty();
            assertThat(pool.getActiveCount()).isZero();
            assertThat(rooms.currentMatch(next.id())).isNull();
            assertThat(newer.loop.isStopped()).isTrue();
            assertThat(next.host().box().poll()).isInstanceOfSatisfying(BattleFrame.Ended.class, event ->
                    assertThat(event.result().reason()).isEqualTo(EndReason.SHUTDOWN));
        }
    }

    @Test
    void realSharedSchedulerKeepsSecondRoomMovingDuringAndAfterFirstRoomsFailure() throws Exception {
        Lobby failing = readyRoom(rooms, connections, clock, "EASY");
        Lobby healthy = readyRoom(rooms, connections, clock, "MEDIUM");
        CountDownLatch copying = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (var service = new RoomMatchService(connections, rooms, activeAuthorization(), ignored -> { }, new MatchScheduler(),
                nanos::get, (id, ids) -> {
                    var world = SharedWorld.create(id, ids, 900);
                    if (!ids.contains(failing.host().id())) return world;
                    var observed = spy(world);
                    doAnswer(call -> {
                        var view = (edu.hitsz.aircraftwar.core.world.SharedWorldView) call.callRealMethod();
                        if (view.getTick() == 0) return view;
                        copying.countDown();
                        await(release);
                        throw new IllegalStateException("controlled copy failure");
                    }).when(observed).snapshot();
                    return observed;
                })) {
            try {
                var first = service.start(failing.id(), failing.host().socket());
                var second = service.start(healthy.id(), healthy.host().socket());
                assertStarted(failing, first);
                assertStarted(healthy, second);
                advance();
                await(copying);
                assertThat(next(healthy.host()))
                        .isInstanceOfSatisfying(BattleFrame.Running.class, event -> {
                            assertThat(event.roomId()).isEqualTo(healthy.id());
                            assertThat(event.tick()).isOne();
                        });
                release.countDown();
                assertThat(next(failing.host()))
                        .isEqualTo(new BattleFrame.Ended(failing.id(), first.result));
                assertThat(rooms.currentMatch(failing.id())).isNull();
                advance();
                assertThat(next(healthy.host()))
                        .isInstanceOfSatisfying(BattleFrame.Running.class, event -> {
                            assertThat(event.roomId()).isEqualTo(healthy.id());
                            assertThat(event.tick()).isEqualTo(2);
                        });
            } finally {
                release.countDown();
            }
        }
    }

    private RoomMatchService service(BiFunction<String, List<UUID>, SharedWorld> worlds) {
        return new RoomMatchService(connections, rooms, activeAuthorization(), ignored -> { }, scheduler, nanos::get, worlds);
    }

    private void assertStarted(Lobby lobby, RoomMatch match) {
        assertThat(lobby.host().box().poll()).isInstanceOfSatisfying(BattleFrame.Running.class, event ->
                assertThat(event.matchId()).isEqualTo(match.loop.matchId));
    }

    private void assertClosed(Lobby lobby, RoomMatch match, EndReason reason, long lastPublishedTick) {
        assertThat(match.result.finalTick()).isEqualTo(lastPublishedTick);
        assertThat(match.result.reason()).isEqualTo(reason);
        if (clock.instant().isBefore(lobby.host().player().expiresAt())) {
            assertThat(lobby.host().box().poll()).isEqualTo(new BattleFrame.Ended(match.loop.roomId, match.result));
        }
        assertThat(rooms.currentMatch(match.loop.roomId)).isNull();
        assertThat(match.room.phase()).isEqualTo(RoomPhase.CLOSED);
        assertThat(match.loop.isStopped()).isTrue();
        assertThat(match.loop.pendingInputs()).isZero();
        assertThat(task(match).cancellations().get()).isOne();
    }

    private void assertBothCanCreate(Lobby lobby) {
        rooms.create(lobby.host().player(), "EASY");
        rooms.create(lobby.guest().player(), "EASY");
    }

    private Registration task(RoomMatch match) {
        return (Registration) match.task;
    }

    private void advance() {
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40));
    }

}
