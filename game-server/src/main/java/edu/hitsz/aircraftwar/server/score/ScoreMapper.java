package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.battle.MatchResult;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ScoreMapper {
    String lockGuest(@Param("player") String player);

    void insertSolo(@Param("player") String player, @Param("upload") ScoreService.SoloUpload upload);

    ScoreView solo(@Param("player") String player, @Param("match") String match);

    int hideSolo(@Param("player") String player, @Param("id") long id);

    void insertCoop(@Param("result") MatchResult result, @Param("player") String player,
            @Param("score") int score, @Param("slot") int slot, @Param("outcome") String outcome);

    List<ScoreView> coop(@Param("match") String match);

    List<ScoreView> leaderboard(@Param("mode") String mode, @Param("difficulty") String difficulty,
            @Param("offset") int offset, @Param("size") int size);

    List<ScoreView> history(@Param("player") String player, @Param("mode") String mode,
            @Param("difficulty") String difficulty, @Param("offset") int offset, @Param("size") int size);
}
