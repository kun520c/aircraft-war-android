package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorldView;

/** Immutable material for a single physical socket. JSON construction belongs to its writer. */
sealed interface BattleFrame {
    String roomId();

    record Control(String type, String roomId, Object payload) implements BattleFrame { }
    record Started(String roomId, String matchId) implements BattleFrame { }
    record Snapshot(String roomId, SharedWorldView world, boolean baseline) implements BattleFrame {
        String matchId() { return world.getMatchId(); }
        long tick() { return world.getTick(); }
    }
    record Ended(String roomId, MatchResult result) implements BattleFrame {
        String matchId() { return result.matchId(); }
    }
}
