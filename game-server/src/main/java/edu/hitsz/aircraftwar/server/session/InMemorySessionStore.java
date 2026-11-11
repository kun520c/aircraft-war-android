package edu.hitsz.aircraftwar.server.session;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
final class InMemorySessionStore {
    private record StoredSession(PlayerIdentity player, Instant expiresAt) {
    }

    private final Map<String, StoredSession> sessions = new HashMap<>();
    private final SessionProperties properties;
    private final Clock clock;

    InMemorySessionStore(SessionProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    synchronized IssuedSession create(String nickname, Supplier<String> playerIds, Supplier<String> tokens) {
        // 时间采样、回收、判满及登记属于同一临界区，失败请求不占用名额。
        Instant now = clock.instant();
        sessions.values().removeIf(session -> !now.isBefore(session.expiresAt()));
        if (sessions.size() >= properties.maxSessions()) {
            throw new SessionException(SessionException.Error.SESSION_CAPACITY_EXCEEDED);
        }
        String playerId;
        do {
            playerId = playerIds.get();
        } while (containsPlayerId(playerId));
        String token;
        do {
            token = tokens.get();
        } while (sessions.containsKey(token));
        Instant expiresAt = now.plus(properties.ttl());
        var player = new PlayerIdentity(playerId, nickname);
        sessions.put(token, new StoredSession(player, expiresAt));
        return new IssuedSession(playerId, token, expiresAt);
    }

    synchronized Optional<PlayerIdentity> validate(String token) {
        StoredSession session = sessions.get(token);
        if (session == null) {
            return Optional.empty();
        }
        if (!clock.instant().isBefore(session.expiresAt())) {
            sessions.remove(token);
            return Optional.empty();
        }
        return Optional.of(session.player());
    }

    synchronized int storedCount() {
        return sessions.size();
    }

    private boolean containsPlayerId(String playerId) {
        return sessions.values().stream().anyMatch(session -> session.player().playerId().equals(playerId));
    }
}
