package edu.hitsz.aircraftwar.server.battle;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Owned by RoomMatchService. Reservations count both prepared and published tasks. */
class MatchScheduler implements AutoCloseable {
    static final int MAX_TASKS = 64;
    private final ScheduledThreadPoolExecutor executor;
    private final Semaphore slots;

    MatchScheduler() {
        this(2, MAX_TASKS);
    }

    MatchScheduler(int workers, int capacity) {
        slots = new Semaphore(capacity);
        AtomicInteger ids = new AtomicInteger();
        executor = new ScheduledThreadPoolExecutor(workers, runnable -> {
            Thread thread = new Thread(runnable, "battle-step-" + ids.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        executor.setRemoveOnCancelPolicy(true);
    }

    Task register(Runnable step) {
        if (!slots.tryAcquire()) {
            throw new RejectedExecutionException("Battle task capacity exhausted");
        }
        try {
            var future = executor.scheduleWithFixedDelay(step, 0, RoomGameLoop.TICK_MILLIS, TimeUnit.MILLISECONDS);
            AtomicBoolean cancelled = new AtomicBoolean();
            return () -> {
                if (cancelled.compareAndSet(false, true)) {
                    try {
                        future.cancel(false);
                    } finally {
                        slots.release();
                    }
                }
            };
        } catch (RuntimeException | Error failure) {
            slots.release();
            throw failure;
        }
    }

    @Override
    public void close() {
        // ScheduledThreadPoolExecutor cancels pending periodic executions on shutdown.
        // Do not wait for or interrupt a step already admitted by the loop.
        executor.shutdown();
    }

    boolean awaitStopped(long deadline) throws InterruptedException {
        return executor.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
    }

    interface Task {
        void cancel();
    }
}
