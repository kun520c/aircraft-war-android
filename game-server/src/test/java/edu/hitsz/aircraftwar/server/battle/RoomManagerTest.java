package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class RoomManagerTest {
    private final MutableClock clock = new MutableClock();
    private final RoomManager rooms = new RoomManager(clock);
    private final AuthenticatedPlayer host = player("房主");
    private final AuthenticatedPlayer guest = player("队友");
    private final WebSocketSession hostSession = mock(WebSocketSession.class);
    private final WebSocketSession guestSession = mock(WebSocketSession.class);

    @Test
    void createJoinReadyRemainWaitingWithImmutableSnapshots() {
        var created = rooms.create(host, hostSession, "HARD");
        assertThat(created.roomId()).matches("[A-Za-z0-9_-]{12}");
        assertThat(created.state().hostPlayerId()).isEqualTo(host.playerId());
        assertThat(created.state().members()).containsExactly(
                new GameRoom.MemberView(host.playerId(), "房主", false, true));
        assertThat(created.state().heartbeatTimeoutMs()).isEqualTo(30_000);
        assertThat(created.state().reconnectGraceMs()).isEqualTo(30_000);
        var joined = rooms.join(guest, guestSession, created.roomId());
        assertThat(joined.recipients()).containsExactly(hostSession, guestSession);
        rooms.ready(host.playerId(), hostSession, created.roomId(), true);
        var ready = rooms.ready(guest.playerId(), guestSession, created.roomId(), true);
        assertThat(ready.state().members()).allMatch(GameRoom.MemberView::ready);
        assertThat(ready.state().state()).isEqualTo("WAITING");
        assertThat(ready.state().matchId()).isNull();
        assertThat(created.state().members()).hasSize(1).allMatch(member -> !member.ready());
        assertThat(rooms.ready(guest.playerId(), guestSession, created.roomId(), false)
                .state().members().get(1).ready()).isFalse();
    }

    @Test
    void thirdPlayerCannotJoinAndMemberCannotJoinTwiceOrCreateAnotherRoom() {
        String id = joinedRoom();
        rejected("ROOM_FULL", () -> rooms.join(player("第三人"), mock(WebSocketSession.class), id));
        rejected("INVALID_STATE", () -> rooms.join(guest, guestSession, id));
        rejected("INVALID_STATE", () -> rooms.create(guest, guestSession, "EASY"));
        var other = rooms.create(player("其他房主"), mock(WebSocketSession.class), "MEDIUM");
        rejected("INVALID_STATE", () -> rooms.join(guest, guestSession, other.roomId()));
    }

    @Test
    void guestLeavesResetsHostAndFreesSeat() {
        String id = joinedRoom();
        rooms.ready(host.playerId(), hostSession, id, true);
        var left = rooms.leave(guest.playerId(), guestSession, id);
        assertThat(left.recipients()).containsExactly(hostSession, guestSession);
        assertThat(left.state().members()).hasSize(1).allMatch(member -> !member.ready());
        assertThat(rooms.join(guest, guestSession, id).state().members()).hasSize(2);
    }

    @Test
    void hostLeavesClosesRoomAndReleasesBothIndexes() {
        String id = joinedRoom();
        var closed = rooms.leave(host.playerId(), hostSession, id);
        assertThat(closed.state().state()).isEqualTo("CLOSED");
        assertThat(closed.state().members()).isEmpty();
        assertThat(closed.recipients()).containsExactly(hostSession, guestSession);
        rejected("INVALID_STATE", () -> rooms.join(guest, guestSession, id));
        rooms.create(host, hostSession, "EASY");
        rooms.create(guest, guestSession, "HARD");
    }

    @Test
    void nonmemberAndWrongRoomCannotMutateOrResume() {
        String id = joinedRoom();
        UUID outsider = UUID.randomUUID();
        rejected("NOT_IN_ROOM", () -> rooms.ready(outsider, guestSession, id, true));
        rejected("NOT_IN_ROOM", () -> rooms.leave(outsider, guestSession, id));
        rejected("NOT_IN_ROOM", () -> rooms.leave(host.playerId(), hostSession, "other-room"));
        rejected("RESUME_EXPIRED", () -> rooms.resume(outsider, guestSession, id));
        assertThat(rooms.ready(host.playerId(), hostSession, id, true).state().members()).hasSize(2);
    }

    @Test
    void disconnectReservesSeatAndResumeBindsOnlyNewSession() {
        String id = joinedRoom();
        rooms.ready(guest.playerId(), guestSession, id, true);
        var offline = rooms.disconnected(guest.playerId(), guestSession);
        assertThat(offline.recipients()).containsExactly(hostSession);
        assertThat(offline.state().members().get(1)).isEqualTo(
                new GameRoom.MemberView(guest.playerId(), "队友", false, false));
        rejected("ROOM_FULL", () -> rooms.join(player("第三人"), guestSession, id));
        WebSocketSession replacement = mock(WebSocketSession.class);
        rejected("INVALID_STATE", () -> rooms.ready(guest.playerId(), replacement, id, true));
        clock.advance(Duration.ofMillis(29_999));
        var resumed = rooms.resume(guest.playerId(), replacement, id);
        assertThat(resumed.recipients()).containsExactly(hostSession, replacement);
        assertThat(resumed.state().members()).allMatch(GameRoom.MemberView::connected);
        assertThat(rooms.disconnected(guest.playerId(), guestSession)).isNull();
        rejected("INVALID_STATE", () -> rooms.leave(guest.playerId(), guestSession, id));
        assertThat(rooms.resume(guest.playerId(), replacement, id).state()).isEqualTo(resumed.state());
        clock.advance(Duration.ofSeconds(1));
        assertThat(rooms.expireDisconnected()).isEmpty();
    }

    @Test
    void guestExpiresAtExactDeadlineAndDuplicateDisconnectDoesNotExtendWindow() {
        String id = joinedRoom();
        rooms.ready(host.playerId(), hostSession, id, true);
        rooms.disconnected(guest.playerId(), guestSession);
        clock.advance(Duration.ofSeconds(20));
        assertThat(rooms.disconnected(guest.playerId(), guestSession)).isNull();
        clock.advance(Duration.ofSeconds(10));
        rejected("RESUME_EXPIRED", () -> rooms.resume(guest.playerId(), guestSession, id));
        var updates = rooms.expireDisconnected();
        assertThat(updates).hasSize(1);
        assertThat(updates.getFirst().state().members()).hasSize(1).allMatch(member -> !member.ready());
        assertThat(rooms.expireDisconnected()).isEmpty();
        rooms.join(guest, guestSession, id);
    }

    @Test
    void hostExpiryClosesRoomAndBothDisconnectedMembersAreReclaimed() {
        String id = joinedRoom();
        rooms.disconnected(host.playerId(), hostSession);
        rooms.disconnected(guest.playerId(), guestSession);
        clock.advance(Duration.ofSeconds(30));
        var updates = rooms.expireDisconnected();
        assertThat(updates).hasSize(1);
        assertThat(updates.getFirst().state().state()).isEqualTo("CLOSED");
        assertThat(updates.getFirst().state().members()).isEmpty();
        rejected("RESUME_EXPIRED", () -> rooms.resume(host.playerId(), hostSession, id));
        rooms.create(host, hostSession, "EASY");
        rooms.create(guest, guestSession, "EASY");
    }

    @Test
    void concurrentJoinHasExactlyOneWinner() throws Exception {
        String id = rooms.create(host, hostSession, "EASY").roomId();
        var contender = player("竞争者");
        var results = race(() -> rooms.join(guest, guestSession, id),
                () -> rooms.join(contender, mock(WebSocketSession.class), id));
        assertThat(results).containsExactlyInAnyOrder("OK", "ROOM_FULL");
        assertThat(rooms.ready(host.playerId(), hostSession, id, true).state().members()).hasSize(2);
    }

    @Test
    void concurrentCreateHasExactlyOneRoomAndOnePlayerIndex() throws Exception {
        var results = race(() -> rooms.create(host, hostSession, "EASY"),
                () -> rooms.create(host, hostSession, "HARD"));
        assertThat(results).containsExactlyInAnyOrder("OK", "INVALID_STATE");
    }

    @Test
    void invalidDifficultyAndMissingRoomDoNotOccupyPlayer() {
        rejected("INVALID_INPUT", () -> rooms.create(host, hostSession, "easy"));
        rejected("INVALID_STATE", () -> rooms.join(host, hostSession, "missing-room"));
        assertThat(rooms.create(host, hostSession, "MEDIUM").state().difficulty()).isEqualTo("MEDIUM");
    }

    private List<String> race(Runnable first, Runnable second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> attempt(start, first));
            var b = executor.submit(() -> attempt(start, second));
            start.countDown();
            return List.of(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS));
        }
    }

    private String attempt(CountDownLatch start, Runnable action) throws Exception {
        assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
        try {
            action.run();
            return "OK";
        } catch (RoomManager.RoomException failure) {
            return failure.code;
        }
    }

    private String joinedRoom() {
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
}
