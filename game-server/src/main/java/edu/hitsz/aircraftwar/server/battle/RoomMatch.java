package edu.hitsz.aircraftwar.server.battle;

import java.util.ArrayList;
import java.util.List;

/** Identity and resources for one candidate, transferred to its room at publication. */
final class RoomMatch {
    final GameRoom room;
    final RoomGameLoop loop;
    final List<ConnectionRegistry.Binding> participants;

    // Task belongs to the start caller until publication. The room owns it after that.
    MatchScheduler.Task task;
    // Written under the RoomManager monitor. Early scheduler callbacks only inspect state.
    volatile State state = State.PREPARED;
    MatchEvent.EndReason ineligibleReason;
    long lastPublishedTick;
    // Accepted world state, even when the bounded event queue drops a snapshot. Never a mutable world.
    edu.hitsz.aircraftwar.core.world.SharedWorldView settledWorld;
    MatchResult result;

    enum State { PREPARED, ACTIVE, ENDED }

    RoomMatch(GameRoom room, RoomGameLoop loop, List<ConnectionRegistry.Binding> participants) {
        this.room = room;
        this.loop = loop;
        this.participants = new ArrayList<>(participants);
        this.settledWorld = loop.initialWorld();
    }
}
