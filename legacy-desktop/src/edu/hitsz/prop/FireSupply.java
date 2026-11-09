package edu.hitsz.prop;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.application.Main;
import edu.hitsz.strategy.ScatterShootStrategy;

/**
 * 火力道具
 */
public class FireSupply extends AbstractProp {

    public FireSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }


    @Override
    public void activate() {
        System.out.println("FireSupply activated!");
        HeroAircraft hero = HeroAircraft.getInstance();
        hero.setShootStrategy(new ScatterShootStrategy(true));
    }
}