package edu.hitsz.aircraftwar.server.auth;

import java.util.Objects;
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
        return withStripes(stripe(playerId), null, work);
    }

    // Used for final match authorization. Order the physical locks, not the player identities.
    <T> T forMatchPlayers(UUID first, UUID second, Supplier<T> work) {
        Objects.requireNonNull(first, "first player");
        Objects.requireNonNull(second, "second player");
        if (first.equals(second)) {
            throw new IllegalArgumentException("Match requires two distinct players");
        }
        int a = stripe(first);
        int b = stripe(second);
        return withStripes(Math.min(a, b), a == b ? null : locks[Math.max(a, b)], work);
    }

    private static int stripe(UUID playerId) {
        int hash = playerId.hashCode();
        return (hash ^ (hash >>> 16)) & (STRIPES - 1);
    }

    void requireOutsideBoundary() {
        requireNoTransaction();
        if (Boolean.TRUE.equals(coordinating.get())) {
            throw new IllegalStateException("Nested player authorization boundaries are not supported");
        }
    }

    private <T> T withStripes(int first, ReentrantLock second, Supplier<T> work) {
        requireOutsideBoundary();
        ReentrantLock firstLock = locks[first];
        firstLock.lock();
        try {
            if (second != null) {
                second.lock();
            }
            try {
                coordinating.set(true);
                return work.get();
            } finally {
                coordinating.remove();
                if (second != null) {
                    second.unlock();
                }
            }
        } finally {
            firstLock.unlock();
        }
    }
}
