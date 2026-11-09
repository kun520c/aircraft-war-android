package edu.hitsz.strategy;

import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.bullet.HeroBullet;
import edu.hitsz.bullet.EnemyBullet;
import java.util.LinkedList;
import java.util.List;

//直射策略，用于英雄机（默认）、精英敌机
public class StraightShootStrategy implements ShootStrategy {
    private final boolean isHero;
    private final int offset;

    public StraightShootStrategy(boolean isHero) {
        this(isHero, 0);
    }

    public StraightShootStrategy(boolean isHero, int offset) {
        this.isHero = isHero;
        this.offset = offset;
    }

    @Override
    public List<BaseBullet> shoot(int locationX, int locationY, int speedY, int direction, int power) {
        List<BaseBullet> res = new LinkedList<>();
        int x = locationX;
        int y = locationY + direction * 2;
        int bulletSpeedY = speedY + direction * 5;

        res.add(createBullet(x - offset, y, bulletSpeedY, power));
        if (offset != 0) {
            res.add(createBullet(x + offset, y, bulletSpeedY, power));
        }
        return res;
    }
    private BaseBullet createBullet(int x, int y, int speedY, int power) {
        return isHero ? new HeroBullet(x, y, 0, speedY, power)
                : new EnemyBullet(x, y, 0, speedY, power);
    }
}
