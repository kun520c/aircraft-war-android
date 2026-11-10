package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;

/**
 * 向下掉落的道具。效果由具体子类在拾取时执行，移动本身不依赖图片。
 */
public abstract class AbstractProp extends FlyingObject {
    protected AbstractProp(EntityKind kind, int locationX, int locationY) {
        super(kind, locationX, locationY, 0, 3);
    }

    @Override
    public void forward() {
        super.forward();
        if (getLocationY() >= LogicField.HEIGHT) {
            vanish();
        }
    }
}
