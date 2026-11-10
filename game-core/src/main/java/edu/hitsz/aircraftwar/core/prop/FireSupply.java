package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;

/** 普通火力道具。切换散射的持续时间在火力阶段接入。 */
public final class FireSupply extends AbstractProp {
    public FireSupply(int locationX, int locationY) {
        super(EntityKind.FIRE_SUPPLY, locationX, locationY);
    }
}
