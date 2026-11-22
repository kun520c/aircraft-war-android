package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ACCOUNT_DB_URL=jdbc:mysql://127.0.0.1:1/must_not_be_used",
        "ACCOUNT_DB_USERNAME=unused", "ACCOUNT_DB_PASSWORD=unused",
        "ACCOUNT_DB_MIGRATION_USERNAME=unused", "ACCOUNT_DB_MIGRATION_PASSWORD=unused",
        "auth.registrations-per-ten-minutes=10000", "auth.logins-per-minute=10000",
        "auth.auth-requests-per-minute=10000", "auth.failed-logins-per-ten-minutes=10000",
        "auth.refreshes-per-minute=10000"
})
@Import(AuthMySqlConfiguration.class)
public abstract class AuthHttpTestSupport {

    protected static final String PASSWORD = "TestOnly_password_2026";

    @LocalServerPort
    protected int port;

    @Autowired
    protected ObjectMapper json;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected MySQLContainer<?> database;

    protected final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeEach
    void resetOnlyOwnedContainer() throws Exception {
        try (var connection = jdbc.getDataSource().getConnection()) {
            assertThat(connection.getMetaData().getURL()).startsWith(database.getJdbcUrl());
            assertThat(connection.getCatalog()).isEqualTo("account_auth_test");
        }

        jdbc.update("DELETE FROM auth_session");
        jdbc.update("DELETE FROM player_account");
        clock.advance(Duration.ofDays(8));
    }

    protected HttpResponse<String> post(String path, Map<String, String> fields) throws Exception {
        byte[] bytes = json.writeValueAsBytes(fields);
        return send(path, "POST", HttpRequest.BodyPublishers.ofByteArray(bytes), "Content-Type", "application/json");
    }

    protected HttpResponse<String> send(String path, String method, HttpRequest.BodyPublisher body,
            String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(15)).method(method, body);
        for (int index = 0; index < headers.length; index += 2) {
            builder.header(headers[index], headers[index + 1]);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected JsonNode register(String username) throws Exception {
        HttpResponse<String> response = post("/api/v1/auth/register",
                Map.of("username", username, "password", PASSWORD, "nickname", "同名玩家"));
        assertThat(response.statusCode()).isEqualTo(201);
        return json.readTree(response.body());
    }

    protected JsonNode login(String username) throws Exception {
        HttpResponse<String> response = post("/api/v1/auth/login", Map.of("username", username, "password", PASSWORD));
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    protected HttpResponse<String> me(String access) throws Exception {
        return send("/api/v1/me", "GET", HttpRequest.BodyPublishers.noBody(), "Authorization", "Bearer " + access);
    }

    protected HttpResponse<String> refresh(String token) throws Exception {
        return post("/api/v1/auth/refresh", Map.of("refreshToken", token));
    }

    protected HttpResponse<String> logout(String token) throws Exception {
        return post("/api/v1/auth/logout", Map.of("refreshToken", token));
    }

    protected void error(HttpResponse<String> response, int status, String code) throws Exception {
        assertThat(response.statusCode()).isEqualTo(status);
        JsonNode body = json.readTree(response.body());
        assertThat(body.size()).isEqualTo(2);
        assertThat(body.path("code").asText()).isEqualTo(code);
        assertThat(body.path("message").isTextual()).isTrue();
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
        if (code.equals("UNAUTHENTICATED")) {
            assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        }
    }

    protected String value(JsonNode node, String field) { return node.path(field).asText(); }

    protected long count(String table) {
        // 表名只由测试源码常量提供，不接受 HTTP 输入。
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }
}
