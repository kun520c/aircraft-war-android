package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import java.util.Set;
import java.util.UUID;

/** Frozen at lifecycle commit. A frame can never resolve another socket or read a mutable world. */
sealed interface BattleFrame {
    enum Idle implements BattleFrame { INSTANCE }
    record Waiting(String roomId, GameRoom.State lobby) implements BattleFrame { }
    record Running(String roomId, String difficulty, SharedWorldView world, Set<UUID> online,
            boolean baseline) implements BattleFrame {
        public Running { online = Set.copyOf(online); }
        String matchId() { return world.getMatchId(); }
        long tick() { return world.getTick(); }
    }
    record Ended(String roomId, MatchResult result) implements BattleFrame {
        String matchId() { return result.matchId(); }
    }
    record Pong(long requestSeq, long serverTimeMs) implements BattleFrame { }
    record Error(String code, String message, Long requestSeq) implements BattleFrame { }
}
