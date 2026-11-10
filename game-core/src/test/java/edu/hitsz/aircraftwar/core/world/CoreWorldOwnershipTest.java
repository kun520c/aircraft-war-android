package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.entity.MobEnemy;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreWorldOwnershipTest {
    @Test
    void newWorldPlacesItsOwnHeroAtTheLegacySpawn() {
        CoreWorld world = new CoreWorld();
        HeroAircraft hero = world.heroForTest();

        assertEquals(LogicField.WIDTH / 2, hero.getLocationX());
        assertEquals(LogicField.HEIGHT - EntityKind.HERO_AIRCRAFT.height(), hero.getLocationY());
        assertEquals(256, hero.getLocationX());
        assertEquals(685, hero.getLocationY());
        assertEquals(EntityKind.HERO_AIRCRAFT, hero.getKind());
        assertEquals(100, hero.getWidth());
        assertEquals(83, hero.getHeight());
        assertFalse(hero.notValid());
        assertFalse(hero.isFrozen());
        assertFalse(hero.isSlowed());
        assertTrue(world.mobEnemiesForTest().isEmpty());
        assertTrue(world.heroBulletsForTest().isEmpty());
        assertTrue(world.enemyBulletsForTest().isEmpty());
    }

    @Test
    void addedEntitiesAreCreatedInsideThatWorld() {
        CoreWorld world = new CoreWorld();
        world.addMobEnemy(30, 40, 1, 2);
        world.addHeroBullet(50, 60, 0, -3);
        world.addEnemyBullet(70, 80, 4, 5);

        MobEnemy mob = world.mobEnemiesForTest().get(0);
        Bullet heroBullet = world.heroBulletsForTest().get(0);
        Bullet enemyBullet = world.enemyBulletsForTest().get(0);
        assertEquals(EntityKind.MOB_ENEMY, mob.getKind());
        assertEquals(30, mob.getLocationX());
        assertEquals(40, mob.getLocationY());
        assertEquals(75, mob.getWidth());
        assertEquals(50, mob.getHeight());
        assertEquals(EntityKind.HERO_BULLET, heroBullet.getKind());
        assertEquals(50, heroBullet.getLocationX());
        assertEquals(60, heroBullet.getLocationY());
        assertEquals(10, heroBullet.getWidth());
        assertEquals(25, heroBullet.getHeight());
        assertEquals(EntityKind.ENEMY_BULLET, enemyBullet.getKind());
        assertEquals(70, enemyBullet.getLocationX());
        assertEquals(80, enemyBullet.getLocationY());
        assertEquals(10, enemyBullet.getWidth());
        assertEquals(18, enemyBullet.getHeight());
        assertNotSame(heroBullet, enemyBullet);
    }

    @Test
    void twoWorldsKeepSeparateHeroesAndEntityLists() {
        CoreWorld first = new CoreWorld();
        CoreWorld second = new CoreWorld();
        assertNotSame(first.heroForTest(), second.heroForTest());
        assertNotSame(first.mobEnemiesForTest(), second.mobEnemiesForTest());
        assertNotSame(first.heroBulletsForTest(), second.heroBulletsForTest());
        assertNotSame(first.enemyBulletsForTest(), second.enemyBulletsForTest());

        first.heroForTest().setLocation(12.9, 20.4);
        first.addMobEnemy(30, 40, 1, 2);
        first.addHeroBullet(50, 60, 0, -3);
        first.addEnemyBullet(70, 80, 1, 4);
        second.addMobEnemy(30, 40, 1, 2);
        second.addHeroBullet(50, 60, 0, -3);
        second.addEnemyBullet(70, 80, 1, 4);

        first.mobEnemiesForTest().get(0).setLocation(1, 2);
        first.heroBulletsForTest().get(0).vanish();
        first.enemyBulletsForTest().get(0).freeze(3);
        first.mobEnemiesForTest().clear();

        assertEquals(12, first.heroForTest().getLocationX());
        assertEquals(20, first.heroForTest().getLocationY());
        assertEquals(256, second.heroForTest().getLocationX());
        assertEquals(685, second.heroForTest().getLocationY());
        assertFalse(second.heroForTest().notValid());
        assertTrue(first.mobEnemiesForTest().isEmpty());
        assertEquals(30, second.mobEnemiesForTest().get(0).getLocationX());
        assertEquals(40, second.mobEnemiesForTest().get(0).getLocationY());
        assertFalse(second.heroBulletsForTest().get(0).notValid());
        assertFalse(second.enemyBulletsForTest().get(0).isFrozen());
        assertEquals(1, second.mobEnemiesForTest().size());
        assertEquals(1, second.heroBulletsForTest().size());
        assertEquals(1, second.enemyBulletsForTest().size());
    }

    @Test
    void publicMethodsDoNotAcceptCallerOwnedEntities() throws Exception {
        assertEquals(1, CoreWorld.class.getDeclaredConstructors().length);
        assertEquals(0, CoreWorld.class.getDeclaredConstructors()[0].getParameterCount());

        boolean sawFactory = false;
        for (Method method : CoreWorld.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            assertFalse(FlyingObject.class.isAssignableFrom(method.getReturnType()), method.getName());
            assertFalse(Collection.class.isAssignableFrom(method.getReturnType()), method.getName());
            for (Class<?> parameter : method.getParameterTypes()) {
                assertFalse(FlyingObject.class.isAssignableFrom(parameter), method.getName());
                assertFalse(Collection.class.isAssignableFrom(parameter), method.getName());
            }
            if (method.getName().startsWith("add")) {
                sawFactory = true;
                assertEquals(4, method.getParameterCount(), method.getName());
            }
        }
        assertTrue(sawFactory);
    }
}
