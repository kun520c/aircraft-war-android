package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.UUID;

/** 独立解码客户端实际收到的对局帧，检查字段、对局编号和先后顺序。 */
final class BattleStateClient {
    private final ObjectMapper json = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
    private World world;

    boolean accept(JsonNode frame) throws IOException {
        if (!frame.required("type").asText().equals("STATE")) return false;
        switch (frame.required("phase").asText()) {
            case "RUNNING" -> {
                // 敌弹省略发射者，其他必填字段仍由严格解码检查。
                JsonNode wire = frame.deepCopy();
                for (var bullet : wire.required("bullets")) {
                    if (!bullet.has("ownerPlayerId")) ((ObjectNode) bullet).putNull("ownerPlayerId");
                }
                var next = json.treeToValue(wire, World.class);
                if (world != null && (!world.matchId().equals(next.matchId())
                        || !world.roomId().equals(next.roomId()) || next.tick() <= world.tick())) return false;
                world = next;
                return true;
            }
            case "ENDED" -> {
                var end = json.treeToValue(frame, Result.class);
                if (world == null || !world.matchId().equals(end.matchId())
                        || !world.roomId().equals(end.roomId())) return false;
                // 自然终局由下一步触发。主动退出或掉线可能发生在两次推进之间。
                return end.finalTick() > world.tick()
                        || (end.finalTick() == world.tick() && "ABORTED".equals(end.outcome()));
            }
            default -> throw new IOException("非对局消息");
        }
    }

    record Field(int width, int height) { }
    record Pilot(UUID playerId, long entityId, double x, double y, int width, int height, int hp, int maxHp,
            boolean valid, int score, int dashTicks, int invincibleTicks, int cooldownTicks, boolean online) { }
    record Enemy(long entityId, String kind, int x, int y, int width, int height, int hp, int maxHp, boolean valid) { }
    record Bullet(long entityId, String kind, UUID ownerPlayerId, int x, int y, int width, int height, boolean valid) { }
    record World(String type, String phase, String roomId, UUID matchId, long tick, String difficulty,
            Field field, int tickMs, List<Pilot> players, List<Enemy> enemies, List<Bullet> bullets, Enemy boss) { }
    record Score(UUID playerId, int score) { }
    record Result(String type, String phase, String roomId, UUID matchId, long finalTick, String reason,
            String difficulty, String outcome, long endedAtMs, boolean leaderboardEligible, List<Score> players) { }
}
