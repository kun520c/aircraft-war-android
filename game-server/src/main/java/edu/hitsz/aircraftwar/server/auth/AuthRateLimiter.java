package edu.hitsz.aircraftwar.server.auth;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** 单进程有界限流；不信任客户端转发头，username 只保留进程密钥 HMAC。 */
@Component
public class AuthRateLimiter {

    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;
    private final AuthProperties properties;
    private final byte[] usernameKey = new byte[32];

    public AuthRateLimiter(Clock clock, AuthProperties properties) {
        this.clock = clock;
        this.properties = properties;
        new SecureRandom().nextBytes(usernameKey);
    }

    public void request(String operation, String remoteAddress) {
        int limit = properties.authRequestsPerMinute();
        Duration duration = Duration.ofMinutes(1);

        if (operation.equals("register")) {
            limit = properties.registrationsPerTenMinutes();
            duration = Duration.ofMinutes(10);
        } else if (operation.equals("login")) {
            limit = properties.loginsPerMinute();
        }

        take("ip:" + operation + ":" + remoteAddress, limit, duration);
    }

    public void refresh(String sessionId) {
        take("session:" + sessionId, properties.refreshesPerMinute(), Duration.ofMinutes(1));
    }

    public synchronized void checkLogin(String username) {
        Instant now = clock.instant();
        prune(now);
        Window window = windows.get(usernameIndex(username));

        if (window != null && window.blockedUntil != null && now.isBefore(window.blockedUntil)) {
            throw limited(now, window.blockedUntil);
        }
    }

    public synchronized void loginFailed(String username) {
        Instant now = clock.instant();
        prune(now);
        String key = usernameIndex(username);
        Window window = window(key, now, Duration.ofMinutes(10));
        window.count++;

        if (window.count >= properties.failedLoginsPerTenMinutes()) {
            window.blockedUntil = now.plusSeconds(60);
            window.expiresAt = window.blockedUntil;
        }
    }

    public synchronized void loginSucceeded(String username) {
        windows.remove(usernameIndex(username));
    }

    private synchronized void take(String key, int limit, Duration duration) {
        Instant now = clock.instant();
        prune(now);
        Window window = window(key, now, duration);

        if (window.count >= limit) {
            throw limited(now, window.expiresAt);
        }

        window.count++;
    }

    private Window window(String key, Instant now, Duration duration) {
        Window window = windows.get(key);
        if (window != null) {
            return window;
        }

        // 容量耗尽时拒绝新 key；不能通过不断制造用户名来驱逐正在生效的限制。
        if (windows.size() >= properties.rateCapacity()) {
            throw new AuthFailure(AuthFailure.Code.RATE_LIMITED, 60);
        }

        window = new Window(now.plus(duration));
        windows.put(key, window);
        return window;
    }

    private void prune(Instant now) {
        windows.values().removeIf(window -> !now.isBefore(window.expiresAt));
    }

    private AuthFailure limited(Instant now, Instant until) {
        long seconds = Math.max(1, (Duration.between(now, until).toMillis() + 999) / 1000);
        return new AuthFailure(AuthFailure.Code.RATE_LIMITED, seconds);
    }

    private String usernameIndex(String username) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(usernameKey, "HmacSHA256"));
            byte[] digest = mac.doFinal(username.getBytes(StandardCharsets.US_ASCII));
            return "failure:" + Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (java.security.GeneralSecurityException impossible) {
            throw new IllegalStateException("运行环境缺少 HMAC-SHA256");
        }
    }

    private static final class Window {
        private int count;
        private Instant expiresAt;
        private Instant blockedUntil;

        private Window(Instant expiresAt) {
            this.expiresAt = expiresAt;
        }
    }
}
