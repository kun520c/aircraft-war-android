package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;

/**
 * 英雄弹和敌弹共用的出界规则，对应 {@code BaseBullet.forward}。
 *
 * <p>必须先调用基类 {@code forward}。冻结只会跳过其中的位移和横向反向，
 * 随后的出界判断仍然执行。向下出界看原始 {@code speedY}，不看冻结后被截成 0 的有效纵速，
 * 因此向上的子弹可以经过 y = 768。所有者和敌弹冰冻留到后续任务。
 * 英雄弹和敌弹仍由 {@link EntityKind} 区分，不分成两个子类。
 */
public final class Bullet extends FlyingObject {
    /** 这发子弹命中时造成的伤害，对应 {@code BaseBullet.power}。 */
    private final int power;

    /**
     * 保留已有的四参数调用。威力使用 {@code BaseBullet} 字段初值 0。
     * 旧射击策略总会传入实际威力；0 不是某一种难度的子弹规则。
     */
    public Bullet(EntityKind kind, int locationX, int locationY, int speedX, int speedY) {
        this(kind, locationX, locationY, speedX, speedY, 0);
    }

    /**
     * 保存这发子弹的威力。0 合法，四参数构造靠它保持旧调用。
     * 负数抛出 {@link IllegalArgumentException}，调用方拿不到这发子弹。
     */
    public Bullet(EntityKind kind, int locationX, int locationY, int speedX, int speedY, int power) {
        super(requireBullet(kind), locationX, locationY, speedX, speedY);
        if (power < 0) {
            throw new IllegalArgumentException("power must not be negative: " + power);
        }
        this.power = power;
    }

    public int getPower() {
        return power;
    }

    private static EntityKind requireBullet(EntityKind kind) {
        if (kind == null || kind.category() != EntityCategory.BULLET) {
            throw new IllegalArgumentException("not a bullet: " + kind);
        }
        return kind;
    }

    @Override
    public void forward() {
        super.forward();

        if (getLocationX() <= 0 || getLocationX() >= LogicField.WIDTH) {
            vanish();
        }

        if (rawSpeedY() > 0 && getLocationY() >= LogicField.HEIGHT) {
            vanish();
        } else if (getLocationY() <= 0) {
            vanish();
        }
    }
}
