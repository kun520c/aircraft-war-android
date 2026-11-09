package edu.hitsz.prop;

import edu.hitsz.observer.PropObserver;

/**
 * 炸弹道具
 */
public class BombSupply extends AbstractProp {

    public BombSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }


    @Override
    public void activate() {
        notifyObservers(PropObserver::onBomb);
    }
}