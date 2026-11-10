package edu.hitsz.aircraftwar.core.factory;

import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.EliteEnemyPLUS;

import java.util.Random;

/**
 * 创建精锐敌机。速度 {@code (2, 10)}，无参生命 30，来自旧 {@code EliteEnemyPLUSFactory}。
 * 随机源由调用方传入，工厂只保存这个引用并在创建时交给新对象，不另外调用 {@code Math.random()}。
 */
public final class EliteEnemyPLUSFactory implements AircraftFactory {
    private final int hp;
    private final Random random;

    public EliteEnemyPLUSFactory(Random random) {
        this(30, random);
    }

    public EliteEnemyPLUSFactory(int hp, Random random) {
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
        return new EliteEnemyPLUS(locationX, locationY, 2, 10, hp, random);
    }
}
