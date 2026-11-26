package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.annotation.JsonInclude;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.world.SharedEntityView;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import java.util.*;

/** 在业务锁内复制公开字段。两个 writer 可以同时编码同一份不可变消息。 */
final class BattleMessages {
    private BattleMessages() { }
    static final Map<String, String> IDLE = Map.of("type", "STATE", "phase", "IDLE");
    static final Field FIELD = new Field(LogicField.WIDTH, LogicField.HEIGHT);
    record Field(int width, int height) { }
    record Member(UUID playerId, String nickname, boolean ready, boolean online) { }
    record Waiting(String type, String phase, String roomId, String difficulty, UUID hostPlayerId, List<Member> members) { }
    record Player(UUID playerId, long entityId, double x, double y, int width, int height, int hp, int maxHp,
            boolean valid, int score, int dashTicks, int invincibleTicks, int cooldownTicks, boolean online) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Entity(long entityId, UUID ownerPlayerId, String kind, int x, int y, int width, int height,
            Integer hp, Integer maxHp, boolean valid) { }
    record Running(String type, String phase, String roomId, String matchId, long tick, String difficulty,
            Field field, int tickMs, List<Player> players, List<Entity> enemies, List<Entity> bullets, Entity boss) { }
    record Score(UUID playerId, int score) { }
    record Ended(String type, String phase, String roomId, String matchId, long finalTick, String reason,
            String difficulty, String outcome, long endedAtMs, boolean leaderboardEligible, List<Score> players) { }
    record Error(String type, String code, String message, Long requestSeq) { }
    record Pong(String type, long requestSeq, long serverTimeMs) { }

    static Waiting waiting(GameRoom room, Set<UUID> online, UUID connecting) {
        var members = new ArrayList<Member>(2);
        for (var member : room.members.values()) {
            var guest = member.guest;
            UUID id = guest.playerId();
            boolean ready = member.ready && !id.equals(connecting);
            members.add(new Member(id, guest.nickname(), ready, online.contains(id)));
        }
        return new Waiting("STATE", "WAITING", room.id, room.difficulty.name(), room.host, List.copyOf(members));
    }

    static Running running(String roomId, SharedWorldView world, Set<UUID> online) {
        var players = new ArrayList<Player>(2);
        for (var p : world.getPlayers()) {
            var plane = p.getAircraft();
            players.add(new Player(p.getPlayerId(), p.getEntityId(), p.getX(), p.getY(), plane.getWidth(), plane.getHeight(),
                    plane.getHp(), plane.getMaxHp(), plane.isValid(), p.getScore(), p.getDashTicks(),
                    p.getInvincibleTicks(), p.getCooldownTicks(), online.contains(p.getPlayerId())));
        }
        return new Running("STATE", "RUNNING", roomId, world.getMatchId(), world.getTick(), world.getDifficulty().name(),
                FIELD, SharedWorld.STEP_MILLIS, List.copyOf(players), entities(world.getEnemies()),
                entities(world.getBullets()), entity(world.getBoss()));
    }

    private static List<Entity> entities(List<SharedEntityView> tracked) {
        var entities = new ArrayList<Entity>(tracked.size());
        for (var item : tracked) entities.add(entity(item));
        return List.copyOf(entities);
    }

    private static Entity entity(SharedEntityView tracked) {
        if (tracked == null) return null;
        var e = tracked.getEntity();
        return new Entity(tracked.getEntityId(), tracked.getOwnerPlayerId(), e.getKind().name(), e.getLocationX(),
                e.getLocationY(), e.getWidth(), e.getHeight(), e.getHp(), e.getMaxHp(), e.isValid());
    }

    static Ended ended(String roomId, MatchResult result) {
        var scores = new ArrayList<Score>(2);
        for (var p : result.players()) scores.add(new Score(p.playerId(), p.score()));
        return new Ended("STATE", "ENDED", roomId, result.matchId(), result.finalTick(), result.reason().name(),
                result.difficulty(), result.outcome(), result.endedAtMs(), result.leaderboardEligible(), List.copyOf(scores));
    }
}
