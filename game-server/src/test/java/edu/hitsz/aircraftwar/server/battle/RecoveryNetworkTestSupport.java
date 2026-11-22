package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.auth.OnlineAuthorizationSupport;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import static edu.hitsz.aircraftwar.server.battle.BattleWire.kind;
import static org.assertj.core.api.Assertions.*;

/** Helpers send real v2 commands. No internal start/finish or test-side damage in the business chain. */
abstract class RecoveryNetworkTestSupport extends OnlineAuthorizationSupport {
    @Autowired protected RoomManager rooms;
    @Autowired protected RoomMatchService matches;
    protected final Map<Client, Long> uploads = new IdentityHashMap<>();
    protected String room;
    protected String matchId;

    @AfterEach void stopRemainingOwnedMatch() {
        // Cleanup only after assertions; successful scenarios end through actual combat or explicit LEAVE.
        if (room != null && rooms.currentMatch(room) != null) matches.cancel(rooms.currentMatch(room));
    }

    protected Battle startBattle(String suffix) throws Exception {
        JsonNode a = account("recover_a_" + suffix), b = account("recover_b_" + suffix);
        Client host = connect(a, ""), guest = connect(b, "");
        startNetworkMatch(host, guest, "MEDIUM");
        return new Battle(a, b, host, guest, rooms.currentMatch(room));
    }

    protected String startNetworkMatch(Client host, Client guest, String difficulty) throws Exception {
        sendWs(host, "CREATE", null, "{\"difficulty\":\"" + difficulty + "\"}");
        room = next(host, "WAITING").path("roomId").asText();
        sendWs(guest, "JOIN", room, "{}"); next(host, "WAITING"); next(guest, "WAITING");
        sendWs(host, "READY", room, "{\"ready\":true}"); next(host, "WAITING"); next(guest, "WAITING");
        sendWs(guest, "READY", room, "{\"ready\":true}"); next(host, "WAITING"); next(guest, "WAITING");
        sendWs(host, "START", room, "{}");
        matchId = next(host, "RUNNING").path("matchId").asText();
        assertThat(next(guest, "RUNNING").path("matchId").asText()).isEqualTo(matchId);
        return matchId;
    }

    protected JsonNode reachDamagedBoss(Client a, Client b) throws Exception {
        for (int i = 0; i < 400; i++) {
            JsonNode snapshot = next(a, "RUNNING");
            steer(a, snapshot, 0); steer(b, snapshot, 1);
            JsonNode boss = snapshot.path("boss");
            if (!boss.isNull() && boss.path("hp").asInt() < 180 && boss.path("hp").asInt() > 30) return snapshot;
        }
        throw new AssertionError("Boss was never damaged by actual bullets");
    }

    protected JsonNode readRecovery(Client client) throws Exception {
        JsonNode snapshot = receive(client);
        assertThat(kind(snapshot)).isEqualTo("RUNNING");
        assertThat(snapshot.required("matchId").asText()).isEqualTo(matchId);
        return snapshot;
    }

    protected JsonNode win(Client a, Client b, long resumedTick) throws Exception {
        long last = resumedTick;
        JsonNode lastSnapshot = null;
        for (int i = 0; i < 600; i++) {
            JsonNode frame = receive(a);
            if (kind(frame).equals("WAITING")) continue;
            if (kind(frame).equals("ENDED")) {
                JsonNode peer = next(b, "ENDED");
                assertThat(peer).isEqualTo(frame);
                assertThat(peer.required("finalTick")).isEqualTo(frame.required("finalTick"));
                JsonNode result = frame;
                assertThat(result.path("matchId").asText()).isEqualTo(matchId);
                assertThat(result.path("reason").asText()).as("result=%s lastSnapshot=%s", result, lastSnapshot).isEqualTo("BOSS_DEFEATED");
                assertThat(result.path("outcome").asText()).isEqualTo("VICTORY");
                assertThat(result.path("leaderboardEligible").asBoolean()).isTrue();
                assertThat(result.has("ranked")).isFalse();
                int damage = 0;
                for (JsonNode player : result.path("players")) {
                    assertThat(player.path("bossDamage").asInt()).isPositive();
                    damage += player.path("bossDamage").asInt();
                }
                assertThat(damage).isEqualTo(180);
                pingBarrier(a); pingBarrier(b);
                assertThat(rooms.currentMatch(room)).isNull();
                return result;
            }
            assertThat(kind(frame)).isEqualTo("RUNNING");
            assertThat(frame.path("tick").asLong()).isGreaterThan(last); last = frame.path("tick").asLong();
            lastSnapshot = frame;
            steer(a, frame, 0); steer(b, frame, 1);
        }
        throw new AssertionError("Real Boss combat did not finish");
    }

    protected void steer(Client client, JsonNode frame, int index) throws Exception {
        JsonNode snapshot = frame, player = snapshot.path("players").get(index);
        if (!player.path("valid").asBoolean()) return;
        double x = player.path("x").asDouble(), y = player.path("y").asDouble();
        JsonNode threat = null;
        for (JsonNode enemy : snapshot.path("enemies")) {
            double enemyY = enemy.path("y").asDouble();
            if (Math.abs(enemy.path("x").asDouble() - x) < 140 && enemyY > y - 240 && enemyY < y + 90
                    && (threat == null || enemyY > threat.path("y").asDouble())) threat = enemy;
        }
        // Avoid upcoming aircraft using actual coordinates, including while DASH is on cooldown.
        // All motion and damage still run through the real server's ordinary input/collision rules.
        double lateral = 0;
        if (threat != null) {
            double enemyX = threat.path("x").asDouble();
            lateral = x < enemyX ? -1 : 1;
            if (x < 80) lateral = 1;
            if (x > 432) lateral = -1;
            move(client, lateral, 0);
            if (threat.path("y").asDouble() > y - 110 && player.path("cooldownTicks").asInt() == 0
                    && player.required("invincibleTicks").asInt() == 0 && player.required("dashTicks").asInt() == 0) {
                sendWs(client, "DASH", null, "{\"matchId\":\"" + matchId + "\"}");
            }
        }
        move(client, lateral, y > 450 ? -1 : 0);
    }

    protected void move(Client client, double x, double y) throws Exception {
        sendWs(client, "MOVE", null, "{\"matchId\":\"" + matchId + "\",\"axisX\":" + x + ",\"axisY\":" + y + "}");
    }
    protected void sendWs(Client client, String type, String roomId, String payload) throws Exception {
        long seq = uploads.merge(client, 1L, Long::sum);
        client.socket().sendText(command(type, roomId, seq, payload), true).get(5, TimeUnit.SECONDS);
    }

    protected JsonNode next(Client client, String type) throws Exception {
        for (int i = 0; i < 1000; i++) {
            JsonNode value = receive(client);
            if (kind(value).equals(type)) return value;
            assertThat(kind(value)).isIn("RUNNING", "WAITING");
        }
        throw new AssertionError("Missing " + type);
    }
    protected void pingBarrier(Client client) throws Exception {
        sendWs(client, "PING", null, "{}");
        assertThat(kind(receive(client))).isEqualTo("PONG");
    }
    protected record Battle(JsonNode a, JsonNode b, Client host, Client guest, RoomMatch runtime) { }
}
