package edu.hitsz.aircraftwar.server.account;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AccountRepository {

    private final AccountMapper mapper;
    private final Clock clock;

    public AccountRepository(AccountMapper mapper, Clock clock) {
        this.mapper = mapper;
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

        // Mapper 与 Spring 事务使用同一 DataSource，由事务代理统一提交或回滚。
        mapper.insertWithoutCredentials(playerId.toString(), username, nickname, databaseTime);

        return new PlayerAccount(playerId, username, nickname, PlayerAccount.Status.DISABLED,
                0, createdAt, null);
    }

    @Transactional(readOnly = true)
    public Optional<PlayerAccount> findByUsername(String rawUsername) {
        String username = Username.normalize(rawUsername);

        AccountRow row = mapper.selectByUsername(username);

        return Optional.ofNullable(row).map(this::mapAccount);
    }

    @Transactional(readOnly = true)
    public Optional<PlayerAccount> findByPlayerId(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId 不能为空");

        AccountRow row = mapper.selectByPlayerId(playerId.toString());

        return Optional.ofNullable(row).map(this::mapAccount);
    }

    private PlayerAccount mapAccount(AccountRow row) {
        // DATETIME 不携带时区，显式按 UTC 转换，避免依赖 JVM 的默认时区。
        LocalDateTime createdAt = row.createdAt();
        LocalDateTime lastLoginAt = row.lastLoginAt();
        Instant lastLoginInstant = lastLoginAt == null ? null : lastLoginAt.toInstant(ZoneOffset.UTC);

        return new PlayerAccount(
                UUID.fromString(row.playerId()),
                row.username(),
                row.nickname(),
                row.status(),
                row.authVersion(),
                createdAt.toInstant(ZoneOffset.UTC),
                lastLoginInstant);
    }
}
