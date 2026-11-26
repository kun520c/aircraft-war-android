package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 终局后可跨线程传递。结局和入榜资格都从结束原因得出。 */
public record MatchResult(String matchId, String difficulty, EndReason reason, long finalTick,
        long endedAtMs, List<PlayerResult> players) {
    public MatchResult {
        players = List.copyOf(players);
        if (players.size() != 2 || players.getFirst().playerId().equals(players.getLast().playerId())) {
            throw new IllegalArgumentException("Two distinct players required");
        }
    }

    public enum EndReason { BOSS_DEFEATED, ALL_PLAYERS_DOWN, TIME_LIMIT, LEFT, RECONNECT_TIMEOUT, STEP_FAILED, SHUTDOWN }
    public record PlayerResult(UUID playerId, int score) { }

    public String outcome() {
        return switch (reason) {
            case BOSS_DEFEATED -> "VICTORY";
            case ALL_PLAYERS_DOWN -> "DEFEAT";
            case TIME_LIMIT -> "COMPLETED";
            case LEFT, RECONNECT_TIMEOUT, STEP_FAILED, SHUTDOWN -> "ABORTED";
        };
    }

    public boolean leaderboardEligible() {
        return !outcome().equals("ABORTED");
    }

    static MatchResult freeze(SharedWorldView view, EndReason reason, long endedAtMs) {
        var players = new ArrayList<PlayerResult>(2);
        for (var player : view.getPlayers()) {
            players.add(new PlayerResult(player.getPlayerId(), player.getScore()));
        }
        return new MatchResult(view.getMatchId(), view.getDifficulty().name(), reason, view.getTick(), endedAtMs, players);
    }
}
