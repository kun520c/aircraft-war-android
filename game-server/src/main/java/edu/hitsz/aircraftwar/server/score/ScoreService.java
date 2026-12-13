package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.http.ApiException;
import edu.hitsz.aircraftwar.server.battle.MatchResult;
import edu.hitsz.aircraftwar.server.battle.MatchResult.PlayerResult;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** HTTP 只补传单机成绩。联机两席只能由 CoopScoreWriter 用服务端终局写入。 */
@Service
public class ScoreService {
    private static final Pattern CLIENT_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    static final Set<String> DIFFICULTIES = Set.of("EASY", "MEDIUM", "HARD");

    public record SoloUpload(String clientMatchId, String difficulty, int score, long finishedAtMs) { }
    public record Receipt(long recordId, boolean created) { }

    private final ScoreMapper mapper;
    private final Clock clock;

    ScoreService(ScoreMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt saveSolo(UUID playerId, SoloUpload upload) {
        if (!CLIENT_ID.matcher(upload.clientMatchId()).matches() || !DIFFICULTIES.contains(upload.difficulty())
                || upload.score() < 0 || upload.finishedAtMs() <= 0
                || upload.finishedAtMs() > clock.instant().plus(Duration.ofMinutes(5)).toEpochMilli()) {
            throw new ApiException(ApiException.Code.INVALID_REQUEST);
        }
        String player = playerId.toString();
        mapper.lockGuest(player);
        boolean created = true;
        try {
            mapper.insertSolo(player, upload);
        } catch (DuplicateKeyException alreadySaved) {
            created = false;
        }
        ScoreView saved = mapper.solo(player, upload.clientMatchId());
        if (saved == null) throw new IllegalStateException("Missing saved SOLO score");
        if (!saved.difficulty().equals(upload.difficulty()) || saved.score() != upload.score()
                || saved.finishedAtMs() != upload.finishedAtMs()) {
            throw new ApiException(ApiException.Code.SCORE_CONFLICT);
        }
        return new Receipt(saved.id(), created);
    }

    /** 两个玩家同一事务。只有第一条已存在才核对整局，第二条插入失败必须回滚第一条。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 5)
    public void saveCoop(MatchResult result) {
        if (!result.leaderboardEligible()) return;
        // 仅为数据库排序，保留 ENDED 里的房主顺序。所有对局按 Java UUID 顺序加锁，避免交叉等待。
        var seats = new ArrayList<>(result.players());
        seats.sort(Comparator.comparing(PlayerResult::playerId));
        for (var seat : seats) mapper.lockGuest(seat.playerId().toString());
        try {
            insertMember(result, seats.getFirst(), 1);
        } catch (DuplicateKeyException replay) {
            var saved = mapper.coop(result.matchId());
            if (saved.size() != 2 || !sameMember(result, seats.getFirst(), saved.getFirst())
                    || !sameMember(result, seats.getLast(), saved.getLast())) {
                throw new ApiException(ApiException.Code.SCORE_CONFLICT);
            }
            return;
        }
        insertMember(result, seats.getLast(), 2);
    }

    private void insertMember(MatchResult result, PlayerResult member, int slot) {
        mapper.insertCoop(result, member.playerId().toString(), member.score(), slot, result.outcome());
    }

    private boolean sameMember(MatchResult result, PlayerResult member, ScoreView row) {
        return row.playerId().equals(member.playerId().toString()) && row.score() == member.score()
                && row.difficulty().equals(result.difficulty()) && row.finishedAtMs() == result.endedAtMs()
                && row.leaderboardEligible() == result.leaderboardEligible() && row.outcome().equals(result.outcome())
                && row.reason().equals(result.reason().name()) && row.finalTick() == result.finalTick();
    }
}
