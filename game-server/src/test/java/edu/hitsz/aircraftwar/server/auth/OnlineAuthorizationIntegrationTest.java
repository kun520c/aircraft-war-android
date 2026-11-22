package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;

import static org.assertj.core.api.Assertions.assertThat;

class OnlineAuthorizationIntegrationTest extends OnlineAuthorizationSupport {
    @Test
    void hostLogoutClosesWaitingRoomAndNewLoginIsIdle() throws Exception {
        JsonNode tokens = account("s1_logout");
        Client host = connect(tokens, "");
        Client peer = connect(account("s1_peer"), "");
        String room = exchange(host, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))
                .path("roomId").asText();
        exchange(peer, command("JOIN_ROOM", room, 1, "{}")); receive(host);
        assertThat(logout(value(tokens, "accessToken")).statusCode()).isEqualTo(204);
        denied(host, command("READY", room, 2, "{\"ready\":true}"), "UNAUTHENTICATED", 1008);
        assertRoom(receive(peer), "CLOSED", 0);
        Client replacement = connect(login("s1_logout"), "");
        assertRoom(exchange(replacement, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"HARD\"}")), "WAITING", 1);
        assertRoom(exchange(peer, command("CREATE_ROOM", null, 2, "{\"difficulty\":\"EASY\"}")), "WAITING", 1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"logout", "login", "disable"})
    void revokingOfflineGuestImmediatelyFreesReservedSeat(String reason) throws Exception {
        Client host = connect(account("revoke_host"), "");
        var guestLogin = account("revoke_guest");
        Client guest = connect(guestLogin, "");
        String room = exchange(host, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"MEDIUM\"}")).path("roomId").asText();
        exchange(guest, command("JOIN_ROOM", room, 1, "{}")); receive(host);
        guest.socket().sendClose(1000, "offline").get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(receive(host).path("payload").path("members").get(1).path("connected").asBoolean()).isFalse();
        switch (reason) {
            case "logout" -> assertThat(logout(value(guestLogin, "accessToken")).statusCode()).isEqualTo(204);
            case "login" -> connect(login("revoke_guest"), "");
            case "disable" -> sessions.disablePlayer(java.util.UUID.fromString(value(guestLogin, "playerId")));
            default -> throw new AssertionError(reason);
        }
        assertRoom(receive(host), "WAITING", 1);
        Client next = connect(account("revoke_next"), "");
        assertRoom(exchange(next, command("JOIN_ROOM", room, 1, "{}")), "WAITING", 2);
    }

    @Test
    void newLoginRejectsOldCreateWithoutNewWebSocket() throws Exception {
        JsonNode tokens = account("s1_login");
        Client old = connect(tokens, "");
        login("s1_login");
        denied(old, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"), "UNAUTHENTICATED", 1008);
    }

    @Test
    void exactAccessExpiryRejectsRoomCommand() throws Exception {
        JsonNode tokens = account("s1_expiry");
        Client client = connect(tokens, "");
        clock.set(Instant.parse(value(tokens, "expiresAt")));
        denied(client, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"), "UNAUTHENTICATED", 1008);
    }

    @Test
    void inProcessDisableRejectsNextCommand() throws Exception {
        JsonNode tokens = account("s1_disable");
        Client client = connect(tokens, "");
        sessions.disablePlayer(java.util.UUID.fromString(value(tokens, "playerId")));
        denied(client, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"), "UNAUTHENTICATED", 1008);
    }

    @Test
    void replacementAndLateCallbacksStillPreserveResumedRoom() throws Exception {
        JsonNode tokens = account("s1_replace");
        Client old = connect(tokens, "");
        String room = exchange(old, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))
                .path("roomId").asText();
        var oldSession = registry.find(players.getFirst());
        Client current = openSocket(tokens, "");
        assertThat(old.listener().closed.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1008);
        assertRoom(receive(current), "WAITING", 1);
        handler.handleMessage(oldSession, new TextMessage(command("LEAVE_ROOM", room, 2, "{}")));
        handler.afterConnectionClosed(oldSession, CloseStatus.NORMAL);
        handler.handleTransportError(oldSession, new java.io.IOException("late"));
        assertRoom(exchange(current, command("READY", room, 1, "{\"ready\":true}")), "WAITING", 1);
    }
}
