package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpRequest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "spring.datasource.hikari.connection-timeout=1000",
        "spring.datasource.hikari.validation-timeout=500"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class AuthDatabaseUnavailableHttpTest extends AuthHttpTestSupport {

    @Test
    void stoppedOwnedDatabaseFailsClosedInFiltersAndControllersWithoutLeakingSecrets(CapturedOutput output) throws Exception {
        register("offline_pilot");
        JsonNode login = login("offline_pilot");
        String hash = jdbc.queryForObject("SELECT password_hash FROM player_account", String.class);
        String databasePassword = database.getPassword();

        // 本类拥有独立上下文/容器，只停止测试新建的数据库。
        database.stop();

        error(me(value(login, "accessToken")), 503, "AUTH_SERVICE_UNAVAILABLE");
        error(refresh(value(login, "refreshToken")), 503, "AUTH_SERVICE_UNAVAILABLE");
        error(logout(value(login, "refreshToken")), 503, "AUTH_SERVICE_UNAVAILABLE");
        error(post("/api/v1/auth/login", Map.of("username", "offline_pilot", "password", PASSWORD)), 503, "AUTH_SERVICE_UNAVAILABLE");
        error(post("/api/v1/auth/register", Map.of("username", "new_pilot", "password", PASSWORD, "nickname", "新玩家")),
                503, "AUTH_SERVICE_UNAVAILABLE");
        error(send("/api/v1/me", "GET", HttpRequest.BodyPublishers.noBody()), 401, "UNAUTHENTICATED");
        var health = send("/actuator/health", "GET", HttpRequest.BodyPublishers.noBody());
        assertThat(health.statusCode()).isEqualTo(503);
        assertThat(json.readTree(health.body()).size()).isOne();
        assertThat(value(json.readTree(health.body()), "status")).isEqualTo("DOWN");

        for (String secret : java.util.List.of(PASSWORD, value(login, "accessToken"), value(login, "refreshToken"), hash, databasePassword)) {
            assertThat(output.getAll().contains(secret)).isFalse();
        }
    }
}
