package edu.hitsz.aircraftwar.android.online;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 一次 RUNNING 快照（服务端 STATE 的解析结果）。
 *
 * <p>服务端每帧下发完整实体列表（见 docs/通信协议与成绩接口.md「四种完整状态」），
 * 客户端只读、不改：本类只做 JSON → 对象的转换，不参与任何战斗计算。
 */
public final class BattleFrame {

    /** 玩家 / 敌机 / 子弹 / Boss 的统一视图结构。 */
    public static final class Actor {
        public String kind;            // 敌机/子弹/Boss 有；玩家没有
        public String playerId;        // 玩家
        public String ownerPlayerId;   // 玩家子弹
        public float x, y, width, height;
        public boolean valid = true;
        public int hp = -1, maxHp = -1;
        public int dashTicks, invincibleTicks, cooldownTicks;
        public int score;
        public boolean online;
    }

    public final List<Actor> players = new ArrayList<>();
    public final List<Actor> enemies = new ArrayList<>();
    public final List<Actor> bullets = new ArrayList<>();
    public Actor boss;
    public int tick;
    public int fieldWidth = 512;
    public int fieldHeight = 768;
    public String difficulty = "";
    public String matchId = "";
    public String roomId = "";

    public static BattleFrame parse(JSONObject msg) {
        BattleFrame frame = new BattleFrame();
        frame.tick = msg.optInt("tick", 0);
        frame.difficulty = msg.optString("difficulty", "");
        frame.matchId = msg.optString("matchId", "");
        frame.roomId = msg.optString("roomId", "");

        JSONObject field = msg.optJSONObject("field");
        if (field != null) {
            frame.fieldWidth = field.optInt("width", 512);
            frame.fieldHeight = field.optInt("height", 768);
        }
        frame.players.addAll(readActors(msg.optJSONArray("players"), true));
        frame.enemies.addAll(readActors(msg.optJSONArray("enemies"), false));
        frame.bullets.addAll(readActors(msg.optJSONArray("bullets"), false));

        JSONObject bossObj = msg.optJSONObject("boss");
        if (bossObj != null) {
            frame.boss = readActor(bossObj, false);
        }
        return frame;
    }

    private static List<Actor> readActors(JSONArray array, boolean player) {
        List<Actor> out = new ArrayList<>();
        if (array == null) {
            return out;
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj != null) {
                out.add(readActor(obj, player));
            }
        }
        return out;
    }

    private static Actor readActor(JSONObject o, boolean player) {
        Actor a = new Actor();
        a.kind = o.optString("kind", "");
        a.playerId = o.optString("playerId", null);
        a.ownerPlayerId = o.optString("ownerPlayerId", null);
        a.x = (float) o.optDouble("x", 0);
        a.y = (float) o.optDouble("y", 0);
        a.width = (float) o.optDouble("width", 0);
        a.height = (float) o.optDouble("height", 0);
        a.valid = o.optBoolean("valid", true);
        if (o.has("hp")) {
            a.hp = o.optInt("hp", -1);
        }
        if (o.has("maxHp")) {
            a.maxHp = o.optInt("maxHp", -1);
        }
        if (player) {
            a.score = o.optInt("score", 0);
            a.dashTicks = o.optInt("dashTicks", 0);
            a.invincibleTicks = o.optInt("invincibleTicks", 0);
            a.cooldownTicks = o.optInt("cooldownTicks", 0);
            a.online = o.optBoolean("online", true);
        }
        return a;
    }
}
