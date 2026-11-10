package edu.hitsz.aircraftwar.core.factory;

import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.BossEnemy;

import java.util.Random;

/**
 * 创建 Boss。速度 {@code (2, 0)}，无参生命 180，来自旧 {@code BossEnemyFactory}。
 * 180 是项目里的默认血量，简单和普通模式沿用它；困难模式另有自己的初始值。
 */
public final class BossEnemyFactory implements AircraftFactory {
    private final int hp;
    private final Random random;

    public BossEnemyFactory(Random random) {
        this(180, random);
    }

    public BossEnemyFactory(int hp, Random random) {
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
        return new BossEnemy(locationX, locationY, 2, 0, hp, random);
    }
}
