package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.hitsz.aircraftwar.core.LogicField;
import java.util.List;
import java.util.UUID;

/** Explicit v1 transport projection. Domain objects and credentials are never serialized. */
final class BattleNetworkDto {
    private BattleNetworkDto() { }

    static Frame from(MatchEvent event, ObjectMapper json) {
        return switch (event) {
            case MatchEvent.Started started -> new Frame("GAME_STARTED", null, json.valueToTree(
                    new Started(started.matchId(), LogicField.WIDTH, LogicField.HEIGHT, RoomGameLoop.TICK_MILLIS)));
            case MatchEvent.Snapshot snapshot -> new Frame("SNAPSHOT", snapshot.tick(), json.valueToTree(
                    new Snapshot(snapshot.matchId(), snapshot.world().getPlayers().stream().map(player -> {
                        var aircraft = player.getAircraft();
                        return new Player(player.getPlayerId(), player.getEntityId(), player.getX(), player.getY(),
                                aircraft.getWidth(), aircraft.getHeight(), aircraft.getHp(), aircraft.getMaxHp(),
                                aircraft.isValid());
                    }).toList(), List.of(), List.of(), List.of(), null)));
            case MatchEvent.Ended ended -> new Frame("GAME_ENDED", ended.lastPublishedTick(), json.valueToTree(
                    new Ended(ended.matchId(), ended.reason().name(), false, List.of())));
        };
    }

    record Frame(String type, Long tick, ObjectNode payload) { }
    private record Started(String matchId, int worldWidth, int worldHeight, int tickMs) { }
    private record Player(UUID playerId, long entityId, double x, double y, int width, int height,
            Integer hp, Integer maxHp, boolean valid) { }
    private record Snapshot(String matchId, List<Player> players, List<Object> enemies, List<Object> bullets,
            List<Object> props, Object boss) { }
    private record Ended(String matchId, String reason, boolean ranked, List<Object> results) { }
}
