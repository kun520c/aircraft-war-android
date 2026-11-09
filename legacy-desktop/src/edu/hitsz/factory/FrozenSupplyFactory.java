package edu.hitsz.factory;

import edu.hitsz.prop.AbstractProp;
import edu.hitsz.prop.FrozenSupply;

public class FrozenSupplyFactory implements PropFactory {
    @Override
    public AbstractProp createProp(int locationX, int locationY) {
        return new FrozenSupply(locationX, locationY, 0, 3);
    }
}
