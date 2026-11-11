package edu.hitsz.aircraftwar.core.strategy;

import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;

import java.util.ArrayList;
import java.util.List;

/**
 * 二十发环射。Boss 和超级火力道具以后复用它；本类不管理 Boss，也不计火力持续时间。
 *
 * <p>对应桌面 {@code CircleShootStrategy}。角度是 {@code 2 * Math.PI * i / 20}，基础速度是 4。
 * 横速先做 {@code (int) (4 * Math.cos(angle))}，纵速先做 {@code (int) (4 * Math.sin(angle))} 再加方向。
 * 截断用强制转换的向零取整，不用 {@code Math.round}。
 * 旧方法虽然接收射手 {@code speedY}，环射公式并不使用它，这里保持同样的取舍。
 * 全部子弹的出生点都是 {@code (locationX, locationY + direction * 2)}。
 */
public final class CircleShootStrategy implements ShootStrategy {
    private final boolean hero;
    private final int shootNum = 20;

    public CircleShootStrategy(boolean hero) {
        this.hero = hero;
    }

    @Override
    public List<Bullet> shoot(int locationX, int locationY, int speedY, int direction, int power) {
        List<Bullet> bullets = new ArrayList<>();
        int x = locationX;
        int y = locationY + direction * 2;
        int baseSpeed = 4;
        for (int i = 0; i < shootNum; i++) {
            double angle = 2 * Math.PI * i / shootNum;
            int speedX = (int) (baseSpeed * Math.cos(angle));
            int bulletSpeedY = (int) (baseSpeed * Math.sin(angle)) + direction;
            EntityKind kind = hero ? EntityKind.HERO_BULLET : EntityKind.ENEMY_BULLET;
            bullets.add(new Bullet(kind, x, y, speedX, bulletSpeedY, power));
        }
        return bullets;
    }
}
