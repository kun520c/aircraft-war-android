package edu.hitsz.aircraftwar.server.account;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AccountRepository {

    private static final String SELECT_ACCOUNT = """
            SELECT player_id, username, nickname, status, auth_version, created_at, last_login_at
            FROM player_account
            """;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AccountRepository(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * A1 仅建立无凭据的禁用记录，不接受明文密码、占位哈希或调用方指定的 playerId。
     * 唯一约束负责并发裁决；冲突向外抛出，不能覆盖已有账号或将失败伪装为成功。
     */
    @Transactional
    public PlayerAccount createWithoutCredentials(String rawUsername, String rawNickname) {
        String username = Username.normalize(rawUsername);
        String nickname = Nickname.normalize(rawNickname);

        UUID playerId = UUID.randomUUID();
        Instant createdAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        LocalDateTime databaseTime = LocalDateTime.ofInstant(createdAt, ZoneOffset.UTC);

        jdbc.update("""
                INSERT INTO player_account
                    (player_id, username, nickname, password_hash, status, auth_version, created_at)
                VALUES (?, ?, ?, NULL, 'DISABLED', 0, ?)
                """, playerId.toString(), username, nickname, databaseTime);

        return new PlayerAccount(playerId, username, nickname, PlayerAccount.Status.DISABLED,
                0, createdAt, null);
    }

    @Transactional(readOnly = true)
    public Optional<PlayerAccount> findByUsername(String rawUsername) {
        String username = Username.normalize(rawUsername);

        List<PlayerAccount> accounts = jdbc.query(
                SELECT_ACCOUNT + " WHERE username = ?", this::mapAccount, username);

        return accounts.stream().findFirst();
    }

    @Transactional(readOnly = true)
    public Optional<PlayerAccount> findByPlayerId(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId 不能为空");

        List<PlayerAccount> accounts = jdbc.query(
                SELECT_ACCOUNT + " WHERE player_id = ?", this::mapAccount, playerId.toString());

        return accounts.stream().findFirst();
    }

    private PlayerAccount mapAccount(ResultSet row, int rowNumber) throws SQLException {
        // DATETIME 不携带时区，显式按 UTC 转换，避免依赖 JVM 的默认时区。
        LocalDateTime createdAt = row.getObject("created_at", LocalDateTime.class);
        LocalDateTime lastLoginAt = row.getObject("last_login_at", LocalDateTime.class);
        Instant lastLoginInstant = lastLoginAt == null ? null : lastLoginAt.toInstant(ZoneOffset.UTC);

        return new PlayerAccount(
                UUID.fromString(row.getString("player_id")),
                row.getString("username"),
                row.getString("nickname"),
                PlayerAccount.Status.valueOf(row.getString("status")),
                row.getLong("auth_version"),
                createdAt.toInstant(ZoneOffset.UTC),
                lastLoginInstant);
    }
}
