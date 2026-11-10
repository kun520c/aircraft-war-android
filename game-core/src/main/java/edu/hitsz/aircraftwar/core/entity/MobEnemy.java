package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;

/**
 * 普通敌机的移动和底部失效。
 *
 * <p>对应 {@code MobEnemy.forward}：先调用基类完成一步和横向反向，再用中心 y 判断出界。
 * 中心 y 为 767 时仍然有效，到达 768 才失效。不读取 {@code Main} 的窗口常量。
 * 射击、炸弹和冰冻观察者留到后续任务。
 */
public final class MobEnemy extends FlyingObject {
    public MobEnemy(int locationX, int locationY, int speedX, int speedY) {
        super(EntityKind.MOB_ENEMY, locationX, locationY, speedX, speedY);
    }

    @Override
    public void forward() {
        super.forward();
        if (getLocationY() >= LogicField.HEIGHT) {
            vanish();
        }
    }
}
