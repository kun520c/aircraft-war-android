package edu.hitsz.aircraftwar.core.world;

import java.util.Objects;

/**
 * 某一步已经发生的事实。数值和结束标记以同一步快照为准。
 * 事件本身不持有飞机、子弹或道具，回调也不能借它改回战场。
 */
public final class WorldEvent {
    private final int eventId;
    private final int tick;
    private final WorldEventType type;

    public WorldEvent(int eventId, int tick, WorldEventType type) {
        if (eventId <= 0) {
            throw new IllegalArgumentException("event id must be positive: " + eventId);
        }
        if (tick < 0 || type == null) {
            throw new IllegalArgumentException("event");
        }
        this.eventId = eventId;
        this.tick = tick;
        this.type = type;
    }

    public int getEventId() {
        return eventId;
    }

    public int getTick() {
        return tick;
    }

    public WorldEventType getType() {
        return type;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WorldEvent)) {
            return false;
        }
        WorldEvent that = (WorldEvent) other;
        return eventId == that.eventId && tick == that.tick && type == that.type;
    }

    @Override
    public int hashCode() {
        return Objects.hash(eventId, tick, type);
    }
}
