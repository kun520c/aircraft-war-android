package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 双方收到的 ENDED 消息同时也是写库依据。房间移除后，这份成绩不会再变化。 */
public record MatchResult(String roomId, String matchId, String difficulty, String reason,
        long finalTick, long endedAtMs, List<PlayerResult> players) {
    public record PlayerResult(UUID playerId, int score) { }

    public MatchResult {
        players = List.copyOf(players);
        if (players.size() != 2 || players.getFirst().playerId().equals(players.getLast().playerId())) {
            throw new IllegalArgumentException("需要两名不同的玩家");
        }
    }

    /** 结算只读取两人的分数，不必再复制整屏敌机和子弹。 */
    static MatchResult from(GameRoom room, String reason, long endedAtMs) {
        var scores = new ArrayList<PlayerResult>(2);
        for (var player : room.players) {
            scores.add(new PlayerResult(player.id(), room.world.getScore(player.id())));
        }
        return new MatchResult(room.id, room.world.getMatchId(), room.difficulty.name(), reason,
                room.world.getTick(), endedAtMs, scores);
    }

    // Jackson 把这几个只读属性和成绩一起发给客户端。
    public String getType() { return "STATE"; }
    public String getPhase() { return "ENDED"; }

    @JsonProperty("outcome")
    public String outcome() {
        return switch (reason) {
            case "BOSS_DEFEATED" -> "VICTORY";
            case "ALL_PLAYERS_DOWN" -> "DEFEAT";
            case "TIME_LIMIT" -> "COMPLETED";
            default -> "ABORTED";
        };
    }

    public boolean isLeaderboardEligible() {
        return !outcome().equals("ABORTED");
    }
}
