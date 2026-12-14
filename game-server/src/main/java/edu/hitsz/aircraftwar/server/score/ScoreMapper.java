package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.server.battle.MatchResult;
import edu.hitsz.aircraftwar.server.score.ScoreService.Mode;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ScoreMapper {
    void insertSolo(@Param("player") String player, @Param("upload") ScoreService.SoloUpload upload);

    ScoreView solo(@Param("player") String player, @Param("match") String match);

    List<String> lockPlayers(@Param("host") String host, @Param("partner") String partner);

    void insertCoop(@Param("result") MatchResult result, @Param("player") String player,
            @Param("score") int score, @Param("slot") int slot);

    List<ScoreView> leaderboard(@Param("mode") Mode mode, @Param("difficulty") Difficulty difficulty,
            @Param("offset") int offset, @Param("size") int size);

    List<ScoreView> history(@Param("player") String player, @Param("mode") Mode mode,
            @Param("difficulty") Difficulty difficulty, @Param("offset") int offset, @Param("size") int size);
}
