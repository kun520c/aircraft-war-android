package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.strategy.CircleShootStrategy;

/** 超级火力。拾取后把这架英雄的弹道换成环射。8 秒由本局时钟计算，不在道具里计时。 */
public final class SuperFireSupply extends AbstractProp {
    public SuperFireSupply(int locationX, int locationY) {
        super(EntityKind.SUPER_FIRE_SUPPLY, locationX, locationY);
    }

    @Override
    public void activate(HeroAircraft hero) {
        hero.setShootStrategy(new CircleShootStrategy(true));
    }
}
