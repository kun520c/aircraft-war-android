package edu.hitsz.aircraftwar.core.strategy;

import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;

import java.util.ArrayList;
import java.util.List;

/**
 * 三发散射，用于王牌敌机和拾取普通火力后的英雄。
 *
 * <p>对应桌面 {@code ScatterShootStrategy}。固定 3 发，横向速度依次是 -2、0、2。
 * 纵坐标和纵向速度与直射相同。英雄弹的横向间距为 20，敌弹为 10，均按左、中、右顺序生成。
 */
public final class ScatterShootStrategy implements ShootStrategy {
    private final boolean hero;

    public ScatterShootStrategy(boolean hero) {
        this.hero = hero;
    }

    @Override
    public List<Bullet> shoot(int locationX, int locationY, int speedY, int direction, int power) {
        List<Bullet> bullets = new ArrayList<>();
        EntityKind kind = hero ? EntityKind.HERO_BULLET : EntityKind.ENEMY_BULLET;
        int spacing = hero ? 20 : 10;
        int y = locationY + direction * 2;
        int verticalSpeed = speedY + direction * 5;
        for (int side = -1; side <= 1; side++) {
            bullets.add(new Bullet(kind, locationX + side * spacing, y, side * 2, verticalSpeed, power));
        }
        return bullets;
    }
}
