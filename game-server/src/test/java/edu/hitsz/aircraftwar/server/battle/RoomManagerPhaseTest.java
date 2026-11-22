package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RoomManagerPhaseTest {
    private final MutableClock clock = new MutableClock();
    private final RoomManager rooms = new RoomManager(clock);
    private final ConnectionRegistry connections = new ConnectionRegistry();
    private final RoomMatchService matches = MatchTestSupport.manualService(connections, rooms);
    private final AuthenticatedPlayer host = player("房主");
    private final AuthenticatedPlayer guest = player("队友");
    private final WebSocketSession hostSession = openSession();
    private final WebSocketSession guestSession = openSession();

    @ParameterizedTest
    @EnumSource(value = RoomPhase.class, names = {"RUNNING", "FINISHED"})
    void lobbyCommandsCannotChangeRoomOrPlayerIndexes(RoomPhase phase) {
        String id = joinedRoom();
        GameRoom room = advanceRoomForTest(id, phase);
        AuthenticatedPlayer outsider = player("房外玩家");
        WebSocketSession outsiderSession = openSession();
        boolean originalReady = room.members.get(host.playerId()).ready;

        rejected("INVALID_STATE", () -> rooms.join(outsider, outsiderSession, id));
        rejected("INVALID_STATE", () -> rooms.ready(host.playerId(), hostSession, id, !originalReady));
        rejected("INVALID_STATE", () -> rooms.leave(host.playerId(), hostSession, id));
        rejected("INVALID_STATE", () -> rooms.resume(guest.playerId(), guestSession, id));

        assertThat(room.phase()).isEqualTo(phase);
        assertThat(room.matchId()).isEqualTo(room.match.loop.matchId);
        assertThat(room.members).containsOnlyKeys(host.playerId(), guest.playerId());
        assertThat(room.members.get(host.playerId()).ready).isEqualTo(originalReady);
        rejected("INVALID_STATE", () -> rooms.create(host, hostSession, "EASY"));
        rejected("INVALID_STATE", () -> rooms.create(guest, guestSession, "EASY"));
        assertThat(rooms.create(outsider, outsiderSession, "EASY").state().hostPlayerId())
                .isEqualTo(outsider.playerId());
    }

    @ParameterizedTest
    @EnumSource(value = RoomPhase.class, names = {"RUNNING", "FINISHED"})
    void waitingDisconnectAndExpiryDoNotApplyToOtherPhases(RoomPhase phase) {
        String id = joinedRoom();
        GameRoom room = advanceRoomForTest(id, phase);

        var disconnected = rooms.disconnected(host.playerId(), hostSession);
        if (phase == RoomPhase.RUNNING) {
            assertThat(disconnected.state().members().getFirst().connected()).isFalse();
            assertThat(room.members.get(host.playerId()).session).isNull();
            assertThat(room.members.get(host.playerId()).reconnectDeadline).isEqualTo(clock.instant().plusSeconds(30));
        } else {
            assertThat(disconnected).isNull();
            assertThat(room.members.get(host.playerId()).session).isSameAs(hostSession);
        }

        synchronized (rooms) {
            // 构造恰好到期的房主，单独验证扫描不会套用 WAITING 的关闭规则。
            GameRoom.Member member = room.members.get(host.playerId());
            member.session = null;
            member.reconnectDeadline = clock.instant();
        }
        assertThat(rooms.expireDisconnected()).isEmpty();
        assertThat(storedRoom(id)).isSameAs(room);
        assertThat(room.phase()).isEqualTo(phase);
        assertThat(room.members).containsOnlyKeys(host.playerId(), guest.playerId());
        rejected("INVALID_STATE", () -> rooms.create(host, hostSession, "EASY"));
        rejected("INVALID_STATE", () -> rooms.create(guest, guestSession, "EASY"));
    }

    @Test
    void closingWaitingRoomKeepsFinalSnapshotAndReleasesBothPlayers() {
        String id = joinedRoom();
        RoomManager.Update closed = rooms.leave(host.playerId(), hostSession, id);

        assertThat(closed.roomId()).isEqualTo(id);
        assertThat(closed.state().state()).isEqualTo("CLOSED");
        assertThat(closed.state().matchId()).isNull();
        assertThat(closed.state().members()).isEmpty();
        assertThat(closed.recipients()).containsExactly(hostSession, guestSession);
        rejected("INVALID_STATE", () -> rooms.join(guest, guestSession, id));
        rejected("RESUME_EXPIRED", () -> rooms.resume(host.playerId(), hostSession, id));
        rejected("RESUME_EXPIRED", () -> rooms.resume(guest.playerId(), guestSession, id));
        assertThat(rooms.create(host, hostSession, "EASY").state().hostPlayerId()).isEqualTo(host.playerId());
        assertThat(rooms.create(guest, guestSession, "HARD").state().hostPlayerId()).isEqualTo(guest.playerId());
    }

    private GameRoom advanceRoomForTest(String roomId, RoomPhase phase) {
        // The application closes FINISHED immediately. Hold the intermediate phase only in this rule test.
        rooms.ready(host.playerId(), hostSession, roomId, true);
        rooms.ready(guest.playerId(), guestSession, roomId, true);
        var match = matches.start(roomId, hostSession);
        synchronized (rooms) {
            if (phase == RoomPhase.FINISHED) {
                match.room.finish(match.loop.matchId);
            }
        }
        return match.room;
    }

    private GameRoom storedRoom(String roomId) {
        synchronized (rooms) {
            Map<?, ?> storedRooms = (Map<?, ?>) ReflectionTestUtils.getField(rooms, "rooms");
            return (GameRoom) storedRooms.get(roomId);
        }
    }

    private String joinedRoom() {
        MatchTestSupport.register(connections, host, hostSession);
        MatchTestSupport.register(connections, guest, guestSession);
        String id = rooms.create(host, hostSession, "MEDIUM").roomId();
        rooms.join(guest, guestSession, id);
        return id;
    }

    private void rejected(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(RoomManager.RoomException.class,
                failure -> assertThat(failure.code).isEqualTo(code));
    }

    private AuthenticatedPlayer player(String nickname) {
        return new AuthenticatedPlayer(UUID.randomUUID(), "pilot", nickname, UUID.randomUUID(), 1,
                clock.instant().plusSeconds(900), clock.instant().plusSeconds(604800), clock.instant(), new byte[32]);
    }

    private WebSocketSession openSession() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
