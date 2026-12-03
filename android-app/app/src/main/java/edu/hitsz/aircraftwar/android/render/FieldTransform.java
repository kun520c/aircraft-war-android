package edu.hitsz.aircraftwar.android.render;

import edu.hitsz.aircraftwar.core.LogicField;

/**
 * 逻辑战场（512×768）与屏幕像素之间的换算。
 *
 * <p>规则：等比缩放、居中、四周留黑边。绘制与触控**必须**用同一套换算，
 * 否则换个宽高比就会出现「飞机不在手指下面」。
 *
 * <p>这类没有 Android 依赖的数学工具本身可以用 JVM 单元测试覆盖（实验二可选加分点）。
 */
public final class FieldTransform {
    private final float scale;
    private final float left;
    private final float top;

    public FieldTransform(int viewWidth, int viewHeight) {
        if (viewWidth <= 0 || viewHeight <= 0) {
            scale = 1f;
            left = 0f;
            top = 0f;
            return;
        }
        scale = Math.min(viewWidth / (float) LogicField.WIDTH, viewHeight / (float) LogicField.HEIGHT);
        left = (viewWidth - LogicField.WIDTH * scale) / 2f;
        top = (viewHeight - LogicField.HEIGHT * scale) / 2f;
    }

    public float scale() {
        return scale;
    }

    public float left() {
        return left;
    }

    public float top() {
        return top;
    }

    /** 屏幕 x（像素）→ 逻辑 x。 */
    public float toLogicX(float viewX) {
        return (viewX - left) / scale;
    }

    /** 屏幕 y（像素）→ 逻辑 y。 */
    public float toLogicY(float viewY) {
        return (viewY - top) / scale;
    }

    /** 逻辑坐标是否落在战场内。越界的触控应整次丢弃，避免把飞机拖出屏幕。 */
    public boolean inside(float logicX, float logicY) {
        return logicX >= 0 && logicY >= 0 && logicX <= LogicField.WIDTH && logicY <= LogicField.HEIGHT;
    }
}
