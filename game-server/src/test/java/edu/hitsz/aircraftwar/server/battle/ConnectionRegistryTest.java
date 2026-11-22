package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConnectionRegistryTest {

    private final ConnectionRegistry registry = new ConnectionRegistry();

    private final Clock clock = Clock.systemUTC();
    private final RoomManager rooms = new RoomManager(clock, registry, event -> { });
    private final BattleWebSocketHandler handler = new BattleWebSocketHandler(registry, new ObjectMapper(),
            clock, rooms, mock(SessionRegistry.class), mock(RoomMatchService.class));

    @org.junit.jupiter.api.AfterEach void stop() { handler.close(); }

    private AuthenticatedPlayer player() {
        return new AuthenticatedPlayer(UUID.randomUUID(), "pilot", "玩家", UUID.randomUUID(), Instant.MAX, Instant.EPOCH);
    }

    private void connect(AuthenticatedPlayer player, WebSocketSession session) {
        when(session.getAttributes()).thenReturn(new HashMap<>());
        when(session.getPrincipal()).thenReturn(UsernamePasswordAuthenticationToken.authenticated(player, null, List.of()));
        handler.afterConnectionEstablished(session);
    }

    @Test
    void independentPlayersCanBeFoundAndRemoved() {
        var first = player();
        var second = player();
        WebSocketSession firstSession = openSession();
        WebSocketSession secondSession = openSession();

        assertThat(registry.find(first.playerId())).isNull();
        connect(first, firstSession);
        connect(second, secondSession);
        registry.remove(first.playerId(), firstSession);

        assertThat(registry.find(first.playerId())).isNull();
        assertThat(registry.find(second.playerId())).isSameAs(secondSession);
    }

    @Test
    void delayedCloseCallbackCannotRemoveReplacement() throws Exception {
        var player = player();
        WebSocketSession oldSession = openSession();
        WebSocketSession newSession = openSession();
        connect(player, oldSession);
        connect(player, newSession);
        registry.remove(player.playerId(), oldSession);

        verify(oldSession, org.mockito.Mockito.timeout(5000)).close(ConnectionRegistry.REPLACED);
        assertThat(registry.find(player.playerId())).isSameAs(newSession);
        assertThat(registry.isCurrent(player.playerId(), oldSession)).isFalse();
        registry.remove(player.playerId(), newSession);
        assertThat(registry.find(player.playerId())).isNull();
    }

    @Test
    void failedTransportCloseDoesNotLoseReplacement() throws Exception {
        var player = player();
        WebSocketSession oldSession = openSession();
        WebSocketSession newSession = openSession();
        doThrow(new IOException("test transport failure")).when(oldSession).close(ConnectionRegistry.REPLACED);
        connect(player, oldSession);
        connect(player, newSession);
        registry.remove(player.playerId(), oldSession);

        assertThat(registry.find(player.playerId())).isSameAs(newSession);
    }

    @Test
    void concurrentReplacementWhileOldCloseIsBlockedPreservesLatestSession() throws Exception {
        var player = player();
        WebSocketSession first = openSession();
        WebSocketSession second = openSession();
        WebSocketSession third = openSession();
        CountDownLatch closing = new CountDownLatch(1);
        CountDownLatch releaseClose = new CountDownLatch(1);
        doAnswer(invocation -> {
            closing.countDown();
            assertThat(releaseClose.await(5, TimeUnit.SECONDS)).isTrue();
            registry.remove(player.playerId(), first);
            return null;
        }).when(first).close(ConnectionRegistry.REPLACED);
        connect(player, first);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var replaceSecond = executor.submit(() -> connect(player, second));
            try {
                assertThat(closing.await(5, TimeUnit.SECONDS)).isTrue();
                var replaceThird = executor.submit(() -> connect(player, third));
                replaceThird.get(5, TimeUnit.SECONDS);
                registry.remove(player.playerId(), second);
                assertThat(registry.find(player.playerId())).isSameAs(third);
            } finally {
                releaseClose.countDown();
            }
            replaceSecond.get(5, TimeUnit.SECONDS);
        }
        assertThat(registry.find(player.playerId())).isSameAs(third);
        verify(second, org.mockito.Mockito.timeout(5000)).close(ConnectionRegistry.REPLACED);
    }

    @Test
    void alreadyClosedSessionIsNotRetained() {
        var player = player();
        connect(player, mock(WebSocketSession.class));
        assertThat(registry.find(player.playerId())).isNull();
    }

    private WebSocketSession openSession() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
