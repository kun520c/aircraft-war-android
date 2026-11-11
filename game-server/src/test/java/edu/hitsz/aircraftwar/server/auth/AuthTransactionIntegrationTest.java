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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import java.sql.SQLException;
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
    private AuthTransactions transactions;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder encoder;

    @Test
    void mapperAndTransactionsUseSameDataSourceAndDatabaseHasExpectedConstraints() throws Exception {
        assertThat(((DataSourceTransactionManager) transactionManager).getDataSource()).isSameAs(jdbc.getDataSource());
        assertThat(sqlSessions.getConfiguration().getEnvironment().getDataSource()).isSameAs(jdbc.getDataSource());
        assertThat(sqlSessions.getConfiguration().getMappedStatement(AuthMapper.class.getName() + ".lockPlayer").getResource())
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
        assertThatThrownBy(() -> jdbc.update("DELETE FROM player_account"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertCheckViolation("UPDATE auth_session SET access_expires_at=created_at", "ck_session_dates");
        assertCheckViolation("UPDATE auth_refresh_token SET used_at=issued_at-INTERVAL 1 MICROSECOND", "ck_refresh_used");
        assertThatThrownBy(() -> jdbc.update("UPDATE auth_refresh_token SET session_id=UUID()"))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("DELETE FROM auth_session");
        assertThat(count("auth_refresh_token")).isZero();
        assertThat(count("player_account")).isOne();
    }

    @Test
    void loginTransactionFailureRestoresOldSessionVersionAndLastLogin(CapturedOutput output) throws Exception {
        register("rollback_login");
        JsonNode original = login("rollback_login");
        long originalVersion = jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class);
        Object originalLogin = jdbc.queryForObject("SELECT last_login_at FROM player_account", java.time.LocalDateTime.class);
        clock.advance(Duration.ofSeconds(1));
        injectFailure("BEFORE INSERT ON auth_refresh_token");

        try {
            HttpResponse<String> rejected = post("/api/v1/auth/login", Map.of("username", "rollback_login", "password", PASSWORD));
            error(rejected, 503, "AUTH_SERVICE_UNAVAILABLE");
        } finally {
            removeFailure();
        }

        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(originalVersion);
        assertThat(jdbc.queryForObject("SELECT last_login_at FROM player_account", java.time.LocalDateTime.class)).isEqualTo(originalLogin);
        assertThat(count("auth_session")).isOne();
        assertThat(count("auth_refresh_token")).isOne();
        assertThat(me(value(original, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(refresh(value(original, "refreshToken")).statusCode()).isEqualTo(200);
        assertThat(output.getAll().contains(PASSWORD)).isFalse();
        assertThat(output.getAll().contains(value(original, "refreshToken"))).isFalse();
    }

    @ParameterizedTest(name = "轮换故障点：{0}")
    @ValueSource(strings = {"BEFORE INSERT ON auth_refresh_token", "BEFORE UPDATE ON auth_session"})
    void refreshFailureRollsBackConsumptionNewRefreshAndAccess(String failurePoint) throws Exception {
        register("rollback_refresh");
        JsonNode original = login("rollback_refresh");
        injectFailure(failurePoint);

        try {
            error(refresh(value(original, "refreshToken")), 503, "AUTH_SERVICE_UNAVAILABLE");
        } finally {
            removeFailure();
        }

        assertThat(count("auth_refresh_token")).isOne();
        assertThat(jdbc.queryForObject("SELECT used_at IS NULL FROM auth_refresh_token", Boolean.class)).isTrue();
        assertThat(me(value(original, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(refresh(value(original, "refreshToken")).statusCode()).isEqualTo(200);
    }

    @Test
    void failedReplayRevocationIsReportedUnavailableAndRetryCanCommitIt() throws Exception {
        register("rollback_replay");
        JsonNode original = login("rollback_replay");
        JsonNode renewed = json.readTree(refresh(value(original, "refreshToken")).body());
        injectFailure("BEFORE UPDATE ON player_account");

        try {
            error(refresh(value(original, "refreshToken")), 503, "AUTH_SERVICE_UNAVAILABLE");
        } finally {
            removeFailure();
        }

        assertThat(jdbc.queryForObject("SELECT revoked_at IS NULL FROM auth_session", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isOne();
        assertThat(me(value(renewed, "accessToken")).statusCode()).isEqualTo(200);
        error(refresh(value(original, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
        error(me(value(renewed, "accessToken")), 401, "UNAUTHENTICATED");
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(2);
    }

    @Test
    void logoutFailureRollsBackRevocationAndVersionTogether() throws Exception {
        register("rollback_logout");
        JsonNode original = login("rollback_logout");
        injectFailure("BEFORE UPDATE ON player_account");

        try {
            error(logout(value(original, "refreshToken")), 503, "AUTH_SERVICE_UNAVAILABLE");
        } finally {
            removeFailure();
        }

        assertThat(jdbc.queryForObject("SELECT revoked_at IS NULL FROM auth_session", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isOne();
        assertThat(me(value(original, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(logout(value(original, "refreshToken")).statusCode()).isEqualTo(204);
        error(me(value(original, "accessToken")), 401, "UNAUTHENTICATED");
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
    void passwordVerificationSnapshotIsRecheckedInsideLockedTransaction() throws Exception {
        register("recheck_pilot");
        CredentialUser verified = mapper.credentialsByUsername("recheck_pilot");
        jdbc.update("UPDATE player_account SET status='DISABLED'");

        try {
            assertThatThrownBy(() -> transactions.login(verified)).isInstanceOfSatisfying(AuthFailure.class,
                    failure -> assertThat(failure.code()).isEqualTo(AuthFailure.Code.INVALID_CREDENTIALS));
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
            assertThatThrownBy(() -> transactions.login(verified)).isInstanceOfSatisfying(AuthFailure.class,
                    failure -> assertThat(failure.code()).isEqualTo(AuthFailure.Code.INVALID_CREDENTIALS));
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
            assertThat(count("auth_session")).isOne();
            assertThat(count("auth_refresh_token")).isOne();
            assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(2);
        }
    }

    @Test
    void concurrentLogoutAndRefreshCannotLeaveAnActiveCredential() throws Exception {
        register("race_logout");
        JsonNode login = login("race_logout");
        CyclicBarrier start = new CyclicBarrier(2);

        try (var workers = Executors.newFixedThreadPool(2)) {
            Future<HttpResponse<String>> logout = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return logout(value(login, "refreshToken"));
            });
            Future<HttpResponse<String>> refresh = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return refresh(value(login, "refreshToken"));
            });
            assertThat(logout.get(20, TimeUnit.SECONDS).statusCode()).isEqualTo(204);
            HttpResponse<String> refreshed = refresh.get(20, TimeUnit.SECONDS);
            assertThat(refreshed.statusCode()).isIn(200, 401);
            if (refreshed.statusCode() == 200) {
                error(me(value(json.readTree(refreshed.body()), "accessToken")), 401, "UNAUTHENTICATED");
            }

            error(me(value(login, "accessToken")), 401, "UNAUTHENTICATED");
            error(refresh(value(login, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
            assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(2);
        }
    }

    @Test
    void concurrentNewLoginAndOldRefreshNeverRevokeTheNewSession() throws Exception {
        register("race_replace");
        JsonNode old = login("race_replace");
        CyclicBarrier start = new CyclicBarrier(2);

        try (var workers = Executors.newFixedThreadPool(2)) {
            Future<JsonNode> login = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return login("race_replace");
            });
            Future<HttpResponse<String>> refresh = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return refresh(value(old, "refreshToken"));
            });
            JsonNode current = login.get(20, TimeUnit.SECONDS);
            HttpResponse<String> refreshed = refresh.get(20, TimeUnit.SECONDS);
            assertThat(refreshed.statusCode()).isIn(200, 401);
            if (refreshed.statusCode() == 200) {
                error(me(value(json.readTree(refreshed.body()), "accessToken")), 401, "UNAUTHENTICATED");
            }

            assertThat(me(value(current, "accessToken")).statusCode()).isEqualTo(200);
            assertThat(count("auth_session")).isOne();
            assertThat(count("auth_refresh_token")).isOne();
        }
    }

    private void assertCheckViolation(String statement, String constraint) {
        assertThatThrownBy(() -> jdbc.update(statement)).isInstanceOfSatisfying(DataAccessException.class, failure -> {
            SQLException cause = (SQLException) failure.getMostSpecificCause();
            assertThat(cause.getErrorCode()).isEqualTo(3819);
            assertThat(cause.getSQLState()).isEqualTo("HY000");
            assertThat(cause.getMessage()).contains(constraint);
        });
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
