package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.MobEnemy;

public class MobEnemyFactory implements AircraftFactory{

    private int hp;

    public MobEnemyFactory() {
        this.hp = 30;
    }

    public MobEnemyFactory(int hp) {
        this.hp = hp;
    }

    @Override
    public AbstractAircraft createAircraft(int locationX, int locationY) {
        return new MobEnemy(locationX, locationY, 0, 10, hp);
    }
}
