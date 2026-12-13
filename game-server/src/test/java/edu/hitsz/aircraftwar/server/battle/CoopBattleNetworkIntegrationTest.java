package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.support.*;
import edu.hitsz.aircraftwar.server.score.ScoreService;
import java.net.http.HttpRequest.BodyPublishers;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Timeout(70)
class CoopBattleNetworkIntegrationTest extends MySqlIntegrationTest {
    @MockitoSpyBean RoomService rooms;
    @MockitoSpyBean ScoreService scores;

    @Test void naturalBossVictoryMatchesBothScreensAndBothCommittedHistories() throws Exception {
        // 只固定随机种子。实际 40 ms 调度、普通档 HP、出场、伤害、碰撞和自动射击全部走生产入口。
        doAnswer(call -> call.<GameRoom>getArgument(0).createWorld(11)).when(rooms).newWorld(any());
        var a = createGuest("指挥");
        var b = createGuest("指挥");
        assertThat(value(a, "playerId")).isNotEqualTo(value(b, "playerId"));
        String tokenA = value(a,"guestToken"), tokenB = value(b,"guestToken");
        try (var lock = jdbc.getDataSource().getConnection();
             var host = new BattlePeer(http,json,port,tokenA); var peer = new BattlePeer(http,json,port,tokenB)) {
            lock.setAutoCommit(false);
            try (var statement = lock.prepareStatement("SELECT player_id FROM guest_player WHERE player_id=? FOR UPDATE")) {
                statement.setString(1, value(a, "playerId"));
                try (var rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                }
            }
            host.phase("IDLE"); peer.phase("IDLE");
            host.startWith(peer, "MEDIUM");
            var client = new BattleStateClient();
            long generation = client.open();
            JsonNode first = host.phase("RUNNING");
            assertThat(peer.phase("RUNNING")).isEqualTo(first);
            assertThat(first.required("tick").asLong()).isZero();
            assertThat(client.accept(generation, first)).isTrue();
            var incompatible = (com.fasterxml.jackson.databind.node.ObjectNode)first.deepCopy();
            ((com.fasterxml.jackson.databind.node.ObjectNode)incompatible.required("players").get(0)).put("bossDamage", 0);
            assertThatIOException().isThrownBy(() -> client.accept(generation, incompatible));
            var missing = (com.fasterxml.jackson.databind.node.ObjectNode)first.deepCopy();
            missing.remove("field");
            assertThatIOException().isThrownBy(() -> client.accept(generation, missing));
            String match = first.required("matchId").textValue();
            Map<Long, JsonNode> frames = new HashMap<>();
            Set<String> bullets = new HashSet<>();
            boolean bossHit = false, enemies = false;
            JsonNode end;
            while (true) {
                JsonNode state = host.next();
                assertThat(client.accept(generation, state)).isTrue();
                if (state.required("phase").asText().equals("ENDED")) { end = state; break; }
                frames.put(state.required("tick").asLong(), state);
                enemies |= !state.required("enemies").isEmpty();
                for (var shot : state.required("bullets")) {
                    if (shot.has("ownerPlayerId")) bullets.add(shot.get("ownerPlayerId").asText());
                }
                var boss = state.required("boss");
                if (!boss.isNull() && boss.required("hp").asInt() < boss.required("maxHp").asInt()) bossHit = true;
            }
            int shared = 0;
            while (true) {
                JsonNode other = peer.next();
                if (other.required("phase").asText().equals("ENDED")) {
                    assertThat(other).isEqualTo(end);
                    break;
                }
                var sameTick = frames.get(other.required("tick").asLong());
                if (sameTick != null) { assertThat(other).isEqualTo(sameTick); shared++; }
            }
            assertThat(shared).isGreaterThan(100);
            assertThat(enemies && bossHit).isTrue();
            assertThat(bullets).containsExactlyInAnyOrder(value(a,"playerId"), value(b,"playerId"));
            assertThat(end.required("reason").asText()).isEqualTo("BOSS_DEFEATED");
            assertThat(end.required("outcome").asText()).isEqualTo("VICTORY");
            assertThat(end.required("leaderboardEligible").asBoolean()).isTrue();
            try (var recovered = new BattlePeer(http,json,port,tokenA)) {
                assertThat(recovered.phase("ENDED")).isEqualTo(end);
                verify(scores, timeout(3000)).saveCoop(argThat(result -> result.matchId().equals(match)));
                // 写线程正在等待真实 MySQL 行锁。两席此时都能进入下一房并推进。
                recovered.startWith(peer, "EASY");
                var nextRoom = recovered.phase("RUNNING");
                assertThat(nextRoom.required("matchId").asText()).isNotEqualTo(match);
                assertThat(recovered.phase("RUNNING").required("tick").asLong()).isPositive();
                assertThat(count("match_score")).isZero();
            }
            lock.rollback();
            await().atMost(Duration.ofSeconds(6)).untilAsserted(() -> {
                for (var pilot : List.of(a,b)) {
                    var response = send("/api/v2/me/matches","GET",BodyPublishers.noBody(),
                            "Authorization","Bearer " + value(pilot,"guestToken"));
                    assertThat(response.statusCode()).isEqualTo(200);
                    var history = json.readTree(response.body());
                    assertThat(history).hasSize(1);
                    var row = history.required(0);
                    assertThat(row.required("playerId")).isEqualTo(pilot.required("playerId"));
                    assertThat(row.required("matchId").asText()).isEqualTo(match);
                    assertThat(row.required("finalTick")).isEqualTo(end.required("finalTick"));
                    assertThat(row.required("source").asText()).isEqualTo("SERVER_COOP");
                    for (var score : end.required("players")) {
                        if (score.get("playerId").equals(row.get("playerId"))) assertThat(row.get("score")).isEqualTo(score.get("score"));
                    }
                }
            });
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_score WHERE match_id=? AND boss_damage IS NULL AND boss_killer IS NULL",
                    Integer.class, match)).isEqualTo(2);
            System.out.printf("自然 Boss 对局 %s, finalTick=%d, 双端相同帧=%d, 两份个人历史各 1 行%n",
                    match, end.get("finalTick").asLong(), shared);
        }
    }

    @Test void bothClientsSeeScoreChangesUntilTheSecondDeathAndCanQueryTheFinalRanking() throws Exception {
        // 只固定种子，两席静止自动射击。第 141 步房主先阵亡，第 225 步队友阵亡。
        doAnswer(call -> call.<GameRoom>getArgument(0).createWorld(4)).when(rooms).newWorld(any());
        var a = createGuest("房主");
        var b = createGuest("队友");
        try (var host = new BattlePeer(http, json, port, value(a, "guestToken"));
             var peer = new BattlePeer(http, json, port, value(b, "guestToken"))) {
            host.phase("IDLE");
            peer.phase("IDLE");
            host.startWith(peer, "MEDIUM");
            JsonNode end = followDefeat(host);
            assertThat(followDefeat(peer)).isEqualTo(end);
            assertThat(value(end, "reason")).isEqualTo("ALL_PLAYERS_DOWN");
            assertThat(value(end, "outcome")).isEqualTo("DEFEAT");
            assertThat(end.required("finalTick").longValue()).isEqualTo(225);
            assertThat(end.required("leaderboardEligible").booleanValue()).isTrue();
            var players = end.required("players");
            assertThat(players.get(0).required("playerId")).isEqualTo(a.required("playerId"));
            assertThat(players.get(1).required("playerId")).isEqualTo(b.required("playerId"));
            assertThat(players.findValuesAsText("score")).containsExactly("20", "40");

            // 收到 ENDED 不保证已经入库。等写线程提交后，再检查榜单顺序和玩家归属。
            await().atMost(Duration.ofSeconds(6)).untilAsserted(() -> {
                var response = send("/api/v2/leaderboards?mode=COOP&difficulty=MEDIUM", "GET", BodyPublishers.noBody());
                assertThat(response.statusCode()).isEqualTo(200);
                var board = json.readTree(response.body());
                assertThat(board).hasSize(2);
                for (int rank = 0; rank < 2; rank++) {
                    var row = board.get(rank);
                    var player = players.get(1 - rank);
                    assertThat(row.required("matchId")).isEqualTo(end.required("matchId"));
                    assertThat(row.required("playerId")).isEqualTo(player.required("playerId"));
                    assertThat(row.required("score")).isEqualTo(player.required("score"));
                    assertThat(row.required("finalTick")).isEqualTo(end.required("finalTick"));
                }
            });
        }
    }

    private JsonNode followDefeat(BattlePeer client) throws Exception {
        var start = client.phase("RUNNING");
        assertThat(start.required("players").findValuesAsText("score")).containsExactly("0", "0");
        boolean bothScored = false;
        boolean teammateScoredAgain = false;
        int scoreAtFirstDeath = -1;
        while (true) {
            var frame = client.next();
            if ("ENDED".equals(value(frame, "phase"))) {
                assertThat(bothScored).isTrue();
                assertThat(teammateScoredAgain).isTrue();
                return frame;
            }
            assertThat(value(frame, "phase")).isEqualTo("RUNNING");
            var players = frame.required("players");
            var host = players.get(0);
            var peer = players.get(1);
            int score = peer.required("score").intValue();
            if (host.required("valid").booleanValue()) {
                bothScored |= host.required("score").intValue() > 0 && score > 0;
            } else if (peer.required("valid").booleanValue()) {
                if (scoreAtFirstDeath < 0) scoreAtFirstDeath = score;
                teammateScoredAgain |= score > scoreAtFirstDeath;
            }
        }
    }

    @Test void socketTakeoverStartsWithSameWorldAndRejectsForeignControl() throws Exception {
        String a = value(createGuest("甲"),"guestToken"), b = value(createGuest("乙"),"guestToken");
        try (var host = new BattlePeer(http,json,port,a); var old = new BattlePeer(http,json,port,b)) {
            host.phase("IDLE"); old.phase("IDLE");
            String room = host.startWith(old,"EASY");
            String match = host.phase("RUNNING").required("matchId").asText();
            old.phase("RUNNING");
            try (var fresh = new BattlePeer(http,json,port,b)) {
                JsonNode first = fresh.phase("RUNNING");
                assertThat(first.required("roomId").asText()).isEqualTo(room);
                assertThat(first.required("matchId").asText()).isEqualTo(match);
                fresh.send("DASH","matchId","previous");
                assertThat(control(fresh,"ERROR").required("code").asText()).isEqualTo("INVALID_STATE");
                fresh.send("DASH","matchId",match,"playerId","other");
                assertThat(control(fresh,"ERROR").required("code").asText()).isEqualTo("INVALID_INPUT");
                fresh.send("MOVE","matchId",match,"axisX",0.5,"axisY",0);
                fresh.send("DASH","matchId",match);
                double originalX = first.required("players").get(1).required("x").doubleValue();
                for (var client : List.of(fresh, host)) {
                    JsonNode player;
                    do {
                        player = client.phase("RUNNING").required("players").get(1);
                    } while (player.required("dashTicks").intValue() == 0);
                    assertThat(player.required("x").doubleValue()).isGreaterThan(originalX);
                    assertThat(player.required("playerId")).isEqualTo(first.get("players").get(1).get("playerId"));
                }
                fresh.send("LEAVE","matchId",match);
                assertThat(control(fresh,"ENDED").required("outcome").asText()).isEqualTo("ABORTED");
                assertThat(count("match_score")).isZero();
            }
        }
    }

    private JsonNode control(BattlePeer peer, String kind) throws Exception {
        for (int i = 0; i < 50; i++) {
            var next = peer.next();
            if (kind.equals(next.path("type").asText()) || kind.equals(next.path("phase").asText())) return next;
            assertThat(next.path("phase").asText()).isEqualTo("RUNNING");
        }
        throw new AssertionError(kind);
    }
}
