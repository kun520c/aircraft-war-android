package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.GameServerApplication;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRestartHttpTest extends AuthHttpTestSupport {

    @Test
    void recreatedFullSpringContextRetainsAccountAndVerifiesExistingTokensOverHttp() throws Exception {
        JsonNode registered = register("restart_auth");
        JsonNode tokens = login("restart_auth");
        List<Map<String, Object>> history = jdbc.queryForList("SELECT * FROM flyway_schema_history");
        Clock restartTime = Clock.fixed(clock.instant(), ZoneOffset.UTC);

        try (var restarted = new SpringApplicationBuilder(GameServerApplication.class)
                .initializers(context -> {
                    RootBeanDefinition time = new RootBeanDefinition(Clock.class, () -> restartTime);
                    time.setPrimary(true);
                    ((BeanDefinitionRegistry) context.getBeanFactory()).registerBeanDefinition("restartTestClock", time);
                })
                .run("--ACCOUNT_DB_URL=" + database.getJdbcUrl(),
                        "--ACCOUNT_DB_USERNAME=" + database.getUsername(),
                        "--ACCOUNT_DB_PASSWORD=" + database.getPassword(),
                        "--ACCOUNT_DB_MIGRATION_USERNAME=" + database.getUsername(),
                        "--ACCOUNT_DB_MIGRATION_PASSWORD=" + database.getPassword(),
                        "--server.port=0", "--server.address=127.0.0.1", "--spring.main.banner-mode=off")) {
            int restartedPort = ((ServletWebServerApplicationContext) restarted).getWebServer().getPort();
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + restartedPort + "/api/v1/me"))
                    .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + value(tokens, "accessToken")).GET().build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(json.readTree(response.body())).isEqualTo(registered);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history")).isEqualTo(history);

            byte[] loginBody = json.writeValueAsBytes(Map.of("username", "restart_auth", "password", PASSWORD));
            HttpRequest login = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + restartedPort + "/api/v1/auth/login"))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(loginBody)).build();
            HttpResponse<String> signedIn = http.send(login, HttpResponse.BodyHandlers.ofString());
            assertThat(signedIn.statusCode()).isEqualTo(200);
            assertThat(value(json.readTree(signedIn.body()), "playerId")).isEqualTo(value(registered, "playerId"));
        }

        error(me(value(tokens, "accessToken")), 401, "UNAUTHENTICATED");
        assertThat(count("player_account")).isOne();
    }
}
