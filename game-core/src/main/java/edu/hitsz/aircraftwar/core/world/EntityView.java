package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;

import java.util.Objects;

/**
 * 一个实体在某一时刻的只读数据。
 *
 * <p>保存种类、中心、逻辑宽高、有效、冻结、减速，以及已经迁移的生命和子弹威力。
 * 飞机的 {@code hp}/{@code maxHp} 是复制出来的整数；子弹没有生命，这两个值是 {@code null}。
 * 子弹的威力同样复制；飞机的威力不放在本视图，该值是 {@code null}。不用 0 充当另一种实体的占位。
 * 分数和事件读取 WorldView，英雄等级/经验/射击威力/技能读取 HeroStatusView；玩家编号尚未迁移。
 * 构造时把值复制出来，不保留 {@link FlyingObject}，因此之后扣血或失效不会改到这张视图。
 */
public final class EntityView {
    private final EntityKind kind;
    private final int locationX;
    private final int locationY;
    private final int width;
    private final int height;
    private final boolean valid;
    private final boolean frozen;
    private final boolean slowed;
    private final Integer hp;
    private final Integer maxHp;
    private final Integer power;

    public EntityView(
            EntityKind kind,
            int locationX,
            int locationY,
            int width,
            int height,
            boolean valid,
            boolean frozen,
            boolean slowed) {
        this(kind, locationX, locationY, width, height, valid, frozen, slowed, null, null, null);
    }

    public EntityView(
            EntityKind kind,
            int locationX,
            int locationY,
            int width,
            int height,
            boolean valid,
            boolean frozen,
            boolean slowed,
            Integer hp,
            Integer maxHp,
            Integer power) {
        if (kind == null) {
            throw new IllegalArgumentException("kind");
        }
        this.kind = kind;
        this.locationX = locationX;
        this.locationY = locationY;
        this.width = width;
        this.height = height;
        this.valid = valid;
        this.frozen = frozen;
        this.slowed = slowed;
        this.hp = hp;
        this.maxHp = maxHp;
        this.power = power;
    }

    static EntityView of(FlyingObject entity) {
        Integer hp = null;
        Integer maxHp = null;
        Integer power = null;
        if (entity instanceof AbstractAircraft) {
            AbstractAircraft aircraft = (AbstractAircraft) entity;
            hp = aircraft.getHp();
            maxHp = aircraft.getMaxHp();
        }
        if (entity instanceof Bullet) {
            power = ((Bullet) entity).getPower();
        }
        return new EntityView(
                entity.getKind(),
                entity.getLocationX(),
                entity.getLocationY(),
                entity.getWidth(),
                entity.getHeight(),
                !entity.notValid(),
                entity.isFrozen(),
                entity.isSlowed(),
                hp,
                maxHp,
                power);
    }

    public EntityKind getKind() {
        return kind;
    }

    public int getLocationX() {
        return locationX;
    }

    public int getLocationY() {
        return locationY;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public boolean isValid() {
        return valid;
    }

    public boolean isFrozen() {
        return frozen;
    }

    public boolean isSlowed() {
        return slowed;
    }

    /** 飞机的当前生命。子弹没有生命，返回 {@code null}。 */
    public Integer getHp() {
        return hp;
    }

    /** 飞机的最大生命。子弹返回 {@code null}。 */
    public Integer getMaxHp() {
        return maxHp;
    }

    /** 子弹威力。飞机返回 {@code null}。 */
    public Integer getPower() {
        return power;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof EntityView)) {
            return false;
        }
        EntityView that = (EntityView) other;
        return locationX == that.locationX
                && locationY == that.locationY
                && width == that.width
                && height == that.height
                && valid == that.valid
                && frozen == that.frozen
                && slowed == that.slowed
                && kind == that.kind
                && Objects.equals(hp, that.hp)
                && Objects.equals(maxHp, that.maxHp)
                && Objects.equals(power, that.power);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, locationX, locationY, width, height, valid, frozen, slowed, hp, maxHp, power);
    }
}
