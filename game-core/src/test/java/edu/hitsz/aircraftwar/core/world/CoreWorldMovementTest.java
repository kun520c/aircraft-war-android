package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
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
        assertEquals(expectedX, world.view().getHero().getLocationX());
        assertEquals(expectedY, world.view().getHero().getLocationY());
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
        assertEquals(30, world.view().getHero().getLocationX());
        assertEquals(40, world.view().getHero().getLocationY());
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
        assertEquals(30, world.view().getHero().getLocationX());
        assertEquals(40, world.view().getHero().getLocationY());
    }

    @Test
    void rejectedPointerLeavesTheSpawnUntouched() {
        CoreWorld world = new CoreWorld();
        world.moveHero(Double.NaN, Double.POSITIVE_INFINITY);
        world.moveHero(-1, 768);
        assertEquals(256, world.view().getHero().getLocationX());
        assertEquals(685, world.view().getHero().getLocationY());
    }

    @Test
    void oneCallAdvancesEachExistingEntityOnlyOnce() {
        CoreWorld world = movedTo(40.2, 50.8);
        world.addMobEnemy(100, 100, 4, 2);
        world.addHeroBullet(200, 200, -3, -5);
        world.addEnemyBullet(150, 160, 2, 6);

        WorldView once = world.step();

        assertEquals(40, once.getHero().getLocationX());
        assertEquals(50, once.getHero().getLocationY());
        assertPosition(once.getMobEnemies().get(0), 104, 102);
        assertPosition(once.getHeroBullets().get(0), 197, 195);
        assertPosition(once.getEnemyBullets().get(0), 152, 166);

        WorldView twice = world.step();
        assertPosition(once.getMobEnemies().get(0), 104, 102);
        assertPosition(twice.getMobEnemies().get(0), 108, 104);
        assertPosition(twice.getHeroBullets().get(0), 194, 190);
        assertPosition(twice.getEnemyBullets().get(0), 154, 172);
    }

    @Test
    void heroBulletsAndEnemyBulletsMoveIndependently() {
        CoreWorld world = new CoreWorld();
        world.addHeroBullet(200, 1, 0, -1);
        world.addEnemyBullet(200, 100, 0, 5);

        WorldView after = world.step();

        assertTrue(after.getHeroBullets().isEmpty());
        assertEquals(1, after.getEnemyBullets().size());
        EntityView enemyBullet = after.getEnemyBullets().get(0);
        assertEquals(200, enemyBullet.getLocationX());
        assertEquals(105, enemyBullet.getLocationY());
        assertEquals(EntityKind.ENEMY_BULLET, enemyBullet.getKind());
        assertTrue(enemyBullet.isValid());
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
        WorldView paused = world.step();

        assertTrue(world.isPaused());
        assertEquals(40, paused.getHero().getLocationX());
        assertEquals(70, paused.getHero().getLocationY());
        assertPosition(paused.getMobEnemies().get(0), 200, 766);
        assertPosition(paused.getHeroBullets().get(0), 200, 1);
        assertEquals(8, paused.getEnemyBullets().get(0).getLocationX());

        world.setPaused(false);
        world.moveHero(15.2, 16.8);
        WorldView resumed = world.step();

        assertFalse(world.isPaused());
        assertEquals(15, resumed.getHero().getLocationX());
        assertEquals(16, resumed.getHero().getLocationY());
        assertPosition(resumed.getMobEnemies().get(0), 200, 767);
        assertTrue(resumed.getHeroBullets().isEmpty());
        assertEquals(7, resumed.getEnemyBullets().get(0).getLocationX());
        assertTrue(resumed.getEnemyBullets().get(0).isValid());
        assertPosition(paused.getMobEnemies().get(0), 200, 766);
        assertPosition(paused.getHeroBullets().get(0), 200, 1);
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

        WorldView inside = world.step();

        assertPosition(inside.getMobEnemies().get(0), 200, 767);
        assertPosition(bulletNear(inside.getHeroBullets(), 100), 1, 100);
        assertPosition(bulletNear(inside.getHeroBullets(), 2), 200, 1);
        assertPosition(bulletNear(inside.getEnemyBullets(), 100), 511, 100);
        assertPosition(bulletNear(inside.getEnemyBullets(), 766), 200, 767);
        assertPosition(bulletNear(inside.getEnemyBullets(), 769), 200, 768);

        WorldView outside = world.step();

        assertTrue(outside.getMobEnemies().isEmpty());
        assertTrue(outside.getHeroBullets().isEmpty());
        assertEquals(1, outside.getEnemyBullets().size());
        assertPosition(outside.getEnemyBullets().get(0), 200, 767);
        assertEquals(1, inside.getMobEnemies().size());
        assertEquals(2, inside.getHeroBullets().size());
        assertEquals(3, inside.getEnemyBullets().size());
    }

    @Test
    void cleanupDropsOnlyTheEntitiesThatExpiredInThisStep() {
        CoreWorld world = new CoreWorld();
        world.addMobEnemy(10, 100, 3, 0);
        world.addMobEnemy(20, 767, 0, 1);
        world.addHeroBullet(30, 400, 0, -2);
        world.addHeroBullet(200, 1, 0, -1);

        WorldView after = world.step();

        assertEquals(1, after.getMobEnemies().size());
        assertPosition(after.getMobEnemies().get(0), 13, 100);
        assertEquals(1, after.getHeroBullets().size());
        assertPosition(after.getHeroBullets().get(0), 30, 398);
    }

    @Test
    void steppingOneWorldDoesNotMoveAnotherWorld() {
        CoreWorld first = new CoreWorld();
        CoreWorld second = new CoreWorld();
        first.addMobEnemy(100, 100, 5, 1);
        second.addMobEnemy(100, 100, 5, 1);
        // (81, 89) 会和本步落到 (105, 101) 的敌机重叠。改远初始中心，速度仍是 (1, -1)。
        first.addHeroBullet(400, 200, 1, -1);
        second.addEnemyBullet(80, 90, 1, -1);
        first.moveHero(11.4, 22.6);

        WorldView moved = first.step();
        WorldView other = second.view();

        assertEquals(11, moved.getHero().getLocationX());
        assertEquals(22, moved.getHero().getLocationY());
        assertPosition(moved.getMobEnemies().get(0), 105, 101);
        assertPosition(moved.getHeroBullets().get(0), 401, 199);
        assertEquals(256, other.getHero().getLocationX());
        assertEquals(685, other.getHero().getLocationY());
        assertPosition(other.getMobEnemies().get(0), 100, 100);
        assertPosition(other.getEnemyBullets().get(0), 80, 90);
        assertTrue(other.getHeroBullets().isEmpty());
    }

    @Test
    void heroAtTheFieldEdgeSurvivesAStep() {
        CoreWorld world = new CoreWorld();
        world.moveHero(0, 768);
        WorldView after = world.step();
        assertEquals(0, after.getHero().getLocationX());
        assertEquals(768, after.getHero().getLocationY());
        assertTrue(after.getHero().isValid());
        assertEquals(EntityKind.HERO_AIRCRAFT, after.getHero().getKind());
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

    private static EntityView bulletNear(List<EntityView> bullets, int originalY) {
        for (EntityView bullet : bullets) {
            int y = bullet.getLocationY();
            if (y == originalY || y == originalY - 1 || y == originalY + 1) {
                return bullet;
            }
        }
        throw new AssertionError("missing bullet near y=" + originalY);
    }

    private static void assertPosition(EntityView entity, int x, int y) {
        assertEquals(x, entity.getLocationX());
        assertEquals(y, entity.getLocationY());
        assertTrue(entity.isValid());
    }
}
