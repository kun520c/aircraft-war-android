package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;

/**
 * 普通敌机的移动和底部失效。
 *
 * <p>对应 {@code MobEnemy.forward}：先调用基类完成一步和横向反向，再用中心 y 判断出界。
 * 中心 y 为 767 时仍然有效，到达 768 才失效。不读取 {@code Main} 的窗口常量。
 * 不设置射击策略，因此 {@code shoot()} 返回空列表，对应旧 {@code MobEnemy.shoot()}。
 * 炸弹和冰冻观察者留到后续任务。生命值沿用飞机父类，不在这里按难度倍率缩放。
 */
public final class MobEnemy extends AbstractAircraft {
    /**
     * 沿用 {@code MobEnemyFactory} 无参构造的字段初值 30。
     * 简单模式 25、困难模式 45 和 {@code scaleHp} 都还没有迁入，四参数构造不在这些规则里选择。
     */
    public MobEnemy(int locationX, int locationY, int speedX, int speedY) {
        this(locationX, locationY, speedX, speedY, 30);
    }

    /** 当前生命和最大生命都等于调用方给出的正数初始值。 */
    public MobEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(EntityKind.MOB_ENEMY, locationX, locationY, speedX, speedY, hp);
    }

    @Override
    public void forward() {
        super.forward();
        if (getLocationY() >= LogicField.HEIGHT) {
            vanish();
        }
    }
}
