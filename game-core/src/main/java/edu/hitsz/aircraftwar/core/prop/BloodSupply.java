package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;

/**
 * 加血道具。回复量是旧字段初值 30。
 * 先看离血包上限还差多少，再和 30 取较小值；已经达到开局上限时不加。
 * 失效英雄直接返回，不能靠它复活。
 */
public final class BloodSupply extends AbstractProp {
    private final int healAmount = 30;

    public BloodSupply(int locationX, int locationY) {
        super(EntityKind.BLOOD_SUPPLY, locationX, locationY);
    }

    public int getHealAmount() {
        return healAmount;
    }

    @Override
    public void activate(HeroAircraft hero) {
        if (hero == null || hero.notValid()) {
            return;
        }
        int missing = hero.getBloodCap() - hero.getHp();
        if (missing <= 0) {
            return;
        }
        hero.increaseHp(Math.min(missing, healAmount));
    }
}
