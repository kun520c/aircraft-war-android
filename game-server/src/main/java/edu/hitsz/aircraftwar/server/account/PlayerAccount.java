package edu.hitsz.aircraftwar.server.account;

import java.time.Instant;
import java.util.UUID;

/**
 * 数据库账号的不可变视图。playerId 是长期身份，昵称和登录名都不能替代它。
 * 不携带密码哈希，也不代表已经通过认证的身份。
 */
public record PlayerAccount(
        UUID playerId,
        String username,
        String nickname,
        Status status,
        long authVersion,
        Instant createdAt,
        Instant lastLoginAt) {

    public enum Status {
        ACTIVE,
        DISABLED
    }
}
