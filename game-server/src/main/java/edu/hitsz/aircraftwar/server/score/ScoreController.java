package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.guest.GuestService;
import edu.hitsz.aircraftwar.server.http.ApiException;
import edu.hitsz.aircraftwar.server.http.JsonBody;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v2")
public class ScoreController {
    private static final Set<String> SOLO_FIELDS = Set.of("clientMatchId", "difficulty", "score", "finishedAtMs");
    private static final Set<String> QUERY_FIELDS = Set.of("mode", "difficulty", "page", "size");
    private final ScoreService scores;
    private final JsonBody reader;
    private final GuestService guests;

    ScoreController(ScoreService scores, JsonBody reader, GuestService guests) {
        this.scores = scores;
        this.reader = reader;
        this.guests = guests;
    }

    @PostMapping("/scores/solo")
    public ResponseEntity<ScoreService.Receipt> upload(HttpServletRequest request) {
        if (request.getQueryString() != null) throw invalid();
        var player = guests.require(Collections.list(request.getHeaders("Authorization")));
        var body = reader.readObject(request, 2048, SOLO_FIELDS);
        var score = body.get("score");
        var time = body.get("finishedAtMs");
        if (!body.get("clientMatchId").isTextual() || !body.get("difficulty").isTextual()
                || !score.isIntegralNumber() || !score.canConvertToInt()
                || !time.isIntegralNumber() || !time.canConvertToLong()) throw invalid();
        var input = new ScoreService.SoloUpload(body.get("clientMatchId").textValue(),
                body.get("difficulty").textValue(), score.intValue(), time.longValue());
        var receipt = scores.saveSolo(player.playerId(), input);
        return ResponseEntity.status(receipt.created() ? 201 : 200).body(receipt);
    }

    @GetMapping("/leaderboards")
    public List<ScoreView> leaderboard(HttpServletRequest request) {
        Query q = query(request);
        if (q.mode == null || q.difficulty == null) throw invalid();
        return scores.leaderboard(q.mode, q.difficulty, q.offset, q.size);
    }

    @GetMapping("/me/matches")
    public List<ScoreView> history(HttpServletRequest request) {
        Query q = query(request);
        var player = guests.require(Collections.list(request.getHeaders("Authorization")));
        return scores.history(player.playerId(), q.mode, q.difficulty, q.offset, q.size);
    }

    @DeleteMapping("/me/matches/{recordId}")
    public ResponseEntity<Void> delete(@PathVariable("recordId") String recordId, HttpServletRequest request) {
        var player = guests.require(Collections.list(request.getHeaders("Authorization")));
        if (request.getQueryString() != null || request.getContentLengthLong() > 0
                || request.getHeader("Transfer-Encoding") != null || !recordId.matches("[1-9][0-9]{0,18}")) {
            throw invalid();
        }
        long id;
        try {
            id = Long.parseLong(recordId);
        } catch (NumberFormatException overflow) {
            throw invalid();
        }
        scores.deleteSolo(player.playerId(), id);
        return ResponseEntity.noContent().build();
    }

    private record Query(String mode, String difficulty, int offset, int size) { }

    private static Query query(HttpServletRequest request) {
        for (var entry : request.getParameterMap().entrySet()) {
            if (!QUERY_FIELDS.contains(entry.getKey()) || entry.getValue().length != 1) throw invalid();
        }
        String mode = request.getParameter("mode");
        String difficulty = request.getParameter("difficulty");
        if (mode != null && !Set.of("SOLO", "COOP").contains(mode)) throw invalid();
        if (difficulty != null && !ScoreService.DIFFICULTIES.contains(difficulty)) throw invalid();
        int page = number(request.getParameter("page"), 0, 0, 10_000);
        int size = number(request.getParameter("size"), 20, 1, 100);
        return new Query(mode, difficulty, page * size, size);
    }

    private static int number(String input, int fallback, int min, int max) {
        if (input == null) return fallback;
        if (!input.matches("[0-9]{1,5}")) throw invalid();
        int value = Integer.parseInt(input);
        if (value < min || value > max) throw invalid();
        return value;
    }

    private static ApiException invalid() {
        return new ApiException(ApiException.Code.INVALID_REQUEST);
    }
}
