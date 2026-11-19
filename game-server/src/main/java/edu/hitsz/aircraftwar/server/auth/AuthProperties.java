package edu.hitsz.aircraftwar.server.auth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("auth")
public record AuthProperties(
        @DefaultValue("2h") Duration sessionTtl,
        @DefaultValue("1024") int sessionCapacity,
        @DefaultValue("2") int passwordParallelism,
        @DefaultValue("8") int passwordQueueCapacity,
        @DefaultValue("10000") int rateCapacity,
        @DefaultValue("5") int registrationsPerTenMinutes,
        @DefaultValue("30") int loginsPerMinute,
        @DefaultValue("10") int failedLoginsPerTenMinutes,
        @DefaultValue("60") int authRequestsPerMinute) {

    public AuthProperties {
        if (sessionTtl == null || sessionTtl.isNegative() || sessionTtl.isZero() || sessionCapacity < 1) {
            throw new IllegalArgumentException("会话有效期和容量必须为正");
        }

        if (passwordParallelism < 1 || passwordParallelism > 16 || passwordQueueCapacity < 0
                || passwordQueueCapacity > 100 || rateCapacity < 1 || registrationsPerTenMinutes < 1
                || loginsPerMinute < 1 || failedLoginsPerTenMinutes < 1
                || authRequestsPerMinute < 1) {
            throw new IllegalArgumentException("认证容量及限流参数无效");
        }
    }
}
