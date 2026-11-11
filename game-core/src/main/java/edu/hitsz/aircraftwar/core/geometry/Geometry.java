package edu.hitsz.aircraftwar.core.geometry;

/**
 * 与平台无关的坐标和碰撞运算。
 *
 * <p>对应 {@code AbstractFlyingObject.setLocation} 与 {@code crash}。
 * 尺寸由调用方传入，不读取 {@code BufferedImage}、{@code ImageManager} 或 Android {@code Bitmap}。
 * 不能改成浮点矩形相交：旧算法的整数除法顺序会改变 5×5 与 7×7 飞机的相切结果。
 */
public final class Geometry {
    private Geometry() {
    }

    /**
     * 向零截断。与 Java 强制转换 {@code (int)} 相同。
     * {@code Math.floor(-3.9)} 会得到 -4，不能用来替代这里的转换。
     */
    public static int truncateTowardZero(double value) {
        return (int) value;
    }

    /**
     * 两个中心点是否发生严格重叠。
     *
     * <p>横向先把两个宽度相加，再整数除以 2。纵向先按各自除数做整数除法，
     * 飞机的除数是 2，子弹和道具的除数是 1；然后再把两个结果相加并整数除以 2。
     * 两轴的尺寸和边界在 long 范围内计算，避免较大尺寸或极端坐标使中间值回绕。
     * 四个比较都使用严格不等号，距离等于阈值时不算命中。
     */
    public static boolean overlaps(
            int ownX,
            int ownY,
            int ownWidth,
            int ownHeight,
            boolean ownAircraft,
            int otherX,
            int otherY,
            int otherWidth,
            int otherHeight,
            boolean otherAircraft) {
        int ownCollisionHeight = ownAircraft ? ownHeight / 2 : ownHeight;
        int otherCollisionHeight = otherAircraft ? otherHeight / 2 : otherHeight;
        long widthTerm = ((long) otherWidth + ownWidth) / 2;
        long heightTerm = ((long) otherCollisionHeight + ownCollisionHeight) / 2;
        return otherX + widthTerm > ownX
                && otherX - widthTerm < ownX
                && otherY + heightTerm > ownY
                && otherY - heightTerm < ownY;
    }
}
