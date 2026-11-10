package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;

/** 超级火力道具。切换环射的持续时间在火力阶段接入。 */
public final class SuperFireSupply extends AbstractProp {
    public SuperFireSupply(int locationX, int locationY) {
        super(EntityKind.SUPER_FIRE_SUPPLY, locationX, locationY);
    }
}
