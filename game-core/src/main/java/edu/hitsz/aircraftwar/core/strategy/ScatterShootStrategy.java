package edu.hitsz.aircraftwar.core.strategy;

import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;

import java.util.ArrayList;
import java.util.List;

/**
 * 三发散射。王牌敌机和普通火力道具以后使用它。
 *
 * <p>对应桌面 {@code ScatterShootStrategy}。固定 3 发，横向速度依次是 -2、0、2。
 * 纵坐标和纵向速度与直射相同。英雄弹的横向出生偏移用
 * {@code (i * 2 - shootNum + 1) * 10}，得到 -20、0、20。
 * 敌弹用 {@code (i - 1) * 10}，得到 -10、0、10。两套偏移保持原来的写法，不合成一个公式。
 */
public final class ScatterShootStrategy implements ShootStrategy {
    private final boolean hero;
    private final int shootNum = 3;

    public ScatterShootStrategy(boolean hero) {
        this.hero = hero;
    }

    @Override
    public List<Bullet> shoot(int locationX, int locationY, int speedY, int direction, int power) {
        List<Bullet> bullets = new ArrayList<>();
        int x = locationX;
        int y = locationY + direction * 2;
        int baseSpeedY = speedY + direction * 5;
        for (int i = 0; i < shootNum; i++) {
            int speedX = (i - 1) * 2;
            Bullet bullet;
            if (hero) {
                bullet = new Bullet(
                        EntityKind.HERO_BULLET,
                        x + (i * 2 - shootNum + 1) * 10,
                        y,
                        speedX,
                        baseSpeedY,
                        power);
            } else {
                bullet = new Bullet(
                        EntityKind.ENEMY_BULLET,
                        x + (i - 1) * 10,
                        y,
                        speedX,
                        baseSpeedY,
                        power);
            }
            bullets.add(bullet);
        }
        return bullets;
    }
}
