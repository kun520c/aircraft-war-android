package edu.hitsz.aircraftwar.server.auth;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import edu.hitsz.aircraftwar.server.battle.ConnectionRegistry;
import edu.hitsz.aircraftwar.server.battle.RoomManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@Import(OnlineAuthorizationBoundaryTest.QueryConfiguration.class)
class OnlineAuthorizationBoundaryTest extends OnlineAuthorizationSupport {
    @Autowired private AuthTransactions transactions;
    @Autowired private QueryGate queryGate;
    @Autowired private RoomManager rooms;

    @Test
    void delayedOldHandshakeCannotReplaceNewAuthorizedConnection() throws Exception {
        var old = account("s1_late_handshake");
        var principal = transactions.authenticateAccess(value(old, "accessToken"));
        Client current = connect(login("s1_late_handshake"), "");
        WebSocketSession currentSession = registry.find(players.getFirst());
        WebSocketSession delayed = mock(WebSocketSession.class);
        when(delayed.getAttributes()).thenReturn(new HashMap<>());
        when(delayed.isOpen()).thenReturn(true);
        when(delayed.getPrincipal()).thenReturn(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
        handler.afterConnectionEstablished(delayed);
        verify(delayed).close(CloseStatus.POLICY_VIOLATION);
        assertThat(registry.find(players.getFirst())).isSameAs(currentSession);
        handler.afterConnectionClosed(delayed, CloseStatus.NORMAL);
        assertRoom(exchange(current, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}")), "WAITING", 1);
    }

    @Test
    void databaseReadDoesNotHoldGlobalMonitorsAndExpiryIsRecheckedAfterRead() throws Exception {
        var tokens = account("s1_query_wait");
        Client client = connect(tokens, "");
        var session = registry.find(players.getFirst());
        var gate = queryGate.arm();
        FutureTask<Void> command = new FutureTask<>(() -> {
            handler.handleMessage(session, new TextMessage(command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}")));
            return null;
        });
        new Thread(command, "s1-query").start();
        try {
            gate.awaitEntered();
            assertThat(queryGate.globalMonitorHeld).isFalse();
            FutureTask<Void> probe = new FutureTask<>(() -> {
                synchronized (registry) { synchronized (rooms) { return null; } }
            });
            new Thread(probe, "s1-monitor-probe").start();
            probe.get(5, TimeUnit.SECONDS);
            clock.set(Instant.parse(value(tokens, "expiresAt")));
        } finally {
            gate.release.countDown(); command.get(10, TimeUnit.SECONDS);
        }
        assertThat(receive(client).path("payload").path("code").asText()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void expiryAfterReadWhileWaitingForRegistryMonitorIsRejected() throws Exception {
        var tokens = account("s1_monitor_expiry");
        Client client = connect(tokens, "");
        var session = registry.find(players.getFirst());
        var gate = queryGate.arm();
        FutureTask<Void> command = new FutureTask<>(() -> {
            handler.handleMessage(session, new TextMessage(command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}")));
            return null;
        });
        Thread worker = new Thread(command, "s1-query");
        worker.start();
        try {
            gate.awaitEntered();
            synchronized (registry) {
                gate.release.countDown();
                org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5))
                        .until(() -> worker.getState() == Thread.State.BLOCKED);
                clock.set(Instant.parse(value(tokens, "expiresAt")));
            }
        } finally {
            gate.release.countDown(); command.get(10, TimeUnit.SECONDS);
        }
        assertThat(receive(client).path("payload").path("code").asText()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void credentialFingerprintIsDefensiveAndNotSerializedOrPrinted() throws Exception {
        var tokens = account("s1_hash");
        var player = transactions.authenticateAccess(value(tokens, "accessToken"));
        byte[] expected = player.accessHash();
        byte[] attemptedMutation = player.accessHash();
        java.util.Arrays.fill(attemptedMutation, (byte) 0);
        assertThat(player.accessHash()).containsExactly(expected);
        String serialized = json.writeValueAsString(player);
        assertThat(serialized).doesNotContain("accessHash", value(tokens, "accessToken"));
        assertThat(player.toString()).doesNotContain(value(tokens, "accessToken"), java.util.HexFormat.of().formatHex(expected));
        var constructed = new AuthModels.AuthenticatedPlayer(player.playerId(), player.username(), player.nickname(),
                player.sessionId(), player.authVersion(), player.accessExpiresAt(), player.sessionExpiresAt(), player.createdAt(), expected);
        java.util.Arrays.fill(expected, (byte) 0);
        assertThat(constructed.accessHash()).containsExactly(player.accessHash());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class QueryConfiguration {
        @Bean QueryGate queryGate(ConnectionRegistry registry, RoomManager rooms) { return new QueryGate(registry, rooms); }
    }
    @Intercepts({
        @Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}),
        @Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class, CacheKey.class, BoundSql.class})
    })
    static class QueryGate implements Interceptor {
        final ConnectionRegistry registry;
        final RoomManager rooms;
        volatile AuthCommitTestConfiguration.Gate gate;
        volatile boolean globalMonitorHeld;
        QueryGate(ConnectionRegistry registry, RoomManager rooms) { this.registry = registry; this.rooms = rooms; }
        AuthCommitTestConfiguration.Gate arm() {
            gate = new AuthCommitTestConfiguration.Gate();
            globalMonitorHeld = false;
            return gate;
        }
        @Override public Object intercept(Invocation invocation) throws Throwable {
            Object result = invocation.proceed();
            if (Thread.currentThread().getName().equals("s1-query")
                    && ((MappedStatement) invocation.getArgs()[0]).getId().endsWith(".access") && gate != null) {
                globalMonitorHeld = Thread.holdsLock(registry) || Thread.holdsLock(rooms);
                var current = gate; gate = null; current.pause();
            }
            return result;
        }
    }
}
