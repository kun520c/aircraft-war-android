package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.JoystickDirection;

/** WebSocket 已解析 JSON。RoomService 先检查类型和序号，登记序号后再按指令检查字段和房间状态。 */
record BattleCommand(JsonNode json) {
    long seq() {
        check(json != null && json.isObject() && type() != null, "INVALID_INPUT");
        var number = json.path("seq");
        check(number.isIntegralNumber() && number.canConvertToLong(), "INVALID_INPUT");
        long seq = number.longValue();
        check(seq >= 1 && seq <= 9_007_199_254_740_991L, "INVALID_INPUT");
        return seq;
    }

    String type() {
        return json.path("type").textValue();
    }

    void fields(String... names) {
        check(json.size() == names.length + 2, "INVALID_INPUT");
        for (String name : names) check(json.hasNonNull(name), "INVALID_INPUT");
    }

    String text(String key) {
        String value = json.path(key).textValue();
        check(value != null, "INVALID_INPUT");
        return value;
    }

    Difficulty difficulty() {
        try {
            return Difficulty.valueOf(text("difficulty"));
        } catch (IllegalArgumentException invalid) {
            throw new Rejected("INVALID_INPUT");
        }
    }

    boolean ready() {
        var ready = json.path("ready");
        check(ready.isBoolean(), "INVALID_INPUT");
        return ready.booleanValue();
    }

    JoystickDirection direction() {
        var x = json.path("axisX");
        var y = json.path("axisY");
        check(x.isNumber() && y.isNumber(), "INVALID_INPUT");
        try {
            // 协议只认数字。有限性、取值范围、摇杆死区和归一化统一由 Core 判断。
            return JoystickDirection.fromAxes(x.doubleValue(), y.doubleValue());
        } catch (IllegalArgumentException invalid) {
            throw new Rejected("INVALID_INPUT");
        }
    }

    static void check(boolean ok, String code) {
        if (!ok) throw new Rejected(code);
    }

    static final class Rejected extends RuntimeException {
        Rejected(String code) { super(code); }
        String description() {
            return switch (getMessage()) {
                case "INVALID_INPUT" -> "消息字段或数值无效";
                case "STALE_SEQ" -> "序号已处理";
                case "ROOM_LIMIT", "ROOM_FULL", "INPUT_QUEUE_FULL" -> "房间或队列已满";
                case "ROOM_NOT_FOUND" -> "房间不存在";
                case "START_FAILED" -> "创建战场失败";
                default -> "当前房间或准备状态不允许此操作";
            };
        }
    }
}
