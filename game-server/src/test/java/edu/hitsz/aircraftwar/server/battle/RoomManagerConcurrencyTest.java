package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// Exercise the production publication boundary with a manually driven test scheduler.
class RoomManagerConcurrencyTest {
    private final MutableClock clock = new MutableClock();
    private final RoomManager rooms = new RoomManager(clock);
    private final ConnectionRegistry connections = new ConnectionRegistry();
    private final RoomMatchService matches = MatchTestSupport.manualService(connections, rooms);
    private final AuthenticatedPlayer host = player("房主");
    private final AuthenticatedPlayer guest = player("队友");
    private final WebSocketSession hostSession = openSession();
    private final WebSocketSession guestSession = openSession();

    @Test
    void cancellationCompletedFirstRejectsStartAndKeepsWaiting() throws Exception {
        String id = readyRoom();
        CountDownLatch cancelled = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var cancel = executor.submit(() -> {
                var update = rooms.ready(guest.playerId(), guestSession, id, false);
                cancelled.countDown();
                return update;
            });
            var start = executor.submit(() -> {
                await(cancelled);
                return attempt(() -> matches.start(id, hostSession));
            });
            assertThat(cancel.get(5, TimeUnit.SECONDS).state().state()).isEqualTo("WAITING");
            assertThat(start.get(5, TimeUnit.SECONDS)).isEqualTo("INVALID_STATE");
            var current = rooms.resume(host.playerId(), hostSession, id).state();
            assertThat(current.state()).isEqualTo("WAITING");
            assertThat(current.matchId()).isNull();
            assertThat(current.members().get(1).ready()).isFalse();
            assertOwnedRoom(id, RoomPhase.WAITING, null);
        } finally {
            cancelled.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void cancellationCannotEnterBetweenEligibilityCheckAndStartCommit() throws Exception {
        String id = readyRoom();
        CountDownLatch publishingMatch = new CountDownLatch(1);
        CountDownLatch releaseCheck = new CountDownLatch(1);
        CountDownLatch cancelAttempted = new CountDownLatch(1);
        AtomicReference<Thread> cancellingThread = new AtomicReference<>();
        var publishing = new RoomMatchService(connections, rooms, MatchTestSupport.activeAuthorization(),
                new MatchTestSupport.ManualScheduler(), () -> {
                    // Publication reads the first tick base after both READY/Binding checks and before room.start().
                    assertThat(Thread.holdsLock(rooms)).isTrue();
                    publishingMatch.countDown();
                    MatchTestSupport.await(releaseCheck);
                    return 0L;
                }, (matchId, ids) -> edu.hitsz.aircraftwar.core.world.SharedWorld.create(matchId, ids, 900));
        var executor = Executors.newFixedThreadPool(2);
        try {
            var start = executor.submit(() -> publishing.start(id, hostSession));
            await(publishingMatch);
            var cancel = executor.submit(() -> {
                cancellingThread.set(Thread.currentThread());
                cancelAttempted.countDown();
                return attempt(() -> rooms.ready(host.playerId(), hostSession, id, false));
            });
            await(cancelAttempted);
            assertBlockedOnManager(cancellingThread.get(), cancel);
            releaseCheck.countDown();

            var started = start.get(5, TimeUnit.SECONDS);
            synchronized (rooms) {
                assertThat(started.room.phase()).isEqualTo(RoomPhase.RUNNING);
                assertThat(started.room.members.values()).allMatch(member -> !member.ready);
            }
            assertThat(cancel.get(5, TimeUnit.SECONDS)).isEqualTo("INVALID_STATE");
            assertOwnedRoom(id, RoomPhase.RUNNING, rooms.currentMatch(id).loop.matchId);
        } finally {
            releaseCheck.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentStartCommitsKeepExactlyOneMatchAndBothIndexes() throws Exception {
        String id = readyRoom();
        var results = race(
                () -> matches.start(id, hostSession),
                () -> matches.start(id, hostSession));

        assertThat(results).containsExactlyInAnyOrder("OK", "INVALID_STATE");
        assertThat(MatchTestSupport.poll(rooms)).isInstanceOfSatisfying(MatchEvent.Started.class, started ->
                assertOwnedRoom(id, RoomPhase.RUNNING, started.matchId()));
        assertThat(MatchTestSupport.poll(rooms)).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void closeAndStartRespectWhicheverCompletedFirst(boolean closeFirst) throws Exception {
        String id = readyRoom();
        Runnable close = () -> rooms.leave(host.playerId(), hostSession, id);
        Runnable start = () -> matches.start(id, hostSession);
        CountDownLatch firstCompleted = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                String result = attempt(closeFirst ? close : start);
                firstCompleted.countDown();
                return result;
            });
            var second = executor.submit(() -> {
                await(firstCompleted);
                return attempt(closeFirst ? start : close);
            });
            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("OK");
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo("INVALID_STATE");
            assertCloseOrStartResult(id, closeFirst);
        } finally {
            firstCompleted.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void simultaneousCloseAndStartCannotLeavePartialIndexes() throws Exception {
        String id = readyRoom();
        var results = race(
                () -> rooms.leave(host.playerId(), hostSession, id),
                () -> matches.start(id, hostSession));
        boolean closed = results.get(0).equals("OK");
        assertThat(results).containsExactlyElementsOf(closed
                ? List.of("OK", "INVALID_STATE") : List.of("INVALID_STATE", "OK"));
        assertCloseOrStartResult(id, closed);
    }

    @Test
    void internalEntriesRecheckIdentityAndFinishOnlyTheCurrentMatch() {
        String id = readyRoom();
        assertThat(attempt(() -> matches.start(id, guestSession))).isEqualTo("INVALID_STATE");
        assertThat(attempt(() -> matches.start(id, openSession()))).isEqualTo("INVALID_STATE");
        assertThat(attempt(() -> matches.start(id, null))).isEqualTo("INVALID_STATE");
        assertThat(matches.finish(null)).isFalse();
        assertOwnedRoom(id, RoomPhase.WAITING, null);

        var started = matches.start(id, hostSession);
        assertOwnedRoom(id, RoomPhase.RUNNING, started.loop.matchId);
        assertThat(matches.finish(started)).isTrue();
        assertThat(matches.finish(started)).isFalse();
        assertThat(started.room.phase()).isEqualTo(RoomPhase.CLOSED);
        assertThat(rooms.currentMatch(id)).isNull();
    }

    private void assertCloseOrStartResult(String id, boolean closed) {
        if (closed) {
            synchronized (rooms) {
                assertThat((Map<?, ?>) ReflectionTestUtils.getField(rooms, "rooms")).isEmpty();
                assertThat((Map<?, ?>) ReflectionTestUtils.getField(rooms, "playerRooms")).isEmpty();
            }
            assertThat(attempt(() -> rooms.resume(host.playerId(), hostSession, id))).isEqualTo("RESUME_EXPIRED");
            assertThat(attempt(() -> rooms.join(guest, guestSession, id))).isEqualTo("INVALID_STATE");
            rooms.create(host, hostSession, "EASY");
            rooms.create(guest, guestSession, "HARD");
        } else {
            assertOwnedRoom(id, RoomPhase.RUNNING, rooms.currentMatch(id).loop.matchId);
            assertThat(attempt(() -> rooms.create(host, hostSession, "EASY"))).isEqualTo("INVALID_STATE");
            assertThat(attempt(() -> rooms.create(guest, guestSession, "HARD"))).isEqualTo("INVALID_STATE");
        }
    }

    private void assertOwnedRoom(String id, RoomPhase phase, String matchId) {
        // 反射仅只读核对两份私有索引，不绕过 Manager 构造或提交测试状态。
        synchronized (rooms) {
            Map<?, ?> storedRooms = (Map<?, ?>) ReflectionTestUtils.getField(rooms, "rooms");
            Map<?, ?> playerRooms = (Map<?, ?>) ReflectionTestUtils.getField(rooms, "playerRooms");
            assertThat(storedRooms).hasSize(1);
            assertThat(playerRooms).hasSize(2);
            assertThat(playerRooms.get(host.playerId())).isEqualTo(id);
            assertThat(playerRooms.get(guest.playerId())).isEqualTo(id);
            GameRoom room = (GameRoom) storedRooms.get(id);
            assertThat(room.phase()).isEqualTo(phase);
            assertThat(room.matchId()).isEqualTo(matchId);
            assertThat(room.members).containsOnlyKeys(host.playerId(), guest.playerId());
            if (phase == RoomPhase.RUNNING) {
                assertThat(room.match.state).isEqualTo(RoomMatch.State.ACTIVE);
                assertThat(room.match.task).isNotNull();
                assertThat(rooms.isCurrentLoop(room.match.loop)).isTrue();
            }
        }
    }

    private void assertBlockedOnManager(Thread thread, Future<?> operation) {
        // 观察真实 Monitor 的阻塞归属，不用固定 sleep 猜测线程是否已执行到临界区。
        var threads = ManagementFactory.getThreadMXBean();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        ThreadInfo info = null;
        while (System.nanoTime() < deadline) {
            info = threads.getThreadInfo(thread.threadId());
            if (info != null && info.getThreadState() == Thread.State.BLOCKED
                    && info.getLockInfo().getIdentityHashCode() == System.identityHashCode(rooms)) {
                return;
            }
            if (operation.isDone()) {
                break;
            }
            Thread.yield();
        }
        throw new AssertionError("取消准备未阻塞在 RoomManager Monitor，实际状态：" + info);
    }

    private List<String> race(Runnable first, Runnable second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var a = executor.submit(() -> attemptTogether(ready, start, first));
            var b = executor.submit(() -> attemptTogether(ready, start, second));
            await(ready);
            start.countDown();
            return List.of(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private String attemptTogether(CountDownLatch ready, CountDownLatch start, Runnable action)
            throws InterruptedException {
        ready.countDown();
        await(start);
        return attempt(action);
    }

    private String attempt(Runnable action) {
        try {
            action.run();
            return "OK";
        } catch (RoomManager.RoomException failure) {
            return failure.code;
        }
    }

    private void await(CountDownLatch latch) throws InterruptedException {
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
    }

    private String readyRoom() {
        MatchTestSupport.register(connections, host, hostSession);
        MatchTestSupport.register(connections, guest, guestSession);
        String id = rooms.create(host, hostSession, "MEDIUM").roomId();
        rooms.join(guest, guestSession, id);
        rooms.ready(host.playerId(), hostSession, id, true);
        rooms.ready(guest.playerId(), guestSession, id, true);
        return id;
    }

    private AuthenticatedPlayer player(String nickname) {
        return new AuthenticatedPlayer(UUID.randomUUID(), "pilot", nickname, UUID.randomUUID(),
                clock.instant().plusSeconds(900), clock.instant());
    }

    private WebSocketSession openSession() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
