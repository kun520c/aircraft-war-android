package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.BossEnemy;

/**
 * BOSS敌机工厂
 *
 * @author hitsz
 */
public class BossEnemyFactory implements AircraftFactory {

    private int hp;

    public BossEnemyFactory() {
        this.hp = 180;
    }

    public BossEnemyFactory(int hp) {
        this.hp = hp;
    }

    @Override
    public AbstractAircraft createAircraft(int locationX, int locationY) {
        return new BossEnemy(locationX, locationY, 2, 0, hp);
    }
}