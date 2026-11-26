package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreWorldCombatTest {
    @Test
    void enemyBulletDamagesHeroOnlyAfterItMovesIntoRange() throws Exception {
        CoreWorld world = worldAt(256, 400, 100);
        world.addEnemyBullet(256, 371, 0, 1, 30);
        world.addMobEnemy(10, 10, 2, 0, 20);
        HeroAircraft hero = hero(world);
        Bullet bullet = enemyBullets(world).get(0);

        assertFalse(hero.crash(bullet));
        WorldView hit = world.step();

        assertEquals(70, hero.getHp());
        assertEquals(100, hero.getMaxHp());
        assertFalse(hero.notValid());
        assertFalse(world.isGameOver());
        assertTrue(hit.getEnemyBullets().isEmpty());
        assertEquals(12, hit.getEnemies().get(0).getLocationX());

        WorldView later = world.step();
        assertEquals(70, hero.getHp());
        assertEquals(14, later.getEnemies().get(0).getLocationX());
        assertFalse(world.isGameOver());
    }

    @Test
    void bulletThatExpiresWhileMovingDoesNotApplyItsPower() throws Exception {
        CoreWorld world = worldAt(200, 28, 90);
        world.addEnemyBullet(200, 1, 0, -1, 80);
        HeroAircraft hero = hero(world);
        // 这一步之后子弹中心是 (200, 0)，并且因为 y <= 0 失效。该中心仍与英雄重叠。
        Bullet expiredCenter = new Bullet(EntityKind.ENEMY_BULLET, 200, 0, 0, -1, 80);
        assertTrue(hero.crash(expiredCenter));

        WorldView after = world.step();

        assertEquals(90, hero.getHp());
        assertFalse(hero.notValid());
        assertTrue(after.getEnemyBullets().isEmpty());
        assertFalse(world.isGameOver());
    }

    @Test
    void heroBulletHitsOnlyTheFirstLiveOverlappingMob() throws Exception {
        CoreWorld world = worldAt(256, 400, 200);
        world.addMobEnemy(40, 40, 0, 0, 50);
        world.addMobEnemy(200, 200, 0, 0, 50);
        world.addMobEnemy(200, 200, 0, 0, 50);
        world.addHeroBullet(200, 175, 0, 1, 10);
        List<AbstractAircraft> mobs = mobs(world);
        Bullet bullet = heroBullets(world).get(0);

        // 子弹从 (200, 175) 走到 (200, 176)。移动前和第一架目标相切，不算命中。
        assertFalse(mobs.get(1).crash(bullet));
        WorldView after = world.step();

        assertEquals(50, mobs.get(0).getHp());
        assertEquals(40, mobs.get(1).getHp());
        assertEquals(200, mobs.get(1).getLocationY());
        assertFalse(mobs.get(1).notValid());
        assertEquals(50, mobs.get(2).getHp());
        assertFalse(mobs.get(2).notValid());
        assertTrue(after.getHeroBullets().isEmpty());
        assertEquals(3, after.getEnemies().size());
    }

    @Test
    void laterHeroBulletDoesNotDamageAnEnemyTheFirstBulletAlreadyDestroyed() throws Exception {
        CoreWorld world = worldAt(256, 400, 200);
        world.addMobEnemy(200, 200, 0, 0, 40);
        world.addHeroBullet(200, 175, 0, 1, 40);
        world.addHeroBullet(190, 175, 0, 1, 7);
        AbstractAircraft mob = mobs(world).get(0);
        List<Bullet> bullets = heroBullets(world);

        assertFalse(mob.crash(bullets.get(0)));
        assertFalse(mob.crash(bullets.get(1)));
        WorldView after = world.step();

        assertTrue(mob.notValid());
        assertEquals(0, mob.getHp());
        assertEquals(1, after.getHeroBullets().size());
        assertEquals(1, bullets.size());
        assertEquals(7, bullets.get(0).getPower());
        assertEquals(190, bullets.get(0).getLocationX());
        assertEquals(176, bullets.get(0).getLocationY());
        assertFalse(world.isGameOver());
    }

    @Test
    void lethalEnemyBulletSkipsLaterCombatButStillCleansUp() throws Exception {
        CoreWorld world = worldAt(256, 400, 80);
        world.addEnemyBullet(256, 371, 0, 1, 80);
        world.addEnemyBullet(256, 371, 0, 1, 5);
        world.addMobEnemy(100, 100, 0, 0, 15);
        world.addHeroBullet(100, 75, 0, 1, 15);
        world.addMobEnemy(256, 367, 0, 1, 90);
        world.addMobEnemy(50, 767, 0, 1, 20);
        world.addHeroBullet(30, 1, 0, -1, 9);
        HeroAircraft hero = hero(world);

        assertFalse(hero.crash(enemyBullets(world).get(0)));
        assertFalse(hero.crash(mobs(world).get(1)));
        WorldView after = world.step();

        assertEquals(0, hero.getHp());
        assertTrue(hero.notValid());
        assertTrue(world.isGameOver());
        assertEquals(1, after.getEnemyBullets().size());
        assertEquals(5, enemyBullets(world).get(0).getPower());
        assertEquals(256, after.getEnemyBullets().get(0).getLocationX());
        assertEquals(372, after.getEnemyBullets().get(0).getLocationY());
        assertEquals(1, after.getHeroBullets().size());
        assertEquals(15, heroBullets(world).get(0).getPower());
        assertEquals(100, after.getHeroBullets().get(0).getLocationX());
        assertEquals(76, after.getHeroBullets().get(0).getLocationY());
        assertEquals(2, after.getEnemies().size());
        assertEquals(15, mobs(world).get(0).getHp());
        assertFalse(mobs(world).get(0).notValid());
        assertEquals(90, mobs(world).get(1).getHp());
        assertEquals(368, mobs(world).get(1).getLocationY());
        assertFalse(mobs(world).get(1).notValid());
    }

    @Test
    void mobBodyCollisionIsFatalAndStopsAtTheFirstEnemy() throws Exception {
        CoreWorld world = worldAt(256, 400, 500);
        world.addMobEnemy(256, 367, 0, 1, 70);
        world.addMobEnemy(256, 367, 0, 1, 70);
        world.addMobEnemy(400, 300, 5, 0, 10);
        HeroAircraft hero = hero(world);
        List<AbstractAircraft> mobs = mobs(world);

        assertFalse(hero.crash(mobs.get(0)));
        WorldView death = world.step();

        assertEquals(0, hero.getHp());
        assertTrue(hero.notValid());
        assertTrue(world.isGameOver());
        assertEquals(2, death.getEnemies().size());
        assertEquals(70, mobs(world).get(0).getHp());
        assertEquals(368, mobs(world).get(0).getLocationY());
        assertFalse(mobs(world).get(0).notValid());
        assertEquals(405, mobs(world).get(1).getLocationX());
        assertEquals(300, mobs(world).get(1).getLocationY());

        WorldView stopped = world.step();
        assertEquals(405, stopped.getEnemies().get(1).getLocationX());
        assertEquals(300, stopped.getEnemies().get(1).getLocationY());
        assertEquals(10, mobs(world).get(1).getHp());
        assertEquals(0, hero.getHp());
        assertTrue(world.isGameOver());
        assertFalse(stopped.getHero().isValid());
        assertEquals(256, stopped.getHero().getLocationX());
        assertEquals(400, stopped.getHero().getLocationY());
    }

    @Test
    void pausePreventsCollisionDamage() throws Exception {
        CoreWorld world = worldAt(256, 400, 100);
        world.addEnemyBullet(256, 400, 3, 4, 40);
        HeroAircraft hero = hero(world);
        assertTrue(hero.crash(enemyBullets(world).get(0)));

        world.setPaused(true);
        WorldView paused = world.step();

        assertEquals(100, hero.getHp());
        assertFalse(hero.notValid());
        assertEquals(256, paused.getEnemyBullets().get(0).getLocationX());
        assertEquals(400, paused.getEnemyBullets().get(0).getLocationY());
        assertFalse(world.isGameOver());

        world.setPaused(false);
        WorldView hit = world.step();
        assertEquals(60, hero.getHp());
        assertEquals(100, hero.getMaxHp());
        assertTrue(hit.getEnemyBullets().isEmpty());
        assertFalse(world.isGameOver());
    }

    @Test
    void twoWorldsDoNotShareHitPointsOrCollisions() throws Exception {
        CoreWorld first = worldAt(256, 400, 100);
        CoreWorld second = worldAt(256, 400, 100);
        first.addEnemyBullet(256, 371, 0, 1, 25);
        second.addEnemyBullet(256, 371, 0, 1, 25);
        first.addMobEnemy(80, 80, 0, 0, 33);
        second.addMobEnemy(80, 80, 0, 0, 33);

        assertFalse(hero(first).crash(enemyBullets(first).get(0)));
        WorldView moved = first.step();
        WorldView other = second.view();

        assertEquals(75, hero(first).getHp());
        assertTrue(moved.getEnemyBullets().isEmpty());
        assertEquals(33, mobs(first).get(0).getHp());
        assertEquals(100, hero(second).getHp());
        assertEquals(100, hero(second).getMaxHp());
        assertFalse(hero(second).notValid());
        assertEquals(256, other.getEnemyBullets().get(0).getLocationX());
        assertEquals(371, other.getEnemyBullets().get(0).getLocationY());
        assertEquals(33, mobs(second).get(0).getHp());
        assertEquals(80, other.getEnemies().get(0).getLocationX());
        assertFalse(second.isGameOver());
        assertFalse(first.isGameOver());
    }

    @Test
    void illegalHitPointsAndPowerDoNotEnterTheWorld() {
        CoreWorld world = new CoreWorld();
        world.setHeroHitPoints(120);
        world.addMobEnemy(10, 20, 0, 0, 20);
        world.addHeroBullet(30, 40, 0, -1, 0);
        world.addEnemyBullet(50, 60, 0, 1);

        assertThrows(IllegalArgumentException.class, () -> world.setHeroHitPoints(0));
        assertThrows(IllegalArgumentException.class, () -> world.setHeroHitPoints(-8));
        assertThrows(IllegalArgumentException.class, () -> world.addMobEnemy(1, 2, 0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> world.addMobEnemy(1, 2, 0, 1, -5));
        assertThrows(IllegalArgumentException.class, () -> world.addHeroBullet(1, 2, 0, -1, -1));
        assertThrows(IllegalArgumentException.class, () -> world.addEnemyBullet(1, 2, 0, 1, -3));

        WorldView view = world.view();
        assertEquals(120, view.getHero().getHp());
        assertEquals(120, view.getHero().getMaxHp());
        assertTrue(view.getHero().isValid());
        assertFalse(world.isGameOver());
        assertEquals(1, view.getEnemies().size());
        assertEquals(20, view.getEnemies().get(0).getHp());
        assertTrue(view.getEnemies().get(0).isValid());
        assertEquals(1, view.getHeroBullets().size());
        assertEquals(0, view.getHeroBullets().get(0).getPower());
        assertEquals(1, view.getEnemyBullets().size());
        assertEquals(0, view.getEnemyBullets().get(0).getPower());
    }

    private static CoreWorld worldAt(int x, int y, int hp) {
        CoreWorld world = new CoreWorld();
        world.setHeroHitPoints(hp);
        world.moveHero(x, y);
        return world;
    }

    private static HeroAircraft hero(CoreWorld world) throws Exception {
        return (HeroAircraft) field(world, "hero").get(world);
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractAircraft> mobs(CoreWorld world) throws Exception {
        return (List<AbstractAircraft>) field(world, "enemyAircrafts").get(world);
    }

    @SuppressWarnings("unchecked")
    private static List<Bullet> heroBullets(CoreWorld world) throws Exception {
        return (List<Bullet>) field(world, "heroBullets").get(world);
    }

    @SuppressWarnings("unchecked")
    private static List<Bullet> enemyBullets(CoreWorld world) throws Exception {
        return (List<Bullet>) field(world, "enemyBullets").get(world);
    }

    private static Field field(CoreWorld world, String name) throws Exception {
        Field field = world.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
