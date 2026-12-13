package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.server.battle.MatchResult;
import edu.hitsz.aircraftwar.server.http.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 单机成绩来自本人上传，联机成绩只取服务端的终局。两种模式共用榜单和历史查询。 */
@Service
public class ScoreService {
    public enum Mode { SOLO, COOP }
    public record SoloUpload(String clientMatchId, Difficulty difficulty, Integer score, Long finishedAtMs) { }
    public record Receipt(long recordId, boolean created) { }

    private final ScoreMapper mapper;
    private final Clock clock;

    ScoreService(ScoreMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    /** 手机可能重复补传。同一玩家同一局只插入一次，重复请求返回原记录编号。 */
    @Transactional
    public Receipt saveSolo(UUID playerId, SoloUpload upload) {
        if (upload.clientMatchId() == null || !upload.clientMatchId().matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
                || upload.difficulty() == null || upload.score() == null || upload.score() < 0
                || upload.finishedAtMs() == null || upload.finishedAtMs() <= 0
                || upload.finishedAtMs() > clock.millis() + Duration.ofMinutes(5).toMillis()) {
            throw new ApiException(ApiException.Code.INVALID_REQUEST);
        }
        String player = playerId.toString();
        boolean created = true;
        try {
            mapper.insertSolo(player, upload);
        } catch (DuplicateKeyException alreadySaved) {
            created = false;
        }
        ScoreView saved = mapper.solo(player, upload.clientMatchId());
        if (!saved.difficulty().equals(upload.difficulty().name()) || saved.score() != upload.score()
                || saved.finishedAtMs() != upload.finishedAtMs()) {
            throw new ApiException(ApiException.Code.SCORE_CONFLICT);
        }
        return new Receipt(saved.id(), created);
    }

    /** RoomService 在后台调用。按房主、队友顺序各插一行，任何一行失败都会回滚整局。 */
    @Transactional
    public void saveCoop(MatchResult result) {
        if (!result.isLeaderboardEligible()) return;
        // 同一局并发写入时先按固定顺序锁住两个游客，避免插入两席时互相等待。
        var players = result.players();
        mapper.lockPlayers(players.getFirst().playerId().toString(), players.getLast().playerId().toString());
        int slot = 1;
        for (var player : players) {
            mapper.insertCoop(result, player.playerId().toString(), player.score(), slot++);
        }
    }

    public List<ScoreView> leaderboard(Mode mode, Difficulty difficulty, int page, int size) {
        return mapper.leaderboard(mode, difficulty, offset(page, size), size);
    }

    public List<ScoreView> history(UUID player, Mode mode, Difficulty difficulty, int page, int size) {
        return mapper.history(player.toString(), mode, difficulty, offset(page, size), size);
    }

    private int offset(int page, int size) {
        if (page < 0 || page > 10_000 || size < 1 || size > 100) {
            throw new ApiException(ApiException.Code.INVALID_REQUEST);
        }
        return page * size;
    }
}
