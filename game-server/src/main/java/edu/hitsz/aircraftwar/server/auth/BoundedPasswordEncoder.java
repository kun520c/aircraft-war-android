package edu.hitsz.aircraftwar.server.auth;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 限制同时执行和等待的密码运算数量，避免 Argon2 耗尽服务内存。 */
public final class BoundedPasswordEncoder implements PasswordEncoder {

    private final PasswordEncoder delegate;
    private final Semaphore admitted;
    private final Semaphore running;

    public BoundedPasswordEncoder(PasswordEncoder delegate, AuthProperties properties) {
        this.delegate = delegate;
        this.admitted = new Semaphore(properties.passwordParallelism() + properties.passwordQueueCapacity());
        this.running = new Semaphore(properties.passwordParallelism(), true);
    }

    @Override
    public String encode(CharSequence rawPassword) {
        return execute(() -> delegate.encode(rawPassword));
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        return execute(() -> delegate.matches(rawPassword, encodedPassword));
    }

    private <T> T execute(Supplier<T> operation) {
        if (!admitted.tryAcquire()) {
            throw new AuthFailure(AuthFailure.Code.AUTH_BUSY);
        }

        boolean acquired = false;
        try {
            acquired = running.tryAcquire(5, TimeUnit.SECONDS);
            if (!acquired) {
                throw new AuthFailure(AuthFailure.Code.AUTH_BUSY);
            }

            return operation.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AuthFailure(AuthFailure.Code.AUTH_BUSY);
        } finally {
            if (acquired) {
                running.release();
            }
            admitted.release();
        }
    }
}
