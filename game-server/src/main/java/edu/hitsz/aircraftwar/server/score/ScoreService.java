package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.http.ApiException;
import edu.hitsz.aircraftwar.server.battle.MatchResult;
import edu.hitsz.aircraftwar.server.battle.MatchResult.PlayerResult;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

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
        // 已删除的同键记录也参与对比，给客户端原回执并保持隐藏。
        ScoreView saved = mapper.solo(player, upload.clientMatchId());
        if (saved == null) throw new IllegalStateException("Missing saved SOLO score");
        if (!saved.difficulty().equals(upload.difficulty()) || saved.score() != upload.score()
                || saved.finishedAtMs() != upload.finishedAtMs()) {
            throw new ApiException(ApiException.Code.SCORE_CONFLICT);
        }
        return new Receipt(saved.id(), created);
    }

    public void deleteSolo(UUID playerId, long recordId) {
        if (mapper.hideSolo(playerId.toString(), recordId) == 0) {
            throw new ApiException(ApiException.Code.SCORE_NOT_FOUND);
        }
    }

    /** 固定席位和插入顺序。同一事务内，第二次插入的任何失败均回滚第一条。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 5)
    public void saveCoop(MatchResult result) {
        if (!result.leaderboardEligible()) return;
        PlayerResult first = result.players().getFirst();
        PlayerResult second = result.players().getLast();
        // 与旧库按 Java UUID 比较的固定席位保持一致。
        if (first.playerId().compareTo(second.playerId()) > 0) {
            PlayerResult swap = first;
            first = second;
            second = swap;
        }
        // 并发重放在写唯一索引前排队。两局有重叠成员时也按同一顺序拿行锁。
        mapper.lockGuest(first.playerId().toString());
        mapper.lockGuest(second.playerId().toString());
        try {
            insertMember(result, first, 1);
        } catch (DuplicateKeyException replay) {
            var saved = mapper.coop(result.matchId());
            if (saved.size() != 2 || !sameMember(result, first, saved.get(0))
                    || !sameMember(result, second, saved.get(1))) {
                throw new ApiException(ApiException.Code.SCORE_CONFLICT);
            }
            return;
        }
        insertMember(result, second, 2);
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

    public List<ScoreView> leaderboard(String mode, String difficulty, int offset, int size) {
        return mapper.leaderboard(mode, difficulty, offset, size);
    }

    public List<ScoreView> history(UUID playerId, String mode, String difficulty, int offset, int size) {
        return mapper.history(playerId.toString(), mode, difficulty, offset, size);
    }
}
