package edu.hitsz.aircraftwar.server.guest;

import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import edu.hitsz.aircraftwar.server.support.BattlePeer;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.WebSocketHandshakeException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class GuestHttpTest extends MySqlIntegrationTest {
    @Test void sameNameDoesNotConferOwnershipAndSecretsNeverAppearInPublicData() throws Exception {
        var a = createGuest("同名");
        var b = createGuest("同名");
        String id = a.required("playerId").asText();
        String token = a.required("guestToken").asText();
        assertThat(a.fieldNames()).toIterable().containsExactlyInAnyOrder("playerId", "nickname", "guestToken");
        assertThat(b.required("playerId").asText()).isNotEqualTo(id);
        assertThat(b.required("guestToken").asText()).isNotEqualTo(token);
        var me = json.readTree(me(token).body());
        assertThat(me.fieldNames()).toIterable().containsExactlyInAnyOrder("playerId", "nickname");
        assertThat(me.required("playerId").asText()).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT credential_hash=SHA2(?,256) FROM guest_player WHERE player_id=?",
                Boolean.class, token, id)).isTrue();
        for (String fake : new String[]{id, "SameName", "x".repeat(43)}) error(me(fake), 401, "UNAUTHENTICATED");
        assertThatThrownBy(() -> new BattlePeer(http, json, port, id)).hasCauseInstanceOf(WebSocketHandshakeException.class)
                .cause().isInstanceOfSatisfying(WebSocketHandshakeException.class,
                        failure -> assertThat(failure.getResponse().statusCode()).isEqualTo(401));
        error(post("/api/v2/guests", Map.of("nickname","🚀")), 400, "INVALID_REQUEST");
        error(post("/api/v2/guests", Map.of("nickname","甲","playerId",id)), 400, "INVALID_REQUEST");
        // MVC 在读取 DTO 前拒绝超限和没有长度的请求。
        byte[] oversized = (" ".repeat(512) + "{}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        error(send("/api/v2/guests", "POST", BodyPublishers.ofByteArray(oversized),
                "Content-Type", "application/json"), 413, "REQUEST_TOO_LARGE");
        error(send("/api/v2/guests", "POST", BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(oversized)),
                "Content-Type", "application/json"), 411, "LENGTH_REQUIRED");
        assertThat(send("/api/v1/auth/login","POST", BodyPublishers.noBody()).statusCode()).isEqualTo(404);
    }
}
