package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthHttpTestSupport;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthTransactions;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BattleAccessIntegrationTest extends AuthHttpTestSupport {
    // This suite owns the internal FIFO; the separate network suite runs the real Spring consumer.
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private MatchEventDispatcher internalConsumer;
    @Autowired private AuthTransactions auth;
    @Autowired private BattleWebSocketHandler handler;
    @Autowired private ConnectionRegistry connections;
    @Autowired private RoomManager rooms;

    @ParameterizedTest
    @ValueSource(strings = {"login", "refresh", "logout", "replay", "disable"})
    void committedMutationFencesOldInputAndOnlyRotationKeepsMatchRecoverable(String mutation) throws Exception {
        register("battle_host");
        register("battle_guest");
        JsonNode tokens = login("battle_host");
        String replayToken = value(tokens, "refreshToken");
        if (mutation.equals("replay")) {
            var refreshed = refresh(replayToken);
            assertThat(refreshed.statusCode()).isEqualTo(200);
            tokens = json.readTree(refreshed.body());
        }
        Pilot host = connect(tokens);
        Pilot guest = connect(login("battle_guest"));
        String roomId = rooms.create(host.player(), host.socket(), "EASY").roomId();
        AtomicLong nanos = new AtomicLong();
        var scheduler = new MatchTestSupport.ManualScheduler();
        var service = new RoomMatchService(connections, rooms, auth, scheduler, nanos::get,
                (id, players) -> SharedWorld.create(id, players, 900));
        try {
            rooms.join(guest.player(), guest.socket(), roomId);
            rooms.ready(host.player().playerId(), host.socket(), roomId, true);
            rooms.ready(guest.player().playerId(), guest.socket(), roomId, true);
            RoomMatch match = service.start(roomId, host.socket());
            RoomGameLoop loop = match.loop;
            var task = scheduler.registrations.getFirst();
            loop.submit(move(loop, host, 1, 1, 0));
            loop.submit(move(loop, guest, 1, 0, -1));
            nanos.set(TimeUnit.MILLISECONDS.toNanos(40));
            task.step().run();
            assertThat(MatchTestSupport.poll(rooms)).isInstanceOf(MatchEvent.Started.class);
            assertThat(MatchTestSupport.poll(rooms)).isInstanceOfSatisfying(MatchEvent.Snapshot.class, first ->
                    assertThat(first.world().getPlayers().get(0).getX()).isCloseTo(179.6, within(1e-9)));
            loop.submit(move(loop, host, 2, 0, -1));

            switch (mutation) {
                case "login" -> login("battle_host");
                case "refresh" -> assertThat(refresh(value(tokens, "refreshToken")).statusCode()).isEqualTo(200);
                case "logout" -> assertThat(logout(value(tokens, "refreshToken")).statusCode()).isEqualTo(204);
                case "replay" -> error(refresh(replayToken), 401, "INVALID_REFRESH_TOKEN");
                case "disable" -> auth.disablePlayer(host.player().playerId());
                default -> throw new AssertionError(mutation);
            }

            assertThat(connections.find(host.player().playerId())).isSameAs(host.socket());
            assertThat(host.socket().isOpen()).isTrue();
            assertThatThrownBy(() -> loop.submit(move(loop, host, 3, 1, 0)))
                    .isInstanceOfSatisfying(RoomManager.RoomException.class,
                            error -> assertThat(error.code).isEqualTo("INVALID_STATE"));
            nanos.set(TimeUnit.MILLISECONDS.toNanos(80));
            task.step().run();
            if (mutation.equals("refresh")) {
                assertThat(MatchTestSupport.poll(rooms)).isInstanceOfSatisfying(MatchEvent.Snapshot.class, snapshot -> {
                    assertThat(snapshot.world().getPlayers().get(0).getX()).isCloseTo(179.6, within(1e-9));
                    assertThat(snapshot.world().getPlayers().get(0).getY()).isEqualTo(685);
                    assertThat(snapshot.world().getPlayers().get(1).getY()).isLessThan(675.4);
                });
                assertThat(rooms.currentMatch(roomId)).isSameAs(match);
                error(me(value(tokens, "accessToken")), 401, "UNAUTHENTICATED");
                clock.advance(java.time.Duration.ofSeconds(30));
                nanos.set(TimeUnit.MILLISECONDS.toNanos(120)); task.step().run();
            }
            assertThat(MatchTestSupport.poll(rooms)).isInstanceOfSatisfying(MatchEvent.Ended.class, ended -> {
                assertThat(ended.finalTick()).isEqualTo(mutation.equals("refresh") ? 2 : 1);
                assertThat(ended.reason()).isEqualTo(mutation.equals("refresh")
                        ? MatchEvent.EndReason.RECONNECT_TIMEOUT : MatchEvent.EndReason.PARTICIPANT_INELIGIBLE);
            });
            assertThat(MatchTestSupport.poll(rooms)).isNull();
            assertThat(loop.pendingInputs()).isZero();
            assertThat(loop.isStopped()).isTrue();
            assertThat(task.cancellations().get()).isOne();
            assertThat(rooms.currentMatch(roomId)).isNull();
        } finally {
            RoomMatch remaining = rooms.currentMatch(roomId);
            if (remaining != null) service.cancel(remaining);
            handler.afterConnectionClosed(host.socket(), CloseStatus.NORMAL);
            handler.afterConnectionClosed(guest.socket(), CloseStatus.NORMAL);
        }
    }

    private Pilot connect(JsonNode tokens) {
        Instant tokenExpiry = Instant.parse(value(tokens, "expiresAt"));
        assertThat(clock.instant()).isBefore(tokenExpiry);
        var player = auth.authenticateAccess(value(tokens, "accessToken"));
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getPrincipal()).thenReturn(
                UsernamePasswordAuthenticationToken.authenticated(player, null, List.of()));
        when(socket.getAttributes()).thenReturn(new HashMap<>());
        when(socket.isOpen()).thenReturn(true);
        handler.afterConnectionEstablished(socket);
        assertThat(connections.find(player.playerId())).isSameAs(socket);
        return new Pilot(player, socket);
    }

    private static PlayerInput move(RoomGameLoop loop, Pilot pilot, long seq, double x, double y) {
        return PlayerInput.move(loop.roomId, loop.matchId, pilot.player().playerId(), pilot.socket(), seq, x, y);
    }

    private record Pilot(AuthenticatedPlayer player, WebSocketSession socket) { }
}
