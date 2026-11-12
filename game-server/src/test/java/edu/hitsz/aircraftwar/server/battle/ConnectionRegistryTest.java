package edu.hitsz.aircraftwar.server.battle;

import java.io.IOException;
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

    @Test
    void independentPlayersCanBeFoundAndRemoved() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        WebSocketSession firstSession = openSession();
        WebSocketSession secondSession = openSession();

        assertThat(registry.find(first)).isNull();
        registry.register(first, firstSession);
        registry.register(second, secondSession);
        registry.remove(first, firstSession);

        assertThat(registry.find(first)).isNull();
        assertThat(registry.find(second)).isSameAs(secondSession);
    }

    @Test
    void delayedCloseCallbackCannotRemoveReplacement() throws Exception {
        UUID player = UUID.randomUUID();
        WebSocketSession oldSession = openSession();
        WebSocketSession newSession = openSession();
        registry.register(player, oldSession);
        registry.register(player, newSession);
        registry.remove(player, oldSession);

        verify(oldSession).close(ConnectionRegistry.REPLACED);
        assertThat(registry.find(player)).isSameAs(newSession);
        assertThat(registry.isCurrent(player, oldSession)).isFalse();
        registry.remove(player, newSession);
        assertThat(registry.find(player)).isNull();
    }

    @Test
    void failedTransportCloseDoesNotLoseReplacement() throws Exception {
        UUID player = UUID.randomUUID();
        WebSocketSession oldSession = openSession();
        WebSocketSession newSession = openSession();
        doThrow(new IOException("test transport failure")).when(oldSession).close(ConnectionRegistry.REPLACED);
        registry.register(player, oldSession);
        registry.register(player, newSession);
        registry.remove(player, oldSession);

        assertThat(registry.find(player)).isSameAs(newSession);
    }

    @Test
    void concurrentReplacementWhileOldCloseIsBlockedPreservesLatestSession() throws Exception {
        UUID player = UUID.randomUUID();
        WebSocketSession first = openSession();
        WebSocketSession second = openSession();
        WebSocketSession third = openSession();
        CountDownLatch closing = new CountDownLatch(1);
        CountDownLatch releaseClose = new CountDownLatch(1);
        doAnswer(invocation -> {
            closing.countDown();
            assertThat(releaseClose.await(5, TimeUnit.SECONDS)).isTrue();
            registry.remove(player, first);
            return null;
        }).when(first).close(ConnectionRegistry.REPLACED);
        registry.register(player, first);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var replaceSecond = executor.submit(() -> registry.register(player, second));
            try {
                assertThat(closing.await(5, TimeUnit.SECONDS)).isTrue();
                var replaceThird = executor.submit(() -> registry.register(player, third));
                replaceThird.get(5, TimeUnit.SECONDS);
                registry.remove(player, second);
                assertThat(registry.find(player)).isSameAs(third);
            } finally {
                releaseClose.countDown();
            }
            replaceSecond.get(5, TimeUnit.SECONDS);
        }
        assertThat(registry.find(player)).isSameAs(third);
        verify(second).close(ConnectionRegistry.REPLACED);
    }

    @Test
    void alreadyClosedSessionIsNotRetained() {
        UUID player = UUID.randomUUID();
        registry.register(player, mock(WebSocketSession.class));
        assertThat(registry.find(player)).isNull();
    }

    private WebSocketSession openSession() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
