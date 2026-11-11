package edu.hitsz.aircraftwar.core.factory;

import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.EliteEnemy;

/**
 * 创建精英敌机。横向速度 0，纵向速度 10，无参生命 30。
 * 这些数字来自旧 {@code EliteEnemyFactory}，不是某一档难度的最终血量。
 */
public final class EliteEnemyFactory implements AircraftFactory {
    private final int hp;

    public EliteEnemyFactory() {
        this(30);
    }

    public EliteEnemyFactory(int hp) {
        if (hp <= 0) {
            throw new IllegalArgumentException("hit points must be positive: " + hp);
        }
        this.hp = hp;
    }

    @Override
    public AbstractAircraft createAircraft(int locationX, int locationY) {
        return new EliteEnemy(locationX, locationY, 0, 10, hp);
    }
}
