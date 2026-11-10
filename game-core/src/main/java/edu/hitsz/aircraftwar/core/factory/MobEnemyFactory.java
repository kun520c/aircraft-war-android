package edu.hitsz.aircraftwar.core.factory;

import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.MobEnemy;

/**
 * 创建普通敌机。
 *
 * <p>对应桌面 {@code MobEnemyFactory}：横向速度 0，纵向速度 10，无参时生命 30。
 * 生命由构造时传入，出生中心由 {@link #createAircraft(int, int)} 传入。
 * 非正生命在工厂构造时拒绝，避免做出一架随后无法加入世界的敌机。
 * 精英、精锐、王牌和 Boss 工厂留到对应实体迁移时再实现。
 */
public final class MobEnemyFactory implements AircraftFactory {
    private final int hp;

    public MobEnemyFactory() {
        this(30);
    }

    public MobEnemyFactory(int hp) {
        if (hp <= 0) {
            throw new IllegalArgumentException("hit points must be positive: " + hp);
        }
        this.hp = hp;
    }

    @Override
    public AbstractAircraft createAircraft(int locationX, int locationY) {
        return new MobEnemy(locationX, locationY, 0, 10, hp);
    }
}
