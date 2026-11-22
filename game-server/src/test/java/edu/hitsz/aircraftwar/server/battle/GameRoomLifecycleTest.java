package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorld;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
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

// 单线程规则测试均遵守所属 Manager 锁约定；真实 Manager 入口的竞争另见 RoomManagerConcurrencyTest。
class GameRoomLifecycleTest {
    private static final String MATCH_ID = "lifecycle-test-match";
    private final ConnectionRegistry connections = new ConnectionRegistry();
    private final RoomManager owner = new RoomManager(Clock.systemUTC(), connections, event -> { });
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
        synchronized (owner) {
            GameRoom room = readyRoom();
            room.checkStartConditions(hostId, hostSession);

            assertWaitingWithoutMatch(room);
            assertThat(room.members).containsOnlyKeys(hostId, guestId);
            assertThat(room.members.get(hostId).ready).isTrue();
            assertThat(room.members.get(guestId).ready).isTrue();
        }
    }

    @Test
    void rejectsOutsiderAndNonHostEvenWhenBothMembersAreReady() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            assertStartRejected(room, "NOT_IN_ROOM", UUID.randomUUID(), hostSession);
            assertStartRejected(room, "INVALID_STATE", guestId, guestSession);
            assertThat(room.members.get(hostId).ready).isTrue();
            assertThat(room.members.get(guestId).ready).isTrue();
        }
    }

    @Test
    void rejectsMissingSessionAndOldBinding() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            assertStartRejected(room, "INVALID_STATE", hostId, null);

            WebSocketSession replacement = openSession();
            connections.replace(new ConnectionRegistry.Binding(replacement, room.members.get(hostId).player));
            assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

            connections.remove(hostId, replacement);
            assertStartRejected(room, "INVALID_STATE", hostId, null);
        }
    }

    @Test
    void requiresExactlyTwoMembers() {
        synchronized (owner) {
            GameRoom room = new GameRoom(owner, "test-room", hostId, "MEDIUM");
            assertStartRejected(room, "NOT_IN_ROOM", hostId, hostSession);

            addReadyMember(room, hostId, "房主", hostSession);
            assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

            addReadyMember(room, guestId, "队友", guestSession);
            addReadyMember(room, UUID.randomUUID(), "第三人", openSession());
            assertStartRejected(room, "INVALID_STATE", hostId, hostSession);
        }
    }

    @Test
    void rejectsMissingAndClosedMemberConnections() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            GameRoom.Member guest = room.members.get(guestId);
            connections.remove(guestId, guestSession);
            assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

            connections.replace(new ConnectionRegistry.Binding(guestSession, guest.player));
            when(guestSession.isOpen()).thenReturn(false);
            assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

            when(guestSession.isOpen()).thenReturn(true);
            when(hostSession.isOpen()).thenReturn(false);
            assertStartRejected(room, "INVALID_STATE", hostId, hostSession);
        }
    }

    @Test
    void rechecksReadinessEvenAfterAnEarlierSuccessfulCheck() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            room.checkStartConditions(hostId, hostSession);

            room.members.get(guestId).ready = false;
            assertStartRejected(room, "INVALID_STATE", hostId, hostSession);

            room.members.get(guestId).ready = true;
            room.members.get(hostId).ready = false;
            assertStartRejected(room, "INVALID_STATE", hostId, hostSession);
        }
    }

    @Test
    void rejectsMissingRuntimeWrongRoomAndUnregisteredTask() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            rejected("INVALID_STATE", () -> room.start(null));
            rejected("INVALID_STATE", () -> room.start(prepared(readyRoom(), MATCH_ID)));
            var unregistered = prepared(room, MATCH_ID);
            unregistered.task = null;
            rejected("INVALID_STATE", () -> room.start(unregistered));

            assertWaitingWithoutMatch(room);
            assertThat(room.members.get(hostId).ready).isTrue();
            assertThat(room.members.get(guestId).ready).isTrue();
        }
    }

    @Test
    void startsFinishesAndClosesOneMatch() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            room.start(prepared(room, MATCH_ID));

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
    }

    @Test
    void closesWaitingRoomAndRejectsFurtherTransitions() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            room.close();

            rejected("INVALID_STATE", () -> room.start(prepared(room, MATCH_ID)));
            rejected("INVALID_STATE", () -> room.finish(MATCH_ID));
            rejected("INVALID_STATE", room::close);
            assertThat(room.phase()).isEqualTo(CLOSED);
            assertThat(room.matchId()).isNull();
            assertThat(room.members).isEmpty();
        }
    }

    @Test
    void cannotFinishBeforeStart() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            rejected("INVALID_STATE", () -> room.finish(MATCH_ID));

            assertWaitingWithoutMatch(room);
            assertThat(room.members).containsOnlyKeys(hostId, guestId);
        }
    }

    @Test
    void rejectsRepeatStartAndEarlyCloseDuringMatch() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            room.start(prepared(room, MATCH_ID));

            rejected("INVALID_STATE", () -> room.start(prepared(room, MATCH_ID)));
            rejected("INVALID_STATE", () -> room.start(prepared(room, "second-match")));
            rejected("INVALID_STATE", room::close);
            assertThat(room.phase()).isEqualTo(RUNNING);
            assertThat(room.matchId()).isEqualTo(MATCH_ID);
            assertThat(room.members).containsOnlyKeys(hostId, guestId);
        }
    }

    @Test
    void rejectsMissingAndStaleFinishAndCanStillFinishTheCurrentMatch() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            room.start(prepared(room, MATCH_ID));

            rejected("INVALID_STATE", () -> room.finish(null));
            rejected("INVALID_STATE", () -> room.finish("stale-match"));
            assertThat(room.phase()).isEqualTo(RUNNING);
            assertThat(room.matchId()).isEqualTo(MATCH_ID);

            room.finish(MATCH_ID);
            assertThat(room.phase()).isEqualTo(FINISHED);
        }
    }

    @Test
    void finishedRoomRejectsRestartAndRepeatFinish() {
        synchronized (owner) {
            GameRoom room = readyRoom();
            room.start(prepared(room, MATCH_ID));
            room.finish(MATCH_ID);

            rejected("INVALID_STATE", () -> room.start(prepared(room, "second-match")));
            rejected("INVALID_STATE", () -> room.finish(MATCH_ID));
            assertThat(room.phase()).isEqualTo(FINISHED);
            assertThat(room.matchId()).isEqualTo(MATCH_ID);
            assertThat(room.members).containsOnlyKeys(hostId, guestId);
        }
    }

    @Test
    void lifecycleRulesRejectMissingOrWrongOwnerMonitor() {
        GameRoom room = readyRoom();
        assertThatThrownBy(() -> room.checkStartConditions(hostId, hostSession))
                .isInstanceOf(IllegalStateException.class).hasMessage("RoomManager monitor required");
        assertThatThrownBy(() -> room.start(prepared(room, MATCH_ID)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> room.finish(MATCH_ID)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(room::close).isInstanceOf(IllegalStateException.class);
        synchronized (room) {
            assertThatThrownBy(() -> room.start(prepared(room, MATCH_ID)))
                    .isInstanceOf(IllegalStateException.class);
        }
        RoomManager otherManager = new RoomManager(Clock.systemUTC(), connections, event -> { });
        synchronized (otherManager) {
            assertThatThrownBy(room::close).isInstanceOf(IllegalStateException.class);
        }
        synchronized (owner) {
            assertWaitingWithoutMatch(room);
            room.start(prepared(room, MATCH_ID));
            assertThat(room.phase()).isEqualTo(RUNNING);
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

    private RoomMatch prepared(GameRoom room, String matchId) {
        SharedWorld world = SharedWorld.create(matchId, List.of(hostId, guestId), 900);
        var loop = new RoomGameLoop(owner, connections, room.roomId, matchId, () -> 0L, world);
        var match = new RoomMatch(room, loop);
        match.task = () -> { };
        return match;
    }

    private GameRoom readyRoom() {
        GameRoom room = new GameRoom(owner, "test-room", hostId, "MEDIUM");
        addReadyMember(room, hostId, "房主", hostSession);
        addReadyMember(room, guestId, "队友", guestSession);
        return room;
    }

    private void addReadyMember(GameRoom room, UUID playerId, String name, WebSocketSession session) {
        var player = new edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer(playerId, "pilot", name,
                UUID.randomUUID(), java.time.Instant.MAX, java.time.Instant.EPOCH);
        connections.replace(new ConnectionRegistry.Binding(session, player));
        GameRoom.Member member = new GameRoom.Member(player);
        member.ready = true;
        room.members.put(playerId, member);
    }

    private WebSocketSession openSession() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
