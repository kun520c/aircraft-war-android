package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;

/**
 * 英雄弹和敌弹共用的出界规则，对应 {@code BaseBullet.forward}。
 *
 * <p>必须先调用基类 {@code forward}。冻结只会跳过其中的位移和横向反向，
 * 随后的出界判断仍然执行。向下出界看原始 {@code speedY}，不看冻结后被截成 0 的有效纵速，
 * 因此向上的子弹可以经过 y = 768。威力、所有者和敌弹冰冻留到后续任务。
 */
public final class Bullet extends FlyingObject {
    public Bullet(EntityKind kind, int locationX, int locationY, int speedX, int speedY) {
        super(requireBullet(kind), locationX, locationY, speedX, speedY);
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
