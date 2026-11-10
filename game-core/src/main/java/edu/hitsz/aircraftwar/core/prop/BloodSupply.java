package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;

/** 加血道具。回复量来自旧字段初值 30，真正的上限判断在拾取时做。 */
public final class BloodSupply extends AbstractProp {
    private final int healAmount = 30;

    public BloodSupply(int locationX, int locationY) {
        super(EntityKind.BLOOD_SUPPLY, locationX, locationY);
    }

    public int getHealAmount() {
        return healAmount;
    }
}
