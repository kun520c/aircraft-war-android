package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.geometry.Geometry;

/**
 * 一个可移动的实体。位置是中心点，速度、余量、冻结和减速都保存在实例上。
 *
 * <p>对应 {@code AbstractFlyingObject} 的 {@code setLocation}、{@code crash}、{@code move} 和 {@code forward}。
 * 宽高在构造时从 {@link EntityKind} 复制，或由人工命中盒直接给出。
 * 不再懒加载图片，因此核心不依赖 AWT 和 {@code ImageManager}。
 * 这里只实现普通横向反向。精锐、王牌的钳制和 Boss、冲刺的专有位移不走这个方法。
 */
public class FlyingObject {
    /** 旧版永久冻结传入的计数值。该值不递减。 */
    public static final int PERMANENT_FREEZE_TICKS = Integer.MAX_VALUE;

    private int locationX;
    private int locationY;
    private int speedX;
    private int speedY;
    private final int width;
    private final int height;
    private final boolean aircraft;
    private final EntityKind kind;

    private boolean valid = true;
    private int freezeTicks;
    private int slowTicks;
    private double slowFactor = 1.0;
    private double speedScale = 1.0;
    private double remainderX;
    private double remainderY;

    public FlyingObject(EntityKind kind, int locationX, int locationY) {
        this(kind, locationX, locationY, 0, 0);
    }

    public FlyingObject(EntityKind kind, int locationX, int locationY, int speedX, int speedY) {
        if (kind == null) {
            throw new IllegalArgumentException("kind");
        }
        this.kind = kind;
        this.locationX = locationX;
        this.locationY = locationY;
        this.speedX = speedX;
        this.speedY = speedY;
        this.width = kind.width();
        this.height = kind.height();
        this.aircraft = kind.isAircraft();
    }

    private FlyingObject(int width, int height) {
        this.kind = null;
        this.locationX = 0;
        this.locationY = 0;
        this.width = width;
        this.height = height;
        this.aircraft = true;
    }

    /**
     * 人工飞机构造。M00A 用 5×5 和 7×7 锁住整数除法顺序，这两类没有图片。
     */
    public static FlyingObject sizedAircraft(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("width and height must be positive");
        }
        return new FlyingObject(width, height);
    }

    /** 合成命中盒没有种类；13 类真实实体返回自己的种类。 */
    public EntityKind getKind() {
        return kind;
    }

    public int getLocationX() {
        return locationX;
    }

    public int getLocationY() {
        return locationY;
    }

    /**
     * 当前未缩放的横向速度。普通移动触及边界时会改变它的符号。
     * 冻结、减速和倍率不改变这个值；{@link #getSpeedY()} 返回有效纵向速度。
     */
    public int getSpeedX() {
        return speedX;
    }

    /** 只改横向中心。精锐、王牌和 Boss 的边界钳制使用它，不走反弹。 */
    protected final void setCenterX(int locationX) {
        this.locationX = locationX;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public boolean isAircraft() {
        return aircraft;
    }

    /** 对应 {@code setLocation(double, double)}，两个轴都向零截断。 */
    public void setLocation(double locationX, double locationY) {
        this.locationX = Geometry.truncateTowardZero(locationX);
        this.locationY = Geometry.truncateTowardZero(locationY);
    }

    /** 对应 {@code crash}。飞机纵向先各自整数除以 2，相切不算命中。 */
    public boolean crash(FlyingObject other) {
        return Geometry.overlaps(
                locationX,
                locationY,
                width,
                height,
                aircraft,
                other.locationX,
                other.locationY,
                other.width,
                other.height,
                other.aircraft);
    }

    /**
     * 普通实体前进一步。先完成位移，再在中心触及或越过左右边界时反向。
     * 反向不把中心夹回场内，所以中心可以停在 0 以外，例如 -2 或 514。
     * 冻结时 {@code move} 返回 false，本步不反向。
     */
    public void forward() {
        if (move(1) && (locationX <= 0 || locationX >= LogicField.WIDTH)) {
            speedX = -speedX;
            remainderX = 0;
        }
    }

    /**
     * 直线移动共用的一步。一次调用只积分一次。
     * 冻结的最后一步仍然不移动，并且不减少减速剩余步数。
     * 精锐和王牌传入当前横向方向；Boss 和冲刺各自处理位移。
     */
    protected final boolean move(int horizontalDirection) {
        if (freezeTicks > 0) {
            if (freezeTicks != Integer.MAX_VALUE) {
                freezeTicks--;
            }
            return false;
        }

        double factor = movementFactor();
        double deltaX = horizontalDirection * speedX * factor + remainderX;
        double deltaY = speedY * factor + remainderY;
        int stepX = Geometry.truncateTowardZero(deltaX);
        int stepY = Geometry.truncateTowardZero(deltaY);
        locationX += stepX;
        locationY += stepY;
        remainderX = deltaX - stepX;
        remainderY = deltaY - stepY;
        if (slowTicks > 0) {
            slowTicks--;
        }
        return true;
    }

    private double movementFactor() {
        return speedScale * (slowTicks > 0 ? slowFactor : 1.0);
    }

    /**
     * 子弹出界使用构造时的纵向速度，而不是 {@link #getSpeedY()}。
     * 冻结时后者返回 0，但原始速度仍可能朝下。
     */
    protected final int rawSpeedY() {
        return speedY;
    }

    public int getSpeedY() {
        return isFrozen() ? 0 : Geometry.truncateTowardZero(speedY * movementFactor());
    }

    public void freeze(int ticks) {
        freezeTicks = Math.max(freezeTicks, ticks);
    }

    /** 剩余步数取较大值。减速系数按本次调用替换，和旧 {@code slow} 一样。 */
    public void slow(int ticks, double factor) {
        slowTicks = Math.max(slowTicks, ticks);
        slowFactor = factor;
    }

    public void scaleSpeed(double factor) {
        speedScale *= factor;
    }

    public void vanish() {
        valid = false;
    }

    public boolean notValid() {
        return !valid;
    }

    public boolean isFrozen() {
        return freezeTicks > 0;
    }

    public boolean isSlowed() {
        return slowTicks > 0;
    }
}
