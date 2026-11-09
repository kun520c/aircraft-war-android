package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.SuperEliteEnemy;

/**
 * 超级精英敌机工厂
 *
 * @author hitsz
 */
public class SuperEliteEnemyFactory implements AircraftFactory {

    private int hp;

    public SuperEliteEnemyFactory() {
        this.hp = 30;
    }

    public SuperEliteEnemyFactory(int hp) {
        this.hp = hp;
    }

    @Override
    public AbstractAircraft createAircraft(int locationX, int locationY) {
        return new SuperEliteEnemy(locationX, locationY, 1, 8, hp);
    }
}