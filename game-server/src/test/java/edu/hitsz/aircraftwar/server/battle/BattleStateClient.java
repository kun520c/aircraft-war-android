package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Independent, test-side screen model for one authenticated login. No server DTOs or Core types. */
final class BattleStateClient {
    private final ObjectMapper json = new ObjectMapper();
    private final Map<UUID, Result> finished = new HashMap<>();
    private long socket;
    private boolean first;
    private String phase;
    private String roomId;
    World world;
    Result result;

    long open() { first = true; return ++socket; }
    int resultCount() { return finished.size(); }

    boolean accept(long source, JsonNode frame) throws IOException {
        if (source != socket || !frame.required("type").asText().equals("STATE")) return false;
        String incoming = frame.required("phase").asText();
        switch (incoming) {
            case "IDLE", "WAITING" -> {
                if (!first && "RUNNING".equals(phase)) return false;
                roomId = incoming.equals("WAITING") ? frame.required("roomId").asText() : null;
                world = null;
                result = null;
            }
            case "RUNNING" -> {
                var next = json.treeToValue(frame, World.class);
                if (finished.containsKey(next.matchId())) return false;
                if (world != null && world.matchId().equals(next.matchId())) {
                    if (!world.roomId().equals(next.roomId()) || next.tick() < world.tick()
                            || (!first && next.tick() == world.tick())) return false;
                } else if (!first && !("WAITING".equals(phase) && next.roomId().equals(roomId))) return false;
                roomId = next.roomId();
                world = next;
                result = null;
            }
            case "ENDED" -> {
                var end = json.treeToValue(frame, Result.class);
                var prior = finished.get(end.matchId());
                if (prior != null && !prior.equals(end)) throw new IOException("Conflicting final result");
                if (!first && (world == null || !world.matchId().equals(end.matchId()))) return false;
                if (world != null && world.matchId().equals(end.matchId()) &&
                        (!world.roomId().equals(end.roomId()) || end.finalTick() < world.tick())) {
                    throw new IOException("Final result precedes accepted world");
                }
                finished.putIfAbsent(end.matchId(), end);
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

    record Field(int width, int height) { }
    record Pilot(UUID playerId, long entityId, double x, double y, int width, int height, int hp, int maxHp,
            boolean valid, int score, int bossDamage, int dashTicks, int invincibleTicks, int cooldownTicks, boolean online) { }
    record Enemy(long entityId, String kind, int x, int y, int width, int height, int hp, int maxHp, boolean valid) { }
    record Bullet(long entityId, String kind, UUID ownerPlayerId, int x, int y, int width, int height, int power, boolean valid) { }
    record World(String type, String phase, String roomId, UUID matchId, long tick, String difficulty,
            Field field, int tickMs, List<Pilot> players, List<Enemy> enemies, List<Bullet> bullets, Enemy boss) { }
    record Score(UUID playerId, int score, int bossDamage) { }
    record Result(String type, String phase, String roomId, UUID matchId, long finalTick, String reason,
            String difficulty, String outcome, long endedAtMs, boolean leaderboardEligible, List<Score> players,
            UUID bossKillerPlayerId) { }
}
