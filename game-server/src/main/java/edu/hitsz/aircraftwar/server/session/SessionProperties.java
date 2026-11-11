package edu.hitsz.aircraftwar.server.session;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("aircraft.sessions")
public record SessionProperties(@DefaultValue("PT2H") Duration ttl,
                                @DefaultValue("10000") int maxSessions) {
    public SessionProperties {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("会话有效期必须为正时长");
        }
        if (maxSessions <= 0) {
            throw new IllegalArgumentException("会话容量必须为正整数");
        }
    }
}
