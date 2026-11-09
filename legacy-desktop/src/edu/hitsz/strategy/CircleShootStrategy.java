package edu.hitsz.strategy;

import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.bullet.HeroBullet;
import edu.hitsz.bullet.EnemyBullet;
import java.util.LinkedList;
import java.util.List;


//环射策略,用于BOSS敌机、超级火力道具生效的英雄机
public class CircleShootStrategy implements ShootStrategy {
    private boolean isHero;
    private int shootNum = 20;  // 环射子弹数量

    public CircleShootStrategy(boolean isHero) {
        this.isHero = isHero;
    }

    @Override
    public List<BaseBullet> shoot(int locationX, int locationY, int speedY, int direction, int power) {
        List<BaseBullet> res = new LinkedList<>();
        int x = locationX;
        int y = locationY + direction * 2;
        int baseSpeed = 4; // 基础速度

        // 环射弹道：子弹均匀分布在360度圆形上
        for (int i = 0; i < shootNum; i++) {
            // 计算每个子弹的角度（弧度）
            double angle = 2 * Math.PI * i / shootNum;

            // 根据角度计算x和y方向的速度分量
            int speedX = (int)(baseSpeed * Math.cos(angle));
            int bulletSpeedY = (int)(baseSpeed * Math.sin(angle)) + direction; // 方向偏置

            BaseBullet bullet;
            if (isHero) {
                bullet = new HeroBullet(x, y, speedX, bulletSpeedY, power);
            } else {
                bullet = new EnemyBullet(x, y, speedX, bulletSpeedY, power);
            }
            res.add(bullet);
        }
        return res;
    }
}