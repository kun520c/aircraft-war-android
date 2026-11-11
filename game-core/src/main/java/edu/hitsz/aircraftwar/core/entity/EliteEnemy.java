package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.observer.PropObserver;
import edu.hitsz.aircraftwar.core.strategy.StraightShootStrategy;

/**
 * 精英敌机：直线向下，能射击，出界后失效。
 *
 * <p>移动走基类 {@link FlyingObject#forward()}，左右出界时横向速度反向，中心可以留在场外。
 * 这和精锐、王牌钳制到 1 或 511 不是同一套位移。
 * 射击是不带横向间隔的敌方直射。炸弹坠毁，冰冻 100 个逻辑步，对应实验六的 4 秒。
 */
public final class EliteEnemy extends AbstractAircraft implements PropObserver {
    /** 实验六“静止 4 秒”。旧循环 40 毫秒一步，4 秒是 100 步。 */
    static final int FREEZE_TICKS = 100;

    public EliteEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(EntityKind.ELITE_ENEMY, locationX, locationY, speedX, speedY, hp);
        setShootStrategy(new StraightShootStrategy(false));
    }

    @Override
    public void forward() {
        super.forward();
        if (getLocationY() >= LogicField.HEIGHT) {
            vanish();
        }
    }

    @Override
    public void onBomb() {
        vanish();
    }

    @Override
    public void onFreeze() {
        freeze(FREEZE_TICKS);
    }
}
