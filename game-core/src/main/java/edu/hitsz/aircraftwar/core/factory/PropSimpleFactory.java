package edu.hitsz.aircraftwar.core.factory;

import edu.hitsz.aircraftwar.core.prop.AbstractProp;
import edu.hitsz.aircraftwar.core.prop.BloodSupply;
import edu.hitsz.aircraftwar.core.prop.BombSupply;
import edu.hitsz.aircraftwar.core.prop.FireSupply;
import edu.hitsz.aircraftwar.core.prop.FrozenSupply;
import edu.hitsz.aircraftwar.core.prop.SuperFireSupply;

/**
 * 道具的简单工厂。种类固定，创建入口集中在这里，调用方不直接 new。
 * 枚举顺序与旧 {@code PropSimpleFactory.Type} 一致，随机掉落按下标取样。
 */
public final class PropSimpleFactory {
    public enum Type {
        BLOOD,
        FIRE,
        SUPER_FIRE,
        BOMB,
        FROZEN
    }

    private PropSimpleFactory() {
    }

    public static AbstractProp createProp(Type type, int locationX, int locationY) {
        if (type == null) {
            throw new IllegalArgumentException("type");
        }
        switch (type) {
            case BLOOD:
                return new BloodSupply(locationX, locationY);
            case FIRE:
                return new FireSupply(locationX, locationY);
            case SUPER_FIRE:
                return new SuperFireSupply(locationX, locationY);
            case BOMB:
                return new BombSupply(locationX, locationY);
            case FROZEN:
                return new FrozenSupply(locationX, locationY);
            default:
                throw new IllegalArgumentException("type");
        }
    }
}
