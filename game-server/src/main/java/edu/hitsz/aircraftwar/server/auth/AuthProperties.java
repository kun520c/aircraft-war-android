package edu.hitsz.aircraftwar.server.auth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("auth")
public record AuthProperties(
        @DefaultValue("15m") Duration accessTtl,
        @DefaultValue("7d") Duration sessionTtl,
        @DefaultValue("2") int passwordParallelism,
        @DefaultValue("8") int passwordQueueCapacity,
        @DefaultValue("10000") int rateCapacity,
        @DefaultValue("5") int registrationsPerTenMinutes,
        @DefaultValue("30") int loginsPerMinute,
        @DefaultValue("10") int failedLoginsPerTenMinutes,
        @DefaultValue("60") int authRequestsPerMinute,
        @DefaultValue("6") int refreshesPerMinute) {

    public AuthProperties {
        if (accessTtl == null || sessionTtl == null || accessTtl.isNegative() || accessTtl.isZero()
                || sessionTtl.isNegative() || sessionTtl.isZero() || accessTtl.compareTo(sessionTtl) > 0
                || accessTtl.getNano() % 1000 != 0 || sessionTtl.getNano() % 1000 != 0) {
            throw new IllegalArgumentException("Token 有效期必须是正微秒，且 access 不超过 session");
        }

        if (passwordParallelism < 1 || passwordParallelism > 16 || passwordQueueCapacity < 0
                || passwordQueueCapacity > 100 || rateCapacity < 1 || registrationsPerTenMinutes < 1
                || loginsPerMinute < 1 || failedLoginsPerTenMinutes < 1
                || authRequestsPerMinute < 1 || refreshesPerMinute < 1) {
            throw new IllegalArgumentException("认证容量及限流参数无效");
        }
    }
}
