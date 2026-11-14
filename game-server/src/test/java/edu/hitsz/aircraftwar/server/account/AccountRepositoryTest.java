package edu.hitsz.aircraftwar.server.account;

import com.zaxxer.hikari.HikariDataSource;
import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import edu.hitsz.aircraftwar.server.support.MySqlTestConfiguration;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.AutoMappingBehavior;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountRepositoryTest extends MySqlIntegrationTest {

    @Autowired
    private AccountRepository accounts;

    @Autowired
    private AccountMapper mapper;

    @Autowired
    private SqlSessionFactory sqlSessionFactory;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private MySQLContainer<?> database;

    @BeforeEach
    void clearOnlyTheContainerDatabase() throws Exception {
        // 清理前核对实际连接，不能仅凭数据库名判断它是否属于本次临时容器。
        try (var connection = jdbc.getDataSource().getConnection()) {
            assertThat(connection.getMetaData().getURL()).startsWith(database.getJdbcUrl());
            assertThat(connection.getCatalog()).isEqualTo("account_a1_test");
        }

        jdbc.update("DELETE FROM player_account");
    }

    @Test
    void insertsAndFindsAnUncredentialedStableIdentity() {
        PlayerAccount inserted = accounts.createWithoutCredentials("Pilot_01", "  飞行员_A01  ");

        assertThat(inserted.username()).isEqualTo("pilot_01");
        assertThat(inserted.nickname()).isEqualTo("飞行员_A01");
        assertThat(inserted.status()).isEqualTo(PlayerAccount.Status.DISABLED);
        assertThat(inserted.authVersion()).isZero();
        assertThat(inserted.lastLoginAt()).isNull();
        assertThat(accounts.findByUsername("PILOT_01")).contains(inserted);
        assertThat(accounts.findByPlayerId(inserted.playerId())).contains(inserted);
        assertThat(accounts.findByUsername("missing_player")).isEmpty();
        assertThat(accounts.findByPlayerId(UUID.randomUUID())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT password_hash FROM player_account", String.class)).isNull();
    }

    @Test
    void normalizedDuplicateCannotReplaceTheOriginalIdentity() {
        PlayerAccount original = accounts.createWithoutCredentials("Pilot_01", "原玩家");

        assertThatThrownBy(() -> accounts.createWithoutCredentials("PILOT_01", "另一个玩家"))
                .isInstanceOf(DuplicateKeyException.class);

        assertThat(countAccounts()).isEqualTo(1);
        assertThat(accounts.findByUsername("pilot_01")).contains(original);
    }

    @Test
    void differentUsernamesMayShareTheSameNickname() {
        PlayerAccount first = accounts.createWithoutCredentials("pilot_one", "同名玩家");
        PlayerAccount second = accounts.createWithoutCredentials("pilot_two", "同名玩家");

        assertThat(second.playerId()).isNotEqualTo(first.playerId());
        assertThat(accounts.findByPlayerId(first.playerId())).contains(first);
        assertThat(accounts.findByPlayerId(second.playerId())).contains(second);
        assertThat(countAccounts()).isEqualTo(2);
    }

    @Test
    void concurrentNormalizedUsernameInsertsHaveExactlyOneWinner() throws Exception {
        int contenders = 8;
        CyclicBarrier start = new CyclicBarrier(contenders);
        List<Future<Optional<PlayerAccount>>> results = new ArrayList<>();

        // 屏障位于调用 Spring 事务代理之前；每个线程使用自己的连接和事务竞争唯一键。
        try (var workers = Executors.newFixedThreadPool(contenders)) {
            for (int index = 0; index < contenders; index++) {
                String username = index % 2 == 0 ? "Race_Pilot" : "race_pilot";
                Future<Optional<PlayerAccount>> result = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);

                    try {
                        return Optional.of(accounts.createWithoutCredentials(username, "并发玩家"));
                    } catch (DuplicateKeyException expected) {
                        return Optional.empty();
                    }
                });
                results.add(result);
            }

            List<PlayerAccount> winners = new ArrayList<>();
            int conflicts = 0;

            for (Future<Optional<PlayerAccount>> result : results) {
                Optional<PlayerAccount> account = result.get(20, TimeUnit.SECONDS);

                if (account.isPresent()) {
                    winners.add(account.orElseThrow());
                } else {
                    conflicts++;
                }
            }

            assertThat(winners).hasSize(1);
            assertThat(conflicts).isEqualTo(contenders - 1);
            assertThat(countAccounts()).isEqualTo(1);
            assertThat(accounts.findByUsername("RACE_PILOT")).contains(winners.getFirst());
        }
    }

    @Test
    void failureAfterInsertRollsBackTheWholeCallerTransaction() {
        TransactionTemplate transaction = new TransactionTemplate(transactions);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            accounts.createWithoutCredentials("rollback_pilot", "回滚玩家");
            assertThat(accounts.findByUsername("rollback_pilot")).isPresent();

            throw new IllegalStateException("模拟后续业务步骤失败");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(accounts.findByUsername("rollback_pilot")).isEmpty();
        assertThat(countAccounts()).isZero();
    }

    @Test
    void duplicateFailureRollsBackEarlierInsertButKeepsCommittedAccount() {
        PlayerAccount committed = accounts.createWithoutCredentials("taken_pilot", "已提交玩家");
        TransactionTemplate transaction = new TransactionTemplate(transactions);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            accounts.createWithoutCredentials("new_pilot", "应回滚玩家");
            accounts.createWithoutCredentials("TAKEN_PILOT", "冲突玩家");
        })).isInstanceOf(DuplicateKeyException.class);

        assertThat(accounts.findByUsername("new_pilot")).isEmpty();
        assertThat(accounts.findByPlayerId(committed.playerId())).contains(committed);
        assertThat(countAccounts()).isEqualTo(1);
    }

    @Test
    void recreatedRepositoryAndConnectionPoolKeepTheOriginalPlayerId() throws Exception {
        PlayerAccount original = accounts.createWithoutCredentials("persistent_pilot", "持久玩家");

        // 新连接池与 Repository 没有原对象的内存状态，也不共享原连接。
        try (HikariDataSource reconnected = new HikariDataSource()) {
            reconnected.setJdbcUrl(database.getJdbcUrl());
            reconnected.setUsername(database.getUsername());
            reconnected.setPassword(database.getPassword());
            reconnected.setMaximumPoolSize(1);
            reconnected.setConnectionInitSql("SET time_zone = '+00:00'");

            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(reconnected);
            factory.setMapperLocations(new ClassPathResource("mapper/account/AccountMapper.xml"));

            SqlSessionTemplate newSession = new SqlSessionTemplate(factory.getObject());
            AccountMapper recreatedMapper = newSession.getMapper(AccountMapper.class);
            AccountRepository recreated = new AccountRepository(recreatedMapper, Clock.systemUTC());

            assertThat(recreated.findByUsername("PERSISTENT_PILOT")).contains(original);
            assertThat(recreated.findByPlayerId(original.playerId())).contains(original);
        }
    }

    @Test
    void storesUtcWithMicrosecondsDespiteNonUtcJvmAndServerDefaults() {
        PlayerAccount account = accounts.createWithoutCredentials("clock_pilot", "时间玩家");
        Instant expected = MySqlTestConfiguration.NOW.truncatedTo(ChronoUnit.MICROS);

        assertThat(ZoneId.systemDefault()).isEqualTo(ZoneId.of("Asia/Shanghai"));
        assertThat(jdbc.queryForObject("SELECT @@global.time_zone", String.class)).isEqualTo("+09:00");
        assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+00:00");
        assertThat(account.createdAt()).isEqualTo(expected);
        assertThat(accounts.findByPlayerId(account.playerId()).orElseThrow().createdAt()).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT CAST(created_at AS CHAR) FROM player_account", String.class))
                .isEqualTo("2026-11-11 12:34:56.123456");

        LocalDateTime loginTime = LocalDateTime.ofInstant(expected.plusNanos(1000), ZoneOffset.UTC);
        jdbc.update("UPDATE player_account SET last_login_at = ? WHERE player_id = ?",
                loginTime, account.playerId().toString());

        assertThat(accounts.findByPlayerId(account.playerId()).orElseThrow().lastLoginAt())
                .isEqualTo(expected.plusNanos(1000));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-11-11T23:59:59.999999999Z", "2026-11-12T00:00:00Z",
            "2026-11-12T00:00:00.000001999Z"})
    void truncatesRatherThanRoundsAcrossSecondAndDayBoundaries(String timestamp) {
        Instant now = Instant.parse(timestamp);
        AccountRepository fixedTimeRepository = new AccountRepository(mapper, Clock.fixed(now, ZoneOffset.UTC));

        PlayerAccount account = fixedTimeRepository.createWithoutCredentials("boundary_pilot", "精度玩家");

        assertThat(accounts.findByPlayerId(account.playerId()).orElseThrow().createdAt())
                .isEqualTo(now.truncatedTo(ChronoUnit.MICROS));
    }

    @Test
    void databaseConstraintsAlsoRejectWritesThatBypassJavaValidation() {
        PlayerAccount account = accounts.createWithoutCredentials("constraint_pilot", "约束玩家");

        for (String invalid : List.of("Pilot", "abc", "_pilot", "pilot ", "pilot\n")) {
            rejectsCheckConstraint(() -> jdbc.update("UPDATE player_account SET username = ?", invalid),
                    "ck_player_username");
        }

        // 无凭据的未知状态同时违反两个约束，MySQL 不承诺先报告哪一个。
        rejectsCheckConstraint(() -> jdbc.update("UPDATE player_account SET status = 'UNKNOWN'"),
                "ck_player_status", "ck_player_credentials");
        rejectsCheckConstraint(() -> jdbc.update("UPDATE player_account SET status = 'ACTIVE'"),
                "ck_player_credentials");
        rejectsCheckConstraint(() -> jdbc.update("UPDATE player_account SET nickname = ''"),
                "ck_player_nickname_length");
        assertThatThrownBy(() -> jdbc.update("UPDATE player_account SET nickname = ?", "汉".repeat(21)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE player_account SET auth_version = -1"))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(accounts.findByPlayerId(account.playerId())).contains(account);
    }

    private void rejectsCheckConstraint(Runnable write, String... constraints) {
        // MySQL 8.4 的 CHECK 错误是 3819 / HY000；不假定 Spring 将它映射为特定子类。
        assertThatThrownBy(write::run)
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .isInstanceOfSatisfying(SQLException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(3819);
                    assertThat(error.getSQLState()).isEqualTo("HY000");
                    assertThat(error.getMessage()).containsAnyOf(constraints);
                });
    }

    @Test
    void supplementaryHanCharactersRoundTripAtTheTwentyCodePointLimit() {
        PlayerAccount account = accounts.createWithoutCredentials("unicode_pilot", "𠮷".repeat(20));

        assertThat(accounts.findByPlayerId(account.playerId())).contains(account);
        assertThat(jdbc.queryForObject("SELECT CHAR_LENGTH(nickname) FROM player_account", Integer.class))
                .isEqualTo(20);
    }

    @Test
    void mapperXmlIsLoadedAndBindsQueryValuesInsteadOfInterpolatingSql() {
        PlayerAccount account = accounts.createWithoutCredentials("binding_pilot", "绑定玩家");
        String attack = "' OR '1' = '1' -- ";
        var configuration = sqlSessionFactory.getConfiguration();
        MappedStatement select = configuration.getMappedStatement(AccountMapper.class.getName() + ".selectByUsername");
        var boundSql = select.getBoundSql(Map.of("username", attack));

        assertThat(configuration.getAutoMappingBehavior()).isEqualTo(AutoMappingBehavior.NONE);
        assertThat(select.getResource()).contains("mapper/account/AccountMapper.xml");
        assertThat(boundSql.getSql()).contains("WHERE username = ?").doesNotContain(attack);
        assertThat(boundSql.getParameterMappings()).extracting("property").containsExactly("username");

        // 绕过 Java 字段校验直接调用 Mapper，确认 SQL 参数也不能改变查询条件。
        assertThat(mapper.selectByUsername(attack)).isNull();
        assertThat(mapper.selectByPlayerId(attack)).isNull();
        assertThat(accounts.findByPlayerId(account.playerId())).contains(account);
        assertThat(countAccounts()).isEqualTo(1);
    }

    @Test
    void explicitResultMapPreservesEveryFieldIncludingLargeVersionAndNullableLoginTime() {
        PlayerAccount inserted = accounts.createWithoutCredentials("mapping_pilot", "映射玩家");
        long authVersion = 4_294_967_296L;
        Instant lastLogin = Instant.parse("2026-11-11T13:45:12.654321Z");

        // 这些保留字段没有生产修改入口，用独立 SQL 构造非默认值，避免漏映射被默认 0/NULL 掩盖。
        jdbc.update("UPDATE player_account SET auth_version = ?, last_login_at = ? WHERE player_id = ?",
                authVersion, LocalDateTime.ofInstant(lastLogin, ZoneOffset.UTC), inserted.playerId().toString());

        PlayerAccount expected = new PlayerAccount(inserted.playerId(), inserted.username(), inserted.nickname(),
                PlayerAccount.Status.DISABLED, authVersion, inserted.createdAt(), lastLogin);

        assertThat(accounts.findByPlayerId(inserted.playerId())).contains(expected);
        assertThat(accounts.findByUsername("MAPPING_PILOT")).contains(expected);

        jdbc.update("UPDATE player_account SET last_login_at = NULL WHERE player_id = ?", inserted.playerId().toString());

        PlayerAccount withoutLogin = new PlayerAccount(inserted.playerId(), inserted.username(), inserted.nickname(),
                PlayerAccount.Status.DISABLED, authVersion, inserted.createdAt(), null);

        assertThat(accounts.findByPlayerId(inserted.playerId())).contains(withoutLogin);
        assertThat(accounts.findByUsername("MAPPING_PILOT")).contains(withoutLogin);
    }

    @Test
    void mapperInsertIsInvisibleOutsideTheSpringTransactionUntilCommit() {
        TransactionTemplate transaction = new TransactionTemplate(transactions);

        transaction.executeWithoutResult(status -> {
            accounts.createWithoutCredentials("commit_pilot", "提交玩家");

            assertThat(accounts.findByUsername("commit_pilot")).isPresent();
            assertThat(countUsingIndependentConnection("commit_pilot")).isZero();
        });

        assertThat(countUsingIndependentConnection("commit_pilot")).isEqualTo(1);
        assertThat(accounts.findByUsername("commit_pilot")).isPresent();
    }

    private int countUsingIndependentConnection(String username) {
        // 直接取另一条物理连接，不能用会自动复用当前 Spring 事务连接的 JdbcTemplate。
        try (var connection = jdbc.getDataSource().getConnection();
                var query = connection.prepareStatement("SELECT COUNT(*) FROM player_account WHERE username = ?")) {
            query.setString(1, username);

            try (var result = query.executeQuery()) {
                result.next();

                return result.getInt(1);
            }
        } catch (SQLException error) {
            throw new IllegalStateException("测试独立连接查询失败", error);
        }
    }

    private int countAccounts() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM player_account", Integer.class);
    }
}
