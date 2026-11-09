package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.EliteEnemyPLUS;

public class EliteEnemyPLUSFactory implements AircraftFactory{

    private int hp;

    public EliteEnemyPLUSFactory() {
        this.hp = 30;
    }

    public EliteEnemyPLUSFactory(int hp) {
        this.hp = hp;
    }

    @Override
    public AbstractAircraft createAircraft(int locationX, int locationY) {
        return new EliteEnemyPLUS(locationX, locationY, 2, 10, hp);
    }
}
