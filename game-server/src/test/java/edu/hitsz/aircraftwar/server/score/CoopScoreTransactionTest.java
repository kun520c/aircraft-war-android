package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.auth.AuthFailure;
import edu.hitsz.aircraftwar.server.auth.AuthHttpTestSupport;
import edu.hitsz.aircraftwar.server.battle.MatchResult;
import edu.hitsz.aircraftwar.server.battle.MatchResult.EndReason;
import edu.hitsz.aircraftwar.server.battle.MatchResult.Outcome;
import edu.hitsz.aircraftwar.server.battle.MatchResult.PlayerResult;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

import static org.assertj.core.api.Assertions.*;

class CoopScoreTransactionTest extends AuthHttpTestSupport {
    @Autowired ScoreService scores;
    @Autowired ScoreMapper mapper;

    private UUID player(String name) throws Exception {
        return UUID.fromString(value(register(name), "playerId"));
    }

    private MatchResult result() throws Exception {
        var a = new PlayerResult(player("transaction_a"), 40, 60);
        var b = new PlayerResult(player("transaction_b"), 110, 120);
        return new MatchResult(UUID.randomUUID().toString(), "MEDIUM", EndReason.BOSS_DEFEATED, Outcome.VICTORY,
                158, clock.instant(), true, List.of(a, b), b.playerId());
    }

    @Test
    void failureInSecondInsertRollsBackFirstRowAndBothCanBeRetried() throws Exception {
        var match = result();
        jdbc.execute("ALTER TABLE match_score ADD CONSTRAINT ck_test_second CHECK (coop_slot <> 2)");
        try {
            assertThatThrownBy(() -> scores.saveCoop(match)).isInstanceOf(DataAccessException.class)
                    .hasStackTraceContaining("ck_test_second");
            assertThat(count("match_score")).isZero();
        } finally {
            jdbc.execute("ALTER TABLE match_score DROP CHECK ck_test_second");
        }
        scores.saveCoop(match);
        List<ScoreView> rows = mapper.coop(match.matchId());
        assertThat(rows).hasSize(2);
        scores.saveCoop(match);
        assertThat(mapper.coop(match.matchId())).isEqualTo(rows);
        System.out.println("B10 second INSERT rejected: rollback rows=0, retry rows=2, replay ids=" +
                rows.stream().map(ScoreView::id).toList());
    }

    @Test
    void concurrentTransactionsDeduplicateAndChangedResultOrRosterCannotReplaceEitherSeat() throws Exception {
        var match = result();
        var gate = new CountDownLatch(1);
        var jobs = new ArrayList<Future<?>>();
        try (var pool = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) jobs.add(pool.submit(() -> {
                gate.await();
                scores.saveCoop(match);
                return null;
            }));
            gate.countDown();
            for (var job : jobs) job.get(12, TimeUnit.SECONDS);
        }
        var original = mapper.coop(match.matchId());
        assertThat(original).hasSize(2);
        var a = match.players().getFirst();
        var b = match.players().getLast();
        // 玩家排列顺序不影响同一份成绩，替换两人也不能给同场增加第三个席位。
        scores.saveCoop(copy(match, List.of(b, a), match.finalTick(), b.playerId()));
        var c = new PlayerResult(player("transaction_c"), 40, 60);
        var d = new PlayerResult(player("transaction_d"), 110, 120);
        for (var changed : List.of(copy(match, List.of(c, d), 158, d.playerId()),
                copy(match, List.of(c, b), 158, b.playerId()), copy(match, List.of(a, b), 159, b.playerId()),
                copy(match, List.of(a, b), 158, a.playerId()),
                copy(match, List.of(new PlayerResult(a.playerId(), 41, 60), b), 158, b.playerId()),
                copy(match, List.of(a, new PlayerResult(b.playerId(), 110, 121)), 158, b.playerId()),
                new MatchResult(match.matchId(), "HARD", match.reason(), match.outcome(), 158, match.endedAt(),
                        true, match.players(), b.playerId()),
                new MatchResult(match.matchId(), "MEDIUM", EndReason.ALL_PLAYERS_DOWN, Outcome.DEFEAT, 158,
                        match.endedAt().plusMillis(1), true, match.players(), null))) {
            assertThatThrownBy(() -> scores.saveCoop(changed)).isInstanceOfSatisfying(AuthFailure.class,
                    failure -> assertThat(failure.code()).isEqualTo(AuthFailure.Code.SCORE_CONFLICT));
        }
        var aborted = new MatchResult(UUID.randomUUID().toString(), "MEDIUM", EndReason.CANCELLED, Outcome.ABORTED,
                158, match.endedAt(), false, match.players(), null);
        scores.saveCoop(aborted);
        assertThat(mapper.coop(match.matchId())).isEqualTo(original);
        assertThat(count("match_score")).isEqualTo(2);
    }

    private MatchResult copy(MatchResult match, List<PlayerResult> players, long tick, UUID killer) {
        return new MatchResult(match.matchId(), match.difficulty(), match.reason(), match.outcome(),
                tick, match.endedAt(), true, players, killer);
    }
}
