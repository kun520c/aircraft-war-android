package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import java.util.List;
import java.util.UUID;

/** Immutable in-process results. No transport, session, credentials or mutable world. */
sealed interface MatchEvent {
    String roomId();
    String matchId();

    record Started(String roomId, String matchId, String difficulty, List<UUID> playerIds) implements MatchEvent {
        public Started {
            playerIds = List.copyOf(playerIds);
        }
    }

    record Snapshot(String roomId, String matchId, long tick, SharedWorldView world) implements MatchEvent { }

    record Ended(String roomId, String matchId, long finalTick, EndReason reason,
            MatchResult result) implements MatchEvent { }

    enum EndReason {
        BOSS_DEFEATED, ALL_PLAYERS_DOWN, TIME_LIMIT,
        COMPLETED, CANCELLED, PARTICIPANT_INELIGIBLE, RECONNECT_TIMEOUT,
        STEP_FAILED, RESULT_FAILED, SCHEDULER_FAILED, SHUTDOWN
    }
}
