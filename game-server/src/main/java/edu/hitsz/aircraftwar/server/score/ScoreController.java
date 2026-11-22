package edu.hitsz.aircraftwar.server.score;

import edu.hitsz.aircraftwar.server.auth.AuthErrors;
import edu.hitsz.aircraftwar.server.auth.AuthFailure;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthRequestReader;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ScoreController {
    private static final Set<String> SOLO_FIELDS = Set.of("clientMatchId", "difficulty", "score", "finishedAtMs");
    private static final Set<String> QUERY_FIELDS = Set.of("mode", "difficulty", "page", "size");
    private final ScoreService scores;
    private final AuthRequestReader reader;
    private final AuthErrors errors;

    ScoreController(ScoreService scores, AuthRequestReader reader, AuthErrors errors) {
        this.scores = scores;
        this.reader = reader;
        this.errors = errors;
    }

    @PostMapping("/scores/solo")
    public ResponseEntity<ScoreService.Receipt> upload(@AuthenticationPrincipal AuthenticatedPlayer player,
            HttpServletRequest request) {
        if (request.getQueryString() != null) throw invalid();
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
    public List<ScoreView> history(@AuthenticationPrincipal AuthenticatedPlayer player, HttpServletRequest request) {
        Query q = query(request);
        return scores.history(player.playerId(), q.mode, q.difficulty, q.offset, q.size);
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

    private static AuthFailure invalid() {
        return new AuthFailure(AuthFailure.Code.INVALID_REQUEST);
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public void unavailable(HttpServletResponse response) throws IOException {
        errors.write(response, new AuthFailure(AuthFailure.Code.SCORE_SERVICE_UNAVAILABLE));
    }
}
