package edu.hitsz.aircraftwar.server.auth;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class PlayerAuthorizationCoordinatorTest {
    private final PlayerAuthorizationCoordinator coordinator = new PlayerAuthorizationCoordinator();
    private final ReentrantLock[] stripes = (ReentrantLock[]) ReflectionTestUtils.getField(coordinator, "locks");

    @Test
    void reversedAndOverlappingPairsAllQueueOnTheSameLowerStripeBeforeTakingTheHigherOne() throws Exception {
        UUID one = new UUID(0, 1);
        UUID two = new UUID(0, 2);
        UUID anotherOne = new UUID(0, 257);
        UUID anotherTwo = new UUID(0, 258);
        var forward = new FutureTask<>(() -> verifyBoth(one, two));
        var reverse = new FutureTask<>(() -> verifyBoth(two, one));
        // UUID order would put stripe 2 before stripe 1 in this pair.
        var collision = new FutureTask<>(() -> verifyBoth(anotherTwo, anotherOne));
        Thread first = new Thread(forward, "auth-pair-forward");
        Thread second = new Thread(reverse, "auth-pair-reverse");
        Thread third = new Thread(collision, "auth-pair-collision");
        for (Thread thread : new Thread[] {first, second, third}) {
            thread.setDaemon(true);
        }

        coordinator.forPlayer(one, () -> {
            first.start();
            second.start();
            third.start();
            await().atMost(Duration.ofSeconds(5)).until(() -> stripes[1].hasQueuedThread(first)
                    && stripes[1].hasQueuedThread(second) && stripes[1].hasQueuedThread(third));
            assertThat(stripes[2].isLocked()).isFalse();
            return null;
        });
        for (FutureTask<Boolean> task : java.util.List.of(forward, reverse, collision)) {
            assertThat(task.get(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void distinctPlayersWithTheSameStripeAcquireItExactlyOnceAndReleaseOnFailure() {
        UUID first = new UUID(0, 1);
        UUID second = new UUID(0, 257);
        assertThatThrownBy(() -> coordinator.forMatchPlayers(first, second, () -> {
            assertThat(stripes[1].getHoldCount()).isOne();
            throw new IllegalStateException("test failure");
        })).hasMessage("test failure");
        assertThat(stripes[1].isLocked()).isFalse();
        assertThat(coordinator.forPlayer(second, () -> true)).isTrue();
        assertThatThrownBy(() -> coordinator.forMatchPlayers(first, first, () -> true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> coordinator.forMatchPlayers(first, null, () -> true))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void exceptionsReleaseBothStripesAndNestedBoundariesAreRejectedForEveryCombination() {
        UUID first = new UUID(0, 1);
        UUID second = new UUID(0, 2);
        assertThatThrownBy(() -> coordinator.forPlayer(first,
                () -> coordinator.forMatchPlayers(first, second, () -> true))).hasMessageContaining("Nested");
        assertThatThrownBy(() -> coordinator.forMatchPlayers(first, second,
                () -> coordinator.forPlayer(second, () -> true))).hasMessageContaining("Nested");
        assertThatThrownBy(() -> coordinator.forMatchPlayers(first, second,
                () -> coordinator.forMatchPlayers(first, second, () -> true))).hasMessageContaining("Nested");
        assertThat(stripes[1].isLocked()).isFalse();
        assertThat(stripes[2].isLocked()).isFalse();
        assertThat(verifyBoth(first, second)).isTrue();
    }

    @Test
    void rejectsBothAmbientTransactionAndSynchronizationBeforeExecutingTheCallback() {
        UUID first = new UUID(0, 1);
        UUID second = new UUID(0, 2);
        try {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            assertThatThrownBy(() -> coordinator.forMatchPlayers(first, second, () -> true))
                    .hasMessageContaining("ambient transaction");
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        try {
            TransactionSynchronizationManager.initSynchronization();
            assertThatThrownBy(() -> coordinator.forMatchPlayers(first, second, () -> true))
                    .hasMessageContaining("ambient transaction");
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        assertThat(verifyBoth(first, second)).isTrue();
    }

    private boolean verifyBoth(UUID first, UUID second) {
        return coordinator.forMatchPlayers(first, second, () -> {
            assertThat(stripes[1].getHoldCount()).isOne();
            assertThat(stripes[2].getHoldCount()).isOne();
            return true;
        });
    }
}
