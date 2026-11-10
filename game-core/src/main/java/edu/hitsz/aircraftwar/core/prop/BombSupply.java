package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;

/** 炸弹。通知当前订阅者的 {@code onBomb}，然后丢掉这次订阅。 */
public final class BombSupply extends AbstractProp {
    public BombSupply(int locationX, int locationY) {
        super(EntityKind.BOMB_SUPPLY, locationX, locationY);
    }

    @Override
    public void activate(HeroAircraft hero) {
        notifyBomb();
    }
}
