package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthModels.LoginResponse;
import edu.hitsz.aircraftwar.server.battle.ConnectionRegistry;
import edu.hitsz.aircraftwar.server.battle.RoomManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;

/** 唯一的会话表。两个索引、Binding 失效和对局终止均在已有的 connections 监视器内提交。 */
@Component
public class SessionRegistry {
    private final Map<String, AuthenticatedPlayer> byDigest = new HashMap<>();
    private final Map<UUID, String> digestByPlayer = new HashMap<>();
    private final AuthMapper accounts;
    private final TokenCodec codec;
    private final AuthProperties properties;
    private final Clock clock;
    private final ConnectionRegistry connections;
    private final RoomManager rooms;

    public SessionRegistry(AuthMapper accounts, TokenCodec codec, AuthProperties properties, Clock clock,
            ConnectionRegistry connections, RoomManager rooms) {
        this.accounts = accounts;
        this.codec = codec;
        this.properties = properties;
        this.clock = clock;
        this.connections = connections;
        this.rooms = rooms;
    }

    // Only login and in-process disable take this monitor. The account write never holds a game lock.
    synchronized LoginResponse login(CredentialUser verified) {
        UUID id = UUID.fromString(verified.playerId());
        String token = codec.generate();
        String digest = codec.hash(token);
        checkCapacity(id, digest);

        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (accounts.recordLoginIfActive(verified.playerId(), verified.getPassword(), now) != 1) {
            throw new BadCredentialsException("账号或密码无效");
        }

        UUID sessionId = UUID.randomUUID();
        Instant expiry;
        Runnable cancel;
        synchronized (connections) {
            expiry = clock.instant().plus(properties.sessionTtl());
            cancel = remove(id);
            byDigest.put(digest, new AuthenticatedPlayer(id, verified.getUsername(), verified.nickname(),
                    sessionId, expiry, verified.createdAt().toInstant(ZoneOffset.UTC)));
            digestByPlayer.put(id, digest);
        }
        cancel.run();
        return new LoginResponse(id, verified.getUsername(), verified.nickname(), "Bearer", token, expiry);
    }

    // Only one login can allocate; between this check and publication other requests can only free slots.
    private void checkCapacity(UUID id, String digest) {
        synchronized (connections) {
            if (byDigest.containsKey(digest)) throw new AuthFailure(AuthFailure.Code.AUTH_SERVICE_UNAVAILABLE);
            if (digestByPlayer.containsKey(id) || byDigest.size() < properties.sessionCapacity()) return;
            Instant now = clock.instant();
            byDigest.values().removeIf(player -> {
                if (now.isBefore(player.expiresAt())) return false;
                digestByPlayer.remove(player.playerId());
                return true;
            });
            if (byDigest.size() >= properties.sessionCapacity()) throw new AuthFailure(AuthFailure.Code.AUTH_SERVICE_UNAVAILABLE);
        }
    }

    public AuthenticatedPlayer authenticate(String token) {
        if (!codec.valid(token)) throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
        String digest = codec.hash(token);
        synchronized (connections) {
            AuthenticatedPlayer player = byDigest.get(digest);
            if (player == null) throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
            if (!clock.instant().isBefore(player.expiresAt())) {
                byDigest.remove(digest);
                digestByPlayer.remove(player.playerId());
                throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
            }
            return player;
        }
    }

    /** Called under connections at handshake, final match admission, or logout. */
    public void requireCurrent(AuthenticatedPlayer player) {
        synchronized (connections) {
            if (byDigest.get(digestByPlayer.get(player.playerId())) != player
                    || !clock.instant().isBefore(player.expiresAt())) {
                throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
            }
        }
    }

    public void logout(AuthenticatedPlayer player) {
        Runnable cancel;
        synchronized (connections) {
            requireCurrent(player);
            cancel = remove(player.playerId());
        }
        cancel.run();
    }

    /** Trusted in-process administrative entry. An uncertain DB outcome leaves the old session revoked. */
    public synchronized void disablePlayer(UUID playerId) {
        Runnable cancel;
        synchronized (connections) {
            cancel = remove(playerId);
        }
        cancel.run();
        accounts.disablePlayer(playerId.toString());
    }

    private Runnable remove(UUID playerId) {
        byDigest.remove(digestByPlayer.remove(playerId));
        connections.invalidateBattleAccess(playerId);
        return rooms.sessionRevoked(playerId);
    }
}
