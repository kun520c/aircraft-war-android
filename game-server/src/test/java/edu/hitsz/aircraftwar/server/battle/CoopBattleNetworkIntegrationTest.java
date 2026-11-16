package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthTransactions;
import edu.hitsz.aircraftwar.server.auth.OnlineAuthorizationSupport;
import java.time.Duration;
import java.util.*;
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
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** 真 HTTP + 隔离 MySQL + 两条真 WS + 原调度/鉴权/发送器。只固定种子、缩短 Boss 等待。 */
@Import(CoopBattleNetworkIntegrationTest.BattleConfiguration.class)
@Timeout(75)
class CoopBattleNetworkIntegrationTest extends OnlineAuthorizationSupport {
    @Autowired private RoomManager rooms;
    @Autowired private RoomMatchService matches;
    private final Map<Client, Long> uploads = new IdentityHashMap<>();
    private final Map<Client, Long> downloads = new IdentityHashMap<>();
    private String room;

    @TestConfiguration(proxyBeanMethods = false)
    static class BattleConfiguration {
        @Bean @Primary RoomMatchService coopMatches(ConnectionRegistry connections, RoomManager rooms,
                AuthTransactions auth) {
            return new RoomMatchService(connections, rooms, auth, new MatchScheduler(), System::nanoTime,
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
                String type = message.path("type").asText();
                if (type.equals("GAME_ENDED")) hostEnd = message;
                else {
                    assertThat(type).isEqualTo("SNAPSHOT");
                    long tick = message.path("tick").asLong();
                    assertThat(tick).isGreaterThan(lastHostTick); lastHostTick = tick;
                    JsonNode data = message.path("payload");
                    assertThat(data.path("matchId").asText()).isEqualTo(match);
                    hostSnapshots.put(tick, data);
                    enemiesSeen |= !data.path("enemies").isEmpty();
                    movedBoth |= data.path("players").get(0).path("y").asDouble() < 685
                            && data.path("players").get(1).path("y").asDouble() < 685;
                    for (JsonNode bullet : data.path("bullets")) {
                        if (!bullet.path("ownerPlayerId").isNull()) {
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
                if (message.path("type").asText().equals("GAME_ENDED")) guestEnd = message;
                else {
                    assertThat(message.path("type").asText()).isEqualTo("SNAPSHOT");
                    long tick = message.path("tick").asLong();
                    assertThat(tick).isGreaterThan(lastGuestTick); lastGuestTick = tick;
                    guestSnapshots.put(tick, message.path("payload"));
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
        JsonNode result = hostEnd.path("payload");
        assertThat(guestEnd.path("payload")).isEqualTo(result);
        assertThat(guestEnd.path("tick")).isEqualTo(hostEnd.path("tick"));
        assertThat(result.path("reason").asText()).isEqualTo("BOSS_DEFEATED");
        assertThat(result.path("outcome").asText()).isEqualTo("VICTORY");
        assertThat(result.path("leaderboardEligible").asBoolean()).isTrue();
        assertThat(result.path("ranked").asBoolean()).isFalse();
        assertThat(result.path("difficulty").asText()).isEqualTo(difficulty.name());
        assertThat(result.path("results")).hasSize(2);
        int damage = 0, totalScore = 0;
        for (JsonNode player : result.path("results")) {
            assertThat(player.path("bossDamage").asInt()).isPositive();
            assertThat(player.path("score").asInt()).isGreaterThanOrEqualTo(0);
            damage += player.path("bossDamage").asInt(); totalScore += player.path("score").asInt();
        }
        assertThat(damage).isEqualTo(difficulty == Difficulty.HARD ? 250 : 180);
        assertThat(totalScore).isGreaterThanOrEqualTo(100);
        assertThat(runtime.result.reason()).isEqualTo(MatchEvent.EndReason.BOSS_DEFEATED);
        assertThat(runtime.result.finalTick()).isEqualTo(result.path("finalTick").asLong());
        assertThat(runtime.result.players().stream().mapToInt(MatchResult.PlayerResult::score).sum()).isEqualTo(totalScore);
        assertThat(runtime.settledWorld.getBoss().getEntity().getHp()).isZero();
        assertThat(rooms.currentMatch(room)).isNull();
        assertThat(matches.cancel(runtime)).isFalse();
        await().atMost(Duration.ofSeconds(5)).until(() -> rooms.pendingDeliveries() == 0);
        // Barrier proves no old snapshot or second end is sent after the result.
        pingBarrier(host); pingBarrier(guest);
        String nextMatch = start(host, guest, difficulty);
        assertThat(nextMatch).isNotEqualTo(match);
        send(host, "MOVE_INPUT", room, "{\"matchId\":\"" + match + "\",\"axisX\":0,\"axisY\":0}");
        assertThat(next(host, "ERROR").path("payload").path("code").asText()).isEqualTo("INVALID_STATE");
        send(guest, "LEAVE_ROOM", room, "{}");
        JsonNode left = next(host, "GAME_ENDED").path("payload");
        assertThat(next(guest, "GAME_ENDED").path("payload")).isEqualTo(left);
        assertThat(left.path("reason").asText()).isEqualTo("CANCELLED");
        assertThat(left.path("outcome").asText()).isEqualTo("ABORTED");
        assertThat(left.path("leaderboardEligible").asBoolean()).isFalse();
        pingBarrier(host); pingBarrier(guest);
        System.out.println("B07 real sockets: difficulty=" + difficulty + " matchedSnapshots=" + compared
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
            if (frame.path("type").asText().equals("GAME_ENDED")) { end = frame; break; }
            assertThat(frame.path("type").asText()).isEqualTo("SNAPSHOT");
            if (difficulty == Difficulty.HARD) {
                // Fly directly into traffic / the real Boss body; no test-side HP mutation.
                move(host, match, 0, -1); move(guest, match, 0, -1);
            }
        }
        assertThat(end).isNotNull();
        assertThat(next(guest, "GAME_ENDED").path("payload")).isEqualTo(end.path("payload"));
        String reason = difficulty == Difficulty.EASY ? "TIME_LIMIT" : "ALL_PLAYERS_DOWN";
        assertThat(end.path("payload").path("reason").asText()).isEqualTo(reason);
        assertThat(end.path("payload").path("leaderboardEligible").asBoolean()).isTrue();
        assertThat(end.path("payload").path("ranked").asBoolean()).isFalse();
        if (difficulty == Difficulty.EASY) assertThat(end.path("tick").asLong()).isEqualTo(80);
        else {
            assertThat(runtime.settledWorld.getPlayers()).allMatch(player -> !player.getAircraft().isValid());
            assertThat(runtime.settledWorld.getPlayers()).allMatch(player -> player.getAircraft().getHp() == 0);
        }
        assertThat(matches.cancel(runtime)).isFalse();
        assertThat(rooms.currentMatch(room)).isNull();
        pingBarrier(host); pingBarrier(guest);
        send(host, "CREATE_ROOM", null, "{\"difficulty\":\"EASY\"}"); next(host, "ROOM_STATE");
        send(guest, "CREATE_ROOM", null, "{\"difficulty\":\"EASY\"}"); next(guest, "ROOM_STATE");
    }

    private void steer(Client client, String match, long tick, JsonNode snapshot, int index) throws Exception {
        JsonNode player = snapshot.path("players").get(index);
        if (!player.path("valid").asBoolean()) return;
        double x = player.path("x").asDouble(), y = player.path("y").asDouble();
        boolean threat = false;
        for (JsonNode enemy : snapshot.path("enemies")) {
            threat |= Math.abs(enemy.path("x").asDouble() - x) < 115 && enemy.path("y").asDouble() > y - 150;
        }
        if (threat && player.path("cooldownTicks").asInt() == 0 && !player.path("invincible").asBoolean()) {
            move(client, match, x < 256 ? 1 : -1, 0);
            send(client, "ACTION_INPUT", room, "{\"matchId\":\"" + match + "\",\"action\":\"DASH\"}");
        }
        move(client, match, 0, tick < 25 ? -1 : 0);
    }

    private String start(Client host, Client guest, Difficulty difficulty) throws Exception {
        send(host, "CREATE_ROOM", null, "{\"difficulty\":\"" + difficulty + "\"}");
        room = next(host, "ROOM_STATE").path("roomId").asText();
        send(guest, "JOIN_ROOM", room, "{}"); next(host, "ROOM_STATE"); next(guest, "ROOM_STATE");
        send(host, "READY", room, "{\"ready\":true}"); next(host, "ROOM_STATE"); next(guest, "ROOM_STATE");
        send(guest, "READY", room, "{\"ready\":true}"); next(host, "ROOM_STATE"); next(guest, "ROOM_STATE");
        send(host, "START_GAME", room, "{}");
        String match = next(host, "GAME_STARTED").path("payload").path("matchId").asText();
        assertThat(next(guest, "GAME_STARTED").path("payload").path("matchId").asText()).isEqualTo(match);
        return match;
    }
    @Override protected JsonNode receive(Client client) throws Exception {
        JsonNode value = super.receive(client);
        long expected = downloads.getOrDefault(client, 0L) + 1;
        assertThat(value.size()).isEqualTo(7);
        assertThat(value.path("seq").asLong()).isEqualTo(expected);
        downloads.put(client, expected);
        return value;
    }
    private JsonNode next(Client client, String type) throws Exception {
        for (int i = 0; i < 900; i++) {
            JsonNode value = receive(client);
            if (value.path("type").asText().equals(type)) return value;
            assertThat(value.path("type").asText()).isEqualTo("SNAPSHOT");
        }
        throw new AssertionError(type);
    }
    private void send(Client client, String type, String roomId, String payload) throws Exception {
        long seq = uploads.merge(client, 1L, Long::sum);
        client.socket().sendText(command(type, roomId, seq, payload), true).get(5, TimeUnit.SECONDS);
    }
    private void move(Client client, String match, double x, double y) throws Exception {
        send(client, "MOVE_INPUT", room, "{\"matchId\":\"" + match + "\",\"axisX\":" + x + ",\"axisY\":" + y + "}");
    }
    private void pingBarrier(Client client) throws Exception {
        send(client, "PING", null, "{}");
        assertThat(receive(client).path("type").asText()).isEqualTo("PONG");
    }
}
