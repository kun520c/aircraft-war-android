package edu.hitsz.factory;

import edu.hitsz.prop.AbstractProp;

/** Central creation entry point for all randomly dropped supplies. */
public final class PropSimpleFactory {
    public enum Type {
        BLOOD(new BloodSupplyFactory()),
        FIRE(new FireSupplyFactory()),
        SUPER_FIRE(new SuperFireSupplyFactory()),
        BOMB(new BombSupplyFactory()),
        FROZEN(new FrozenSupplyFactory());

        private final PropFactory factory;

        Type(PropFactory factory) {
            this.factory = factory;
        }
    }

    private PropSimpleFactory() {}

    public static AbstractProp createProp(Type type, int x, int y) {
        return type.factory.createProp(x, y);
    }
}
