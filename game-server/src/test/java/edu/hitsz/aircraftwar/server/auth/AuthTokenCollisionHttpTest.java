package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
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
    void tokenCollisionPreservesBothExistingSessions() throws Exception {
        register("collision_one");
        register("collision_two");
        JsonNode first = login("collision_one");
        JsonNode second = login("collision_two");
        collision.token = value(first, "accessToken");

        try {
            error(post("/api/v1/auth/login", Map.of("username", "collision_two", "password", PASSWORD)),
                    503, "AUTH_SERVICE_UNAVAILABLE");
        } finally {
            collision.token = null;
        }

        assertThat(me(value(first, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(me(value(second, "accessToken")).statusCode()).isEqualTo(200);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class CollisionConfiguration {
        @Bean
        @Primary
        CollisionCodec collisionCodec() { return new CollisionCodec(); }
    }

    static class CollisionCodec extends TokenCodec {
        private volatile String token;

        @Override public String generate() {
            return token == null ? super.generate() : token;
        }
    }
}
