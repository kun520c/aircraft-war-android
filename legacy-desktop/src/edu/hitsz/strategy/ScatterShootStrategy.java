package edu.hitsz.strategy;

import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.bullet.HeroBullet;
import edu.hitsz.bullet.EnemyBullet;
import java.util.LinkedList;
import java.util.List;

//散射策略，多发扇形子弹，超级精英敌机与道具升级后的效果
public class ScatterShootStrategy implements ShootStrategy {
    private boolean isHero;
    private int shootNum = 3;

    public ScatterShootStrategy(boolean isHero) {
        this.isHero = isHero;
    }

    @Override
    public List<BaseBullet> shoot(int locationX, int locationY, int speedY, int direction, int power) {
        List<BaseBullet> res = new LinkedList<>();
        int x = locationX;
        int y = locationY + direction * 2;
        int baseSpeedY = speedY + direction * 5;

        BaseBullet bullet;
        for (int i = 0; i < shootNum; i++) {
            int speedX = (i - 1) * 2; // -2, 0, 2 形成扇形
            int bulletSpeedY = baseSpeedY;

            if (isHero) {
                bullet = new HeroBullet(x + (i*2 - shootNum + 1)*10, y, speedX, bulletSpeedY, power);
            } else {
                bullet = new EnemyBullet(x + (i - 1) * 10, y, speedX, bulletSpeedY, power);
            }
            res.add(bullet);
        }
        return res;
    }
}