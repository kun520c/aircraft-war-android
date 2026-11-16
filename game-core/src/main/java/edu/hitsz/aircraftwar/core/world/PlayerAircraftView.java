package edu.hitsz.aircraftwar.core.world;

import java.util.UUID;

/** 玩家与本局飞机的不可变关联；嵌套 EntityView 仅含复制值，不引用飞机。 */
public final class PlayerAircraftView {
    private final UUID playerId;
    private final long entityId;
    private final EntityView aircraft;
    private final double x;
    private final double y;
    private final int score;
    private final int bossDamage;
    private final int dashTicks;
    private final int invincibleTicks;
    private final int cooldownTicks;

    PlayerAircraftView(UUID playerId, long entityId, EntityView aircraft, double x, double y,
            int score, int bossDamage, int dashTicks, int invincibleTicks, int cooldownTicks) {
        this.playerId = playerId;
        this.entityId = entityId;
        this.aircraft = aircraft;
        this.x = x;
        this.y = y;
        this.score = score;
        this.bossDamage = bossDamage;
        this.dashTicks = dashTicks;
        this.invincibleTicks = invincibleTicks;
        this.cooldownTicks = cooldownTicks;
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

    public int getScore() { return score; }
    public int getBossDamage() { return bossDamage; }
    public int getDashTicks() { return dashTicks; }
    public int getInvincibleTicks() { return invincibleTicks; }
    public int getCooldownTicks() { return cooldownTicks; }
    public boolean isInvincible() { return dashTicks > 0 || invincibleTicks > 0; }
}
