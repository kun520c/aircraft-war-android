package edu.hitsz.aircraftwar.core.world;

import java.util.UUID;

/** 玩家与本局飞机的不可变关联；嵌套 EntityView 仅含复制值，不引用飞机。 */
public final class PlayerAircraftView {
    private final UUID playerId;
    private final long entityId;
    private final EntityView aircraft;
    private final double x;
    private final double y;

    PlayerAircraftView(UUID playerId, long entityId, EntityView aircraft, double x, double y) {
        this.playerId = playerId;
        this.entityId = entityId;
        this.aircraft = aircraft;
        this.x = x;
        this.y = y;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    /** 与 SharedWorldView.matchId 组合标识实体，不能作为跨局全局 ID。 */
    public long getEntityId() {
        return entityId;
    }

    public EntityView getAircraft() {
        return aircraft;
    }

    /** Precise authoritative center for the shared world. */
    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }
}
