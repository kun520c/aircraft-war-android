package edu.hitsz.aircraftwar.core.factory;

import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.SuperEliteEnemy;

import java.util.Random;

/**
 * 创建王牌敌机。速度 {@code (1, 8)}，无参生命 30，来自旧 {@code SuperEliteEnemyFactory}。
 */
public final class SuperEliteEnemyFactory implements AircraftFactory {
    private final int hp;
    private final Random random;

    public SuperEliteEnemyFactory(Random random) {
        this(30, random);
    }

    public SuperEliteEnemyFactory(int hp, Random random) {
        if (hp <= 0) {
            throw new IllegalArgumentException("hit points must be positive: " + hp);
        }
        if (random == null) {
            throw new IllegalArgumentException("random");
        }
        this.hp = hp;
        this.random = random;
    }

    @Override
    public AbstractAircraft createAircraft(int locationX, int locationY) {
        return new SuperEliteEnemy(locationX, locationY, 1, 8, hp, random);
    }
}
