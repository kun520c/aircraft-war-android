package edu.hitsz.aircraftwar.server.account;

import edu.hitsz.aircraftwar.server.GameServerApplication;
import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

class AccountMigrationTest extends MySqlIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private AccountRepository accounts;

    @Autowired
    private MySQLContainer<?> database;

    @Test
    void cleanContainerIsMigratedToInnoDbWithTheExpectedKeysAndPrecision() throws Exception {
        assertThat(database.isShouldBeReused()).isFalse();
        assertThat(flyway.info().applied()).hasSize(3);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("3");
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        assertThat(jdbc.queryForList("SHOW TABLES", String.class))
                .containsExactlyInAnyOrder("player_account", "auth_session", "auth_refresh_token",
                        "match_score", "flyway_schema_history");
        assertThat(jdbc.queryForObject("""
                SELECT ENGINE FROM information_schema.TABLES
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'player_account'
                """, String.class)).isEqualTo("InnoDB");
        assertThat(jdbc.queryForList("""
                SELECT DATETIME_PRECISION FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'player_account'
                  AND COLUMN_NAME IN ('created_at', 'last_login_at')
                """, Integer.class)).containsExactly(6, 6);
        assertThat(jdbc.queryForList("""
                SELECT INDEX_NAME FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'player_account' AND NON_UNIQUE = 0
                """, String.class)).containsExactlyInAnyOrder("PRIMARY", "uk_player_username");

        try (var connection = jdbc.getDataSource().getConnection()) {
            var metadata = connection.getMetaData();

            assertThat(metadata.getDatabaseProductName()).isEqualTo("MySQL");
            assertThat(metadata.getDatabaseProductVersion()).isEqualTo("8.4.7");
            System.out.printf("A1 runtime: MySQL=%s, JDBC=%s, Flyway=%s%n",
                    metadata.getDatabaseProductVersion(), metadata.getDriverVersion(),
                    Path.of(Flyway.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getFileName());
        }
    }

    @Test
    void secondApplicationStartupDoesNotRepeatMigrationOrLoseIdentity() {
        PlayerAccount original = accounts.createWithoutCredentials("restart_pilot", "重启玩家");
        List<Map<String, Object>> originalHistory = jdbc.queryForList("SELECT * FROM flyway_schema_history");

        // 新建完整 Spring 容器、连接池及 Repository；显式只传入本次测试容器的地址和凭据。
        try (var restarted = new SpringApplicationBuilder(GameServerApplication.class)
                .web(WebApplicationType.NONE)
                .run("--ACCOUNT_DB_URL=" + database.getJdbcUrl(),
                        "--ACCOUNT_DB_USERNAME=" + database.getUsername(),
                        "--ACCOUNT_DB_PASSWORD=" + database.getPassword(),
                        "--ACCOUNT_DB_MIGRATION_USERNAME=" + database.getUsername(),
                        "--ACCOUNT_DB_MIGRATION_PASSWORD=" + database.getPassword(),
                        "--spring.main.banner-mode=off")) {
            AccountRepository restartedAccounts = restarted.getBean(AccountRepository.class);
            Flyway restartedFlyway = restarted.getBean(Flyway.class);

            assertThat(restartedAccounts.findByUsername("RESTART_PILOT")).contains(original);
            assertThat(restartedFlyway.migrate().migrationsExecuted).isZero();
            assertThat(restartedFlyway.info().applied()).hasSize(3);
        }

        assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history")).isEqualTo(originalHistory);
        assertThat(accounts.findByPlayerId(original.playerId())).contains(original);
    }
}
