package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthModels.PlayerView;
import edu.hitsz.aircraftwar.server.auth.AuthModels.RefreshResult;
import edu.hitsz.aircraftwar.server.auth.AuthModels.Tokens;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AuthTransactions {

    private final AuthMapper mapper;
    private final Clock clock;
    private final TokenCodec codec;
    private final AuthProperties properties;
    private final AuthRateLimiter limits;

    public AuthTransactions(AuthMapper mapper, Clock clock, TokenCodec codec,
            AuthProperties properties, AuthRateLimiter limits) {
        this.mapper = mapper;
        this.clock = clock;
        this.codec = codec;
        this.properties = properties;
        this.limits = limits;
    }

    @Transactional
    public PlayerView register(String username, String nickname, String passwordHash) {
        UUID playerId = UUID.randomUUID();
        LocalDateTime now = now();
        mapper.register(playerId.toString(), username, nickname, passwordHash, now);

        return new PlayerView(playerId, username, nickname, now.toInstant(ZoneOffset.UTC));
    }

    @Transactional
    public Tokens login(CredentialUser verified) {
        CredentialUser current = mapper.lockPlayer(verified.playerId());

        try {
            // 哈希计算发生在锁外；锁内复核哈希和状态，防止验证后凭据发生变化。
            if (current == null || !current.isEnabled()
                    || !Objects.equals(current.getPassword(), verified.getPassword())) {
                throw new AuthFailure(AuthFailure.Code.INVALID_CREDENTIALS);
            }

            LocalDateTime now = now();
            LocalDateTime expiresAt = now.plus(properties.sessionTtl());
            LocalDateTime accessExpiresAt = now.plus(properties.accessTtl());
            String sessionId = UUID.randomUUID().toString();
            String access = codec.generate("aw_at_");
            String refresh = codec.generate("aw_rt_");
            long version = Math.addExact(current.authVersion(), 1);

            mapper.advanceLogin(current.playerId(), now);
            mapper.deleteSession(current.playerId());
            AuthRows.Session session = new AuthRows.Session(sessionId, current.playerId(), version,
                    accessExpiresAt, now, expiresAt, null);
            mapper.insertSession(session, codec.hash(access));
            mapper.insertRefresh(codec.hash(refresh), sessionId, now);

            return tokens(current, access, accessExpiresAt, refresh, expiresAt);
        } finally {
            if (current != null) {
                current.eraseCredentials();
            }
        }
    }

    @Transactional
    public RefreshResult refresh(byte[] hash) {
        String playerId = mapper.locateRefreshPlayer(hash);
        if (playerId == null) {
            return RefreshResult.rejected();
        }

        CredentialUser player = mapper.lockPlayer(playerId);
        try {
            AuthRows.Session session = mapper.lockSession(playerId);
            AuthRows.Refresh refresh = mapper.lockRefresh(hash);
            LocalDateTime now = now();

            if (!matches(player, session, refresh) || !player.isEnabled()
                    || session.authVersion() != player.authVersion()
                    || session.revokedAt() != null || !now.isBefore(session.expiresAt())) {
                return RefreshResult.rejected();
            }

            if (refresh.usedAt() != null) {
                revoke(playerId, session, now);
                return RefreshResult.rejected();
            }

            limits.refresh(session.sessionId());
            String newAccess = codec.generate("aw_at_");
            String newRefresh = codec.generate("aw_rt_");
            LocalDateTime accessExpiresAt = now.plus(properties.accessTtl());
            if (accessExpiresAt.isAfter(session.expiresAt())) {
                accessExpiresAt = session.expiresAt();
            }

            int consumed = mapper.consumeRefresh(hash, now);
            if (consumed != 1) {
                throw new IllegalStateException("持锁后 refresh 状态异常");
            }
            mapper.insertRefresh(codec.hash(newRefresh), session.sessionId(), now);
            mapper.rotateAccess(session.sessionId(), codec.hash(newAccess), accessExpiresAt);

            Tokens result = tokens(player, newAccess, accessExpiresAt, newRefresh, session.expiresAt());
            return new RefreshResult(result);
        } finally {
            if (player != null) {
                player.eraseCredentials();
            }
        }
    }

    @Transactional
    public void logout(byte[] hash) {
        String playerId = mapper.locateRefreshPlayer(hash);
        if (playerId == null) {
            return;
        }

        CredentialUser player = mapper.lockPlayer(playerId);
        try {
            AuthRows.Session session = mapper.lockSession(playerId);
            AuthRows.Refresh refresh = mapper.lockRefresh(hash);

            // 已消费或已到期的旧 refresh 仍可退出当前保留会话；不能影响新的 sessionId。
            if (matches(player, session, refresh) && session.revokedAt() == null) {
                revoke(playerId, session, now());
            }
        } finally {
            if (player != null) {
                player.eraseCredentials();
            }
        }
    }

    public AuthenticatedPlayer authenticateAccess(String rawToken) {
        if (!codec.valid(rawToken, "aw_at_")) {
            throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
        }

        AuthRows.Access access = mapper.access(codec.hash(rawToken));
        LocalDateTime now = now();
        if (access == null || !now.isBefore(access.accessExpiresAt()) || !now.isBefore(access.expiresAt())) {
            throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
        }

        return new AuthenticatedPlayer(UUID.fromString(access.playerId()), access.username(), access.nickname(),
                UUID.fromString(access.sessionId()), access.authVersion(),
                access.accessExpiresAt().toInstant(ZoneOffset.UTC), access.createdAt().toInstant(ZoneOffset.UTC));
    }

    private boolean matches(CredentialUser player, AuthRows.Session session, AuthRows.Refresh refresh) {
        return player != null && session != null && refresh != null
                && session.sessionId().equals(refresh.sessionId());
    }

    private void revoke(String playerId, AuthRows.Session session, LocalDateTime now) {
        if (mapper.revoke(session.sessionId(), now) == 1) {
            mapper.advanceVersion(playerId);
        }
    }

    private Tokens tokens(CredentialUser player, String access, LocalDateTime accessExpiry,
            String refresh, LocalDateTime refreshExpiry) {
        return new Tokens(UUID.fromString(player.playerId()), player.getUsername(), player.nickname(), "Bearer",
                access, accessExpiry.toInstant(ZoneOffset.UTC), refresh, refreshExpiry.toInstant(ZoneOffset.UTC));
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }
}
