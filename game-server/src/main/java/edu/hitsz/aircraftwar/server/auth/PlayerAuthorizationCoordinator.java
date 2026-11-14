package edu.hitsz.aircraftwar.server.auth;

import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Single-JVM ordering only. Never acquire this lock while holding a room/registry monitor or DB transaction. */
@Component
public final class PlayerAuthorizationCoordinator {
    private static final int STRIPES = 256;
    private final ReentrantLock[] locks = new ReentrantLock[STRIPES];
    private final ThreadLocal<Boolean> coordinating = new ThreadLocal<>();

    public PlayerAuthorizationCoordinator() {
        for (int i = 0; i < STRIPES; i++) locks[i] = new ReentrantLock(true);
    }

    public void requireNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Authorization boundary cannot join an ambient transaction");
        }
    }

    public <T> T forPlayer(UUID playerId, Supplier<T> work) {
        requireNoTransaction();
        if (Boolean.TRUE.equals(coordinating.get())) {
            throw new IllegalStateException("Nested player authorization boundaries are not supported");
        }
        int hash = playerId.hashCode();
        ReentrantLock lock = locks[(hash ^ (hash >>> 16)) & (STRIPES - 1)];
        lock.lock();
        coordinating.set(true);
        try {
            return work.get();
        } finally {
            coordinating.remove();
            lock.unlock();
        }
    }
}
