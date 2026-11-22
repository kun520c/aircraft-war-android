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
    private static final String MATCH = "internal-movement-fixture";
    @Autowired private AuthTransactions auth;
    @Autowired private BattleWebSocketHandler handler;
    @Autowired private ConnectionRegistry connections;
    @Autowired private RoomManager rooms;

    @ParameterizedTest
    @ValueSource(strings = {"login", "refresh", "logout", "replay", "disable"})
    void committedAuthMutationStopsAdoptedDirectionWithoutWaitingForSocketClose(String mutation) throws Exception {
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
        try {
            rooms.join(guest.player(), guest.socket(), roomId);
            rooms.ready(host.player().playerId(), host.socket(), roomId, true);
            rooms.ready(guest.player().playerId(), guest.socket(), roomId, true);
            SharedWorld world = SharedWorld.create(MATCH,
                    List.of(host.player().playerId(), guest.player().playerId()), 900);
            AtomicLong nanos = new AtomicLong();
            rooms.commitStart(host.player().playerId(), host.socket(), roomId, MATCH);
            RoomGameLoop loop = rooms.openLoop(roomId, MATCH, connections, nanos::get, world);
            loop.submit(move(roomId, host, 1, 1, 0));
            loop.submit(move(roomId, guest, 1, 0, -1));
            nanos.set(TimeUnit.MILLISECONDS.toNanos(40));
            var first = loop.tickOnce();
            assertThat(first.snapshot().getPlayers().get(0).getX()).isCloseTo(179.6, within(1e-9));
            loop.submit(move(roomId, host, 2, 0, -1));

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
            assertThatThrownBy(() -> loop.submit(move(roomId, host, 3, 1, 0)))
                    .isInstanceOfSatisfying(RoomManager.RoomException.class,
                            error -> assertThat(error.code).isEqualTo("INVALID_STATE"));
            nanos.set(TimeUnit.MILLISECONDS.toNanos(80));
            var stopped = loop.tickOnce();
            assertThat(stopped.discarded()).isOne();
            assertThat(stopped.snapshot().getPlayers().get(0).getX()).isCloseTo(179.6, within(1e-9));
            assertThat(stopped.snapshot().getPlayers().get(0).getY()).isEqualTo(685);
            assertThat(stopped.snapshot().getPlayers().get(1).getY()).isCloseTo(665.8, within(1e-9));
        } finally {
            rooms.finishMatch(roomId, MATCH);
            rooms.closeFinishedRoom(roomId, MATCH);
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

    private static PlayerInput move(String roomId, Pilot pilot, long seq, double x, double y) {
        return PlayerInput.move(roomId, MATCH, pilot.player().playerId(), pilot.socket(), seq, x, y);
    }

    private record Pilot(AuthenticatedPlayer player, WebSocketSession socket) { }
}
