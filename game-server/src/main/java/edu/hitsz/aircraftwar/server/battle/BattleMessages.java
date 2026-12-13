package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.annotation.JsonInclude;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.world.SharedEntityView;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import java.util.*;

/** WebSocket 收发的数据。只复制游戏需要的公开字段，游客凭据不随状态广播。 */
final class BattleMessages {
    private BattleMessages() { }
    static final Map<String, String> IDLE = Map.of("type", "STATE", "phase", "IDLE");
    static final Field FIELD = new Field(LogicField.WIDTH, LogicField.HEIGHT);
    // 每条指令只使用相应字段。旧客户端带来的 seq 只用于回显。
    record Command(String type, String roomId, String matchId, Difficulty difficulty, Boolean ready,
            Double axisX, Double axisY, Long seq) { }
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
    record Error(String type, String code, String message, Long requestSeq) { }
    record Pong(String type, Long requestSeq, long serverTimeMs) { }

    static Waiting waiting(GameRoom room) {
        var members = new ArrayList<Member>(2);
        for (PlayerConnection player : room.players) {
            members.add(new Member(player.id(), player.guest.nickname(), room.ready.contains(player), true));
        }
        return new Waiting("STATE", "WAITING", room.id, room.difficulty.name(), room.players.getFirst().id(), members);
    }

    static Running running(String roomId, SharedWorldView world) {
        var players = new ArrayList<Player>(2);
        for (var p : world.getPlayers()) {
            var plane = p.getAircraft();
            players.add(new Player(p.getPlayerId(), p.getEntityId(), p.getX(), p.getY(), plane.getWidth(), plane.getHeight(),
                    plane.getHp(), plane.getMaxHp(), plane.isValid(), p.getScore(), p.getDashTicks(),
                    p.getInvincibleTicks(), p.getCooldownTicks(), true));
        }
        return new Running("STATE", "RUNNING", roomId, world.getMatchId(), world.getTick(), world.getDifficulty().name(),
                FIELD, SharedWorld.STEP_MILLIS, players, entities(world.getEnemies()),
                entities(world.getBullets()), entity(world.getBoss()));
    }

    private static List<Entity> entities(List<SharedEntityView> tracked) {
        var entities = new ArrayList<Entity>(tracked.size());
        for (var item : tracked) entities.add(entity(item));
        return entities;
    }

    private static Entity entity(SharedEntityView tracked) {
        if (tracked == null) return null;
        var e = tracked.getEntity();
        return new Entity(tracked.getEntityId(), tracked.getOwnerPlayerId(), e.getKind().name(), e.getLocationX(),
                e.getLocationY(), e.getWidth(), e.getHeight(), e.getHp(), e.getMaxHp(), e.isValid());
    }
}
