package edu.hitsz.aircraftwar.server.battle;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** B10 的可信输入；业务资格与数据库持久化/已上榜是两件事。B07 只产生内存结果。 */
record MatchResult(String matchId, String difficulty, MatchEvent.EndReason reason, Outcome outcome,
        long finalTick, Instant endedAt, boolean leaderboardEligible, List<PlayerResult> players,
        UUID bossKillerPlayerId) {
    MatchResult { players = List.copyOf(players); }
    enum Outcome { VICTORY, DEFEAT, COMPLETED, ABORTED }
    record PlayerResult(UUID playerId, int score, int bossDamage) { }

    static MatchResult from(RoomMatch match, MatchEvent.EndReason reason, Instant endedAt) {
        var world = match.settledWorld;
        List<PlayerResult> players = world == null
                ? match.participants.stream().map(binding -> new PlayerResult(binding.player().playerId(), 0, 0)).toList()
                : world.getPlayers().stream().map(player -> new PlayerResult(player.getPlayerId(),
                        player.getScore(), player.getBossDamage())).toList();
        Outcome outcome = switch (reason) {
            case BOSS_DEFEATED -> Outcome.VICTORY;
            case ALL_PLAYERS_DOWN -> Outcome.DEFEAT;
            case TIME_LIMIT -> Outcome.COMPLETED;
            default -> Outcome.ABORTED;
        };
        return new MatchResult(match.loop.matchId, match.room.difficulty, reason, outcome,
                world == null ? 0 : world.getTick(), endedAt, outcome != Outcome.ABORTED, players,
                world == null ? null : world.getBossKillerPlayerId());
    }
}
