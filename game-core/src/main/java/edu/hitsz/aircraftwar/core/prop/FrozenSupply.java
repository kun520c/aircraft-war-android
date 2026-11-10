package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;

/** 冰冻道具。观察者通知留到道具阶段，掉落本身不冻结。 */
public final class FrozenSupply extends AbstractProp {
    public FrozenSupply(int locationX, int locationY) {
        super(EntityKind.FROZEN_SUPPLY, locationX, locationY);
    }
}
