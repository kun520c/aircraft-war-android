package edu.hitsz.aircraftwar.server.auth;

import java.time.Instant;
import java.util.UUID;

public final class AuthModels {
    private AuthModels() { }

    public record PlayerView(UUID playerId, String username, String nickname, Instant createdAt) { }

    public record AuthenticatedPlayer(UUID playerId, String username, String nickname,
            UUID sessionId, Instant expiresAt, Instant createdAt) {
        public PlayerView profile() {
            return new PlayerView(playerId, username, nickname, createdAt);
        }
    }

    public record LoginResponse(UUID playerId, String username, String nickname, String tokenType,
            String accessToken, Instant expiresAt) {
        @Override public String toString() { return "LoginResponse[凭据已隐藏]"; }
    }
}
