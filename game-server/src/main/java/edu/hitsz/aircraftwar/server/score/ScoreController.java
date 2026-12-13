package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.server.guest.GuestService;
import edu.hitsz.aircraftwar.server.score.ScoreService.Mode;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 公开榜按模式和难度查询。上传和个人历史只使用请求头认证出的玩家编号。 */
@RestController
@RequestMapping("/api/v2")
public class ScoreController {
    private final ScoreService scores;
    private final GuestService guests;

    ScoreController(ScoreService scores, GuestService guests) {
        this.scores = scores;
        this.guests = guests;
    }

    @PostMapping("/scores/solo")
    public ResponseEntity<ScoreService.Receipt> upload(
            @RequestHeader(value = "Authorization", required = false) List<String> authorization,
            @RequestBody ScoreService.SoloUpload upload) {
        var player = guests.require(authorization);
        var receipt = scores.saveSolo(player.playerId(), upload);
        return ResponseEntity.status(receipt.created() ? 201 : 200).body(receipt);
    }

    @GetMapping("/leaderboards")
    public List<ScoreView> leaderboard(@RequestParam Mode mode, @RequestParam Difficulty difficulty,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return scores.leaderboard(mode, difficulty, page, size);
    }

    @GetMapping("/me/matches")
    public List<ScoreView> history(
            @RequestHeader(value = "Authorization", required = false) List<String> authorization,
            @RequestParam(required = false) Mode mode, @RequestParam(required = false) Difficulty difficulty,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        var player = guests.require(authorization);
        return scores.history(player.playerId(), mode, difficulty, page, size);
    }
}
