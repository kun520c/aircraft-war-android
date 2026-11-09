package edu.hitsz.dao;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScoreDaoImplTest {
    @TempDir Path data;

    @Test
    void eachDifficultyPersistsSortsAndDeletesOnlyItsOwnScores() {
        for (String difficulty : List.of("EASY", "MEDIUM", "HARD")) {
            ScoreDao dao = new ScoreDaoImpl(data, difficulty);
            dao.doAdd(new ScoreRecord(0, "玩家,一", 12, LocalDateTime.of(2026, 4, 1, 10, 11)));
            dao.doAdd(new ScoreRecord("Top " + difficulty, 100));
        }

        for (String difficulty : List.of("EASY", "MEDIUM", "HARD")) {
            ScoreDao dao = new ScoreDaoImpl(data, difficulty);
            List<ScoreRecord> records = dao.getAllRecords();
            assertEquals(2, records.size());
            assertEquals("Top " + difficulty, records.get(0).getPlayerName());
            assertEquals(1, records.get(0).getRank());
            assertEquals("玩家,一", records.get(1).getPlayerName());
            assertEquals("2026-04-01 10:11:00", records.get(1).getTime());
        }

        new ScoreDaoImpl(data, "MEDIUM").doDelete(1);
        assertEquals("玩家,一", new ScoreDaoImpl(data, "MEDIUM").getAllRecords().get(0).getPlayerName());
        assertEquals(2, new ScoreDaoImpl(data, "EASY").getAllRecords().size());
        assertEquals(2, new ScoreDaoImpl(data, "HARD").getAllRecords().size());
    }

    @Test
    void malformedLinesDoNotPreventReadingValidExistingScores() throws Exception {
        Files.writeString(data.resolve("leaderboard_EASY.txt"),
                "broken\nInvalid,abc,2026-04-01 10:11:00\nInvalid,10,no-date\nExisting,20,2026-04-01 10:11:00\n");
        List<ScoreRecord> records = new ScoreDaoImpl(data, "EASY").getAllRecords();
        assertEquals(1, records.size());
        assertEquals("Existing", records.get(0).getPlayerName());
    }
}
