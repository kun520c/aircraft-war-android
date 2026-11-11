package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import static org.assertj.core.api.Assertions.assertThat;

@Import(AuthTokenCollisionHttpTest.CollisionConfiguration.class)
class AuthTokenCollisionHttpTest extends AuthHttpTestSupport {

    @Autowired
    private CollisionCodec collision;

    @Test
    void threeAccessCollisionsFailSafelyAndPreserveBothExistingSessions() throws Exception {
        register("collision_one");
        register("collision_two");
        JsonNode first = login("collision_one");
        JsonNode second = login("collision_two");
        collision.force("aw_at_", value(first, "accessToken"));

        try {
            error(post("/api/v1/auth/login", Map.of("username", "collision_two", "password", PASSWORD)),
                    503, "AUTH_SERVICE_UNAVAILABLE");
            assertThat(collision.attempts.get()).isEqualTo(3);
        } finally {
            collision.clear();
        }

        assertThat(me(value(first, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(me(value(second, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(count("auth_session")).isEqualTo(2);
        assertThat(count("auth_refresh_token")).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT auth_version FROM player_account", Long.class)).containsOnly(1L);
    }

    @Test
    void threeRefreshCollisionsRollBackUsedAtAndOriginalTokenRemainsUsable() throws Exception {
        register("collision_refresh");
        JsonNode original = login("collision_refresh");
        collision.force("aw_rt_", value(original, "refreshToken"));

        try {
            error(refresh(value(original, "refreshToken")), 503, "AUTH_SERVICE_UNAVAILABLE");
            assertThat(collision.attempts.get()).isEqualTo(3);
        } finally {
            collision.clear();
        }

        assertThat(count("auth_refresh_token")).isOne();
        assertThat(jdbc.queryForObject("SELECT used_at IS NULL FROM auth_refresh_token", Boolean.class)).isTrue();
        assertThat(me(value(original, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(refresh(value(original, "refreshToken")).statusCode()).isEqualTo(200);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class CollisionConfiguration {
        @Bean
        @Primary
        CollisionCodec collisionCodec() { return new CollisionCodec(); }
    }

    /** 只控制随机源输出以制造真实唯一键冲突；Mapper、数据库和事务仍为真实实现。 */
    static class CollisionCodec extends TokenCodec {
        private volatile String prefix;
        private volatile String token;
        private final AtomicInteger attempts = new AtomicInteger();

        void force(String prefix, String token) {
            this.token = token;
            this.prefix = prefix;
            attempts.set(0);
        }

        void clear() {
            prefix = null;
            token = null;
        }

        @Override
        public String generate(String requestedPrefix) {
            if (requestedPrefix.equals(prefix)) {
                attempts.incrementAndGet();
                return token;
            }
            return super.generate(requestedPrefix);
        }
    }
}
