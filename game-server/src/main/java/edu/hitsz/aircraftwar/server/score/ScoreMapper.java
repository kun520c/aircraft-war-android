package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.battle.MatchResult;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ScoreMapper {
    void insertSolo(@Param("player") String player, @Param("upload") ScoreService.SoloUpload upload);

    ScoreView solo(@Param("player") String player, @Param("match") String match);

    void insertCoop(@Param("result") MatchResult result, @Param("member") MatchResult.PlayerResult member,
            @Param("player") String player, @Param("slot") int slot, @Param("time") long finishedAtMs,
            @Param("killer") boolean killer);

    List<ScoreView> coop(@Param("match") String match);

    List<ScoreView> leaderboard(@Param("mode") String mode, @Param("difficulty") String difficulty,
            @Param("offset") int offset, @Param("size") int size);

    List<ScoreView> history(@Param("player") String player, @Param("mode") String mode,
            @Param("difficulty") String difficulty, @Param("offset") int offset, @Param("size") int size);
}
