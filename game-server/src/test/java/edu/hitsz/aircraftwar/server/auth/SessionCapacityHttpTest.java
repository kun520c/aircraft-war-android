package edu.hitsz.aircraftwar.server.auth;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {"auth.session-capacity=2", "auth.session-ttl=10s"})
class SessionCapacityHttpTest extends AuthHttpTestSupport {
    @Test
    void fullRegistryAllowsReplacementAndReclaimsOnlyExpiredSessions() throws Exception {
        register("capacity_one");
        register("capacity_two");
        register("capacity_three");
        var first = login("capacity_one");
        clock.advance(java.time.Duration.ofSeconds(1));
        var second = login("capacity_two");
        var replacement = login("capacity_two");
        error(me(value(second, "accessToken")), 401, "UNAUTHENTICATED");
        error(post("/api/v1/auth/login", Map.of("username", "capacity_three", "password", PASSWORD)),
                503, "AUTH_SERVICE_UNAVAILABLE");
        assertThat(jdbc.queryForObject("SELECT last_login_at IS NULL FROM player_account WHERE username='capacity_three'",
                Boolean.class)).isTrue();
        assertThat(me(value(first, "accessToken")).statusCode()).isEqualTo(200);
        clock.set(Instant.parse(value(first, "expiresAt")));
        var third = login("capacity_three");
        error(me(value(first, "accessToken")), 401, "UNAUTHENTICATED");
        assertThat(me(value(replacement, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(me(value(third, "accessToken")).statusCode()).isEqualTo(200);
    }
}
