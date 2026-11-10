package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.geometry.Geometry;

/**
 * 一个可放置的实体。位置是中心点，每个实例保存自己的坐标。
 *
 * <p>对应 {@code AbstractFlyingObject} 的位置和 {@code crash}。
 * 宽高在构造时从 {@link EntityKind} 复制，或由人工命中盒直接给出。
 * 不再懒加载图片，因此核心不依赖 AWT 和 {@code ImageManager}。
 */
public class FlyingObject {
    private int locationX;
    private int locationY;
    private final int width;
    private final int height;
    private final boolean aircraft;
    private final EntityKind kind;

    public FlyingObject(EntityKind kind, int locationX, int locationY) {
        if (kind == null) {
            throw new IllegalArgumentException("kind");
        }
        this.kind = kind;
        this.locationX = locationX;
        this.locationY = locationY;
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
}
