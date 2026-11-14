package edu.hitsz.aircraftwar.server.battle;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import static edu.hitsz.aircraftwar.server.battle.RoomPhase.CLOSED;
import static edu.hitsz.aircraftwar.server.battle.RoomPhase.FINISHED;
import static edu.hitsz.aircraftwar.server.battle.RoomPhase.RUNNING;
import static edu.hitsz.aircraftwar.server.battle.RoomPhase.WAITING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// 独立房间模型测试。对局 ID 仅用于验证状态，不经过 WebSocket 或战场初始化。
class GameRoomLifecycleTest {
    private static final String MATCH_ID = "lifecycle-test-match";
    private final UUID hostId = UUID.randomUUID();
    private final UUID guestId = UUID.randomUUID();
    private final WebSocketSession hostSession = openSession();
    private final WebSocketSession guestSession = openSession();

    @Test
    void allowsOnlySpecifiedPhaseTransitions() {
        assertNextPhases(WAITING, RUNNING, CLOSED);
        assertNextPhases(RUNNING, FINISHED);
        assertNextPhases(FINISHED, CLOSED);
        assertNextPhases(CLOSED);
    }

    @Test
    void startCheckDoesNotReserveAMatchOrChangeReadiness() {
        GameRoom room = readyRoom();
        room.checkStartConditions(hostId, hostSession);

        assertWaitingWithoutMatch(room);
        assertThat(room.members).containsOnlyKeys(hostId, guestId);
        assertThat(room.members.get(hostId).ready).isTrue();
        assertThat(room.members.get(guestId).ready).isTrue();
    }

    @Test
    void rejectsOutsiderAndNonHostEvenWhenBothMembersAreReady() {
        GameRoom room = readyRoom();
        assertStartRejected(room, "NOT_IN_ROOM", UUID.randomUUID(), hostSession);
        assertStartRejected(room, "INVALID_STATE", guestId, guestSession);
        assertThat(room.members.get(hostId).ready).isTrue();
        assertThat(room.members.get(guestId).ready).isTrue();
    }

    @Test
    void rejectsMissingSessionAndOldBinding() {
        GameRoom room = readyRoom();
        assertStartRejected(room, "INVALID_STATE", hostId, null);

        WebSocketSession replacement = openSession();
        room.members.get(hostId).session = replacement;
        assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

        room.members.get(hostId).session = null;
        assertStartRejected(room, "INVALID_STATE", hostId, null);
    }

    @Test
    void requiresExactlyTwoMembers() {
        GameRoom room = new GameRoom("test-room", hostId, "MEDIUM");
        assertStartRejected(room, "NOT_IN_ROOM", hostId, hostSession);

        addReadyMember(room, hostId, "房主", hostSession);
        assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

        addReadyMember(room, guestId, "队友", guestSession);
        addReadyMember(room, UUID.randomUUID(), "第三人", openSession());
        assertStartRejected(room, "INVALID_STATE", hostId, hostSession);
    }

    @Test
    void rejectsMissingAndClosedMemberConnections() {
        GameRoom room = readyRoom();
        GameRoom.Member guest = room.members.get(guestId);
        guest.session = null;
        assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

        guest.session = guestSession;
        when(guestSession.isOpen()).thenReturn(false);
        assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

        when(guestSession.isOpen()).thenReturn(true);
        when(hostSession.isOpen()).thenReturn(false);
        assertStartRejected(room, "INVALID_STATE", hostId, hostSession);
    }

    @Test
    void rechecksReadinessEvenAfterAnEarlierSuccessfulCheck() {
        GameRoom room = readyRoom();
        room.checkStartConditions(hostId, hostSession);

        room.members.get(guestId).ready = false;
        assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

        room.members.get(guestId).ready = true;
        room.members.get(hostId).ready = false;
        assertStartRejected(room, "INVALID_STATE", hostId, hostSession);
    }

    @Test
    void rejectsMissingOrBlankInitializedMatchId() {
        GameRoom room = readyRoom();
        rejected("INVALID_INPUT", () -> room.startAfterInitialization(hostId, hostSession, null));
        rejected("INVALID_INPUT", () -> room.startAfterInitialization(hostId, hostSession, ""));
        rejected("INVALID_INPUT", () -> room.startAfterInitialization(hostId, hostSession, " \t "));

        assertWaitingWithoutMatch(room);
        assertThat(room.members.get(hostId).ready).isTrue();
        assertThat(room.members.get(guestId).ready).isTrue();
    }

    @Test
    void startsFinishesAndClosesOneMatch() {
        GameRoom room = readyRoom();
        room.startAfterInitialization(hostId, hostSession, MATCH_ID);

        assertThat(room.phase()).isEqualTo(RUNNING);
        assertThat(room.matchId()).isEqualTo(MATCH_ID);
        assertThat(room.members).containsOnlyKeys(hostId, guestId);
        assertThat(room.members.get(hostId).ready).isFalse();
        assertThat(room.members.get(guestId).ready).isFalse();

        room.finish(MATCH_ID);
        assertThat(room.phase()).isEqualTo(FINISHED);
        assertThat(room.matchId()).isEqualTo(MATCH_ID);
        assertThat(room.members).containsOnlyKeys(hostId, guestId);

        room.close();
        assertThat(room.phase()).isEqualTo(CLOSED);
        assertThat(room.matchId()).isEqualTo(MATCH_ID);
        assertThat(room.members).isEmpty();
    }

    @Test
    void closesWaitingRoomAndRejectsFurtherTransitions() {
        GameRoom room = readyRoom();
        room.close();

        rejected("INVALID_STATE", () -> room.startAfterInitialization(hostId, hostSession, MATCH_ID));
        rejected("INVALID_STATE", () -> room.finish(MATCH_ID));
        rejected("INVALID_STATE", room::close);
        assertThat(room.phase()).isEqualTo(CLOSED);
        assertThat(room.matchId()).isNull();
        assertThat(room.members).isEmpty();
    }

    @Test
    void cannotFinishBeforeStart() {
        GameRoom room = readyRoom();
        rejected("INVALID_STATE", () -> room.finish(MATCH_ID));

        assertWaitingWithoutMatch(room);
        assertThat(room.members).containsOnlyKeys(hostId, guestId);
    }

    @Test
    void rejectsRepeatStartAndEarlyCloseDuringMatch() {
        GameRoom room = readyRoom();
        room.startAfterInitialization(hostId, hostSession, MATCH_ID);

        rejected("INVALID_STATE", () -> room.startAfterInitialization(hostId, hostSession, MATCH_ID));
        rejected("INVALID_STATE", () -> room.startAfterInitialization(hostId, hostSession, "second-match"));
        rejected("INVALID_STATE", room::close);
        assertThat(room.phase()).isEqualTo(RUNNING);
        assertThat(room.matchId()).isEqualTo(MATCH_ID);
        assertThat(room.members).containsOnlyKeys(hostId, guestId);
    }

    @Test
    void rejectsMissingAndStaleFinishAndCanStillFinishTheCurrentMatch() {
        GameRoom room = readyRoom();
        room.startAfterInitialization(hostId, hostSession, MATCH_ID);

        rejected("INVALID_STATE", () -> room.finish(null));
        rejected("INVALID_STATE", () -> room.finish("stale-match"));
        assertThat(room.phase()).isEqualTo(RUNNING);
        assertThat(room.matchId()).isEqualTo(MATCH_ID);

        room.finish(MATCH_ID);
        assertThat(room.phase()).isEqualTo(FINISHED);
    }

    @Test
    void finishedRoomRejectsRestartAndRepeatFinish() {
        GameRoom room = readyRoom();
        room.startAfterInitialization(hostId, hostSession, MATCH_ID);
        room.finish(MATCH_ID);

        rejected("INVALID_STATE", () -> room.startAfterInitialization(hostId, hostSession, "second-match"));
        rejected("INVALID_STATE", () -> room.finish(MATCH_ID));
        assertThat(room.phase()).isEqualTo(FINISHED);
        assertThat(room.matchId()).isEqualTo(MATCH_ID);
        assertThat(room.members).containsOnlyKeys(hostId, guestId);
    }

    @Test
    void concurrentStartsKeepExactlyOneMatchId() throws Exception {
        GameRoom room = readyRoom();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> attemptStart(room, "first-match", ready, start));
            var second = executor.submit(() -> attemptStart(room, "second-match", ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            String firstResult = first.get(5, TimeUnit.SECONDS);
            String secondResult = second.get(5, TimeUnit.SECONDS);
            assertThat(List.of(firstResult, secondResult)).containsExactlyInAnyOrder("OK", "INVALID_STATE");
            String winningMatchId = firstResult.equals("OK") ? "first-match" : "second-match";
            assertThat(room.phase()).isEqualTo(RUNNING);
            assertThat(room.matchId()).isEqualTo(winningMatchId);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private String attemptStart(GameRoom room, String matchId, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
        try {
            room.startAfterInitialization(hostId, hostSession, matchId);
            return "OK";
        } catch (RoomManager.RoomException failure) {
            return failure.code;
        }
    }

    private void assertNextPhases(RoomPhase current, RoomPhase... allowed) {
        List<RoomPhase> expected = List.of(allowed);
        for (RoomPhase next : RoomPhase.values()) {
            assertThat(current.canTransitionTo(next))
                    .as("%s → %s", current, next)
                    .isEqualTo(expected.contains(next));
        }
        assertThat(current.canTransitionTo(null)).isFalse();
    }

    private void assertStartRejected(GameRoom room, String code, UUID requester, WebSocketSession session) {
        rejected(code, () -> room.checkStartConditions(requester, session));
        rejected(code, () -> room.startAfterInitialization(requester, session, MATCH_ID));
        assertWaitingWithoutMatch(room);
    }

    private void assertWaitingWithoutMatch(GameRoom room) {
        assertThat(room.phase()).isEqualTo(WAITING);
        assertThat(room.matchId()).isNull();
    }

    private void rejected(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(RoomManager.RoomException.class,
                failure -> assertThat(failure.code).isEqualTo(code));
    }

    private GameRoom readyRoom() {
        GameRoom room = new GameRoom("test-room", hostId, "MEDIUM");
        addReadyMember(room, hostId, "房主", hostSession);
        addReadyMember(room, guestId, "队友", guestSession);
        return room;
    }

    private void addReadyMember(GameRoom room, UUID playerId, String name, WebSocketSession session) {
        GameRoom.Member member = new GameRoom.Member(playerId, name, session);
        member.ready = true;
        room.members.put(playerId, member);
    }

    private WebSocketSession openSession() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
