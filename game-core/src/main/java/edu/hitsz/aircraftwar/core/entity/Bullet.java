package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.observer.PropObserver;

/**
 * 英雄弹和敌弹共用的出界规则，对应 {@code BaseBullet.forward}。
 *
 * <p>必须先调用基类 {@code forward}。冻结只会跳过其中的位移和横向反向，
 * 随后的出界判断仍然执行。向下出界看原始 {@code speedY}，不看冻结后被截成 0 的有效纵速，
 * 因此向上的子弹可以经过 y = 768。
 * 敌弹的炸弹和冰冻效果在本类里：炸弹消失，冰冻 125 步。英雄弹调用这两个方法时不变。
 * 英雄弹和敌弹仍由 {@link EntityKind} 区分，不分成两个子类。
 */
public final class Bullet extends FlyingObject implements PropObserver {
    /** 这发子弹命中时造成的伤害，对应 {@code BaseBullet.power}。 */
    private final int power;
    /** 旧 {@code EnemyBullet.onFreeze} 的 125 步。 */
    static final int ENEMY_FREEZE_TICKS = 125;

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

    @Override
    public void onBomb() {
        if (getKind() == EntityKind.ENEMY_BULLET) {
            vanish();
        }
    }

    @Override
    public void onFreeze() {
        if (getKind() == EntityKind.ENEMY_BULLET) {
            freeze(ENEMY_FREEZE_TICKS);
        }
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
