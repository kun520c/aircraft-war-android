package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.EliteEnemy;

public class EliteEnemyFactory implements AircraftFactory{

    private int hp;

    public EliteEnemyFactory() {
        this.hp = 30;
    }

    public EliteEnemyFactory(int hp) {
        this.hp = hp;
    }

    @Override
    public AbstractAircraft createAircraft(int locationX, int locationY) {
        return new EliteEnemy(locationX, locationY, 0, 10, hp);
    }
}
