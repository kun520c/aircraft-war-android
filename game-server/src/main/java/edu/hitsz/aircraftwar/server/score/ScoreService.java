package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.auth.AuthFailure;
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
            throw new AuthFailure(AuthFailure.Code.INVALID_REQUEST);
        }
        String player = playerId.toString();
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
            throw new AuthFailure(AuthFailure.Code.SCORE_CONFLICT);
        }
        return new Receipt(saved.id(), created);
    }

    public List<ScoreView> leaderboard(String mode, String difficulty, int offset, int size) {
        return mapper.leaderboard(mode, difficulty, offset, size);
    }

    public List<ScoreView> history(UUID playerId, String mode, String difficulty, int offset, int size) {
        return mapper.history(playerId.toString(), mode, difficulty, offset, size);
    }
}
