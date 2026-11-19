package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BattleWebSocketHandlerTest {

    private final UUID playerId = UUID.randomUUID();
    private final ConnectionRegistry registry = new ConnectionRegistry();
    private final RoomManager rooms = new RoomManager(Clock.systemUTC(), registry, event -> { });
    private final SessionRegistry auth = mock(SessionRegistry.class);
    private final RoomMatchService matches = new RoomMatchService(registry, rooms, auth);
    private final BattleWebSocketHandler handler =
            new BattleWebSocketHandler(registry, new ObjectMapper(), Clock.systemUTC(), rooms, auth, matches);

    @org.junit.jupiter.api.AfterEach
    void stopWorkers() { matches.close(); handler.close(); }

    @Test
    void missingOrWrongPrincipalFailsClosed() throws Exception {
        WebSocketSession missing = session();
        when(missing.getPrincipal()).thenReturn(null);
        handler.afterConnectionEstablished(missing);
        verify(missing).close(CloseStatus.POLICY_VIOLATION);

        WebSocketSession wrong = session();
        when(wrong.getPrincipal()).thenReturn(
                UsernamePasswordAuthenticationToken.authenticated("client supplied player", null, List.of()));
        handler.afterConnectionEstablished(wrong);
        verify(wrong).close(CloseStatus.POLICY_VIOLATION);
        assertThat(registry.find(playerId)).isNull();
    }

    @Test
    void unauthenticatedPlayerFailsClosed() throws Exception {
        WebSocketSession session = session();
        when(session.getPrincipal()).thenReturn(UsernamePasswordAuthenticationToken.unauthenticated(player(), null));
        handler.afterConnectionEstablished(session);
        verify(session).close(CloseStatus.POLICY_VIOLATION);
        assertThat(registry.find(playerId)).isNull();
    }

    @Test
    void oldMessagesAndDelayedLifecycleCallbacksDoNotAffectNewConnection() throws Exception {
        WebSocketSession oldSession = session();
        WebSocketSession newSession = session();
        handler.afterConnectionEstablished(oldSession);
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5)).until(() -> handler.senderIdle(oldSession));
        verify(oldSession).sendMessage(any(TextMessage.class)); // Initial IDLE.
        org.mockito.Mockito.clearInvocations(oldSession);
        handler.afterConnectionEstablished(newSession);
        handler.handleTextMessage(oldSession, ping());
        handler.afterConnectionClosed(oldSession, CloseStatus.NORMAL);
        handler.handleTransportError(oldSession, new IOException("old transport failed"));

        verify(oldSession, never()).sendMessage(any());
        assertThat(registry.find(playerId)).isSameAs(newSession);
        handler.handleTextMessage(newSession, ping());
        verify(newSession, org.mockito.Mockito.timeout(5000).times(2)).sendMessage(any(TextMessage.class));
    }

    @Test
    void sendFailureCleansRegistryEvenIfCloseAlsoFails() throws Exception {
        WebSocketSession session = session();
        doThrow(new IOException("send failed")).when(session).sendMessage(any());
        doThrow(new IOException("close failed")).when(session).close(CloseStatus.SERVER_ERROR);
        handler.afterConnectionEstablished(session);
        handler.handleTextMessage(session, ping());

        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(registry.find(playerId)).isNull());
        verify(session, org.mockito.Mockito.timeout(5000)).close(CloseStatus.SERVER_ERROR);
    }

    @Test
    void transportErrorCleansRegistryAndClosesSession() throws Exception {
        WebSocketSession session = session();
        handler.afterConnectionEstablished(session);
        handler.handleTransportError(session, new IOException("transport failed"));
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(registry.find(playerId)).isNull());
        verify(session, org.mockito.Mockito.timeout(5000)).close(CloseStatus.SERVER_ERROR);
    }

    private TextMessage ping() {
        return new TextMessage("""
                {"version":1,"type":"PING","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{}}
                """);
    }

    private WebSocketSession session() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        when(session.getAttributes()).thenReturn(new HashMap<>());
        when(session.getPrincipal()).thenReturn(
                UsernamePasswordAuthenticationToken.authenticated(player(), null, List.of()));
        return session;
    }

    private AuthenticatedPlayer player() {
        return new AuthenticatedPlayer(playerId, "pilot", "玩家", UUID.randomUUID(),
                Instant.now().plusSeconds(900), Instant.now());
    }
}
