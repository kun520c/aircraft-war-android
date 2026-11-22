package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import static org.assertj.core.api.Assertions.assertThat;

/** Small v2 test peer. Raw JSON field fragments also exercise duplicate keys and invalid numbers. */
public final class BattleWire {
    private BattleWire() { }

    public static String command(String type, String roomId, long seq, String fields) {
        String extra = fields.substring(1, fields.length() - 1);
        return "{\"type\":\"" + type + "\",\"seq\":" + seq
                + (roomId == null ? "" : ",\"roomId\":\"" + roomId + "\"")
                + (extra.isEmpty() ? "" : "," + extra) + "}";
    }

    public static String kind(JsonNode frame) {
        String type = frame.required("type").asText();
        if (type.equals("STATE")) {
            String phase = frame.required("phase").asText();
            assertThat(phase).isIn("IDLE", "WAITING", "RUNNING", "ENDED");
            return phase;
        }
        assertThat(type).isIn("ERROR", "PONG");
        return type;
    }
}
