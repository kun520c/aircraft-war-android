package edu.hitsz.prop;

import edu.hitsz.observer.PropObserver;

/**
 * 冰冻道具
 */
public class FrozenSupply extends AbstractProp {

    public FrozenSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }


    @Override
    public void activate() {
        notifyObservers(PropObserver::onFreeze);
    }
}