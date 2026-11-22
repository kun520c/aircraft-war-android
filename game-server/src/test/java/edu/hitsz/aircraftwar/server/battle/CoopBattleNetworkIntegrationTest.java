package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.score.CoopScoreWriter;
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import edu.hitsz.aircraftwar.server.auth.OnlineAuthorizationSupport;
import java.util.*;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import static edu.hitsz.aircraftwar.server.battle.BattleWire.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** 真 HTTP + 隔离 MySQL + 两条真 WS + 原调度/鉴权/发送器。只固定种子、缩短 Boss 等待。 */
@Import(CoopBattleNetworkIntegrationTest.BattleConfiguration.class)
@Timeout(75)
class CoopBattleNetworkIntegrationTest extends OnlineAuthorizationSupport {
    @Autowired private RoomManager rooms;
    @Autowired private RoomMatchService matches;
    private final Map<Client, Long> uploads = new IdentityHashMap<>();
    private String room;

    @TestConfiguration(proxyBeanMethods = false)
    static class BattleConfiguration {
        @Bean @Primary RoomMatchService coopMatches(ConnectionRegistry connections, RoomManager rooms,
                SessionRegistry auth, CoopScoreWriter writer) {
            return new RoomMatchService(connections, rooms, auth, writer::submit, new MatchScheduler(), System::nanoTime,
                    (id, ids, difficulty) -> SharedWorld.create(id, ids, difficulty,
                            difficulty == Difficulty.HARD ? 14 : 2, 60, 80));
        }
    }

    @AfterEach void stopOwnedMatch() {
        if (room != null && rooms.currentMatch(room) != null) matches.cancel(rooms.currentMatch(room));
    }

    @ParameterizedTest @EnumSource(value = Difficulty.class, names = {"MEDIUM", "HARD"})
    void realAccountsShareEnemiesDamageBossSettleOnceAndStartAgain(Difficulty difficulty) throws Exception {
        JsonNode a = account("coop_a_" + difficulty), b = account("coop_b_" + difficulty);
        Client host = connect(a, ""), guest = connect(b, "");
        String match = start(host, guest, difficulty);
        Map<Long, JsonNode> hostSnapshots = new HashMap<>(), guestSnapshots = new HashMap<>();
        Set<String> bulletOwners = new HashSet<>();
        boolean enemiesSeen = false, bossDamaged = false, movedBoth = false;
        long compared = 0;
        JsonNode hostEnd = null, guestEnd = null;
        long lastHostTick = 0, lastGuestTick = 0;
        int previousBossHp = Integer.MAX_VALUE;
        RoomMatch runtime = rooms.currentMatch(room);
        // Both clients send only directions/DASH. No damage, positions, score or internal finish calls.
        for (int frame = 0; frame < 900 && (hostEnd == null || guestEnd == null); frame++) {
            if (hostEnd == null) {
                JsonNode message = receive(host);
                String type = kind(message);
                if (type.equals("ENDED")) hostEnd = message;
                else {
                    assertThat(type).isEqualTo("RUNNING");
                    long tick = message.path("tick").asLong();
                    assertThat(tick).isGreaterThan(lastHostTick); lastHostTick = tick;
                    JsonNode data = message;
                    assertThat(data.path("matchId").asText()).isEqualTo(match);
                    hostSnapshots.put(tick, data);
                    enemiesSeen |= !data.path("enemies").isEmpty();
                    movedBoth |= data.path("players").get(0).path("y").asDouble() < 685
                            && data.path("players").get(1).path("y").asDouble() < 685;
                    for (JsonNode bullet : data.path("bullets")) {
                        if (bullet.hasNonNull("ownerPlayerId")) {
                            bulletOwners.add(bullet.path("ownerPlayerId").asText());
                            assertThat(bullet.path("power").asInt()).isEqualTo(30);
                        }
                    }
                    if (!data.path("boss").isNull()) {
                        int hp = data.path("boss").path("hp").asInt();
                        assertThat(hp).isLessThanOrEqualTo(previousBossHp); previousBossHp = hp;
                        bossDamaged |= hp < data.path("boss").path("maxHp").asInt();
                    }
                    steer(host, match, tick, data, 0);
                    steer(guest, match, tick, data, 1);
                }
            }
            if (guestEnd == null) {
                JsonNode message = receive(guest);
                if (kind(message).equals("ENDED")) guestEnd = message;
                else {
                    assertThat(kind(message)).isEqualTo("RUNNING");
                    long tick = message.path("tick").asLong();
                    assertThat(tick).isGreaterThan(lastGuestTick); lastGuestTick = tick;
                    guestSnapshots.put(tick, message);
                }
            }
        }
        assertThat(hostEnd).isNotNull(); assertThat(guestEnd).isNotNull();
        for (var entry : hostSnapshots.entrySet()) {
            if (guestSnapshots.containsKey(entry.getKey())) {
                assertThat(guestSnapshots.get(entry.getKey())).isEqualTo(entry.getValue()); compared++;
            }
        }
        assertThat(compared).isGreaterThan(20);
        assertThat(enemiesSeen && bossDamaged && movedBoth).isTrue();
        assertThat(bulletOwners).containsExactlyInAnyOrder(value(a, "playerId"), value(b, "playerId"));
        JsonNode result = hostEnd;
        assertThat(guestEnd).isEqualTo(result);
        var screen = new BattleStateClient();
        long socket = screen.open();
        assertThat(screen.accept(socket, hostSnapshots.values().iterator().next())).isTrue();
        assertThat(screen.accept(socket, result)).isTrue();
        assertThat(screen.result.matchId().toString()).isEqualTo(match);
        assertThat(screen.result.bossKillerPlayerId()).isIn(screen.result.players().stream()
                .map(BattleStateClient.Score::playerId).toList());
        if (difficulty == Difficulty.MEDIUM) {
            var sample = hostSnapshots.entrySet().stream().filter(e -> !e.getValue().required("boss").isNull()
                    && !e.getValue().required("bullets").isEmpty() && !e.getValue().required("enemies").isEmpty())
                    .min(Map.Entry.comparingByKey()).orElseThrow().getValue();
            System.out.println("R4 wireWorld " + sample);
            System.out.println("R4 wireEnd " + result);
        }
        assertThat(guestEnd.required("finalTick")).isEqualTo(hostEnd.required("finalTick"));
        assertThat(result.path("reason").asText()).isEqualTo("BOSS_DEFEATED");
        assertThat(result.path("outcome").asText()).isEqualTo("VICTORY");
        assertThat(result.path("leaderboardEligible").asBoolean()).isTrue();
        assertThat(result.has("ranked")).isFalse();
        assertThat(result.path("difficulty").asText()).isEqualTo(difficulty.name());
        assertThat(result.path("players")).hasSize(2);
        int damage = 0, totalScore = 0;
        for (JsonNode player : result.path("players")) {
            assertThat(player.path("bossDamage").asInt()).isPositive();
            assertThat(player.path("score").asInt()).isGreaterThanOrEqualTo(0);
            damage += player.path("bossDamage").asInt(); totalScore += player.path("score").asInt();
        }
        assertThat(damage).isEqualTo(difficulty == Difficulty.HARD ? 250 : 180);
        assertThat(totalScore).isGreaterThanOrEqualTo(100);
        assertThat(runtime.result.reason()).isEqualTo(MatchResult.EndReason.BOSS_DEFEATED);
        assertThat(runtime.result.finalTick()).isEqualTo(result.path("finalTick").asLong());
        assertThat(runtime.result.players().stream().mapToInt(MatchResult.PlayerResult::score).sum()).isEqualTo(totalScore);
        assertThat(runtime.settledWorld.getBoss().getEntity().getHp()).isZero();
        assertThat(rooms.currentMatch(room)).isNull();
        assertThat(matches.cancel(runtime)).isFalse();
        // Barrier proves no old snapshot or second end is sent after the result.
        verifyStoredResult(a, b, result);
        pingBarrier(host); pingBarrier(guest);
        String nextMatch = start(host, guest, difficulty);
        assertThat(nextMatch).isNotEqualTo(match);
        send(host, "MOVE", null, "{\"matchId\":\"" + match + "\",\"axisX\":0,\"axisY\":0}");
        assertThat(next(host, "ERROR").path("code").asText()).isEqualTo("INVALID_STATE");
        send(guest, "LEAVE", null, "{\"matchId\":\"" + nextMatch + "\"}");
        JsonNode left = next(host, "ENDED");
        assertThat(next(guest, "ENDED")).isEqualTo(left);
        assertThat(left.path("reason").asText()).isEqualTo("CANCELLED");
        assertThat(left.path("outcome").asText()).isEqualTo("ABORTED");
        assertThat(left.path("leaderboardEligible").asBoolean()).isFalse();
        pingBarrier(host); pingBarrier(guest);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_score WHERE match_id=?", Integer.class, nextMatch)).isZero();
        if (difficulty == Difficulty.MEDIUM) {
            String third = start(host, guest, Difficulty.EASY);
            JsonNode later = next(host, "ENDED");
            assertThat(next(guest, "ENDED")).isEqualTo(later);
            assertThat(later.required("matchId").textValue()).isEqualTo(third).isNotEqualTo(match);
            verifyStoredResult(a, b, later);
            assertThat(read(a, "/api/v1/me/matches").findValuesAsText("matchId")).containsExactlyInAnyOrder(match, third);
        }
        System.out.println("R4 real sockets difficulty=" + difficulty + " matchedSnapshots=" + compared
                + " finalTick=" + result.path("finalTick") + " bossDamage=" + damage + " totalScore=" + totalScore);
    }

    @ParameterizedTest @EnumSource(value = Difficulty.class, names = {"EASY", "HARD"})
    void naturalTimeLimitOrRealPlayerDeathsSendOneConsistentResult(Difficulty difficulty) throws Exception {
        Client host = connect(account("ending_a_" + difficulty), "");
        Client guest = connect(account("ending_b_" + difficulty), "");
        String match = start(host, guest, difficulty);
        JsonNode end = null;
        RoomMatch runtime = rooms.currentMatch(room);
        for (int i = 0; i < 500; i++) {
            JsonNode frame = receive(host);
            if (kind(frame).equals("ENDED")) { end = frame; break; }
            assertThat(kind(frame)).isEqualTo("RUNNING");
            if (difficulty == Difficulty.HARD) {
                // Fly directly into traffic / the real Boss body; no test-side HP mutation.
                move(host, match, 0, -1); move(guest, match, 0, -1);
            }
        }
        assertThat(end).isNotNull();
        assertThat(next(guest, "ENDED")).isEqualTo(end);
        String reason = difficulty == Difficulty.EASY ? "TIME_LIMIT" : "ALL_PLAYERS_DOWN";
        assertThat(end.path("reason").asText()).isEqualTo(reason);
        assertThat(end.path("leaderboardEligible").asBoolean()).isTrue();
        assertThat(end.has("ranked")).isFalse();
        if (difficulty == Difficulty.EASY) assertThat(end.required("finalTick").asLong()).isEqualTo(80);
        else {
            assertThat(runtime.settledWorld.getPlayers()).allMatch(player -> !player.getAircraft().isValid());
            assertThat(runtime.settledWorld.getPlayers()).allMatch(player -> player.getAircraft().getHp() == 0);
        }
        assertThat(matches.cancel(runtime)).isFalse();
        assertThat(rooms.currentMatch(room)).isNull();
        pingBarrier(host); pingBarrier(guest);
        send(host, "CREATE", null, "{\"difficulty\":\"EASY\"}"); next(host, "WAITING");
        send(guest, "CREATE", null, "{\"difficulty\":\"EASY\"}"); next(guest, "WAITING");
    }

    private void verifyStoredResult(JsonNode a, JsonNode b, JsonNode end) throws Exception {
        String id = end.required("matchId").textValue();
        await().atMost(Duration.ofSeconds(8)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_score WHERE match_id=?", Integer.class, id)).isEqualTo(2));
        var board = read(a, "/api/v1/leaderboards?mode=COOP&difficulty=" + end.required("difficulty").textValue());
        for (JsonNode login : List.of(a, b)) {
            String player = login.required("playerId").textValue();
            JsonNode expected = end.required("players").findParents("score").stream()
                    .filter(p -> player.equals(p.required("playerId").textValue())).findFirst().orElseThrow();
            JsonNode record = read(login, "/api/v1/me/matches").findParents("matchId").stream()
                    .filter(p -> id.equals(p.required("matchId").textValue())).findFirst().orElseThrow();
            assertThat(board.findParents("matchId")).contains(record);
            assertThat(record.required("playerId").textValue()).isEqualTo(player);
            assertThat(record.required("source").textValue()).isEqualTo("SERVER_COOP");
            for (String field : List.of("score", "bossDamage")) assertThat(record.required(field)).isEqualTo(expected.required(field));
            for (String field : List.of("outcome", "reason", "finalTick", "difficulty", "leaderboardEligible"))
                assertThat(record.required(field)).isEqualTo(end.required(field));
            assertThat(record.required("finishedAtMs")).isEqualTo(end.required("endedAtMs"));
            assertThat(record.required("bossKiller").booleanValue()).isEqualTo(player.equals(end.path("bossKillerPlayerId").textValue()));
            System.out.printf("B10 verified COOP match=%s id=%d player=%s score=%d damage=%d source=SERVER_COOP%n",
                    id, record.required("id").longValue(), player, record.required("score").intValue(),
                    record.required("bossDamage").intValue());
        }
    }

    private JsonNode read(JsonNode login, String path) throws Exception {
        var response = send(path, "GET", HttpRequest.BodyPublishers.noBody(),
                "Authorization", "Bearer " + login.required("accessToken").textValue());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private void steer(Client client, String match, long tick, JsonNode snapshot, int index) throws Exception {
        JsonNode player = snapshot.path("players").get(index);
        if (!player.path("valid").asBoolean()) return;
        double x = player.path("x").asDouble(), y = player.path("y").asDouble();
        boolean threat = false;
        for (JsonNode enemy : snapshot.path("enemies")) {
            threat |= Math.abs(enemy.path("x").asDouble() - x) < 115 && enemy.path("y").asDouble() > y - 150;
        }
        if (threat && player.path("cooldownTicks").asInt() == 0 && player.required("invincibleTicks").asInt() == 0 && player.required("dashTicks").asInt() == 0) {
            move(client, match, x < 256 ? 1 : -1, 0);
            send(client, "DASH", null, "{\"matchId\":\"" + match + "\"}");
        }
        move(client, match, 0, tick < 25 ? -1 : 0);
    }

    private String start(Client host, Client guest, Difficulty difficulty) throws Exception {
        send(host, "CREATE", null, "{\"difficulty\":\"" + difficulty + "\"}");
        room = next(host, "WAITING").path("roomId").asText();
        send(guest, "JOIN", room, "{}"); next(host, "WAITING"); next(guest, "WAITING");
        send(host, "READY", room, "{\"ready\":true}"); next(host, "WAITING"); next(guest, "WAITING");
        send(guest, "READY", room, "{\"ready\":true}"); next(host, "WAITING"); next(guest, "WAITING");
        send(host, "START", room, "{}");
        String match = next(host, "RUNNING").path("matchId").asText();
        assertThat(next(guest, "RUNNING").path("matchId").asText()).isEqualTo(match);
        return match;
    }

    private JsonNode next(Client client, String type) throws Exception {
        for (int i = 0; i < 900; i++) {
            JsonNode value = receive(client);
            if (kind(value).equals(type)) return value;
            assertThat(kind(value)).isEqualTo("RUNNING");
        }
        throw new AssertionError(type);
    }
    private void send(Client client, String type, String roomId, String payload) throws Exception {
        long seq = uploads.merge(client, 1L, Long::sum);
        client.socket().sendText(command(type, roomId, seq, payload), true).get(5, TimeUnit.SECONDS);
    }
    private void move(Client client, String match, double x, double y) throws Exception {
        send(client, "MOVE", null, "{\"matchId\":\"" + match + "\",\"axisX\":" + x + ",\"axisY\":" + y + "}");
    }
    private void pingBarrier(Client client) throws Exception {
        send(client, "PING", null, "{}");
        assertThat(kind(receive(client))).isEqualTo("PONG");
    }
}
