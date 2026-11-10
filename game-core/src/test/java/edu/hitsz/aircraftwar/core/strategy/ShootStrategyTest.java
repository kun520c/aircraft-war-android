package edu.hitsz.aircraftwar.core.strategy;

import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/**
 * 期望值按旧 {@code StraightShootStrategy}、{@code ScatterShootStrategy}、
 * {@code CircleShootStrategy} 的公式写死。环射速度表来自同一套
 * {@code (int) (4 * Math.cos)}、{@code (int) (4 * Math.sin) + direction}，
 * 其中 direction 为 1 时第 5、15 发的纵速 5 和 -3 与桌面回归里的 Boss 环射一致。
 */
class ShootStrategyTest {
    @Test
    void straightShotWithoutOffsetFiresOneHeroBullet() {
        List<Bullet> bullets = new StraightShootStrategy(true).shoot(256, 685, 0, -1, 30);

        assertEquals(1, bullets.size());
        assertMotion(bullets.get(0), EntityKind.HERO_BULLET, 256, 683, 0, -5, 30);
    }

    @Test
    void straightShotWithOffsetFiresTwoEnemyBulletsBesideTheCenter() {
        List<Bullet> bullets = new StraightShootStrategy(false, 10).shoot(250, 100, 10, 1, 10);

        assertEquals(2, bullets.size());
        assertMotion(bullets.get(0), EntityKind.ENEMY_BULLET, 240, 102, 0, 15, 10);
        assertMotion(bullets.get(1), EntityKind.ENEMY_BULLET, 260, 102, 0, 15, 10);
    }

    @Test
    void scatterFiresThreeBulletsAtTheHeroOffsets() {
        List<Bullet> bullets = new ScatterShootStrategy(true).shoot(100, 50, 0, -1, 30);

        assertEquals(3, bullets.size());
        assertMotion(bullets.get(0), EntityKind.HERO_BULLET, 80, 48, -2, -5, 30);
        assertMotion(bullets.get(1), EntityKind.HERO_BULLET, 100, 48, 0, -5, 30);
        assertMotion(bullets.get(2), EntityKind.HERO_BULLET, 120, 48, 2, -5, 30);
    }

    @Test
    void scatterFiresThreeBulletsAtTheEnemyOffsets() {
        List<Bullet> bullets = new ScatterShootStrategy(false).shoot(250, 100, 8, 1, 10);

        assertEquals(3, bullets.size());
        assertMotion(bullets.get(0), EntityKind.ENEMY_BULLET, 240, 102, -2, 13, 10);
        assertMotion(bullets.get(1), EntityKind.ENEMY_BULLET, 250, 102, 0, 13, 10);
        assertMotion(bullets.get(2), EntityKind.ENEMY_BULLET, 260, 102, 2, 13, 10);
    }

    @Test
    void circleFiresTwentyBulletsUsingTruncation() {
        List<Bullet> hero = new CircleShootStrategy(true).shoot(256, 685, 0, -1, 30);
        assertEquals(20, hero.size());
        assertCircle(hero, EntityKind.HERO_BULLET, 256, 683, 30, HERO_CIRCLE_SPEEDS);

        List<Bullet> enemy = new CircleShootStrategy(false).shoot(250, 100, 0, 1, 4);
        assertEquals(20, enemy.size());
        assertCircle(enemy, EntityKind.ENEMY_BULLET, 250, 102, 4, ENEMY_CIRCLE_SPEEDS);
        assertEquals(0, ENEMY_CIRCLE_SPEEDS[5][0]);
        assertEquals(5, ENEMY_CIRCLE_SPEEDS[5][1]);
        assertEquals(0, ENEMY_CIRCLE_SPEEDS[15][0]);
        assertEquals(-3, ENEMY_CIRCLE_SPEEDS[15][1]);
        assertEquals(3, HERO_CIRCLE_SPEEDS[1][0]);
        assertEquals(2, HERO_CIRCLE_SPEEDS[4][1]);
    }

    @Test
    void eachShotStoresTheGivenPowerAndReturnsNewBullets() {
        ShootStrategy straight = new StraightShootStrategy(true);
        ShootStrategy scatter = new ScatterShootStrategy(false);
        ShootStrategy circle = new CircleShootStrategy(true);

        List<Bullet> first = straight.shoot(20, 30, 1, -1, 17);
        List<Bullet> second = straight.shoot(20, 30, 1, -1, 17);
        assertEquals(17, first.get(0).getPower());
        assertNotSame(first.get(0), second.get(0));

        List<Bullet> fan = scatter.shoot(40, 50, 2, 1, 17);
        assertEquals(3, fan.size());
        for (Bullet bullet : fan) {
            assertEquals(17, bullet.getPower());
        }
        assertNotSame(fan.get(0), scatter.shoot(40, 50, 2, 1, 17).get(0));

        List<Bullet> ring = circle.shoot(60, 70, 3, -1, 17);
        assertEquals(20, ring.size());
        for (Bullet bullet : ring) {
            assertEquals(17, bullet.getPower());
        }
        assertNotSame(ring.get(19), circle.shoot(60, 70, 3, -1, 17).get(19));
    }

    private static void assertCircle(
            List<Bullet> bullets,
            EntityKind kind,
            int x,
            int y,
            int power,
            int[][] speeds) {
        assertEquals(speeds.length, bullets.size());
        for (int i = 0; i < speeds.length; i++) {
            assertMotion(bullets.get(i), kind, x, y, speeds[i][0], speeds[i][1], power);
        }
    }

    private static void assertMotion(
            Bullet bullet,
            EntityKind kind,
            int x,
            int y,
            int speedX,
            int speedY,
            int power) {
        assertEquals(kind, bullet.getKind());
        assertEquals(power, bullet.getPower());
        assertEquals(x, bullet.getLocationX());
        assertEquals(y, bullet.getLocationY());
        bullet.forward();
        assertEquals(x + speedX, bullet.getLocationX());
        assertEquals(y + speedY, bullet.getLocationY());
    }

    /**
     * direction = -1。第 1 发横速 3，四舍五入会是 4。
     * 第 4 发纵分量截成 3 后再加方向，结果是 2；先四舍五入再加方向会是 3。
     */
    private static final int[][] HERO_CIRCLE_SPEEDS = {
            {4, -1},
            {3, 0},
            {3, 1},
            {2, 2},
            {1, 2},
            {0, 3},
            {-1, 2},
            {-2, 2},
            {-3, 1},
            {-3, 0},
            {-4, -1},
            {-3, -2},
            {-3, -3},
            {-2, -4},
            {-1, -4},
            {0, -5},
            {1, -4},
            {2, -4},
            {3, -3},
            {3, -2}
    };

    /** direction = 1。第 5 发纵速 5，第 15 发纵速 -3。 */
    private static final int[][] ENEMY_CIRCLE_SPEEDS = {
            {4, 1},
            {3, 2},
            {3, 3},
            {2, 4},
            {1, 4},
            {0, 5},
            {-1, 4},
            {-2, 4},
            {-3, 3},
            {-3, 2},
            {-4, 1},
            {-3, 0},
            {-3, -1},
            {-2, -2},
            {-1, -2},
            {0, -3},
            {1, -2},
            {2, -2},
            {3, -1},
            {3, 0}
    };
}
