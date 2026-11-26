package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.JoystickDirection;

/** 房间 FIFO 保留物理连接和接收时间。DASH 采用排在它前面的最后一个方向。 */
record PlayerInput(PlayerConnection connection, long receivedAt, Type type, JoystickDirection direction) {
    enum Type { MOVE, DASH }
}
