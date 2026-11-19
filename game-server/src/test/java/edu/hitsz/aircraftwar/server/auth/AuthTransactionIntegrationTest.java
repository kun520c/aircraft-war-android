package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import java.sql.DriverManager;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class AuthTransactionIntegrationTest extends AuthHttpTestSupport {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private SqlSessionFactory sqlSessions;

    @Autowired
    private AuthMapper mapper;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder encoder;

    @Test
    void mapperAndTransactionsUseSameDataSourceAndDatabaseHasExpectedConstraints() throws Exception {
        assertThat(((DataSourceTransactionManager) transactionManager).getDataSource()).isSameAs(jdbc.getDataSource());
        assertThat(sqlSessions.getConfiguration().getEnvironment().getDataSource()).isSameAs(jdbc.getDataSource());
        assertThat(sqlSessions.getConfiguration().getMappedStatement(AuthMapper.class.getName() + ".recordLoginIfActive").getResource())
                .contains("mapper/auth/AuthMapper.xml");
        assertThat(mapper.credentialsByUsername("' OR 1=1 --")).isNull();
        assertThat(jdbc.queryForList("""
                SELECT ENGINE FROM information_schema.TABLES
                WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('auth_session', 'auth_refresh_token')
                """, String.class)).containsOnly("InnoDB").hasSize(2);
        assertThat(jdbc.queryForList("""
                SELECT DATETIME_PRECISION FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('auth_session', 'auth_refresh_token')
                  AND DATA_TYPE='datetime'
                """, Integer.class)).hasSize(6).containsOnly(6);
        assertThat(jdbc.queryForList("""
                SELECT INDEX_NAME FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='auth_session' AND NON_UNIQUE=0
                """, String.class)).containsExactlyInAnyOrder("PRIMARY", "uk_session_player", "uk_session_access_hash");

        register("constraint_pilot");
        login("constraint_pilot");
        assertThat(count("auth_session")).isZero();
        assertThat(count("auth_refresh_token")).isZero();
    }

    @Test
    void loginWriteFailurePreservesOldSessionAndLastLogin(CapturedOutput output) throws Exception {
        register("rollback_login");
        JsonNode original = login("rollback_login");
        long originalVersion = jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class);
        Object originalLogin = jdbc.queryForObject("SELECT last_login_at FROM player_account", java.time.LocalDateTime.class);
        clock.advance(Duration.ofSeconds(1));
        injectFailure("BEFORE UPDATE ON player_account");

        try {
            HttpResponse<String> rejected = post("/api/v1/auth/login", Map.of("username", "rollback_login", "password", PASSWORD));
            error(rejected, 503, "AUTH_SERVICE_UNAVAILABLE");
        } finally {
            removeFailure();
        }

        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(originalVersion);
        assertThat(jdbc.queryForObject("SELECT last_login_at FROM player_account", java.time.LocalDateTime.class)).isEqualTo(originalLogin);
        assertThat(count("auth_session")).isZero();
        assertThat(count("auth_refresh_token")).isZero();
        assertThat(me(value(original, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(output.getAll().contains(PASSWORD)).isFalse();
        assertThat(output.getAll().contains(value(original, "accessToken"))).isFalse();
    }

    @Test
    void registerFailureNeverLeavesPartiallyCreatedAccount() throws Exception {
        injectFailure("AFTER INSERT ON player_account");

        try {
            error(post("/api/v1/auth/register", Map.of("username", "rollback_register", "password", PASSWORD,
                    "nickname", "玩家")), 503, "AUTH_SERVICE_UNAVAILABLE");
        } finally {
            removeFailure();
        }

        assertThat(count("player_account")).isZero();
        assertThat(register("rollback_register").path("playerId").isTextual()).isTrue();
    }

    @Test
    void verifiedPasswordSnapshotIsRejectedAfterAccountDisable() throws Exception {
        register("recheck_pilot");
        CredentialUser verified = mapper.credentialsByUsername("recheck_pilot");
        jdbc.update("UPDATE player_account SET status='DISABLED'");

        try {
            assertThatThrownBy(() -> sessions.login(verified)).isInstanceOf(
                    org.springframework.security.authentication.BadCredentialsException.class);
            assertThat(count("auth_session")).isZero();
        } finally {
            verified.eraseCredentials();
        }
    }

    @Test
    void changedPasswordHashCannotReuseAnEarlierVerifiedSnapshot() throws Exception {
        register("changed_password");
        CredentialUser verified = mapper.credentialsByUsername("changed_password");
        String replacementHash = encoder.encode("Replacement_test_password");
        jdbc.update("UPDATE player_account SET password_hash=?", replacementHash);

        try {
            assertThatThrownBy(() -> sessions.login(verified)).isInstanceOf(
                    org.springframework.security.authentication.BadCredentialsException.class);
            assertThat(count("auth_session")).isZero();
        } finally {
            verified.eraseCredentials();
        }
    }

    @Test
    void concurrentRegistrationHasOneWinnerAndNeverCreatesMultipleIdentities() throws Exception {
        CyclicBarrier start = new CyclicBarrier(4);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();

        try (var workers = Executors.newFixedThreadPool(4)) {
            for (int index = 0; index < 4; index++) {
                String username = index % 2 == 0 ? "Race_register" : "race_register";
                futures.add(workers.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return post("/api/v1/auth/register", Map.of("username", username, "password", PASSWORD, "nickname", "并发玩家"));
                }));
            }

            List<Integer> statuses = new ArrayList<>();
            for (Future<HttpResponse<String>> future : futures) {
                statuses.add(future.get(20, TimeUnit.SECONDS).statusCode());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409);
            assertThat(count("player_account")).isOne();
        }
    }

    @Test
    void concurrentPasswordLoginsLeaveExactlyOneUsableSession() throws Exception {
        register("race_login");
        CyclicBarrier start = new CyclicBarrier(2);
        List<Future<JsonNode>> futures = new ArrayList<>();

        try (var workers = Executors.newFixedThreadPool(2)) {
            for (int index = 0; index < 2; index++) {
                futures.add(workers.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return login("race_login");
                }));
            }

            List<Integer> statuses = new ArrayList<>();
            for (Future<JsonNode> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
            // 两个 Future 必须都完成后再观察，避免观察发生在第二个登录提交之前。
            for (Future<JsonNode> future : futures) {
                statuses.add(me(value(future.get(), "accessToken")).statusCode());
            }
            assertThat(statuses).containsExactlyInAnyOrder(200, 401);
            assertThat(count("auth_session")).isZero();
            assertThat(count("auth_refresh_token")).isZero();
        }
    }

    private void injectFailure(String event) throws Exception {
        // 仅测试容器的 root 创建故障触发器；不降低 MySQL binary log 安全配置或提升应用权限。
        executeTestDdl("CREATE TRIGGER auth_test_failure " + event
                + " FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='测试事务故障'");
    }

    private void removeFailure() throws Exception {
        executeTestDdl("DROP TRIGGER auth_test_failure");
    }

    private void executeTestDdl(String sql) throws Exception {
        try (var connection = DriverManager.getConnection(database.getJdbcUrl(), "root", database.getPassword());
                var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
