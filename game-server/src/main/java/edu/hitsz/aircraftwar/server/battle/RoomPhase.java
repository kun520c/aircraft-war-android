package edu.hitsz.aircraftwar.server.battle;

enum RoomPhase {
    WAITING,
    RUNNING,
    FINISHED,
    CLOSED;

    boolean canTransitionTo(RoomPhase next) {
        if (this == WAITING) {
            return next == RUNNING || next == CLOSED;
        }
        if (this == RUNNING) {
            return next == FINISHED;
        }
        if (this == FINISHED) {
            return next == CLOSED;
        }
        return false;
    }
}
