package edu.hitsz.aircraftwar.core.entity;

/**
 * 13 类实体的逻辑尺寸。数值来自 M00A 尺寸表，是规则数据。
 * Android 绘制可以缩放 Bitmap，碰撞仍读这里的宽高。
 */
public enum EntityKind {
    HERO_AIRCRAFT("edu.hitsz.aircraft.HeroAircraft", 100, 83, EntityCategory.AIRCRAFT),
    MOB_ENEMY("edu.hitsz.aircraft.MobEnemy", 75, 50, EntityCategory.AIRCRAFT),
    ELITE_ENEMY("edu.hitsz.aircraft.EliteEnemy", 105, 68, EntityCategory.AIRCRAFT),
    ELITE_ENEMY_PLUS("edu.hitsz.aircraft.EliteEnemyPLUS", 105, 68, EntityCategory.AIRCRAFT),
    SUPER_ELITE_ENEMY("edu.hitsz.aircraft.SuperEliteEnemy", 100, 83, EntityCategory.AIRCRAFT),
    BOSS_ENEMY("edu.hitsz.aircraft.BossEnemy", 300, 200, EntityCategory.AIRCRAFT),
    HERO_BULLET("edu.hitsz.bullet.HeroBullet", 10, 25, EntityCategory.BULLET),
    ENEMY_BULLET("edu.hitsz.bullet.EnemyBullet", 10, 18, EntityCategory.BULLET),
    BLOOD_SUPPLY("edu.hitsz.prop.BloodSupply", 33, 30, EntityCategory.PROP),
    FIRE_SUPPLY("edu.hitsz.prop.FireSupply", 35, 33, EntityCategory.PROP),
    SUPER_FIRE_SUPPLY("edu.hitsz.prop.SuperFireSupply", 34, 34, EntityCategory.PROP),
    BOMB_SUPPLY("edu.hitsz.prop.BombSupply", 34, 34, EntityCategory.PROP),
    FROZEN_SUPPLY("edu.hitsz.prop.FrozenSupply", 35, 35, EntityCategory.PROP);

    private final String legacyClassName;
    private final String simpleName;
    private final int width;
    private final int height;
    private final EntityCategory category;

    EntityKind(String legacyClassName, int width, int height, EntityCategory category) {
        if (legacyClassName == null || category == null || width <= 0 || height <= 0) {
            throw new IllegalArgumentException("invalid entity kind");
        }
        this.legacyClassName = legacyClassName;
        int dot = legacyClassName.lastIndexOf('.');
        this.simpleName = legacyClassName.substring(dot + 1);
        this.width = width;
        this.height = height;
        this.category = category;
    }

    public String legacyClassName() {
        return legacyClassName;
    }

    public String simpleName() {
        return simpleName;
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

    public static EntityKind fromLegacyClass(String legacyClassName) {
        for (EntityKind kind : values()) {
            if (kind.legacyClassName.equals(legacyClassName)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("Unknown legacy class " + legacyClassName);
    }

    /** 碰撞用例使用短类名。找不到时返回 null，供人工尺寸的飞机走单独构造。 */
    public static EntityKind fromSimpleName(String simpleName) {
        for (EntityKind kind : values()) {
            if (kind.simpleName.equals(simpleName)) {
                return kind;
            }
        }
        return null;
    }
}
