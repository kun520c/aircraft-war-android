package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.world.SharedEntityView;
import java.util.List;
import java.util.UUID;

/** 显式 v1 网络投影；不把领域对象或凭据直接交给 Jackson。 */
final class BattleNetworkDto {
    private BattleNetworkDto() { }

    static Frame from(MatchEvent event, ObjectMapper json) {
        return switch (event) {
            case MatchEvent.Started started -> new Frame("GAME_STARTED", null, json.valueToTree(
                    new Started(started.matchId(), LogicField.WIDTH, LogicField.HEIGHT, RoomGameLoop.TICK_MILLIS)));
            case MatchEvent.Snapshot snapshot -> new Frame("SNAPSHOT", snapshot.tick(), json.valueToTree(
                    new Snapshot(snapshot.matchId(), snapshot.world().getPlayers().stream().map(player -> {
                        var aircraft = player.getAircraft();
                        return new Player(player.getPlayerId(), player.getEntityId(), player.getX(), player.getY(),
                                aircraft.getWidth(), aircraft.getHeight(), aircraft.getHp(), aircraft.getMaxHp(),
                                aircraft.isValid(), player.getScore(), player.getBossDamage(), player.getDashTicks(),
                                player.getInvincibleTicks(), player.getCooldownTicks(), player.isInvincible());
                    }).toList(), snapshot.world().getEnemies().stream().map(BattleNetworkDto::entity).toList(),
                            snapshot.world().getBullets().stream().map(BattleNetworkDto::entity).toList(),
                            List.of(), entity(snapshot.world().getBoss()))));
            case MatchEvent.Ended ended -> {
                MatchResult result = ended.result();
                yield new Frame("GAME_ENDED", result.finalTick(), json.valueToTree(new Ended(result.matchId(),
                        result.reason().name(), false, result.players().stream().map(player -> new PlayerResult(
                                player.playerId(), player.score(), player.bossDamage())).toList(), result.difficulty(),
                        result.outcome().name(), result.leaderboardEligible(), result.finalTick(),
                        result.endedAt().toEpochMilli(), result.bossKillerPlayerId())));
            }
        };
    }

    private static Entity entity(SharedEntityView tracked) {
        if (tracked == null) return null;
        var value = tracked.getEntity();
        return new Entity(tracked.getEntityId(), tracked.getOwnerPlayerId(), value.getKind().name(),
                value.getLocationX(), value.getLocationY(), value.getWidth(), value.getHeight(),
                value.getHp(), value.getMaxHp(), value.getPower(), value.isValid());
    }

    record Frame(String type, Long tick, ObjectNode payload) { }
    private record Started(String matchId, int worldWidth, int worldHeight, int tickMs) { }
    private record Player(UUID playerId, long entityId, double x, double y, int width, int height,
            Integer hp, Integer maxHp, boolean valid, int score, int bossDamage, int dashTicks,
            int invincibleTicks, int cooldownTicks, boolean invincible) { }
    private record Entity(long entityId, UUID ownerPlayerId, String kind, int x, int y, int width, int height,
            Integer hp, Integer maxHp, Integer power, boolean valid) { }
    private record Snapshot(String matchId, List<Player> players, List<Entity> enemies, List<Entity> bullets,
            List<Object> props, Entity boss) { }
    private record PlayerResult(UUID playerId, int score, int bossDamage) { }
    private record Ended(String matchId, String reason, boolean ranked, List<PlayerResult> results,
            String difficulty, String outcome, boolean leaderboardEligible, long finalTick,
            long endedAtMs, UUID bossKillerPlayerId) { }
}
