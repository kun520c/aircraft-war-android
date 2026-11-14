package edu.hitsz.aircraftwar.server.auth;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthPrimitiveTest {

    @Test
    void tokenCodecRequiresCanonicalTypeSpecific256BitEncoding() {
        TokenCodec codec = new TokenCodec();
        Set<String> generated = new HashSet<>();
        for (int index = 0; index < 1000; index++) {
            String token = codec.generate("aw_at_");
            assertThat(codec.valid(token, "aw_at_")).isTrue();
            assertThat(codec.valid(token, "aw_rt_")).isFalse();
            assertThat(codec.hash(token).length).isEqualTo(32);
            generated.add(token);
        }
        assertThat(generated.size()).isEqualTo(1000);
        assertThat(codec.valid("aw_at_" + "A".repeat(43), "aw_at_")).isTrue();
        assertThat(codec.valid("aw_at_" + "A".repeat(42) + "B", "aw_at_")).isFalse();
        assertThat(codec.valid("aw_at_" + "A".repeat(43) + "=", "aw_at_")).isFalse();
        assertThat(codec.valid(null, "aw_at_")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, 604801})
    void rejectsInvalidAccessTtl(long seconds) {
        assertThatThrownBy(() -> properties(Duration.ofSeconds(seconds), 2, 8, 10000))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsSubMicrosecondTtlAndInvalidCapacity() {
        assertThatThrownBy(() -> properties(Duration.ofNanos(1), 2, 8, 10000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> properties(Duration.ofMinutes(15), 0, 8, 10000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> properties(Duration.ofMinutes(15), 2, -1, 10000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> properties(Duration.ofMinutes(15), 2, 8, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void boundedRateStateRejectsNewKeysWithoutEvictingActiveLimits() {
        var clock = new AuthMySqlConfiguration.MutableClock();
        AuthRateLimiter limits = new AuthRateLimiter(clock, properties(Duration.ofMinutes(15), 2, 8, 2));
        limits.request("register", "192.0.2.1");
        limits.request("register", "192.0.2.2");

        assertThatThrownBy(() -> limits.request("register", "192.0.2.3")).isInstanceOfSatisfying(AuthFailure.class,
                failure -> assertThat(failure.code()).isEqualTo(AuthFailure.Code.RATE_LIMITED));
        clock.advance(Duration.ofMinutes(10));
        limits.request("register", "192.0.2.3");
    }

    @Test
    void passwordWorkHasBoundedExecutionAndQueueAndReleasesCapacity() throws Exception {
        // 在真实 Argon2 运算前用屏障固定交错，验证资源控制；数据库和 HTTP 正确性由集成测试承担。
        BlockingArgon2 delegate = new BlockingArgon2();
        PasswordEncoder encoder = new BoundedPasswordEncoder(delegate, properties(Duration.ofMinutes(15), 2, 1, 10000));
        AtomicReference<Thread> queuedThread = new AtomicReference<>();
        try (var workers = Executors.newFixedThreadPool(3)) {
            var first = workers.submit(() -> encoder.encode("First_test_password"));
            var second = workers.submit(() -> encoder.encode("Second_test_password"));
            assertThat(delegate.started.await(5, TimeUnit.SECONDS)).isTrue();
            var third = workers.submit(() -> {
                queuedThread.set(Thread.currentThread());
                return encoder.encode("Third_test_password");
            });

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while ((queuedThread.get() == null || queuedThread.get().getState() != Thread.State.TIMED_WAITING)
                    && System.nanoTime() < deadline) {
                Thread.sleep(1);
            }
            assertThat(queuedThread.get().getState()).isEqualTo(Thread.State.TIMED_WAITING);
            assertThatThrownBy(() -> encoder.encode("Rejected_test_password"))
                    .isInstanceOfSatisfying(AuthFailure.class, failure -> assertThat(failure.code()).isEqualTo(AuthFailure.Code.AUTH_BUSY));
            delegate.release.countDown();

            assertThat(first.get(10, TimeUnit.SECONDS).startsWith("$argon2id$")).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS).startsWith("$argon2id$")).isTrue();
            assertThat(third.get(10, TimeUnit.SECONDS).startsWith("$argon2id$")).isTrue();
            assertThat(delegate.maximum.get()).isEqualTo(2);
            assertThat(encoder.matches("Final_test_password", encoder.encode("Final_test_password"))).isTrue();
        } finally {
            delegate.release.countDown();
        }
    }

    private AuthProperties properties(Duration access, int parallelism, int queue, int rateCapacity) {
        return new AuthProperties(access, Duration.ofDays(7), parallelism, queue, rateCapacity, 5, 30, 10, 60, 6);
    }

    private static final class BlockingArgon2 implements PasswordEncoder {
        private final PasswordEncoder real = new Argon2PasswordEncoder(16, 32, 1, 19456, 2);
        private final CountDownLatch started = new CountDownLatch(2);
        private final CountDownLatch release = new CountDownLatch(1);
        private final AtomicInteger active = new AtomicInteger();
        private final AtomicInteger maximum = new AtomicInteger();

        @Override
        public String encode(CharSequence raw) {
            int current = active.incrementAndGet();
            maximum.accumulateAndGet(current, Math::max);
            started.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("测试屏障超时");
                }
                return real.encode(raw);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("测试屏障被中断");
            } finally {
                active.decrementAndGet();
            }
        }

        @Override
        public boolean matches(CharSequence raw, String encoded) {
            return real.matches(raw, encoded);
        }
    }
}
