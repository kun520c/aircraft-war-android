package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;

/** 炸弹道具。观察者通知留到道具阶段，掉落本身不爆炸。 */
public final class BombSupply extends AbstractProp {
    public BombSupply(int locationX, int locationY) {
        super(EntityKind.BOMB_SUPPLY, locationX, locationY);
    }
}
