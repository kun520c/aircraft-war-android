package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;

import static org.assertj.core.api.Assertions.assertThat;

class OnlineAuthorizationIntegrationTest extends OnlineAuthorizationSupport {
    @Test
    void logoutRejectsOldReadyAndPreservesWaitingRecovery() throws Exception {
        JsonNode tokens = account("s1_logout");
        Client host = connect(tokens, "");
        Client peer = connect(account("s1_peer"), "");
        String room = exchange(host, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))
                .path("roomId").asText();
        exchange(peer, command("JOIN_ROOM", room, 1, "{}")); receive(host);
        assertThat(logout(value(tokens, "refreshToken")).statusCode()).isEqualTo(204);
        denied(host, command("READY", room, 2, "{\"ready\":true}"), "UNAUTHENTICATED", 1008);
        JsonNode offline = receive(peer).path("payload").path("members").get(0);
        assertThat(offline.path("ready").asBoolean()).isFalse();
        assertThat(offline.path("connected").asBoolean()).isFalse();
        Client replacement = connect(login("s1_logout"), "");
        assertRoom(exchange(replacement, command("RESUME", room, 1, "{}")), "WAITING", 2);
        receive(peer);
        assertRoom(exchange(peer, command("READY", room, 2, "{\"ready\":true}")), "WAITING", 2);
    }

    @Test
    void newLoginRejectsOldCreateWithoutNewWebSocket() throws Exception {
        JsonNode tokens = account("s1_login");
        Client old = connect(tokens, "");
        login("s1_login");
        denied(old, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"), "UNAUTHENTICATED", 1008);
    }

    @Test
    void refreshRejectsOldJoinEvenWhenSessionVersionAndExpiryAreUnchanged() throws Exception {
        Client host = connect(account("s1_host"), "");
        String room = exchange(host, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))
                .path("roomId").asText();
        JsonNode tokens = account("s1_refresh");
        Client old = connect(tokens, "");
        Map<String, Object> before = jdbc.queryForMap("SELECT session_id, auth_version, access_expires_at FROM auth_session WHERE player_id=?", value(tokens, "playerId"));
        var refreshed = refresh(value(tokens, "refreshToken"));
        assertThat(refreshed.statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForMap("SELECT session_id, auth_version, access_expires_at FROM auth_session WHERE player_id=?", value(tokens, "playerId"))).isEqualTo(before);
        denied(old, command("JOIN_ROOM", room, 1, "{}"), "UNAUTHENTICATED", 1008);
        Client current = connect(json.readTree(refreshed.body()), "");
        assertRoom(exchange(current, command("JOIN_ROOM", room, 1, "{}")), "WAITING", 2);
    }

    @Test
    void exactAccessExpiryRejectsRoomCommand() throws Exception {
        JsonNode tokens = account("s1_expiry");
        Client client = connect(tokens, "");
        clock.set(Instant.parse(value(tokens, "expiresAt")));
        denied(client, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"), "UNAUTHENTICATED", 1008);
    }

    @Test
    void refreshReplayRevokesConnectionUsingWinningAccess() throws Exception {
        JsonNode tokens = account("s1_replay");
        JsonNode renewed = json.readTree(refresh(value(tokens, "refreshToken")).body());
        Client winner = connect(renewed, "");
        error(refresh(value(tokens, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
        denied(winner, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"), "UNAUTHENTICATED", 1008);
    }

    @Test
    void committedDirectAccountDisableIsDetectedOnNextCommand() throws Exception {
        JsonNode tokens = account("s1_disable");
        Client client = connect(tokens, "");
        jdbc.update("UPDATE player_account SET status='DISABLED' WHERE player_id=?", value(tokens, "playerId"));
        denied(client, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"), "UNAUTHENTICATED", 1008);
    }

    @Test
    void replacementAndLateCallbacksStillPreserveResumedRoom() throws Exception {
        JsonNode tokens = account("s1_replace");
        Client old = connect(tokens, "");
        String room = exchange(old, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))
                .path("roomId").asText();
        var oldSession = registry.find(players.getFirst());
        Client current = connect(tokens, "");
        assertThat(old.listener().closed.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1008);
        assertRoom(exchange(current, command("RESUME", room, 1, "{}")), "WAITING", 1);
        handler.handleMessage(oldSession, new TextMessage(command("LEAVE_ROOM", room, 2, "{}")));
        handler.afterConnectionClosed(oldSession, CloseStatus.NORMAL);
        handler.handleTransportError(oldSession, new java.io.IOException("late"));
        assertRoom(exchange(current, command("READY", room, 2, "{\"ready\":true}")), "WAITING", 1);
    }
}
