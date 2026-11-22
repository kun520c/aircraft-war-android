package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.battle.MatchResult;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

class CoopScoreWriterTest {
    private final ScoreService scores = mock(ScoreService.class);
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    @Test
    void temporaryFailureRetriesPermanentFailureStopsAndOutageExhaustsThreeAttempts() {
        var eventual = result();
        var exhausted = result();
        var invalid = result();
        doThrow(new DataAccessResourceFailureException("offline")).doNothing().when(scores).saveCoop(eventual);
        doThrow(new DataAccessResourceFailureException("offline")).when(scores).saveCoop(exhausted);
        doThrow(new DataIntegrityViolationException("invalid")).when(scores).saveCoop(invalid);
        try (var writer = new CoopScoreWriter(scores, metrics)) {
            writer.submit(eventual);
            writer.submit(exhausted);
            writer.submit(invalid);
        }
        verify(scores, times(2)).saveCoop(eventual);
        verify(scores, times(3)).saveCoop(exhausted);
        verify(scores).saveCoop(invalid);
        assertThat(count("committed")).isOne();
        assertThat(count("retry")).isEqualTo(3);
        assertThat(count("exhausted")).isOne();
        assertThat(count("permanent")).isOne();
    }

    @Test
    void fullQueueReportsExactRejectedDeliveryAndOrderlyCloseDrainsEverythingAdmitted() throws Exception {
        var active = result();
        var rejected = result();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(invocation -> { entered.countDown(); release.await(); return null; }).when(scores).saveCoop(active);
        var writer = new CoopScoreWriter(scores, metrics);
        try {
            writer.submit(active);
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 64; i++) writer.submit(result());
            writer.submit(rejected);
            assertThat(count("queue_full")).isOne();
            verify(scores, never()).saveCoop(rejected);
        } finally {
            release.countDown();
            writer.close();
        }
        assertThat(count("committed")).isEqualTo(65);
        writer.submit(rejected);
        assertThat(count("closed")).isOne();
    }

    @Test
    void shutdownDeadlineIdentifiesQueuedAndInFlightWork() throws Exception {
        var active = result();
        var waiting = result();
        var entered = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            try {
                gate.await();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new DataAccessResourceFailureException("interrupted write", stopped);
            }
            return null;
        }).when(scores).saveCoop(active);
        var writer = new CoopScoreWriter(scores, metrics);
        try {
            writer.submit(active);
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            writer.submit(waiting);
            writer.close();
            await().atMost(Duration.ofSeconds(2)).untilAsserted(() -> assertThat(count("interrupted")).isOne());
            assertThat(count("shutdown_pending")).isOne();
            verify(scores, never()).saveCoop(waiting);
            assertThat(count("committed")).isZero();
        } finally {
            gate.countDown();
            writer.close();
        }
    }

    private double count(String status) {
        return metrics.counter("aircraft.score.delivery", "status", status).count();
    }

    private MatchResult result() {
        return new MatchResult(UUID.randomUUID().toString(), "EASY", MatchResult.EndReason.TIME_LIMIT,
                MatchResult.Outcome.COMPLETED, 80, Instant.now(), true, List.of(), null);
    }
}
