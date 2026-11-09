package edu.hitsz.prop;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.strategy.CircleShootStrategy;

/**
 * 超级火力道具
 */
public class SuperFireSupply extends AbstractProp {

    public SuperFireSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }


    @Override
    public void activate() {
        System.out.println("SuperFireSupply activated!");
        HeroAircraft hero = HeroAircraft.getInstance();
        hero.setShootStrategy(new CircleShootStrategy(true));
    }
}