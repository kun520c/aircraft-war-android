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
    private final ConnectionRegistry connections = new ConnectionRegistry();
    private final RoomManager rooms = new RoomManager(clock, connections, event -> { });
    private final AuthenticatedPlayer host = player("房主");
    private final AuthenticatedPlayer guest = player("队友");
    private final WebSocketSession hostSession = MatchTestSupport.openSocket();
    private final WebSocketSession guestSession = MatchTestSupport.openSocket();

    @org.junit.jupiter.api.BeforeEach void connectPlayers() {
        connections.replace(new ConnectionRegistry.Binding(hostSession, host));
        connections.replace(new ConnectionRegistry.Binding(guestSession, guest));
    }

    @Test
    void createJoinReadyRemainWaitingWithImmutableSnapshots() {
        var created = rooms.create(host, "HARD");
        assertThat(created.roomId()).matches("[A-Za-z0-9_-]{12}");
        assertThat(created.state().hostPlayerId()).isEqualTo(host.playerId());
        assertThat(created.state().members()).containsExactly(
                new GameRoom.MemberView(host.playerId(), "房主", false, true));
        assertThat(created.state().heartbeatTimeoutMs()).isEqualTo(30_000);
        assertThat(created.state().reconnectGraceMs()).isEqualTo(30_000);
        var joined = rooms.join(guest, created.roomId());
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
        rejected("ROOM_FULL", () -> rooms.join(player("第三人"), id));
        rejected("INVALID_STATE", () -> rooms.join(guest, id));
        rejected("INVALID_STATE", () -> rooms.create(guest, "EASY"));
        var other = rooms.create(player("其他房主"), "MEDIUM");
        rejected("INVALID_STATE", () -> rooms.join(guest, other.roomId()));
    }

    @Test
    void guestLeavesResetsHostAndFreesSeat() {
        String id = joinedRoom();
        rooms.ready(host.playerId(), hostSession, id, true);
        var left = rooms.leave(guest.playerId(), guestSession, id);
        assertThat(left.recipients()).containsExactly(hostSession, guestSession);
        assertThat(left.state().members()).hasSize(1).allMatch(member -> !member.ready());
        assertThat(rooms.join(guest, id).state().members()).hasSize(2);
    }

    @Test
    void hostLeavesClosesRoomAndReleasesBothIndexes() {
        String id = joinedRoom();
        var closed = rooms.leave(host.playerId(), hostSession, id);
        assertThat(closed.state().state()).isEqualTo("CLOSED");
        assertThat(closed.state().members()).isEmpty();
        assertThat(closed.recipients()).containsExactly(hostSession, guestSession);
        rejected("INVALID_STATE", () -> rooms.join(guest, id));
        rooms.create(host, "EASY");
        rooms.create(guest, "HARD");
    }

    @Test
    void nonmemberAndWrongRoomCannotMutateOrResume() {
        String id = joinedRoom();
        UUID outsider = UUID.randomUUID();
        rejected("NOT_IN_ROOM", () -> rooms.ready(outsider, guestSession, id, true));
        rejected("NOT_IN_ROOM", () -> rooms.leave(outsider, guestSession, id));
        rejected("NOT_IN_ROOM", () -> rooms.leave(host.playerId(), hostSession, "other-room"));
        assertThat(rooms.ready(host.playerId(), hostSession, id, true).state().members()).hasSize(2);
    }

    @Test
    void disconnectReservesSeatAndResumeBindsOnlyNewSession() {
        String id = joinedRoom();
        rooms.ready(guest.playerId(), guestSession, id, true);
        var offline = MatchTestSupport.disconnect(rooms, connections, guest.playerId(), guestSession);
        assertThat(offline.recipients()).containsExactly(hostSession);
        assertThat(offline.state().members().get(1)).isEqualTo(
                new GameRoom.MemberView(guest.playerId(), "队友", false, false));
        rejected("ROOM_FULL", () -> rooms.join(player("第三人"), id));
        WebSocketSession replacement = MatchTestSupport.openSocket();
        rejected("INVALID_STATE", () -> rooms.ready(guest.playerId(), replacement, id, true));
        clock.advance(Duration.ofMillis(29_999));
        connections.replace(new ConnectionRegistry.Binding(replacement, guest));
        var resumed = rooms.connected(connections.binding(guest.playerId()), false, clock.instant());
        assertThat(resumed.recipients()).containsExactly(hostSession, replacement);
        assertThat(resumed.state().members()).allMatch(GameRoom.MemberView::connected);
        assertThat(MatchTestSupport.disconnect(rooms, connections, guest.playerId(), guestSession)).isNull();
        rejected("INVALID_STATE", () -> rooms.leave(guest.playerId(), guestSession, id));
        assertThat(rooms.ready(guest.playerId(), replacement, id, false).state()).isEqualTo(resumed.state());
        clock.advance(Duration.ofSeconds(1));
        assertThat(rooms.expireDisconnected()).isEmpty();
    }

    @Test
    void guestExpiresAtExactDeadlineAndDuplicateDisconnectDoesNotExtendWindow() {
        String id = joinedRoom();
        rooms.ready(host.playerId(), hostSession, id, true);
        MatchTestSupport.disconnect(rooms, connections, guest.playerId(), guestSession);
        clock.advance(Duration.ofSeconds(20));
        assertThat(MatchTestSupport.disconnect(rooms, connections, guest.playerId(), guestSession)).isNull();
        clock.advance(Duration.ofSeconds(10));
        var updates = rooms.expireDisconnected();
        assertThat(updates).hasSize(1);
        assertThat(updates.getFirst().state().members()).hasSize(1).allMatch(member -> !member.ready());
        assertThat(rooms.expireDisconnected()).isEmpty();
        connections.replace(new ConnectionRegistry.Binding(guestSession, guest));
        assertThat(rooms.connected(connections.binding(guest.playerId()), false, clock.instant())).isNull();
        rooms.join(guest, id);
    }

    @Test
    void hostExpiryClosesRoomAndBothDisconnectedMembersAreReclaimed() {
        String id = joinedRoom();
        MatchTestSupport.disconnect(rooms, connections, host.playerId(), hostSession);
        MatchTestSupport.disconnect(rooms, connections, guest.playerId(), guestSession);
        clock.advance(Duration.ofSeconds(30));
        var updates = rooms.expireDisconnected();
        assertThat(updates).hasSize(1);
        assertThat(updates.getFirst().state().state()).isEqualTo("CLOSED");
        assertThat(updates.getFirst().state().members()).isEmpty();
        rooms.create(host, "EASY");
        rooms.create(guest, "EASY");
    }

    @Test
    void concurrentJoinHasExactlyOneWinner() throws Exception {
        String id = rooms.create(host, "EASY").roomId();
        var contender = player("竞争者");
        var results = race(() -> rooms.join(guest, id),
                () -> rooms.join(contender, id));
        assertThat(results).containsExactlyInAnyOrder("OK", "ROOM_FULL");
        assertThat(rooms.ready(host.playerId(), hostSession, id, true).state().members()).hasSize(2);
    }

    @Test
    void concurrentCreateHasExactlyOneRoomAndOnePlayerIndex() throws Exception {
        var results = race(() -> rooms.create(host, "EASY"),
                () -> rooms.create(host, "HARD"));
        assertThat(results).containsExactlyInAnyOrder("OK", "INVALID_STATE");
    }

    @Test
    void invalidDifficultyAndMissingRoomDoNotOccupyPlayer() {
        rejected("INVALID_INPUT", () -> rooms.create(host, "easy"));
        rejected("INVALID_STATE", () -> rooms.join(host, "missing-room"));
        assertThat(rooms.create(host, "MEDIUM").state().difficulty()).isEqualTo("MEDIUM");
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
        String id = rooms.create(host, "MEDIUM").roomId();
        rooms.join(guest, id);
        return id;
    }

    private void rejected(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(RoomManager.RoomException.class,
                failure -> assertThat(failure.code).isEqualTo(code));
    }

    private AuthenticatedPlayer player(String nickname) {
        return new AuthenticatedPlayer(UUID.randomUUID(), "pilot", nickname, UUID.randomUUID(),
                clock.instant().plusSeconds(900), clock.instant());
    }
}
