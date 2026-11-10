package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.observer.PropObserver;

import java.util.ArrayList;
import java.util.List;

/**
 * 向下掉落的道具。效果由具体子类在拾取时执行，移动本身不依赖图片。
 * 炸弹和冰冻的订阅只在这一次生效，通知结束后清空。
 */
public abstract class AbstractProp extends FlyingObject {
    private final List<PropObserver> observers = new ArrayList<PropObserver>();

    protected AbstractProp(EntityKind kind, int locationX, int locationY) {
        super(kind, locationX, locationY, 0, 3);
    }

    public final void addObserver(PropObserver observer) {
        if (observer == null) {
            throw new IllegalArgumentException("observer");
        }
        observers.add(observer);
    }

    public abstract void activate(HeroAircraft hero);

    protected final void notifyBomb() {
        notifyObservers(true);
    }

    protected final void notifyFreeze() {
        notifyObservers(false);
    }

    private void notifyObservers(boolean bomb) {
        try {
            for (PropObserver observer : observers) {
                if (observer.notValid()) {
                    continue;
                }
                if (bomb) {
                    observer.onBomb();
                } else {
                    observer.onFreeze();
                }
            }
        } finally {
            observers.clear();
        }
    }

    @Override
    public void forward() {
        super.forward();
        if (getLocationY() >= LogicField.HEIGHT) {
            vanish();
        }
    }
}
