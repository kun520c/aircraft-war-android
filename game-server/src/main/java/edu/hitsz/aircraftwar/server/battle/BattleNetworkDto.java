package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.annotation.JsonInclude;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.world.SharedEntityView;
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
            case BattleFrame.Waiting waiting -> {
                var lobby = waiting.lobby();
                yield new Waiting("STATE", "WAITING", waiting.roomId(), lobby.difficulty(), lobby.hostPlayerId(),
                        lobby.members().stream().map(m -> new Member(m.playerId(), m.nickname(), m.ready(), m.connected())).toList());
            }
            case BattleFrame.Running running -> {
                var world = running.world();
                var players = world.getPlayers().stream().map(p -> {
                    var aircraft = p.getAircraft();
                    return new Player(p.getPlayerId(), p.getEntityId(), p.getX(), p.getY(), aircraft.getWidth(),
                            aircraft.getHeight(), aircraft.getHp(), aircraft.getMaxHp(), aircraft.isValid(),
                            p.getScore(), p.getBossDamage(), p.getDashTicks(), p.getInvincibleTicks(),
                            p.getCooldownTicks(), running.online().contains(p.getPlayerId()));
                }).toList();
                yield new Running("STATE", "RUNNING", running.roomId(), world.getMatchId(), world.getTick(),
                        running.difficulty(), FIELD, RoomGameLoop.TICK_MILLIS, players,
                        world.getEnemies().stream().map(BattleNetworkDto::entity).toList(),
                        world.getBullets().stream().map(BattleNetworkDto::entity).toList(), entity(world.getBoss()));
            }
            case BattleFrame.Ended ended -> {
                var result = ended.result();
                yield new Ended("STATE", "ENDED", ended.roomId(), result.matchId(), result.finalTick(),
                        result.reason().name(), result.difficulty(), result.outcome().name(), result.endedAt().toEpochMilli(),
                        result.leaderboardEligible(), result.players().stream()
                                .map(p -> new Score(p.playerId(), p.score(), p.bossDamage())).toList(), result.bossKillerPlayerId());
            }
        };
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
