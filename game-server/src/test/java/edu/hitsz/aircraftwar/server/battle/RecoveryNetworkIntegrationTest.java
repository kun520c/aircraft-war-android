package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.score.CoopScoreWriter;
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.web.socket.CloseStatus;
import static edu.hitsz.aircraftwar.server.battle.BattleWire.kind;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@Import(RecoveryNetworkIntegrationTest.BattleConfiguration.class)
@Timeout(75)
class RecoveryNetworkIntegrationTest extends RecoveryNetworkTestSupport {

    @TestConfiguration(proxyBeanMethods = false)
    static class BattleConfiguration {
        @Bean @Primary RoomMatchService recoveryMatches(ConnectionRegistry connections, RoomManager rooms, SessionRegistry auth, CoopScoreWriter writer) {
            return new RoomMatchService(connections, rooms, auth, writer::submit, new MatchScheduler(), System::nanoTime,
                    (id, ids, difficulty) -> SharedWorld.create(id, ids, difficulty, 2, 60, 1500));
        }
    }

    @ParameterizedTest @ValueSource(strings = {"heartbeat", "disconnect"})
    void realBossBattleResumesWithSameTokenAndBothPlayersWin(String scenario) throws Exception {
        Battle battle = startBattle(scenario);
        Client a = battle.host(), b = battle.guest();
        JsonNode before = reachDamagedBoss(a, b);
        JsonNode accessA = battle.a();
        var originalA = registry.find(UUID.fromString(value(accessA, "playerId")));
        if (scenario.equals("heartbeat")) {
            // TCP remains open and server still sends snapshots; only A's uplink is silent.
            sendWs(a, "PING", null, "{}"); next(a, "PONG"); // All preceding A inputs have been processed at t0.
            clock.advance(Duration.ofSeconds(29)); sendWs(b, "PING", null, "{}"); next(b, "PONG");
            assertThat(originalA.isOpen()).isTrue();
            clock.advance(Duration.ofSeconds(1));
            // Observe the actual @Scheduled scanner, without invoking a close callback or timeout helper.
            await().atMost(Duration.ofSeconds(5)).until(() -> battle.host().socket().isInputClosed());
            long offlineTick;
            synchronized (rooms) { offlineTick = battle.runtime().settledWorld.getTick(); }
            JsonNode continuing;
            do { continuing = next(b, "RUNNING"); } while (continuing.path("tick").asLong() <= offlineTick + 5);
            assertThat(rooms.currentMatch(room)).isSameAs(battle.runtime());
            assertThat(continuing.path("boss").path("hp").asInt())
                    .isLessThanOrEqualTo(before.path("boss").path("hp").asInt());
        } else {
            a.socket().sendClose(1000, "temporary loss").get(5, TimeUnit.SECONDS);
        }
        a = openSocket(accessA, "");
        JsonNode recovered = readRecovery(a);
        assertThat(recovered.path("tick").asLong()).isGreaterThanOrEqualTo(before.path("tick").asLong());
        assertThat(rooms.currentMatch(room)).isSameAs(battle.runtime());
        assertThat(recovered.path("boss").path("hp").asInt())
                .isLessThanOrEqualTo(before.path("boss").path("hp").asInt());
        for (int p = 0; p < 2; p++) {
            JsonNode prior = before.path("players").get(p), now = recovered.path("players").get(p);
            assertThat(now.path("playerId")).isEqualTo(prior.path("playerId"));
            assertThat(now.path("entityId")).isEqualTo(prior.path("entityId"));
            assertThat(now.path("hp").asInt()).isLessThanOrEqualTo(prior.path("hp").asInt());
            assertThat(now.path("score").asInt()).isGreaterThanOrEqualTo(prior.path("score").asInt());
            assertThat(now.path("bossDamage").asInt()).isGreaterThanOrEqualTo(prior.path("bossDamage").asInt());
        }
        var newA = registry.find(UUID.fromString(value(accessA, "playerId")));
        handler.afterConnectionClosed(originalA, CloseStatus.NORMAL);
        assertThat(registry.find(UUID.fromString(value(accessA, "playerId")))).isSameAs(newA);
        move(a, 0, 0); move(b, 0, 0);
        JsonNode result = win(a, b, recovered.path("tick").asLong());
        assertThat(battle.runtime().result.finalTick()).isEqualTo(result.path("finalTick").asLong());
        System.out.println("R4 HTTP/MySQL/WS scenario=" + scenario + " resumeTick=" + recovered.path("tick")
                + " finalTick=" + result.path("finalTick") + " bossDamage=180 sameWorld=true");
    }

    @ParameterizedTest @ValueSource(strings = {"logout", "login", "disable", "offline_logout"})
    void revokedLoginCannotRecoverOriginalWorld(String scenario) throws Exception {
        Battle battle = startBattle("deny_" + scenario);
        JsonNode tokens = battle.a(); Client a = battle.host();
        next(a, "RUNNING");
        String token = value(tokens, "accessToken");
        JsonNode newLogin = null;
        if (scenario.equals("offline_logout")) {
            a.socket().sendClose(1000, "temporary loss").get(5, TimeUnit.SECONDS);
            await().atMost(Duration.ofSeconds(5)).until(() -> {
                synchronized (rooms) { return battle.runtime().room.members.get(players.getFirst()).reconnectDeadline != null; }
            });
        }
        switch (scenario) {
            case "logout", "offline_logout" -> assertThat(logout(token).statusCode()).isEqualTo(204);
            case "login" -> newLogin = login("recover_a_deny_login");
            case "disable" -> sessions.disablePlayer(UUID.fromString(value(tokens, "playerId")));
            default -> throw new AssertionError();
        }
        error(me(value(tokens, "accessToken")), 401, "UNAUTHENTICATED");
        rejected401("", "Authorization", "Bearer " + value(tokens, "accessToken"));
        JsonNode end = next(battle.guest(), "ENDED");
        assertThat(end.path("reason").asText()).isEqualTo("PARTICIPANT_INELIGIBLE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_score WHERE match_id=?",
                Integer.class, end.required("matchId").textValue())).isZero();
        assertThat(end.path("leaderboardEligible").asBoolean()).isFalse();
        assertThat(rooms.currentMatch(room)).isNull();
        assertThat(matches.cancel(battle.runtime())).isFalse();
        pingBarrier(battle.guest());
        if (newLogin != null) {
            Client replacement = connect(newLogin, "");
            sendWs(replacement, "CREATE", null, "{\"difficulty\":\"EASY\"}");
            assertThat(receive(replacement).path("roomId").asText()).isNotEqualTo(room);
        }
    }

    @Test void teammateWinsWhileOtherPlayerIsOfflineAndOriginalSessionClaimsSameResult() throws Exception {
        Battle battle = startBattle("result");
        JsonNode before = reachDamagedBoss(battle.host(), battle.guest());
        battle.host().socket().sendClose(1000, "temporary loss").get(5, TimeUnit.SECONDS);
        JsonNode ended = null;
        for (int i = 0; i < 600; i++) {
            JsonNode frame = receive(battle.guest());
            if (kind(frame).equals("WAITING")) continue;
            if (kind(frame).equals("ENDED")) { ended = frame; break; }
            assertThat(kind(frame)).isEqualTo("RUNNING");
            if (frame.path("tick").asLong() <= before.path("tick").asLong()) continue;
            steer(battle.guest(), frame, 1);
        }
        assertThat(ended).isNotNull();
        assertThat(ended.path("reason").asText()).isEqualTo("BOSS_DEFEATED");
        Client restored = openSocket(battle.a(), "");
        JsonNode claimed = receive(restored);
        var screen = new BattleStateClient();
        assertThat(screen.accept(screen.open(), claimed)).isTrue();
        assertThat(screen.result.outcome()).isEqualTo("VICTORY");
        assertThat(screen.resultCount()).isOne();
        assertThat(kind(claimed)).isEqualTo("ENDED");
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM match_score WHERE match_id=?", Integer.class, claimed.required("matchId").textValue())).isEqualTo(2));
        assertThat(claimed).isEqualTo(ended);
        pingBarrier(restored); pingBarrier(battle.guest());
    }

}
