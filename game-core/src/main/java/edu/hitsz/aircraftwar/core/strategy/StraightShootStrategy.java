package edu.hitsz.aircraftwar.core.strategy;

import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;

import java.util.ArrayList;
import java.util.List;

/**
 * 直射。英雄默认弹道和精英敌机使用单发；精锐敌机传入非零横向间隔发射两发。
 *
 * <p>对应桌面 {@code StraightShootStrategy}。子弹纵坐标是 {@code y + direction * 2}，
 * 纵向速度是 {@code speedY + direction * 5}，横向速度是 0。
 * {@code offset == 0} 时只有 {@code x} 这一发；否则是 {@code x - offset} 和 {@code x + offset} 两发，
 * 没有位于中心的第三发。间隔来自构造参数，不改成图片宽度或屏幕坐标。
 */
public final class StraightShootStrategy implements ShootStrategy {
    private final boolean hero;
    private final int offset;

    public StraightShootStrategy(boolean hero) {
        this(hero, 0);
    }

    public StraightShootStrategy(boolean hero, int offset) {
        this.hero = hero;
        this.offset = offset;
    }

    @Override
    public List<Bullet> shoot(int locationX, int locationY, int speedY, int direction, int power) {
        List<Bullet> bullets = new ArrayList<>();
        int x = locationX;
        int y = locationY + direction * 2;
        int bulletSpeedY = speedY + direction * 5;
        bullets.add(createBullet(x - offset, y, bulletSpeedY, power));
        if (offset != 0) {
            bullets.add(createBullet(x + offset, y, bulletSpeedY, power));
        }
        return bullets;
    }

    private Bullet createBullet(int x, int y, int speedY, int power) {
        EntityKind kind = hero ? EntityKind.HERO_BULLET : EntityKind.ENEMY_BULLET;
        return new Bullet(kind, x, y, 0, speedY, power);
    }
}
