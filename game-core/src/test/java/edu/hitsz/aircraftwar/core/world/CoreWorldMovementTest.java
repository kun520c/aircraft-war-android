package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;
import edu.hitsz.aircraftwar.core.entity.MobEnemy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreWorldMovementTest {
    @ParameterizedTest
    @CsvSource({
            "0, 100, 0, 100",
            "512, 100, 512, 100",
            "100, 0, 100, 0",
            "100, 768, 100, 768",
            "12.9, 20.8, 12, 20",
            "0.9, 0.9, 0, 0",
            "511.9, 767.9, 511, 767",
            "512.0, 768.0, 512, 768"
    })
    void finitePointsInsideTheClosedFieldMoveAndTruncate(double x, double y, int expectedX, int expectedY) {
        CoreWorld world = new CoreWorld();
        world.moveHero(x, y);
        assertEquals(expectedX, world.heroForTest().getLocationX());
        assertEquals(expectedY, world.heroForTest().getLocationY());
    }

    @ParameterizedTest
    @CsvSource({
            "-0.1, 100",
            "-1, 384",
            "512.1, 100",
            "513, 384",
            "100, -0.1",
            "100, -1",
            "100, 768.1",
            "100, 769",
            "512.9, 10",
            "-0.9, 0",
            "0, 768.9",
            "600, 700",
            "10, 800"
    })
    void outOfRangePointsAreIgnoredWithoutClamping(double x, double y) {
        CoreWorld world = movedTo(30.2, 40.8);
        world.moveHero(x, y);
        assertEquals(30, world.heroForTest().getLocationX());
        assertEquals(40, world.heroForTest().getLocationY());
    }

    @ParameterizedTest
    @CsvSource({
            "NaN, 10",
            "10, NaN",
            "NaN, NaN",
            "Infinity, 10",
            "-Infinity, 10",
            "10, Infinity",
            "10, -Infinity",
            "Infinity, Infinity",
            "-Infinity, -Infinity",
            "NaN, Infinity"
    })
    void nonFinitePointsAreIgnored(double x, double y) {
        CoreWorld world = movedTo(30.2, 40.8);
        world.moveHero(x, y);
        assertEquals(30, world.heroForTest().getLocationX());
        assertEquals(40, world.heroForTest().getLocationY());
    }

    @Test
    void rejectedPointerLeavesTheSpawnUntouched() {
        CoreWorld world = new CoreWorld();
        world.moveHero(Double.NaN, Double.POSITIVE_INFINITY);
        world.moveHero(-1, 768);
        assertEquals(256, world.heroForTest().getLocationX());
        assertEquals(685, world.heroForTest().getLocationY());
    }

    @Test
    void oneCallAdvancesEachExistingEntityOnlyOnce() {
        CoreWorld world = movedTo(40.2, 50.8);
        world.addMobEnemy(100, 100, 4, 2);
        world.addHeroBullet(200, 200, -3, -5);
        world.addEnemyBullet(150, 160, 2, 6);

        world.step();

        assertEquals(40, world.heroForTest().getLocationX());
        assertEquals(50, world.heroForTest().getLocationY());
        MobEnemy mob = world.mobEnemiesForTest().get(0);
        assertEquals(104, mob.getLocationX());
        assertEquals(102, mob.getLocationY());
        Bullet heroBullet = world.heroBulletsForTest().get(0);
        assertEquals(197, heroBullet.getLocationX());
        assertEquals(195, heroBullet.getLocationY());
        Bullet enemyBullet = world.enemyBulletsForTest().get(0);
        assertEquals(152, enemyBullet.getLocationX());
        assertEquals(166, enemyBullet.getLocationY());

        world.step();
        assertEquals(108, mob.getLocationX());
        assertEquals(104, mob.getLocationY());
        assertEquals(194, heroBullet.getLocationX());
        assertEquals(190, heroBullet.getLocationY());
        assertEquals(154, enemyBullet.getLocationX());
        assertEquals(172, enemyBullet.getLocationY());
    }

    @Test
    void heroBulletsAndEnemyBulletsMoveIndependently() {
        CoreWorld world = new CoreWorld();
        world.addHeroBullet(200, 1, 0, -1);
        world.addEnemyBullet(200, 100, 0, 5);

        world.step();

        assertTrue(world.heroBulletsForTest().isEmpty());
        assertEquals(1, world.enemyBulletsForTest().size());
        Bullet enemyBullet = world.enemyBulletsForTest().get(0);
        assertEquals(200, enemyBullet.getLocationX());
        assertEquals(105, enemyBullet.getLocationY());
        assertEquals(EntityKind.ENEMY_BULLET, enemyBullet.getKind());
        assertFalse(enemyBullet.notValid());
    }

    @Test
    void pauseBlocksInputAndMovementUntilTheNextStepAfterResume() {
        CoreWorld world = movedTo(40.9, 70.1);
        world.addMobEnemy(200, 766, 0, 1);
        world.addHeroBullet(200, 1, 0, -1);
        world.addEnemyBullet(8, 100, -1, 0);
        assertFalse(world.isPaused());

        world.setPaused(true);
        world.moveHero(10, 20);
        world.step();

        assertTrue(world.isPaused());
        assertEquals(40, world.heroForTest().getLocationX());
        assertEquals(70, world.heroForTest().getLocationY());
        assertEquals(766, world.mobEnemiesForTest().get(0).getLocationY());
        assertFalse(world.mobEnemiesForTest().get(0).notValid());
        assertEquals(1, world.heroBulletsForTest().get(0).getLocationY());
        assertFalse(world.heroBulletsForTest().get(0).notValid());
        assertEquals(8, world.enemyBulletsForTest().get(0).getLocationX());

        world.setPaused(false);
        world.moveHero(15.2, 16.8);
        world.step();

        assertFalse(world.isPaused());
        assertEquals(15, world.heroForTest().getLocationX());
        assertEquals(16, world.heroForTest().getLocationY());
        assertEquals(767, world.mobEnemiesForTest().get(0).getLocationY());
        assertFalse(world.mobEnemiesForTest().get(0).notValid());
        assertTrue(world.heroBulletsForTest().isEmpty());
        assertEquals(7, world.enemyBulletsForTest().get(0).getLocationX());
        assertFalse(world.enemyBulletsForTest().get(0).notValid());
    }

    @Test
    void mobAndBulletsStayInsideUntilTheLegacyBoundaryThenLeaveTheLists() {
        CoreWorld world = new CoreWorld();
        world.addMobEnemy(200, 766, 0, 1);
        world.addHeroBullet(2, 100, -1, 0);
        world.addEnemyBullet(510, 100, 1, 0);
        world.addHeroBullet(200, 2, 0, -1);
        world.addEnemyBullet(200, 766, 0, 1);
        world.addEnemyBullet(200, 769, 0, -1);

        world.step();

        assertPosition(world.mobEnemiesForTest().get(0), 200, 767);
        assertPosition(bulletNear(world.heroBulletsForTest(), 100), 1, 100);
        assertPosition(bulletNear(world.heroBulletsForTest(), 2), 200, 1);
        assertPosition(bulletNear(world.enemyBulletsForTest(), 100), 511, 100);
        assertPosition(bulletNear(world.enemyBulletsForTest(), 766), 200, 767);
        assertPosition(bulletNear(world.enemyBulletsForTest(), 769), 200, 768);

        world.step();

        assertTrue(world.mobEnemiesForTest().isEmpty());
        assertTrue(world.heroBulletsForTest().isEmpty());
        assertEquals(1, world.enemyBulletsForTest().size());
        assertPosition(world.enemyBulletsForTest().get(0), 200, 767);
        assertFalse(world.enemyBulletsForTest().get(0).notValid());
    }

    @Test
    void cleanupDropsOnlyTheEntitiesThatExpiredInThisStep() {
        CoreWorld world = new CoreWorld();
        world.addMobEnemy(10, 100, 3, 0);
        world.addMobEnemy(20, 767, 0, 1);
        world.addHeroBullet(30, 400, 0, -2);
        world.addHeroBullet(200, 1, 0, -1);

        world.step();

        assertEquals(1, world.mobEnemiesForTest().size());
        assertPosition(world.mobEnemiesForTest().get(0), 13, 100);
        assertEquals(1, world.heroBulletsForTest().size());
        assertPosition(world.heroBulletsForTest().get(0), 30, 398);
        assertFalse(world.heroBulletsForTest().get(0).notValid());
    }

    @Test
    void steppingOneWorldDoesNotMoveAnotherWorld() {
        CoreWorld first = new CoreWorld();
        CoreWorld second = new CoreWorld();
        first.addMobEnemy(100, 100, 5, 1);
        second.addMobEnemy(100, 100, 5, 1);
        first.addHeroBullet(80, 90, 1, -1);
        second.addEnemyBullet(80, 90, 1, -1);
        first.moveHero(11.4, 22.6);

        first.step();

        assertEquals(11, first.heroForTest().getLocationX());
        assertEquals(22, first.heroForTest().getLocationY());
        assertPosition(first.mobEnemiesForTest().get(0), 105, 101);
        assertPosition(first.heroBulletsForTest().get(0), 81, 89);
        assertEquals(256, second.heroForTest().getLocationX());
        assertEquals(685, second.heroForTest().getLocationY());
        assertPosition(second.mobEnemiesForTest().get(0), 100, 100);
        assertPosition(second.enemyBulletsForTest().get(0), 80, 90);
        assertTrue(second.heroBulletsForTest().isEmpty());
    }

    @Test
    void heroAtTheFieldEdgeSurvivesAStep() {
        CoreWorld world = new CoreWorld();
        world.moveHero(0, 768);
        world.step();
        assertEquals(0, world.heroForTest().getLocationX());
        assertEquals(768, world.heroForTest().getLocationY());
        assertFalse(world.heroForTest().notValid());
    }

    @Test
    void worldDoesNotOwnATimerThreadOrScheduler() {
        for (Field field : CoreWorld.class.getDeclaredFields()) {
            Class<?> type = field.getType();
            assertFalse(Executor.class.isAssignableFrom(type), field.getName());
            assertFalse(Thread.class.isAssignableFrom(type), field.getName());
            String typeName = type.getName();
            assertFalse(typeName.contains("Timer") || typeName.contains("Handler") || typeName.contains("Scheduled"),
                    field.getName());
        }
    }

    private static CoreWorld movedTo(double x, double y) {
        CoreWorld world = new CoreWorld();
        world.moveHero(x, y);
        return world;
    }

    private static Bullet bulletNear(List<Bullet> bullets, int originalY) {
        for (Bullet bullet : bullets) {
            int y = bullet.getLocationY();
            if (y == originalY || y == originalY - 1 || y == originalY + 1) {
                return bullet;
            }
        }
        throw new AssertionError("missing bullet near y=" + originalY);
    }

    private static void assertPosition(FlyingObject entity, int x, int y) {
        assertEquals(x, entity.getLocationX());
        assertEquals(y, entity.getLocationY());
        assertFalse(entity.notValid());
    }
}
