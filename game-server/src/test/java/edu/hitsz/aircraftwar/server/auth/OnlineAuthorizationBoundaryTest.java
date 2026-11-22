package edu.hitsz.aircraftwar.server.auth;

import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class OnlineAuthorizationBoundaryTest extends OnlineAuthorizationSupport {

    @Test
    void delayedOldHandshakeCannotReplaceNewAuthorizedConnection() throws Exception {
        var old = account("s1_late_handshake");
        var principal = sessions.authenticate(value(old, "accessToken"));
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

}
