package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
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
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@Import(RecoveryNetworkIntegrationTest.BattleConfiguration.class)
@Timeout(75)
class RecoveryNetworkIntegrationTest extends RecoveryNetworkTestSupport {

    @TestConfiguration(proxyBeanMethods = false)
    static class BattleConfiguration {
        @Bean @Primary RoomMatchService recoveryMatches(ConnectionRegistry connections, RoomManager rooms, SessionRegistry auth) {
            return new RoomMatchService(connections, rooms, auth, new MatchScheduler(), System::nanoTime,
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
            do { continuing = next(b, "SNAPSHOT"); } while (continuing.path("tick").asLong() <= offlineTick + 5);
            assertThat(rooms.currentMatch(room)).isSameAs(battle.runtime());
            assertThat(continuing.path("payload").path("boss").path("hp").asInt())
                    .isLessThanOrEqualTo(before.path("payload").path("boss").path("hp").asInt());
        } else {
            a.socket().sendClose(1000, "temporary loss").get(5, TimeUnit.SECONDS);
        }
        a = connect(accessA, "");
        JsonNode recovered = resume(a, b);
        assertThat(recovered.path("tick").asLong()).isGreaterThanOrEqualTo(before.path("tick").asLong());
        assertThat(rooms.currentMatch(room)).isSameAs(battle.runtime());
        assertThat(recovered.path("payload").path("boss").path("hp").asInt())
                .isLessThanOrEqualTo(before.path("payload").path("boss").path("hp").asInt());
        for (int p = 0; p < 2; p++) {
            JsonNode prior = before.path("payload").path("players").get(p), now = recovered.path("payload").path("players").get(p);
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
        System.out.println("R2 HTTP/MySQL/WS: scenario=" + scenario + " resumeTick=" + recovered.path("tick")
                + " finalTick=" + result.path("finalTick") + " bossDamage=180 sameWorld=true");
    }

    @ParameterizedTest @ValueSource(strings = {"logout", "login", "disable", "offline_logout"})
    void realRevocationCannotBeBypassedByResumeOrCachedIdentity(String scenario) throws Exception {
        Battle battle = startBattle("deny_" + scenario);
        JsonNode tokens = battle.a(); Client a = battle.host();
        next(a, "SNAPSHOT");
        String token = value(tokens, "accessToken");
        JsonNode newLogin = null;
        if (scenario.equals("offline_logout")) {
            a.socket().sendClose(1000, "temporary loss").get(5, TimeUnit.SECONDS);
            await().atMost(Duration.ofSeconds(5)).until(() -> {
                synchronized (rooms) { return battle.runtime().room.members.get(players.getFirst()).session == null; }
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
        JsonNode end = next(battle.guest(), "GAME_ENDED");
        assertThat(end.path("payload").path("reason").asText()).isEqualTo("PARTICIPANT_INELIGIBLE");
        assertThat(end.path("payload").path("leaderboardEligible").asBoolean()).isFalse();
        assertThat(rooms.currentMatch(room)).isNull();
        assertThat(matches.cancel(battle.runtime())).isFalse();
        pingBarrier(battle.guest());
        if (newLogin != null) {
            Client replacement = connect(newLogin, ""); sendWs(replacement, "RESUME", room, "{}");
            assertThat(receive(replacement).path("payload").path("code").asText()).isEqualTo("RESUME_EXPIRED");
        }
    }

    @Test void teammateWinsWhileOtherPlayerIsOfflineAndOriginalSessionClaimsSameResult() throws Exception {
        Battle battle = startBattle("result");
        JsonNode before = reachDamagedBoss(battle.host(), battle.guest());
        battle.host().socket().sendClose(1000, "temporary loss").get(5, TimeUnit.SECONDS);
        JsonNode ended = null;
        for (int i = 0; i < 600; i++) {
            JsonNode frame = receive(battle.guest());
            if (frame.path("type").asText().equals("ROOM_STATE")) continue;
            if (frame.path("type").asText().equals("GAME_ENDED")) { ended = frame; break; }
            assertThat(frame.path("type").asText()).isEqualTo("SNAPSHOT");
            if (frame.path("tick").asLong() <= before.path("tick").asLong()) continue;
            steer(battle.guest(), frame, 1);
        }
        assertThat(ended).isNotNull();
        assertThat(ended.path("payload").path("reason").asText()).isEqualTo("BOSS_DEFEATED");
        Client restored = connect(battle.a(), ""); sendWs(restored, "RESUME", room, "{}");
        JsonNode claimed = receive(restored);
        assertThat(claimed.path("type").asText()).isEqualTo("GAME_ENDED");
        assertThat(claimed.path("payload")).isEqualTo(ended.path("payload"));
        pingBarrier(restored); pingBarrier(battle.guest());
    }

}
