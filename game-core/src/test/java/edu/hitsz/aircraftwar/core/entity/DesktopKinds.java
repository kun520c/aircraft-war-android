package edu.hitsz.aircraftwar.core.entity;

import java.util.Map;

/** 原 CSV 使用的桌面类名。短名来自同一张表，保留 PLUS 等原始拼写。 */
final class DesktopKinds {
    private static final Map<String, EntityKind> NAMES = Map.ofEntries(
            Map.entry("edu.hitsz.aircraft.HeroAircraft", EntityKind.HERO_AIRCRAFT),
            Map.entry("edu.hitsz.aircraft.MobEnemy", EntityKind.MOB_ENEMY),
            Map.entry("edu.hitsz.aircraft.EliteEnemy", EntityKind.ELITE_ENEMY),
            Map.entry("edu.hitsz.aircraft.EliteEnemyPLUS", EntityKind.ELITE_ENEMY_PLUS),
            Map.entry("edu.hitsz.aircraft.SuperEliteEnemy", EntityKind.SUPER_ELITE_ENEMY),
            Map.entry("edu.hitsz.aircraft.BossEnemy", EntityKind.BOSS_ENEMY),
            Map.entry("edu.hitsz.bullet.HeroBullet", EntityKind.HERO_BULLET),
            Map.entry("edu.hitsz.bullet.EnemyBullet", EntityKind.ENEMY_BULLET),
            Map.entry("edu.hitsz.prop.BloodSupply", EntityKind.BLOOD_SUPPLY),
            Map.entry("edu.hitsz.prop.FireSupply", EntityKind.FIRE_SUPPLY),
            Map.entry("edu.hitsz.prop.SuperFireSupply", EntityKind.SUPER_FIRE_SUPPLY),
            Map.entry("edu.hitsz.prop.BombSupply", EntityKind.BOMB_SUPPLY),
            Map.entry("edu.hitsz.prop.FrozenSupply", EntityKind.FROZEN_SUPPLY));

    static EntityKind fromClass(String name) {
        EntityKind kind = NAMES.get(name);
        if (kind == null) throw new IllegalArgumentException(name);
        return kind;
    }

    static EntityKind fromShortName(String name) {
        for (var entry : NAMES.entrySet()) {
            if (entry.getKey().endsWith("." + name)) return entry.getValue();
        }
        throw new IllegalArgumentException(name);
    }

    private DesktopKinds() { }
}
