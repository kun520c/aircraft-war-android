package edu.hitsz.aircraftwar.server.account;

import java.time.LocalDateTime;

/**
 * Mapper 专用的数据库行。CHAR(36) 与 DATETIME(6) 分别对应字符串和无时区时间，
 * 由 Repository 显式转换为 UUID 和 UTC Instant，避免驱动或自动映射猜测语义。
 */
public record AccountRow(
        String playerId,
        String username,
        String nickname,
        PlayerAccount.Status status,
        long authVersion,
        LocalDateTime createdAt,
        LocalDateTime lastLoginAt) {
}
