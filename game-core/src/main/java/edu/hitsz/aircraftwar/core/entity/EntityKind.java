package edu.hitsz.aircraftwar.core.entity;

/**
 * 13 类实体的逻辑尺寸。数值来自 M00A 尺寸表，是规则数据。
 * Android 绘制可以缩放 Bitmap，碰撞仍读这里的宽高。
 */
public enum EntityKind {
    HERO_AIRCRAFT(100, 83, EntityCategory.AIRCRAFT),
    MOB_ENEMY(75, 50, EntityCategory.AIRCRAFT),
    ELITE_ENEMY(105, 68, EntityCategory.AIRCRAFT),
    ELITE_ENEMY_PLUS(105, 68, EntityCategory.AIRCRAFT),
    SUPER_ELITE_ENEMY(100, 83, EntityCategory.AIRCRAFT),
    BOSS_ENEMY(300, 200, EntityCategory.AIRCRAFT),
    HERO_BULLET(10, 25, EntityCategory.BULLET),
    ENEMY_BULLET(10, 18, EntityCategory.BULLET),
    BLOOD_SUPPLY(33, 30, EntityCategory.PROP),
    FIRE_SUPPLY(35, 33, EntityCategory.PROP),
    SUPER_FIRE_SUPPLY(34, 34, EntityCategory.PROP),
    BOMB_SUPPLY(34, 34, EntityCategory.PROP),
    FROZEN_SUPPLY(35, 35, EntityCategory.PROP);

    private final int width;
    private final int height;
    private final EntityCategory category;

    EntityKind(int width, int height, EntityCategory category) {
        if (category == null || width <= 0 || height <= 0) {
            throw new IllegalArgumentException("invalid entity kind");
        }
        this.width = width;
        this.height = height;
        this.category = category;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public EntityCategory category() {
        return category;
    }

    public boolean isAircraft() {
        return category == EntityCategory.AIRCRAFT;
    }
}
