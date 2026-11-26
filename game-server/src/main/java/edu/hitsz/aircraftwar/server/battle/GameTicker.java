package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorld;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class GameTicker {
    private final RoomService rooms;

    GameTicker(RoomService rooms) { this.rooms = rooms; }

    @Scheduled(fixedDelay = SharedWorld.STEP_MILLIS)
    void advance() { rooms.tick(); }
}
