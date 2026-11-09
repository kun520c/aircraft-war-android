package edu.hitsz.aircraft;

import edu.hitsz.application.Main;
import edu.hitsz.observer.PropObserver;
import edu.hitsz.strategy.StraightShootStrategy;

/**
 * 精英敌机
 * 可射击，死亡概率掉落道具
 */
public class EliteEnemy extends AbstractAircraft implements PropObserver {

    public EliteEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp);
        setShootStrategy(new StraightShootStrategy(false));
    }

    @Override
    public void forward() {
        super.forward();
        if (locationY >= Main.WINDOW_HEIGHT ) {
            vanish();
        }
    }

    @Override
    public void onBomb() {
        vanish();
    }

    @Override
    public void onFreeze() {
        freeze(100);
    }
}
