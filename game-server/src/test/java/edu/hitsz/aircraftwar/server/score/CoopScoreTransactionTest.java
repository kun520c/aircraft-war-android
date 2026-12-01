package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.http.ApiException;
import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import edu.hitsz.aircraftwar.server.battle.MatchResult;
import edu.hitsz.aircraftwar.server.battle.MatchResult.EndReason;
import edu.hitsz.aircraftwar.server.battle.MatchResult.PlayerResult;
import java.net.http.HttpRequest.BodyPublishers;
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

class CoopScoreTransactionTest extends MySqlIntegrationTest {
    @Autowired ScoreService scores;
    @Autowired ScoreMapper mapper;

    private UUID player(String name) throws Exception {
        return UUID.fromString(value(createGuest(name), "playerId"));
    }

    private MatchResult result() throws Exception {
        var a = new PlayerResult(player("transaction_a"), 40);
        var b = new PlayerResult(player("transaction_b"), 110);
        return new MatchResult(UUID.randomUUID().toString(), "MEDIUM", EndReason.BOSS_DEFEATED,
                158, clock.millis(), List.of(a, b));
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
        scores.saveCoop(copy(match, List.of(b, a), match.finalTick()));
        // 历史贡献可以保留，重放只比较现行成绩内容。
        jdbc.update("UPDATE match_score SET boss_damage=60, boss_killer=FALSE WHERE match_id=?", match.matchId());
        scores.saveCoop(match);
        var c = new PlayerResult(player("transaction_c"), 40);
        var d = new PlayerResult(player("transaction_d"), 110);
        for (var changed : List.of(copy(match, List.of(c, d), 158), copy(match, List.of(c, b), 158),
                copy(match, List.of(a, b), 159), copy(match, List.of(new PlayerResult(a.playerId(), 41), b), 158),
                new MatchResult(match.matchId(), "HARD", match.reason(), 158, match.endedAtMs(), match.players()),
                new MatchResult(match.matchId(), "MEDIUM", EndReason.ALL_PLAYERS_DOWN, 158, match.endedAtMs(), match.players()),
                new MatchResult(match.matchId(), "MEDIUM", match.reason(), 158, match.endedAtMs()+1, match.players()))) {
            assertThatThrownBy(() -> scores.saveCoop(changed)).isInstanceOfSatisfying(ApiException.class,
                    failure -> assertThat(failure.code).isEqualTo(ApiException.Code.SCORE_CONFLICT));
        }
        var aborted = new MatchResult(UUID.randomUUID().toString(), "MEDIUM", EndReason.LEFT,
                158, match.endedAtMs(), match.players());
        scores.saveCoop(aborted);
        assertThat(mapper.coop(match.matchId())).isEqualTo(original);
        assertThat(count("match_score")).isEqualTo(2);
    }

    @Test
    void ownerCannotDeleteACoopSeatAndTheTwoRowsStillReplayTogether() throws Exception {
        var guest = createGuest("coop_owner");
        String playerId = value(guest, "playerId");
        var match = new MatchResult(UUID.randomUUID().toString(), "MEDIUM", EndReason.BOSS_DEFEATED,
                158, clock.millis(), List.of(new PlayerResult(UUID.fromString(playerId), 40),
                        new PlayerResult(player("coop_partner"), 110)));
        scores.saveCoop(match);
        var original = mapper.coop(match.matchId());
        assertThat(original).hasSize(2);
        long seat = original.stream().filter(row -> row.playerId().equals(playerId)).findFirst().orElseThrow().id();

        error(send("/api/v2/me/matches/" + seat, "DELETE", BodyPublishers.noBody(),
                "Authorization", "Bearer " + value(guest, "guestToken")), 404, "SCORE_NOT_FOUND");
        assertThatThrownBy(() -> jdbc.update("UPDATE match_score SET deleted=TRUE WHERE id=?", seat))
                .isInstanceOf(DataAccessException.class).hasStackTraceContaining("ck_score_deleted");

        scores.saveCoop(match);
        assertThat(mapper.coop(match.matchId())).isEqualTo(original);
        assertThat(scores.leaderboard("COOP", "MEDIUM", 0, 20)).containsExactlyInAnyOrderElementsOf(original);
    }

    private MatchResult copy(MatchResult match, List<PlayerResult> players, long tick) {
        return new MatchResult(match.matchId(), match.difficulty(), match.reason(), tick, match.endedAtMs(), players);
    }
}
