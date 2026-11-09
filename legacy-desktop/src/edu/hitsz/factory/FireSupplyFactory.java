package edu.hitsz.factory;

import edu.hitsz.prop.AbstractProp;
import edu.hitsz.prop.FireSupply;

public class FireSupplyFactory implements PropFactory {
    @Override
    public AbstractProp createProp(int locationX, int locationY) {
        return new FireSupply(locationX, locationY, 0, 3);
    }
}
