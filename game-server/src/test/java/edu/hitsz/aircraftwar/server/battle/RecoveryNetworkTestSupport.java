package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.auth.OnlineAuthorizationSupport;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import static org.assertj.core.api.Assertions.*;

/** Helpers send real v1 commands. No internal start/finish or test-side damage in the business chain. */
abstract class RecoveryNetworkTestSupport extends OnlineAuthorizationSupport {
    @Autowired protected RoomManager rooms;
    @Autowired protected RoomMatchService matches;
    protected final Map<Client, Long> uploads = new IdentityHashMap<>();
    protected final Map<Client, Long> downloads = new IdentityHashMap<>();
    protected String room;
    protected String matchId;

    @AfterEach void stopRemainingOwnedMatch() {
        // Cleanup only after assertions; successful scenarios end through actual combat or explicit LEAVE.
        if (room != null && rooms.currentMatch(room) != null) matches.cancel(rooms.currentMatch(room));
    }

    protected Battle startBattle(String suffix) throws Exception {
        JsonNode a = account("recover_a_" + suffix), b = account("recover_b_" + suffix);
        Client host = connect(a, ""), guest = connect(b, "");
        sendWs(host, "CREATE_ROOM", null, "{\"difficulty\":\"MEDIUM\"}");
        room = next(host, "ROOM_STATE").path("roomId").asText();
        sendWs(guest, "JOIN_ROOM", room, "{}"); next(host, "ROOM_STATE"); next(guest, "ROOM_STATE");
        sendWs(host, "READY", room, "{\"ready\":true}"); next(host, "ROOM_STATE"); next(guest, "ROOM_STATE");
        sendWs(guest, "READY", room, "{\"ready\":true}"); next(host, "ROOM_STATE"); next(guest, "ROOM_STATE");
        sendWs(host, "START_GAME", room, "{}");
        matchId = next(host, "GAME_STARTED").path("payload").path("matchId").asText();
        assertThat(next(guest, "GAME_STARTED").path("payload").path("matchId").asText()).isEqualTo(matchId);
        return new Battle(a, b, host, guest, rooms.currentMatch(room));
    }

    protected JsonNode reachDamagedBoss(Client a, Client b) throws Exception {
        for (int i = 0; i < 400; i++) {
            JsonNode snapshot = next(a, "SNAPSHOT");
            steer(a, snapshot, 0); steer(b, snapshot, 1);
            JsonNode boss = snapshot.path("payload").path("boss");
            if (!boss.isNull() && boss.path("hp").asInt() < 180 && boss.path("hp").asInt() > 30) return snapshot;
        }
        throw new AssertionError("Boss was never damaged by actual bullets");
    }

    protected JsonNode resume(Client client, Client progressingPeer) throws Exception {
        for (int attempt = 0; attempt < 20; attempt++) {
            sendWs(client, "RESUME", room, "{}");
            JsonNode first = receive(client);
            if (first.path("type").asText().equals("ERROR")) {
                assertThat(first.path("payload").path("code").asText()).isEqualTo("SERVER_BUSY");
                // A real next snapshot is a synchronization point, not a sleep or fake world mutation.
                next(progressingPeer, "SNAPSHOT");
                continue;
            }
            assertThat(first.path("type").asText()).isEqualTo("ROOM_STATE");
            assertThat(first.path("payload").path("matchId").asText()).isEqualTo(matchId);
            assertThat(first.path("payload").path("heartbeatTimeoutMs").asInt()).isEqualTo(30_000);
            JsonNode started = receive(client), snapshot = receive(client);
            assertThat(started.path("type").asText()).isEqualTo("GAME_STARTED");
            assertThat(started.path("payload").path("matchId").asText()).isEqualTo(matchId);
            assertThat(snapshot.path("type").asText()).isEqualTo("SNAPSHOT");
            assertThat(snapshot.path("payload").path("matchId").asText()).isEqualTo(matchId);
            return snapshot;
        }
        throw new AssertionError("Recovery never reached a settled step boundary");
    }

    protected JsonNode win(Client a, Client b, long resumedTick) throws Exception {
        long last = resumedTick;
        JsonNode lastSnapshot = null;
        for (int i = 0; i < 600; i++) {
            JsonNode frame = receive(a);
            if (frame.path("type").asText().equals("ROOM_STATE")) continue;
            if (frame.path("type").asText().equals("GAME_ENDED")) {
                JsonNode peer = next(b, "GAME_ENDED");
                assertThat(peer.path("payload")).isEqualTo(frame.path("payload"));
                assertThat(peer.path("tick")).isEqualTo(frame.path("tick"));
                JsonNode result = frame.path("payload");
                assertThat(result.path("matchId").asText()).isEqualTo(matchId);
                assertThat(result.path("reason").asText()).as("result=%s lastSnapshot=%s", result, lastSnapshot).isEqualTo("BOSS_DEFEATED");
                assertThat(result.path("outcome").asText()).isEqualTo("VICTORY");
                assertThat(result.path("leaderboardEligible").asBoolean()).isTrue();
                assertThat(result.path("ranked").asBoolean()).isFalse();
                int damage = 0;
                for (JsonNode player : result.path("results")) {
                    assertThat(player.path("bossDamage").asInt()).isPositive();
                    damage += player.path("bossDamage").asInt();
                }
                assertThat(damage).isEqualTo(180);
                pingBarrier(a); pingBarrier(b);
                assertThat(rooms.currentMatch(room)).isNull();
                return result;
            }
            assertThat(frame.path("type").asText()).isEqualTo("SNAPSHOT");
            assertThat(frame.path("tick").asLong()).isGreaterThan(last); last = frame.path("tick").asLong();
            lastSnapshot = frame.path("payload");
            steer(a, frame, 0); steer(b, frame, 1);
        }
        throw new AssertionError("Real Boss combat did not finish");
    }

    protected void steer(Client client, JsonNode frame, int index) throws Exception {
        JsonNode snapshot = frame.path("payload"), player = snapshot.path("players").get(index);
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
                    && !player.path("invincible").asBoolean()) {
                sendWs(client, "ACTION_INPUT", room, "{\"matchId\":\"" + matchId + "\",\"action\":\"DASH\"}");
            }
        }
        move(client, lateral, y > 450 ? -1 : 0);
    }

    protected void move(Client client, double x, double y) throws Exception {
        sendWs(client, "MOVE_INPUT", room, "{\"matchId\":\"" + matchId + "\",\"axisX\":" + x + ",\"axisY\":" + y + "}");
    }
    protected void sendWs(Client client, String type, String roomId, String payload) throws Exception {
        long seq = uploads.merge(client, 1L, Long::sum);
        client.socket().sendText(command(type, roomId, seq, payload), true).get(5, TimeUnit.SECONDS);
    }
    @Override protected JsonNode receive(Client client) throws Exception {
        JsonNode value = super.receive(client);
        long expected = downloads.merge(client, 1L, Long::sum);
        assertThat(value.path("seq").asLong()).isEqualTo(expected);
        assertThat(value.size()).isEqualTo(7);
        return value;
    }
    protected JsonNode next(Client client, String type) throws Exception {
        for (int i = 0; i < 1000; i++) {
            JsonNode value = receive(client);
            if (value.path("type").asText().equals(type)) return value;
            assertThat(value.path("type").asText()).isIn("SNAPSHOT", "ROOM_STATE");
        }
        throw new AssertionError("Missing " + type);
    }
    protected void pingBarrier(Client client) throws Exception {
        sendWs(client, "PING", null, "{}");
        assertThat(receive(client).path("type").asText()).isEqualTo("PONG");
    }
    protected record Battle(JsonNode a, JsonNode b, Client host, Client guest, RoomMatch runtime) { }
}
