package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.LogicField;
import java.util.UUID;
import org.springframework.web.socket.WebSocketSession;

// 包内命令：playerId/session 必须来自握手身份，seq 保留 Handler 已检查的原始值。
record PlayerInput(String roomId, String matchId, UUID playerId, WebSocketSession session,
        long seq, Type type, Double targetX, Double targetY, String action) {

    enum Type { MOVE_INPUT, ACTION_INPUT }

    PlayerInput {
        if (roomId == null || roomId.isBlank() || matchId == null || matchId.isBlank()
                || playerId == null || session == null || type == null
                || seq < 1 || seq > 9_007_199_254_740_991L) {
            throw RoomManager.error("INVALID_INPUT", "输入身份、对局或序号无效");
        }
        if (type == Type.MOVE_INPUT) {
            if (targetX == null || targetY == null || !Double.isFinite(targetX) || !Double.isFinite(targetY)
                    || targetX < 0 || targetX > LogicField.WIDTH || targetY < 0 || targetY > LogicField.HEIGHT
                    || action != null) {
                throw RoomManager.error("INVALID_INPUT", "移动目标必须是逻辑场地内的有限坐标");
            }
        } else if (!"DASH".equals(action) || targetX != null || targetY != null) {
            throw RoomManager.error("INVALID_INPUT", "离散操作只接受 DASH");
        }
    }

    static PlayerInput move(String roomId, String matchId, UUID playerId, WebSocketSession session,
            long seq, double x, double y) {
        return new PlayerInput(roomId, matchId, playerId, session, seq, Type.MOVE_INPUT, x, y, null);
    }

    static PlayerInput dash(String roomId, String matchId, UUID playerId, WebSocketSession session, long seq) {
        return new PlayerInput(roomId, matchId, playerId, session, seq, Type.ACTION_INPUT, null, null, "DASH");
    }
}
