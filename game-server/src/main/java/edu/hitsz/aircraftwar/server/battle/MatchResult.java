package edu.hitsz.aircraftwar.server.battle;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 权威终局的时间精度与 WebSocket 和成绩 REST 相同。 */
public record MatchResult(String matchId, String difficulty, EndReason reason, Outcome outcome,
        long finalTick, Instant endedAt, boolean leaderboardEligible, List<PlayerResult> players,
        UUID bossKillerPlayerId) {
    public MatchResult {
        players = List.copyOf(players);
        endedAt = Instant.ofEpochMilli(endedAt.toEpochMilli());
    }
    public enum EndReason {
        BOSS_DEFEATED, ALL_PLAYERS_DOWN, TIME_LIMIT,
        COMPLETED, CANCELLED, PARTICIPANT_INELIGIBLE, RECONNECT_TIMEOUT,
        STEP_FAILED, RESULT_FAILED, SCHEDULER_FAILED, SHUTDOWN
    }
    public enum Outcome { VICTORY, DEFEAT, COMPLETED, ABORTED }
    public record PlayerResult(UUID playerId, int score, int bossDamage) { }

    static MatchResult from(RoomMatch match, EndReason reason, Instant endedAt) {
        var world = match.settledWorld;
        List<PlayerResult> players = world.getPlayers().stream().map(player -> new PlayerResult(
                player.getPlayerId(), player.getScore(), player.getBossDamage())).toList();
        Outcome outcome = switch (reason) {
            case BOSS_DEFEATED -> Outcome.VICTORY;
            case ALL_PLAYERS_DOWN -> Outcome.DEFEAT;
            case TIME_LIMIT -> Outcome.COMPLETED;
            default -> Outcome.ABORTED;
        };
        return new MatchResult(match.loop.matchId, match.room.difficulty, reason, outcome,
                world.getTick(), endedAt, outcome != Outcome.ABORTED, players,
                world.getBossKillerPlayerId());
    }
}
