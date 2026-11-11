package edu.hitsz.aircraftwar.server.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.containers.MySQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class AuthMySqlConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer<?> authDatabase() {
        return new MySQLContainer<>("mysql:8.4.7")
                .withDatabaseName("account_auth_test")
                .withUsername("account_auth_test")
                .withPassword(UUID.randomUUID().toString())
                .withCommand("--default-time-zone=+09:00")
                .withReuse(false);
    }

    @Bean
    @Primary
    MutableClock authClock() {
        return new MutableClock();
    }

    public static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current =
                new AtomicReference<>(Instant.parse("2026-11-11T12:34:56.123456Z"));

        public void set(Instant instant) { current.set(instant); }
        public void advance(Duration duration) { current.updateAndGet(value -> value.plus(duration)); }

        @Override
        public ZoneId getZone() { return ZoneOffset.UTC; }

        @Override
        public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }

        @Override
        public Instant instant() { return current.get(); }
    }
}
