package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.annotation.JsonInclude;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.world.EntityView;
import edu.hitsz.aircraftwar.core.world.PlayerAircraftView;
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

    /** 开局和对局进行中，从同一帧取出两人的位置、生命和分数，交给 GameRoom.broadcast。 */
    static Running running(String roomId, SharedWorldView world) {
        List<Player> players = new ArrayList<>(2);
        for (PlayerAircraftView player : world.getPlayers()) {
            EntityView plane = player.getAircraft();
            players.add(new Player(player.getPlayerId(), player.getEntityId(), player.getX(), player.getY(),
                    plane.getWidth(), plane.getHeight(), plane.getHp(), plane.getMaxHp(), plane.isValid(),
                    player.getScore(), player.getDashTicks(), player.getInvincibleTicks(), player.getCooldownTicks(), true));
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
        EntityView entity = tracked.getEntity();
        return new Entity(tracked.getEntityId(), tracked.getOwnerPlayerId(), entity.getKind().name(),
                entity.getLocationX(), entity.getLocationY(), entity.getWidth(), entity.getHeight(),
                entity.getHp(), entity.getMaxHp(), entity.isValid());
    }
}
