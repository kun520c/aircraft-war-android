package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;

/** 冰冻。通知当前订阅者的 {@code onFreeze}，然后丢掉这次订阅。 */
public final class FrozenSupply extends AbstractProp {
    public FrozenSupply(int locationX, int locationY) {
        super(EntityKind.FROZEN_SUPPLY, locationX, locationY);
    }

    @Override
    public void activate(HeroAircraft hero) {
        notifyFreeze();
    }
}
