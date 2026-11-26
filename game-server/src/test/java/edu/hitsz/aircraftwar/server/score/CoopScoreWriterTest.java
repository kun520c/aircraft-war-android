package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.battle.MatchResult;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CoopScoreWriterTest {
    private final ScoreService scores = mock(ScoreService.class);

    @Test
    void temporaryFailureRetriesPermanentFailureStopsAndOutageExhaustsThreeAttempts() {
        var eventual = result();
        var exhausted = result();
        var invalid = result();
        doThrow(new DataAccessResourceFailureException("offline")).doNothing().when(scores).saveCoop(eventual);
        doThrow(new DataAccessResourceFailureException("offline")).when(scores).saveCoop(exhausted);
        doThrow(new DataIntegrityViolationException("invalid")).when(scores).saveCoop(invalid);
        try (var writer = new CoopScoreWriter(scores)) {
            writer.submit(eventual);
            writer.submit(exhausted);
            writer.submit(invalid);
        }
        verify(scores, times(2)).saveCoop(eventual);
        verify(scores, times(3)).saveCoop(exhausted);
        verify(scores).saveCoop(invalid);
    }

    @Test
    void fullQueueReportsExactRejectedDeliveryAndOrderlyCloseDrainsEverythingAdmitted() throws Exception {
        var active = result();
        var rejected = result();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(invocation -> { entered.countDown(); release.await(); return null; }).when(scores).saveCoop(active);
        var writer = new CoopScoreWriter(scores);
        try {
            writer.submit(active);
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 16; i++) writer.submit(result());
            writer.submit(rejected);
            verify(scores, never()).saveCoop(rejected);
        } finally {
            release.countDown();
            writer.close();
        }
        verify(scores, times(17)).saveCoop(any());
        writer.submit(rejected);
        verify(scores, never()).saveCoop(rejected);
    }

    private MatchResult result() {
        return new MatchResult(UUID.randomUUID().toString(), "EASY", MatchResult.EndReason.TIME_LIMIT,
                80, System.currentTimeMillis(), List.of(new MatchResult.PlayerResult(UUID.randomUUID(), 40),
                new MatchResult.PlayerResult(UUID.randomUUID(), 70)));
    }
}
