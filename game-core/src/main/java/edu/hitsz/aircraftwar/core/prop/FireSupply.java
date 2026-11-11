package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.strategy.ScatterShootStrategy;

/** 普通火力。拾取后把这架英雄的弹道换成散射。8 秒由本局时钟计算，不在道具里计时。 */
public final class FireSupply extends AbstractProp {
    public FireSupply(int locationX, int locationY) {
        super(EntityKind.FIRE_SUPPLY, locationX, locationY);
    }

    @Override
    public void activate(HeroAircraft hero) {
        hero.setShootStrategy(new ScatterShootStrategy(true));
    }
}
