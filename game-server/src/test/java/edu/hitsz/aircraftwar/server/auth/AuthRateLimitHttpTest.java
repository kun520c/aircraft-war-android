package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "auth.registrations-per-ten-minutes=5", "auth.logins-per-minute=30",
        "auth.auth-requests-per-minute=60", "auth.failed-logins-per-ten-minutes=10",
        "auth.refreshes-per-minute=6"
})
class AuthRateLimitHttpTest extends AuthHttpTestSupport {

    @Test
    void registrationIpLimitCannotBeBypassedWithForwardedHeadersAndExpiresAtBoundary() throws Exception {
        for (int index = 0; index < 5; index++) {
            register("quota_pilot_" + index);
        }
        byte[] body = json.writeValueAsBytes(Map.of("username", "quota_extra", "password", PASSWORD, "nickname", "玩家"));
        HttpResponse<String> limited = send("/api/v1/auth/register", "POST", HttpRequest.BodyPublishers.ofByteArray(body),
                "Content-Type", "application/json", "X-Forwarded-For", "198.51.100.1", "Forwarded", "for=198.51.100.2");

        error(limited, 429, "RATE_LIMITED");
        assertThat(limited.headers().firstValue("Retry-After")).contains("600");
        clock.advance(Duration.ofMinutes(10));
        assertThat(register("quota_extra").path("playerId").isTextual()).isTrue();
    }

    @Test
    void unknownUsernameHasSameFailureCooldownAndExpiresAfterSixtySeconds() throws Exception {
        for (int index = 0; index < 10; index++) {
            error(post("/api/v1/auth/login", Map.of("username", "unknown_pilot", "password", PASSWORD)), 401, "INVALID_CREDENTIALS");
        }

        HttpResponse<String> limited = post("/api/v1/auth/login", Map.of("username", "UNKNOWN_PILOT", "password", PASSWORD));
        error(limited, 429, "RATE_LIMITED");
        assertThat(limited.headers().firstValue("Retry-After")).contains("60");
        clock.advance(Duration.ofSeconds(60));
        error(post("/api/v1/auth/login", Map.of("username", "unknown_pilot", "password", PASSWORD)), 401, "INVALID_CREDENTIALS");
    }

    @Test
    void loginIpQuotaAppliesAcrossDistinctUsernames() throws Exception {
        for (int index = 0; index < 30; index++) {
            error(post("/api/v1/auth/login", Map.of("username", "unknown_" + index, "password", PASSWORD)), 401, "INVALID_CREDENTIALS");
        }

        error(post("/api/v1/auth/login", Map.of("username", "different_pilot", "password", PASSWORD)), 429, "RATE_LIMITED");
        clock.advance(Duration.ofMinutes(1));
        error(post("/api/v1/auth/login", Map.of("username", "different_pilot", "password", PASSWORD)), 401, "INVALID_CREDENTIALS");
    }

    @Test
    void sessionRefreshQuotaDoesNotConsumeCurrentTokenAndReplayStillRevokes() throws Exception {
        register("refresh_quota");
        JsonNode tokens = login("refresh_quota");
        String oldest = value(tokens, "refreshToken");
        for (int index = 0; index < 6; index++) {
            HttpResponse<String> response = refresh(value(tokens, "refreshToken"));
            assertThat(response.statusCode()).isEqualTo(200);
            tokens = json.readTree(response.body());
        }

        error(refresh(value(tokens, "refreshToken")), 429, "RATE_LIMITED");
        assertThat(me(value(tokens, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(count("auth_refresh_token")).isEqualTo(7);
        clock.advance(Duration.ofSeconds(60));
        HttpResponse<String> renewed = refresh(value(tokens, "refreshToken"));
        assertThat(renewed.statusCode()).isEqualTo(200);
        error(refresh(oldest), 401, "INVALID_REFRESH_TOKEN");
        error(me(value(json.readTree(renewed.body()), "accessToken")), 401, "UNAUTHENTICATED");
    }
}
