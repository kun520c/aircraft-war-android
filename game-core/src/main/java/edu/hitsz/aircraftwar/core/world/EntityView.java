package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;

import java.util.Objects;

/**
 * 一个实体在某一时刻的只读数据。
 *
 * <p>只保存现在已经存在的种类、中心、逻辑宽高、有效、冻结和减速。
 * 血量、分数、等级、事件编号和步号还没有迁移，不在这里放占位字段。
 * 构造时把值复制出来，不保留 {@link FlyingObject}，因此之后移动世界不会改到这张视图。
 */
public final class EntityView {
    private final EntityKind kind;
    private final int locationX;
    private final int locationY;
    private final int width;
    private final int height;
    private final boolean valid;
    private final boolean frozen;
    private final boolean slowed;

    public EntityView(
            EntityKind kind,
            int locationX,
            int locationY,
            int width,
            int height,
            boolean valid,
            boolean frozen,
            boolean slowed) {
        if (kind == null) {
            throw new IllegalArgumentException("kind");
        }
        this.kind = kind;
        this.locationX = locationX;
        this.locationY = locationY;
        this.width = width;
        this.height = height;
        this.valid = valid;
        this.frozen = frozen;
        this.slowed = slowed;
    }

    static EntityView of(FlyingObject entity) {
        return new EntityView(
                entity.getKind(),
                entity.getLocationX(),
                entity.getLocationY(),
                entity.getWidth(),
                entity.getHeight(),
                !entity.notValid(),
                entity.isFrozen(),
                entity.isSlowed());
    }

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

    public boolean isValid() {
        return valid;
    }

    public boolean isFrozen() {
        return frozen;
    }

    public boolean isSlowed() {
        return slowed;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof EntityView)) {
            return false;
        }
        EntityView that = (EntityView) other;
        return locationX == that.locationX
                && locationY == that.locationY
                && width == that.width
                && height == that.height
                && valid == that.valid
                && frozen == that.frozen
                && slowed == that.slowed
                && kind == that.kind;
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, locationX, locationY, width, height, valid, frozen, slowed);
    }
}
