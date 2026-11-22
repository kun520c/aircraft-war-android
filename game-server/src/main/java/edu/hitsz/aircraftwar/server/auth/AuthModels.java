package edu.hitsz.aircraftwar.server.auth;

import java.time.Instant;
import java.util.UUID;

public final class AuthModels {

    private AuthModels() {
    }

    public record PlayerView(UUID playerId, String username, String nickname, Instant createdAt) {
    }

    public record AuthenticatedPlayer(UUID playerId, String username, String nickname,
            UUID sessionId, long authVersion, Instant accessExpiresAt, Instant sessionExpiresAt,
            Instant createdAt, @com.fasterxml.jackson.annotation.JsonIgnore byte[] accessHash) {

        public AuthenticatedPlayer {
            accessHash = accessHash.clone();
        }

        @Override
        public byte[] accessHash() { return accessHash.clone(); }

        @Override
        public String toString() { return "AuthenticatedPlayer[playerId=" + playerId + ", credential hidden]"; }

        public PlayerView profile() {
            return new PlayerView(playerId, username, nickname, createdAt);
        }
    }

    public record Tokens(UUID playerId, String username, String nickname, String tokenType,
            String accessToken, Instant expiresAt, String refreshToken, Instant refreshExpiresAt) {

        @Override
        public String toString() {
            return "Tokens[凭据已隐藏]";
        }
    }

    // 这是事务结果，不是异常：重放时必须先提交撤销，再由事务外转换为 401。
    public record RefreshResult(Tokens tokens) {

        public static RefreshResult rejected() {
            return new RefreshResult(null);
        }
    }
}
