package edu.hitsz.aircraftwar.server.battle;

import java.util.UUID;
import org.springframework.web.socket.WebSocketSession;

/**
 * 包内命令：playerId/session 必须来自握手身份，seq 保留 Handler 已检查的原始值。
 * MOVE 保存 360° 摇杆原始分量 [-1, 1]，X 正向右、Y 正向下，(0, 0) 表示回中。
 * B05.1 只验证输入，不在这里应用死区或修改向量；不接受权威坐标或客户端速度。
 * B06 移动契约：长度不大于 0.1 时停止普通移动，否则归一化为单位方向，按服务端固定基础速度推进。
 * 因此 (1, 1) 合法且原样保留，B06 必须限制合成速度；小数分量不代表首版速度倍率。
 */
record PlayerInput(String roomId, String matchId, UUID playerId, WebSocketSession session,
        long seq, Type type, Double axisX, Double axisY, String action) {

    enum Type { MOVE_INPUT, ACTION_INPUT }

    PlayerInput {
        if (roomId == null || roomId.isBlank() || matchId == null || matchId.isBlank()
                || playerId == null || session == null || type == null
                || seq < 1 || seq > 9_007_199_254_740_991L) {
            throw RoomManager.error("INVALID_INPUT", "输入身份、对局或序号无效");
        }
        if (type == Type.MOVE_INPUT) {
            if (axisX == null || axisY == null || !Double.isFinite(axisX) || !Double.isFinite(axisY)
                    || axisX < -1 || axisX > 1 || axisY < -1 || axisY > 1
                    || action != null) {
                throw RoomManager.error("INVALID_INPUT", "摇杆方向分量必须是 [-1, 1] 内的有限数值");
            }
        } else if (!"DASH".equals(action) || axisX != null || axisY != null) {
            throw RoomManager.error("INVALID_INPUT", "离散操作只接受 DASH");
        }
    }

    static PlayerInput move(String roomId, String matchId, UUID playerId, WebSocketSession session,
            long seq, double axisX, double axisY) {
        return new PlayerInput(roomId, matchId, playerId, session, seq, Type.MOVE_INPUT, axisX, axisY, null);
    }

    static PlayerInput dash(String roomId, String matchId, UUID playerId, WebSocketSession session, long seq) {
        return new PlayerInput(roomId, matchId, playerId, session, seq, Type.ACTION_INPUT, null, null, "DASH");
    }
}
