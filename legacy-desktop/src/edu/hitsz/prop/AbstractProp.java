package edu.hitsz.prop;

import edu.hitsz.application.Main;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.observer.PropObserver;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 道具基类
 */
public abstract class AbstractProp extends AbstractFlyingObject {
    private final List<PropObserver> observers = new ArrayList<>();

    public AbstractProp(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }

    public final void addObserver(PropObserver observer) {
        observers.add(observer);
    }

    /** The subscriptions belong to this pickup, and are discarded after notification. */
    protected final void notifyObservers(Consumer<PropObserver> effect) {
        try {
            for (PropObserver observer : observers) {
                if (!observer.notValid()) effect.accept(observer);
            }
        } finally {
            observers.clear();
        }
    }

    /**
     * 道具生效的抽象方法
     */
    public abstract void activate();

    /**
     * 重写forward方法，道具向下移动
     */
    @Override
    public void forward() {
        super.forward();

        // 道具飞出屏幕底部时消失
        if (locationY >= Main.WINDOW_HEIGHT) {
            vanish();
        }
    }

}