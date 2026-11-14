package edu.hitsz.aircraftwar.server.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.containers.MySQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class MySqlTestConfiguration {

    public static final Instant NOW = Instant.parse("2026-11-11T12:34:56.123456789Z");

    @Bean
    @ServiceConnection
    MySQLContainer<?> accountTestDatabase() {
        // 只连接新建容器；不用固定主机端口、已有数据卷、外部数据库地址或容器复用。
        return new MySQLContainer<>("mysql:8.4.7")
                .withDatabaseName("account_a1_test")
                .withUsername("account_a1_test")
                .withPassword(UUID.randomUUID().toString())
                .withCommand("--default-time-zone=+09:00")
                .withReuse(false);
    }

    @Bean
    @Primary
    Clock fixedAccountClock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }
}
