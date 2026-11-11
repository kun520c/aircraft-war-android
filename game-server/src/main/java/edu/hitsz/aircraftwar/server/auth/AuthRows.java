package edu.hitsz.aircraftwar.server.auth;

import java.time.LocalDateTime;

public final class AuthRows {

    private AuthRows() {
    }

    public record Session(String sessionId, String playerId, long authVersion,
            LocalDateTime accessExpiresAt, LocalDateTime createdAt,
            LocalDateTime expiresAt, LocalDateTime revokedAt) {
    }

    public record Refresh(String sessionId, LocalDateTime usedAt) {
    }

    public record Access(String playerId, String username, String nickname, String sessionId,
            long authVersion, LocalDateTime accessExpiresAt, LocalDateTime expiresAt,
            LocalDateTime createdAt) {
    }
}
