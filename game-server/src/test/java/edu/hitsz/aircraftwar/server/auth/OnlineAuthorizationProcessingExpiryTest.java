package edu.hitsz.aircraftwar.server.auth;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import edu.hitsz.aircraftwar.server.battle.RoomManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Precise time advance inside real cleanup, after the earlier authorization check; no sleep. */
class OnlineAuthorizationProcessingExpiryTest extends OnlineAuthorizationSupport {
    @MockitoSpyBean private RoomManager observedRooms;

    @ParameterizedTest
    @ValueSource(strings = {"CREATE_ROOM", "JOIN_ROOM", "READY", "LEAVE_ROOM", "RESUME"})
    void expiryDuringCleanupRejectsEveryProtectedCommand(String type) throws Exception {
        var tokens = account("s2_expiring");
        // The peer stays authenticated and heartbeat-active when only this credential crosses expiry.
        clock.set(Instant.parse(value(tokens, "expiresAt")).minusSeconds(5));
        Client client = connect(tokens, "");
        Client peer = connect(account("s2_peer"), "");
        String room = null;
        long seq = 1;
        if (!type.equals("CREATE_ROOM")) {
            room = exchange(peer, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))
                    .path("roomId").asText();
            if (!type.equals("JOIN_ROOM")) {
                exchange(client, command("JOIN_ROOM", room, 1, "{}")); receive(peer);
                seq = 2;
                if (type.equals("RESUME")) {
                    var previous = registry.find(players.getFirst());
                    client = connect(tokens, "");
                    receive(peer);
                    handler.afterConnectionClosed(previous, CloseStatus.NORMAL);
                    seq = 1;
                }
            }
        }
        var session = registry.find(players.getFirst());
        AtomicBoolean advanced = expireInsideCleanup(Instant.parse(value(tokens, "expiresAt")));
        String payload = type.equals("CREATE_ROOM") ? "{\"difficulty\":\"EASY\"}"
                : type.equals("READY") ? "{\"ready\":true}" : "{}";
        handler.handleMessage(session, new TextMessage(command(type, room, seq, payload)));
        assertThat(advanced).isTrue();
        assertThat(receive(client).path("payload").path("code").asText()).isEqualTo("UNAUTHENTICATED");
        assertThat(client.listener().closed.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1008);
        if (type.equals("READY") || type.equals("LEAVE_ROOM")) {
            var members = receive(peer).path("payload").path("members");
            assertThat(members.size()).isEqualTo(2);
            assertThat(members.get(1).path("ready").asBoolean()).isFalse();
            assertThat(members.get(1).path("connected").asBoolean()).isFalse();
        }
    }

    @Test
    void expiryDuringHandshakeCleanupCannotReplaceCurrentConnection() throws Exception {
        var tokens = account("s2_handshake");
        connect(tokens, "");
        var current = registry.find(players.getFirst());
        var principal = sessions.authenticate(value(tokens, "accessToken"));
        WebSocketSession incoming = mock(WebSocketSession.class);
        when(incoming.getAttributes()).thenReturn(new HashMap<>());
        when(incoming.isOpen()).thenReturn(true);
        when(incoming.getPrincipal()).thenReturn(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
        AtomicBoolean advanced = expireInsideCleanup(Instant.parse(value(tokens, "expiresAt")));
        try {
            handler.afterConnectionEstablished(incoming);
            assertThat(advanced).isTrue();
            assertThat(registry.find(players.getFirst())).isSameAs(current);
            verify(incoming).close(CloseStatus.POLICY_VIOLATION);
        } finally {
            handler.afterConnectionClosed(incoming, CloseStatus.NORMAL);
        }
    }

    @Test
    void transportClosedDuringHandshakeCleanupCannotDisplaceAHealthyBinding() throws Exception {
        var tokens = account("closed_handshake");
        connect(tokens, "");
        var current = registry.find(players.getFirst());
        var principal = sessions.authenticate(value(tokens, "accessToken"));
        var incoming = mock(WebSocketSession.class);
        var open = new AtomicBoolean(true);
        when(incoming.getAttributes()).thenReturn(new HashMap<>());
        when(incoming.isOpen()).thenAnswer(call -> open.get());
        when(incoming.getPrincipal()).thenReturn(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
        Thread caller = Thread.currentThread();
        synchronized (registry) {
            doAnswer(call -> {
                Object result = call.callRealMethod();
                if (Thread.currentThread() == caller) open.set(false);
                return result;
            }).when(observedRooms).expireDisconnected();
        }
        handler.afterConnectionEstablished(incoming);
        assertThat(open).isFalse();
        assertThat(registry.find(players.getFirst())).isSameAs(current);
        handler.afterConnectionClosed(incoming, CloseStatus.NORMAL);
        assertThat(registry.find(players.getFirst())).isSameAs(current);
    }

    @Test
    void commandAdmittedBeforeExpiryMayFinishAfterExpiry() throws Exception {
        var tokens = account("s2_admission");
        Client client = connect(tokens, "");
        Thread caller = Thread.currentThread();
        AtomicBoolean advanced = new AtomicBoolean();
        // Keep the scheduled scanner from consuming Mockito's pending doAnswer during spy setup.
        synchronized (registry) {
            doAnswer(invocation -> {
                if (Thread.currentThread() == caller && advanced.compareAndSet(false, true)) {
                    clock.set(Instant.parse(value(tokens, "expiresAt")));
                }
                return invocation.callRealMethod();
            }).when(observedRooms).create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.anyString());
        }
        var session = registry.find(players.getFirst());
        handler.handleMessage(session,
                new TextMessage(command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}")));
        assertThat(advanced).isTrue();
        var created = receive(client);
        assertRoom(created, "WAITING", 1);
        handler.handleMessage(session, new TextMessage(command("READY", created.path("roomId").asText(), 2, "{\"ready\":true}")));
        assertThat(client.listener().closed.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1008);
        verify(observedRooms, never()).ready(any(), any(), anyString(), anyBoolean());
    }

    private AtomicBoolean expireInsideCleanup(Instant expiry) {
        Thread caller = Thread.currentThread();
        AtomicBoolean advanced = new AtomicBoolean();
        synchronized (registry) {
            doAnswer(invocation -> {
                Object updates = invocation.callRealMethod();
                if (Thread.currentThread() == caller && advanced.compareAndSet(false, true)) clock.set(expiry);
                return updates;
            }).when(observedRooms).expireDisconnected();
        }
        return advanced;
    }
}
