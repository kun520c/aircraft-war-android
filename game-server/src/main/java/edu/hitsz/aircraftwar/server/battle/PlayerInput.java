package edu.hitsz.aircraftwar.server.battle;

import java.util.UUID;

/**
 * 包内命令：Binding 由接收消息的可信连接提供，seq 保留 Handler 已检查的原始值。
 * MOVE 保存 360° 摇杆原始分量 [-1, 1]，X 正向右、Y 正向下，(0, 0) 表示回中。
 * 这里只验证并保存原始分量，摇杆死区和归一化由游戏循环在采纳方向时应用。
 */
record PlayerInput(String roomId, String matchId, ConnectionRegistry.Binding binding,
        long seq, Type type, Double axisX, Double axisY, String action) {

    enum Type { MOVE_INPUT, ACTION_INPUT }

    PlayerInput {
        if (roomId == null || roomId.isBlank() || matchId == null || matchId.isBlank()
                || binding == null || binding.player() == null || binding.session() == null || type == null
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

    UUID playerId() {
        return binding.player().playerId();
    }

    static PlayerInput move(String roomId, String matchId, ConnectionRegistry.Binding binding,
            long seq, double axisX, double axisY) {
        return new PlayerInput(roomId, matchId, binding, seq, Type.MOVE_INPUT, axisX, axisY, null);
    }

    static PlayerInput dash(String roomId, String matchId, ConnectionRegistry.Binding binding, long seq) {
        return new PlayerInput(roomId, matchId, binding, seq, Type.ACTION_INPUT, null, null, "DASH");
    }
}
