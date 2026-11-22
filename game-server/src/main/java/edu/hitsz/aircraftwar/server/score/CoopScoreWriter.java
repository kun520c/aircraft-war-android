package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.battle.MatchResult;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

/** 仅交付已结算的比赛。一个写线程，最多 64 场排队，每次尝试单独开启事务。 */
@Component
public class CoopScoreWriter implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(CoopScoreWriter.class);
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), Thread.ofPlatform().daemon().name("coop-score-writer").factory());
    private final ScoreService scores;
    private final MeterRegistry metrics;
    private volatile String activeMatch;

    public CoopScoreWriter(ScoreService scores, MeterRegistry metrics) {
        this.scores = scores;
        this.metrics = metrics;
    }

    public void submit(MatchResult result) {
        if (!result.leaderboardEligible()) return;
        try {
            worker.execute(new Delivery(result));
        } catch (RejectedExecutionException rejected) {
            failed(result, worker.isShutdown() ? "closed" : "queue_full", rejected);
        }
    }

    private final class Delivery implements Runnable {
        final MatchResult result;

        Delivery(MatchResult result) { this.result = result; }

        @Override public void run() {
            activeMatch = result.matchId();
            try {
                for (int attempt = 1; attempt <= 3; attempt++) {
                    try {
                        scores.saveCoop(result);
                        count("committed");
                        return;
                    } catch (TransientDataAccessException | DataAccessResourceFailureException
                            | RecoverableDataAccessException | TransactionException failure) {
                        if (attempt == 3) {
                            failed(result, "exhausted", failure);
                            return;
                        }
                        count("retry");
                        log.warn("COOP retry match={} attempt={} cause={}", result.matchId(), attempt,
                                failure.getClass().getSimpleName());
                        Thread.sleep(250L * attempt);
                    }
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                failed(result, "interrupted", stopped);
            } catch (RuntimeException permanent) {
                failed(result, "permanent", permanent);
            } finally {
                activeMatch = null;
            }
        }
    }

    private void count(String status) {
        metrics.counter("aircraft.score.delivery", "status", status).increment();
    }

    private void failed(MatchResult result, String status, Exception cause) {
        count(status);
        log.error("COOP save unconfirmed match={} status={} cause={}", result.matchId(), status,
                cause.getClass().getSimpleName());
    }

    @PreDestroy
    @Override public void close() {
        worker.shutdown();
        try {
            if (worker.awaitTermination(5, TimeUnit.SECONDS)) return;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        for (Runnable pending : worker.shutdownNow()) {
            failed(((Delivery) pending).result, "shutdown_pending", new RejectedExecutionException());
        }
        if (activeMatch != null) log.error("COOP shutdown with unconfirmed in-flight match={}", activeMatch);
    }
}
