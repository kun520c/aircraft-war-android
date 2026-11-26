package edu.hitsz.aircraftwar.server.guest;

import java.util.UUID;

/** 只携带可以交给房间的资料。 */
public record Guest(UUID playerId, String nickname) {
    public Guest(String playerId, String nickname) {
        this(UUID.fromString(playerId), nickname);
    }
}
