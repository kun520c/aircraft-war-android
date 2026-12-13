package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.annotation.JsonProperty;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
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

    static MatchResult from(String roomId, SharedWorldView view, String reason, long endedAtMs) {
        var scores = new ArrayList<PlayerResult>(2);
        for (var player : view.getPlayers()) {
            scores.add(new PlayerResult(player.getPlayerId(), player.getScore()));
        }
        return new MatchResult(roomId, view.getMatchId(), view.getDifficulty().name(), reason,
                view.getTick(), endedAtMs, scores);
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
