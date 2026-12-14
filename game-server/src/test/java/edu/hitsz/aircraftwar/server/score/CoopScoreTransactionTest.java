package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import edu.hitsz.aircraftwar.server.battle.MatchResult;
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
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.*;

class CoopScoreTransactionTest extends MySqlIntegrationTest {
    @Autowired ScoreService scores;

    private UUID player(String name) throws Exception {
        return UUID.fromString(value(createGuest(name), "playerId"));
    }

    private MatchResult result() throws Exception {
        var a = new PlayerResult(player("transaction_a"), 40);
        var b = new PlayerResult(player("transaction_b"), 110);
        return new MatchResult("123456", UUID.randomUUID().toString(), "MEDIUM", "BOSS_DEFEATED",
                158, clock.millis(), List.of(a, b));
    }

    private List<java.util.Map<String, Object>> saved(MatchResult match) {
        return jdbc.queryForList("SELECT * FROM match_score WHERE match_id=? ORDER BY coop_slot", match.matchId());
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
        var rows = saved(match);
        assertThat(rows).hasSize(2);
        for (int i = 0; i < 2; i++) {
            assertThat(rows.get(i).get("player_id")).isEqualTo(match.players().get(i).playerId().toString());
            assertThat(rows.get(i).get("score")).isEqualTo(match.players().get(i).score());
        }
        assertThatThrownBy(() -> scores.saveCoop(match)).isInstanceOf(DuplicateKeyException.class);
        assertThat(saved(match)).isEqualTo(rows);
    }

    @Test
    void concurrentTransactionsDeduplicateAndChangedResultOrRosterCannotReplaceEitherSeat() throws Exception {
        var match = result();
        var gate = new CountDownLatch(1);
        var jobs = new ArrayList<Future<Boolean>>();
        try (var pool = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) jobs.add(pool.submit(() -> {
                gate.await();
                try {
                    scores.saveCoop(match);
                    return true;
                } catch (DuplicateKeyException duplicate) {
                    return false;
                }
            }));
            gate.countDown();
            int inserted = 0;
            for (var job : jobs) if (job.get(12, TimeUnit.SECONDS)) inserted++;
            assertThat(inserted).isOne();
        }
        var original = saved(match);
        assertThat(original).hasSize(2);
        var a = match.players().getFirst();
        var b = match.players().getLast();
        // 两个唯一键分别约束玩家和席位，换人或换顺序都不能写入第三条。
        var c = new PlayerResult(player("transaction_c"), 40);
        var d = new PlayerResult(player("transaction_d"), 110);
        for (var changed : List.of(copy(match, List.of(b, a), 158), copy(match, List.of(c, d), 158), copy(match, List.of(c, b), 158),
                copy(match, List.of(a, b), 159), copy(match, List.of(new PlayerResult(a.playerId(), 41), b), 158),
                new MatchResult(match.roomId(), match.matchId(), "HARD", match.reason(), 158, match.endedAtMs(), match.players()),
                new MatchResult(match.roomId(), match.matchId(), "MEDIUM", "ALL_PLAYERS_DOWN", 158, match.endedAtMs(), match.players()),
                new MatchResult(match.roomId(), match.matchId(), "MEDIUM", match.reason(), 158, match.endedAtMs()+1, match.players()))) {
            assertThatThrownBy(() -> scores.saveCoop(changed)).isInstanceOf(DuplicateKeyException.class);
        }
        var aborted = new MatchResult("123456", UUID.randomUUID().toString(), "MEDIUM", "LEFT",
                158, match.endedAtMs(), match.players());
        scores.saveCoop(aborted);
        assertThat(saved(match)).isEqualTo(original);
        assertThat(count("match_score")).isEqualTo(2);
    }

    private MatchResult copy(MatchResult match, List<PlayerResult> players, long tick) {
        return new MatchResult(match.roomId(), match.matchId(), match.difficulty(), match.reason(), tick, match.endedAtMs(), players);
    }
}
