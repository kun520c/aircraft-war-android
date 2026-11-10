package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.observer.PropObserver;

/**
 * 普通敌机的移动和底部失效。
 *
 * <p>对应 {@code MobEnemy.forward}：先调用基类完成一步和横向反向，再用中心 y 判断出界。
 * 中心 y 为 767 时仍然有效，到达 768 才失效。不读取 {@code Main} 的窗口常量。
 * 不设置射击策略，因此 {@code shoot()} 返回空列表，对应旧 {@code MobEnemy.shoot()}。
 * 炸弹直接坠毁，冰冻使用永久步数。生命值沿用飞机父类，不在这里按难度倍率缩放。
 */
public final class MobEnemy extends AbstractAircraft implements PropObserver {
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

    /** 普通敌机被炸弹清除。实验六效果表写的是坠毁。 */
    @Override
    public void onBomb() {
        vanish();
    }

    /**
     * 永久静止。步数使用旧代码的 {@link Integer#MAX_VALUE}，
     * 对应实验六的“永久静止”，不是一段会恢复的秒数。
     */
    @Override
    public void onFreeze() {
        freeze(PERMANENT_FREEZE_TICKS);
    }
}
