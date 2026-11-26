package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.UUID;

/** Independent, test-side screen model for one persistent guest. No server DTOs or Core types. */
final class BattleStateClient {
    private final ObjectMapper json = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
    private Result lastEnd;
    private long socket;
    private boolean first;
    private String phase;
    private String roomId;
    World world;
    Result result;

    long open() { first = true; return ++socket; }

    boolean accept(long source, JsonNode frame) throws IOException {
        if (source != socket || !frame.required("type").asText().equals("STATE")) return false;
        String incoming = frame.required("phase").asText();
        switch (incoming) {
            case "IDLE", "WAITING" -> {
                if (!first && "RUNNING".equals(phase)) return false;
                if (incoming.equals("WAITING")) {
                    roomId = json.treeToValue(frame, Lobby.class).roomId();
                } else {
                    json.treeToValue(frame, Idle.class);
                    roomId = null;
                }
                world = null;
                result = null;
            }
            case "RUNNING" -> {
                // 敌方子弹省略 ownerPlayerId；其他必填字段仍由严格 record 解码检查。
                JsonNode wire = frame.deepCopy();
                for (var bullet : wire.required("bullets")) {
                    if (!bullet.has("ownerPlayerId")) ((ObjectNode) bullet).putNull("ownerPlayerId");
                }
                var next = json.treeToValue(wire, World.class);
                if (lastEnd != null && lastEnd.matchId().equals(next.matchId())) return false;
                if (world != null && world.matchId().equals(next.matchId())) {
                    if (!world.roomId().equals(next.roomId()) || next.tick() < world.tick()
                            || (!first && next.equals(world))) return false;
                } else if (!first && !("WAITING".equals(phase) && next.roomId().equals(roomId))) return false;
                roomId = next.roomId();
                world = next;
                result = null;
            }
            case "ENDED" -> {
                var end = json.treeToValue(frame, Result.class);
                if (lastEnd != null && lastEnd.matchId().equals(end.matchId()) && !lastEnd.equals(end)) {
                    throw new IOException("Conflicting final result");
                }
                if (!first && (world == null || !world.matchId().equals(end.matchId()))) return false;
                if (world != null && world.matchId().equals(end.matchId()) &&
                        (!world.roomId().equals(end.roomId()) || end.finalTick() < world.tick())) {
                    throw new IOException("Final result precedes accepted world");
                }
                lastEnd = end;
                roomId = end.roomId();
                result = end;
                world = null;
            }
            default -> throw new IOException("Unknown phase " + incoming);
        }
        first = false;
        phase = incoming;
        return true;
    }

    record Idle(String type, String phase) { }
    record Member(UUID playerId, String nickname, boolean ready, boolean online) { }
    record Lobby(String type, String phase, String roomId, String difficulty, UUID hostPlayerId, List<Member> members) { }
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
