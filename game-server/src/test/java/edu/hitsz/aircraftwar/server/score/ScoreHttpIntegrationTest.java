package edu.hitsz.aircraftwar.server.score;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScoreHttpIntegrationTest extends MySqlIntegrationTest {
    private static final String SOLO = "/api/v2/scores/solo";
    private static final String BOARD = "/api/v2/leaderboards";
    private static final String HISTORY = "/api/v2/me/matches";
    private static final long TIME = 1794224000123L;

    private String token() throws Exception {
        return value(createGuest("同名玩家"), "guestToken");
    }

    private String body(String match, String difficulty, int score, long time) {
        return json.createObjectNode().put("clientMatchId", match).put("difficulty", difficulty)
                .put("score", score).put("finishedAtMs", time).toString();
    }

    private HttpResponse<String> upload(String token, String body) throws Exception {
        return send(SOLO, "POST", BodyPublishers.ofString(body), "Authorization", "Bearer " + token,
                "Content-Type", "application/json");
    }

    private HttpResponse<String> get(String token, String path) throws Exception {
        return send(path, "GET", BodyPublishers.noBody(), "Authorization", "Bearer " + token);
    }

    private JsonNode rows(String token, String path) throws Exception {
        var response = get(token, path);
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    @Test
    void retryWithSavedTokenPreservesStableIdAndRejectsAnyChangedContent() throws Exception {
        String token = token();
        String original = body("local.42", "MEDIUM", 240, TIME);
        var first = upload(token, original);
        assertThat(first.statusCode()).isEqualTo(201);
        long id = json.readTree(first.body()).required("recordId").longValue();
        assertThat(json.readTree(first.body()).required("created").booleanValue()).isTrue();
        var retry = upload(token, original);
        assertThat(retry.statusCode()).isEqualTo(200);
        JsonNode receipt = json.readTree(retry.body());
        assertThat(receipt.required("recordId").longValue()).isEqualTo(id);
        assertThat(receipt.required("created").booleanValue()).isFalse();
        for (String changed : List.of(body("local.42", "EASY", 240, TIME), body("local.42", "MEDIUM", 241, TIME),
                body("local.42", "MEDIUM", 240, TIME + 1))) {
            error(upload(token, changed), 409, "SCORE_CONFLICT");
        }
        JsonNode saved = rows(token, HISTORY).required(0);
        assertThat(saved.required("id").longValue()).isEqualTo(id);
        assertThat(saved.required("score").intValue()).isEqualTo(240);
        assertThat(saved.required("finishedAtMs").longValue()).isEqualTo(TIME);
        assertThat(saved.required("source").textValue()).isEqualTo("CLIENT_SOLO");
        assertThat(saved.has("bossDamage")).isFalse();
        assertThat(saved.required("nickname").textValue()).isEqualTo("同名玩家");
        assertThat(saved.fieldNames()).toIterable().doesNotContain("accessToken", "passwordHash", "username", "coopSlot");
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO match_score (player_id, mode, match_id, difficulty, score, finished_at, leaderboard_eligible)
                SELECT player_id, mode, match_id, difficulty, score, finished_at, leaderboard_eligible FROM match_score
                """)).isInstanceOf(DuplicateKeyException.class);
        assertThat(count("match_score")).isOne();
    }

    @Test
    void concurrentUploadsAgreeOnOneRecordAndOtherGuestMayReuseTheKey() throws Exception {
        String a = token(), b = token();
        String input = body("same-id", "HARD", 330, TIME);
        var start = new CountDownLatch(1);
        var futures = new ArrayList<Future<HttpResponse<String>>>();
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) {
                futures.add(executor.submit(() -> { start.await(); return upload(a, input); }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            List<Long> ids = new ArrayList<>();
            for (var future : futures) {
                var response = future.get(12, TimeUnit.SECONDS);
                statuses.add(response.statusCode());
                var receipt = json.readTree(response.body());
                assertThat(receipt.required("created").booleanValue()).isEqualTo(response.statusCode() == 201);
                ids.add(receipt.required("recordId").longValue());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 200, 200, 200, 200, 200, 200, 200);
            assertThat(ids).containsOnly(ids.getFirst());
            System.out.println("B10 SOLO concurrent statuses=" + statuses + " recordId=" + ids.getFirst());
        }
        assertThat(count("match_score")).isOne();
        assertThat(upload(a, body("same-id", "HARD", 331, TIME)).statusCode()).isEqualTo(409);
        assertThat(upload(b, input).statusCode()).isEqualTo(201);
        assertThat(count("match_score")).isEqualTo(2);
        assertThat(rows(a, HISTORY)).hasSize(1);
        assertThat(rows(b, HISTORY)).hasSize(1);
        assertThat(rows(a, HISTORY).get(0).get("playerId")).isNotEqualTo(rows(b, HISTORY).get(0).get("playerId"));
    }

    @Test
    void recordsSortByScoreTimeThenIdWithBoundedPagesAndIndependentBoards() throws Exception {
        String token = token();
        for (String difficulty : List.of("EASY", "MEDIUM", "HARD")) {
            assertThat(upload(token, body(difficulty, difficulty, 9, TIME)).statusCode()).isEqualTo(201);
        }
        assertThat(upload(token, body("tie", "EASY", 9, TIME)).statusCode()).isEqualTo(201);
        assertThat(upload(token, body("early", "EASY", 9, TIME - 1)).statusCode()).isEqualTo(201);
        assertThat(upload(token, body("top", "EASY", 10, TIME + 1)).statusCode()).isEqualTo(201);
        jdbc.update("UPDATE match_score SET leaderboard_eligible=FALSE WHERE match_id='HARD'");
        jdbc.update("""
                INSERT INTO match_score (player_id, mode, match_id, difficulty, score, finished_at, leaderboard_eligible,
                    coop_slot, outcome, reason, final_tick, boss_damage, boss_killer)
                SELECT player_id, 'COOP', match_id, difficulty, 99, finished_at, TRUE, 1,
                    'COMPLETED', 'TIME_LIMIT', 80, 0, FALSE FROM match_score WHERE match_id='EASY'
                """);
        String easy = BOARD + "?mode=SOLO&difficulty=EASY&size=2&page=";
        assertThat(rows(token, easy + 0).findValuesAsText("matchId")).containsExactly("top", "early");
        assertThat(rows(token, easy + 1).findValuesAsText("matchId")).containsExactly("EASY", "tie");
        assertThat(rows(token, easy + 2)).isEmpty();
        assertThat(rows(token, BOARD + "?mode=SOLO&difficulty=MEDIUM")).hasSize(1);
        assertThat(rows(token, BOARD + "?mode=SOLO&difficulty=HARD")).isEmpty();
        assertThat(rows(token, BOARD + "?mode=COOP&difficulty=EASY").required(0).required("source").textValue())
                .isEqualTo("SERVER_COOP");
        assertThat(rows(token, HISTORY + "?mode=SOLO&difficulty=HARD")).hasSize(1);
        assertThat(rows(token, HISTORY + "?size=1").required(0).required("matchId").textValue()).isEqualTo("top");
        assertThat(rows(token, HISTORY + "?size=1&page=1").required(0).required("mode").textValue()).isEqualTo("COOP");
        for (String difficulty : List.of("MEDIUM", "HARD")) {
            assertThat(rows(token, BOARD + "?mode=COOP&difficulty=" + difficulty)).isEmpty();
        }
    }

    @Test
    void onlyOwnerCanHideSoloAndRetriesKeepTheOriginalHiddenRecord() throws Exception {
        String owner = token(), other = token();
        String original = body("offline-retry", "MEDIUM", 240, TIME);
        var first = upload(owner, original);
        var second = upload(other, original);
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(201);
        long id = json.readTree(first.body()).required("recordId").longValue();
        long otherId = json.readTree(second.body()).required("recordId").longValue();
        String path = HISTORY + "/" + id;
        String board = BOARD + "?mode=SOLO&difficulty=MEDIUM";
        assertThat(rows(owner, board).findValues("id")).extracting(JsonNode::longValue).containsExactly(id, otherId);

        error(send(path, "DELETE", BodyPublishers.noBody()), 401, "UNAUTHENTICATED");
        error(delete(other, path), 404, "SCORE_NOT_FOUND");
        error(delete(owner, HISTORY + "/" + Long.MAX_VALUE), 404, "SCORE_NOT_FOUND");
        for (String bad : List.of(HISTORY + "/0", HISTORY + "/-1", HISTORY + "/9223372036854775808",
                HISTORY + "/text", path + "?playerId=other")) {
            error(delete(owner, bad), 400, "INVALID_REQUEST");
        }
        error(send(path, "DELETE", BodyPublishers.ofString("{}"), "Authorization", "Bearer " + owner),
                400, "INVALID_REQUEST");
        assertThat(rows(owner, HISTORY)).hasSize(1);

        var deleted = delete(owner, path);
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(deleted.body()).isEmpty();
        error(delete(owner, path), 404, "SCORE_NOT_FOUND");

        var retry = upload(owner, original);
        assertThat(retry.statusCode()).isEqualTo(200);
        var receipt = json.readTree(retry.body());
        assertThat(receipt.required("recordId").longValue()).isEqualTo(id);
        assertThat(receipt.required("created").booleanValue()).isFalse();
        error(upload(owner, body("offline-retry", "MEDIUM", 241, TIME)), 409, "SCORE_CONFLICT");

        assertThat(rows(owner, HISTORY)).isEmpty();
        assertThat(rows(other, HISTORY).findValues("id")).extracting(JsonNode::longValue).containsExactly(otherId);
        assertThat(rows(owner, board).findValues("id")).extracting(JsonNode::longValue).containsExactly(otherId);
        assertThat(jdbc.queryForObject("SELECT deleted FROM match_score WHERE id=?", Boolean.class, id)).isTrue();
        assertThat(count("match_score")).isEqualTo(2);
    }

    private HttpResponse<String> delete(String token, String path) throws Exception {
        return send(path, "DELETE", BodyPublishers.noBody(), "Authorization", "Bearer " + token);
    }

    @Test
    void rejectsInvalidIdentityTypesBoundsDuplicateFieldsAndForeignSelectors() throws Exception {
        String token = token();
        String valid = body("x", "MEDIUM", 0, TIME);
        error(send(SOLO, "POST", BodyPublishers.ofString(valid)), 401, "UNAUTHENTICATED");
        error(get("invalid", HISTORY), 401, "UNAUTHENTICATED");
        assertThat(send(BOARD + "?mode=SOLO&difficulty=MEDIUM", "GET", BodyPublishers.noBody()).statusCode()).isEqualTo(200);
        for (String invalid : List.of(body("", "EASY", 0, TIME), body("x".repeat(65), "EASY", 0, TIME),
                body(" x", "EASY", 0, TIME), body("x", "easy", 0, TIME), body("x", "EASY", -1, TIME),
                body("x", "EASY", 1, 0), body("x", "EASY", 1, clock.millis() + 300_001),
                valid.replace("\"score\":0", "\"score\":\"0\""), valid.replace("\"score\":0", "\"score\":0.0"),
                valid.replace("\"score\":0", "\"score\":2147483648"), valid.replace("\"score\":0", "\"score\":0,\"score\":0"),
                valid.replace("1794224000123", "3.14"), valid.replace("1794224000123", "9223372036854775808"),
                valid.replace("\"MEDIUM\"", "7"), valid.replace("\"x\"", "null"),
                valid.replace("\"score\":0", "\"playerId\":\"other\""),
                valid.replace("{", "{\"mode\":\"COOP\","), valid + "{}")) {
            error(upload(token, invalid), 400, "INVALID_REQUEST");
        }
        error(upload(token, " ".repeat(2049)), 413, "REQUEST_TOO_LARGE");
        error(send(SOLO, "POST", BodyPublishers.ofString(valid), "Authorization", "Bearer " + token,
                "Content-Type", "text/plain"), 415, "UNSUPPORTED_MEDIA_TYPE");
        for (String path : List.of(BOARD, BOARD + "?mode=SOLO", BOARD + "?difficulty=EASY",
                HISTORY + "?playerId=someone", HISTORY + "?mode=INVALID", HISTORY + "?difficulty=normal",
                HISTORY + "?page=-1", HISTORY + "?size=0", HISTORY + "?size=101", HISTORY + "?page=10001",
                HISTORY + "?size=1&size=2", HISTORY + "?page=1.5", HISTORY + "?page=")) {
            error(get(token, path), 400, "INVALID_REQUEST");
        }
        assertThat(count("match_score")).isZero();
    }
}
