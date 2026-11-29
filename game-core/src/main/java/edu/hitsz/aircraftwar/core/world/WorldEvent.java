package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityCategory;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import java.util.Objects;

/**
 * 某一步已经发生的事实。数值和结束标记以同一步快照为准。
 * 事件本身不持有飞机、子弹或道具，回调也不能借它改回战场。
 */
public final class WorldEvent {
    private final int eventId;
    private final int tick;
    private final WorldEventType type;

    private final EntityKind propKind;

    public WorldEvent(int eventId, int tick, WorldEventType type) {
        this(eventId, tick, type, null);
    }

    /** 生成带道具类型的拾取事件，便于消费者区分炸弹与普通拾取音效。 */
    public static WorldEvent propCollected(int eventId, int tick, EntityKind kind) {
        if (kind == null || kind.category() != EntityCategory.PROP) throw new IllegalArgumentException("prop kind");
        return new WorldEvent(eventId, tick, WorldEventType.PROP_COLLECTED, kind);
    }

    private WorldEvent(int eventId, int tick, WorldEventType type, EntityKind propKind) {
        if (eventId <= 0) {
            throw new IllegalArgumentException("event id must be positive: " + eventId);
        }
        if (tick < 0 || type == null) {
            throw new IllegalArgumentException("event");
        }
        this.eventId = eventId;
        this.tick = tick;
        this.type = type;
        this.propKind = propKind;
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

    /** Core 发出的 PROP_COLLECTED 带具体道具类型，其他事件及旧构造器返回 null。 */
    public EntityKind getPropKind() { return propKind; }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WorldEvent)) {
            return false;
        }
        WorldEvent that = (WorldEvent) other;
        return eventId == that.eventId && tick == that.tick && type == that.type && propKind == that.propKind;
    }

    @Override
    public int hashCode() {
        return Objects.hash(eventId, tick, type, propKind);
    }
}
