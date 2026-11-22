package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.annotation.JsonInclude;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.world.EntityView;
import edu.hitsz.aircraftwar.core.world.PlayerAircraftView;
import edu.hitsz.aircraftwar.core.world.SharedEntityView;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Explicit v2 wire fields. Domain objects and login identities never reach the JSON encoder. */
final class BattleNetworkDto {
    private BattleNetworkDto() { }

    static Object project(BattleFrame item) {
        return switch (item) {
            case BattleFrame.Idle ignored -> Map.of("type", "STATE", "phase", "IDLE");
            case BattleFrame.Pong pong -> Map.of("type", "PONG", "requestSeq", pong.requestSeq(),
                    "serverTimeMs", pong.serverTimeMs());
            case BattleFrame.Error error -> new Error("ERROR", error.code(), error.message(), error.requestSeq());
            case BattleFrame.Waiting waiting -> projectWaiting(waiting);
            case BattleFrame.Running running -> projectRunning(running);
            case BattleFrame.Ended ended -> projectEnded(ended);
        };
    }

    private static Waiting projectWaiting(BattleFrame.Waiting frame) {
        GameRoom.State lobby = frame.lobby();
        List<Member> members = lobby.members().stream()
                .map(member -> new Member(member.playerId(), member.nickname(), member.ready(), member.connected()))
                .toList();
        return new Waiting("STATE", "WAITING", frame.roomId(), lobby.difficulty(), lobby.hostPlayerId(), members);
    }

    private static Running projectRunning(BattleFrame.Running frame) {
        SharedWorldView world = frame.world();
        List<Player> players = new ArrayList<>(world.getPlayers().size());
        for (PlayerAircraftView player : world.getPlayers()) {
            EntityView aircraft = player.getAircraft();
            players.add(new Player(player.getPlayerId(), player.getEntityId(), player.getX(), player.getY(),
                    aircraft.getWidth(), aircraft.getHeight(), aircraft.getHp(), aircraft.getMaxHp(), aircraft.isValid(),
                    player.getScore(), player.getBossDamage(), player.getDashTicks(), player.getInvincibleTicks(),
                    player.getCooldownTicks(), frame.online().contains(player.getPlayerId())));
        }
        return new Running("STATE", "RUNNING", frame.roomId(), world.getMatchId(), world.getTick(), frame.difficulty(),
                FIELD, RoomGameLoop.TICK_MILLIS, List.copyOf(players),
                world.getEnemies().stream().map(BattleNetworkDto::entity).toList(),
                world.getBullets().stream().map(BattleNetworkDto::entity).toList(), entity(world.getBoss()));
    }

    private static Ended projectEnded(BattleFrame.Ended frame) {
        MatchResult result = frame.result();
        List<Score> scores = result.players().stream()
                .map(player -> new Score(player.playerId(), player.score(), player.bossDamage()))
                .toList();
        return new Ended("STATE", "ENDED", frame.roomId(), result.matchId(), result.finalTick(),
                result.reason().name(), result.difficulty(), result.outcome().name(), result.endedAt().toEpochMilli(),
                result.leaderboardEligible(), scores, result.bossKillerPlayerId());
    }

    private static Entity entity(SharedEntityView tracked) {
        if (tracked == null) return null;
        var e = tracked.getEntity();
        return new Entity(tracked.getEntityId(), tracked.getOwnerPlayerId(), e.getKind().name(),
                e.getLocationX(), e.getLocationY(), e.getWidth(), e.getHeight(), e.getHp(), e.getMaxHp(), e.getPower(), e.isValid());
    }

    private static final Field FIELD = new Field(LogicField.WIDTH, LogicField.HEIGHT);
    private record Field(int width, int height) { }
    private record Member(UUID playerId, String nickname, boolean ready, boolean online) { }
    private record Waiting(String type, String phase, String roomId, String difficulty, UUID hostPlayerId, List<Member> members) { }
    private record Player(UUID playerId, long entityId, double x, double y, int width, int height,
            int hp, int maxHp, boolean valid, int score, int bossDamage, int dashTicks, int invincibleTicks,
            int cooldownTicks, boolean online) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record Entity(long entityId, UUID ownerPlayerId, String kind, int x, int y, int width, int height,
            Integer hp, Integer maxHp, Integer power, boolean valid) { }
    private record Running(String type, String phase, String roomId, String matchId, long tick, String difficulty,
            Field field, int tickMs, List<Player> players, List<Entity> enemies, List<Entity> bullets, Entity boss) { }
    private record Score(UUID playerId, int score, int bossDamage) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record Ended(String type, String phase, String roomId, String matchId, long finalTick, String reason,
            String difficulty, String outcome, long endedAtMs, boolean leaderboardEligible, List<Score> players,
            UUID bossKillerPlayerId) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record Error(String type, String code, String message, Long requestSeq) { }
}
