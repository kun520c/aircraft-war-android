package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;

/** 已解析的上行 JSON，只在收到这一条消息时使用。 */
record BattleCommand(JsonNode json) {
    long seq() {
        var n = json == null ? null : json.path("seq");
        check(n != null && json.isObject() && json.path("type").isTextual() && n.isIntegralNumber()
                && n.canConvertToLong() && n.longValue() >= 1 && n.longValue() <= 9_007_199_254_740_991L, "INVALID_INPUT");
        return n.longValue();
    }

    void fields(String... names) {
        check(json.size() == names.length + 2, "INVALID_INPUT");
        for (String name : names) check(json.hasNonNull(name), "INVALID_INPUT");
    }

    String text(String key) {
        check(json.path(key).isTextual(), "INVALID_INPUT");
        return json.get(key).textValue();
    }

    double axis(String key) {
        var n = json.path(key);
        double value = n.doubleValue();
        check(n.isNumber() && Double.isFinite(value) && Math.abs(value) <= 1, "INVALID_INPUT");
        return value;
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
