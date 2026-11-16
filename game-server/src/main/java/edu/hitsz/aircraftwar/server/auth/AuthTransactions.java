package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthModels.PlayerView;
import edu.hitsz.aircraftwar.server.auth.AuthModels.RefreshResult;
import edu.hitsz.aircraftwar.server.auth.AuthModels.Tokens;
import edu.hitsz.aircraftwar.server.battle.ConnectionRegistry;
import edu.hitsz.aircraftwar.server.battle.RoomManager;
import java.time.Clock;
import java.time.Instant;
import java.util.function.Consumer;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class AuthTransactions {

    private final AuthMapper mapper;
    private final Clock clock;
    private final TokenCodec codec;
    private final AuthProperties properties;
    private final AuthRateLimiter limits;
    private final PlayerAuthorizationCoordinator coordinator;
    private final ConnectionRegistry connections;
    private final RoomManager rooms;
    private final TransactionTemplate transaction;

    public AuthTransactions(AuthMapper mapper, Clock clock, TokenCodec codec,
            AuthProperties properties, AuthRateLimiter limits,
            PlayerAuthorizationCoordinator coordinator, PlatformTransactionManager transactionManager,
            ConnectionRegistry connections, RoomManager rooms) {
        this.mapper = mapper;
        this.clock = clock;
        this.codec = codec;
        this.properties = properties;
        this.limits = limits;
        this.coordinator = coordinator;
        this.connections = connections;
        this.rooms = rooms;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public PlayerView register(String username, String nickname, String passwordHash) {
        UUID playerId = UUID.randomUUID();
        LocalDateTime now = now();
        mapper.register(playerId.toString(), username, nickname, passwordHash, now);

        return new PlayerView(playerId, username, nickname, now.toInstant(ZoneOffset.UTC));
    }

    public Tokens login(CredentialUser verified) {
        // execute returns only after commit/rollback and cleanup, all inside the player boundary.
        return coordinator.forPlayer(UUID.fromString(verified.playerId()),
                () -> transaction.execute(status -> loginInTransaction(verified)));
    }

    private Tokens loginInTransaction(CredentialUser verified) {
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

            invalidateBattleAccessBeforeCommit(current.playerId());
            return tokens(current, access, accessExpiresAt, refresh, expiresAt);
        } finally {
            if (current != null) {
                current.eraseCredentials();
            }
        }
    }

    public RefreshResult refresh(byte[] hash) {
        coordinator.requireNoTransaction();
        String playerId = mapper.locateRefreshPlayer(hash);
        if (playerId == null) {
            return RefreshResult.rejected();
        }

        return coordinator.forPlayer(UUID.fromString(playerId),
                () -> transaction.execute(status -> refreshInTransaction(hash, playerId)));
    }

    private RefreshResult refreshInTransaction(byte[] hash, String playerId) {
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

            changeBattleAccessBeforeCommit(playerId, true);
            Tokens result = tokens(player, newAccess, accessExpiresAt, newRefresh, session.expiresAt());
            return new RefreshResult(result);
        } finally {
            if (player != null) {
                player.eraseCredentials();
            }
        }
    }

    public void logout(byte[] hash) {
        coordinator.requireNoTransaction();
        String playerId = mapper.locateRefreshPlayer(hash);
        if (playerId == null) {
            return;
        }

        coordinator.forPlayer(UUID.fromString(playerId), () -> {
            transaction.executeWithoutResult(status -> logoutInTransaction(hash, playerId));
            return null;
        });
    }

    private void logoutInTransaction(byte[] hash, String playerId) {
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

        byte[] hash = codec.hash(rawToken);
        AuthRows.Access access = mapper.access(hash);
        LocalDateTime now = now();
        if (access == null || !now.isBefore(access.accessExpiresAt()) || !now.isBefore(access.expiresAt())) {
            throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
        }

        return new AuthenticatedPlayer(UUID.fromString(access.playerId()), access.username(), access.nickname(),
                UUID.fromString(access.sessionId()), access.authVersion(),
                access.accessExpiresAt().toInstant(ZoneOffset.UTC), access.expiresAt().toInstant(ZoneOffset.UTC),
                access.createdAt().toInstant(ZoneOffset.UTC), hash);
    }

    /** Low-frequency lobby/connection boundary, never a game-loop or input-tick callback.
     * The read is autocommit: there is no outer DB commit that could fail after an in-memory mutation.
     * Caller must recheck the returned deadline immediately before mutation after acquiring its monitor.
     */
    public void withActiveAccess(AuthenticatedPlayer player, Consumer<Instant> operation) {
        coordinator.forPlayer(player.playerId(), () -> {
            operation.accept(requireActiveAccess(player));
            return null;
        });
    }

    /** Candidate construction must run outside both the authorization boundary and any DB transaction. */
    public void requireOutsideAuthorizationBoundary() {
        coordinator.requireOutsideBoundary();
    }

    /** Final match admission. Both Access queries and the in-memory commit share both player locks. */
    public void withActiveMatchAccess(AuthenticatedPlayer host, AuthenticatedPlayer guest,
            Consumer<Instant> operation) {
        coordinator.forMatchPlayers(host.playerId(), guest.playerId(), () -> {
            Instant hostDeadline = requireActiveAccess(host);
            Instant guestDeadline = requireActiveAccess(guest);
            operation.accept(hostDeadline.isBefore(guestDeadline) ? hostDeadline : guestDeadline);
            return null;
        });
    }

    // Only called under the corresponding player authorization lock, before taking business monitors.
    private Instant requireActiveAccess(AuthenticatedPlayer player) {
        AuthRows.Access access = mapper.access(player.accessHash());
        if (access == null || !access.playerId().equals(player.playerId().toString())
                || !access.sessionId().equals(player.sessionId().toString())
                || access.authVersion() != player.authVersion()) {
            throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
        }
        Instant deadline = access.accessExpiresAt().toInstant(ZoneOffset.UTC);
        Instant sessionDeadline = access.expiresAt().toInstant(ZoneOffset.UTC);
        if (sessionDeadline.isBefore(deadline)) deadline = sessionDeadline;
        if (player.accessExpiresAt().isBefore(deadline)) deadline = player.accessExpiresAt();
        if (!clock.instant().isBefore(deadline)) throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
        return deadline;
    }

    /** Trusted in-process administrative entry; deliberately not exposed as an unauthenticated HTTP route.
     * Direct SQL/other JVMs do not participate in this coordinator.
     */
    public void disablePlayer(UUID playerId) {
        coordinator.forPlayer(playerId, () -> {
            transaction.executeWithoutResult(status -> {
                CredentialUser player = mapper.lockPlayer(playerId.toString());
                try {
                    if (player != null) {
                        mapper.disablePlayer(playerId.toString());
                        invalidateBattleAccessBeforeCommit(playerId.toString());
                    }
                } finally {
                    if (player != null) player.eraseCredentials();
                }
            });
            return null;
        });
    }

    private boolean matches(CredentialUser player, AuthRows.Session session, AuthRows.Refresh refresh) {
        return player != null && session != null && refresh != null
                && session.sessionId().equals(refresh.sessionId());
    }

    private void revoke(String playerId, AuthRows.Session session, LocalDateTime now) {
        if (mapper.revoke(session.sessionId(), now) == 1) {
            mapper.advanceVersion(playerId);
            invalidateBattleAccessBeforeCommit(playerId);
        }
    }

    private void invalidateBattleAccessBeforeCommit(String playerId) {
        changeBattleAccessBeforeCommit(playerId, false);
    }

    private void changeBattleAccessBeforeCommit(String playerId, boolean rotation) {
        UUID id = UUID.fromString(playerId);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            private boolean fenced;

            @Override
            public void beforeCommit(boolean readOnly) {
                synchronized (connections) {
                    fenced = true;
                    rooms.authorizationChanging(id);
                    connections.invalidateBattleAccess(id);
                }
            }

            @Override
            public void afterCompletion(int status) {
                if (!fenced) return;
                Runnable cancel;
                synchronized (connections) {
                    // Rollback keeps the original match recoverable, but never resurrects a fenced Binding.
                    // UNKNOWN rotation can recover only through a fresh DB check under this same stripe.
                    cancel = rooms.authorizationCompleted(id, !rotation && status != STATUS_ROLLED_BACK);
                }
                cancel.run(); // Executor cancellation outside business monitors.
            }
        });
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
