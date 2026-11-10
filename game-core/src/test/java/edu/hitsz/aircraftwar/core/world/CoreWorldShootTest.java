package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreWorldShootTest {
    @Test
    void unconfiguredWorldDoesNotCreateBullets() {
        CoreWorld world = new CoreWorld();
        world.addHeroBullet(30, 40, 0, -1, 7);

        for (int i = 0; i < 4; i++) {
            world.step();
        }

        WorldView view = world.view();
        assertEquals(1, view.getHeroBullets().size());
        assertEquals(7, view.getHeroBullets().get(0).getPower());
        assertEquals(30, view.getHeroBullets().get(0).getLocationX());
        assertEquals(36, view.getHeroBullets().get(0).getLocationY());
        assertEquals(256, view.getHero().getLocationX());
        assertEquals(685, view.getHero().getLocationY());
    }

    @Test
    void cycleOfTwoShootsOnEvenStepsAndMovesTheNewBullet() {
        CoreWorld world = new CoreWorld();
        world.setHeroShootCycle(2);

        WorldView first = world.step();
        assertTrue(first.getHeroBullets().isEmpty());
        assertEquals(256, first.getHero().getLocationX());
        assertEquals(685, first.getHero().getLocationY());

        WorldView second = world.step();
        assertEquals(1, second.getHeroBullets().size());
        assertShot(second.getHeroBullets().get(0), 678);

        WorldView third = world.step();
        assertEquals(1, third.getHeroBullets().size());
        assertShot(third.getHeroBullets().get(0), 673);

        WorldView fourth = world.step();
        assertEquals(2, fourth.getHeroBullets().size());
        assertShot(fourth.getHeroBullets().get(0), 668);
        assertShot(fourth.getHeroBullets().get(1), 678);
    }

    @Test
    void configuringAfterIdleStepsStartsTheCounterAtZero() {
        CoreWorld world = new CoreWorld();
        world.step();
        world.step();
        world.setHeroShootCycle(2);

        assertTrue(world.step().getHeroBullets().isEmpty());
        assertShot(world.step().getHeroBullets().get(0), 678);
    }

    @Test
    void pauseStopsTheCounterUntilTheWorldResumes() {
        CoreWorld world = new CoreWorld();
        world.setHeroShootCycle(3);
        assertTrue(world.step().getHeroBullets().isEmpty());

        world.setPaused(true);
        assertTrue(world.step().getHeroBullets().isEmpty());
        assertTrue(world.step().getHeroBullets().isEmpty());
        assertEquals(685, world.view().getHero().getLocationY());

        world.setPaused(false);
        assertTrue(world.step().getHeroBullets().isEmpty());
        assertShot(world.step().getHeroBullets().get(0), 678);
    }

    @Test
    void gameOverStopsShooting() {
        CoreWorld world = new CoreWorld();
        world.setHeroHitPoints(10);
        world.moveHero(256, 400);
        world.setHeroShootCycle(3);
        assertTrue(world.step().getHeroBullets().isEmpty());
        world.addEnemyBullet(256, 371, 0, 1, 10);

        WorldView death = world.step();
        assertTrue(death.getHeroBullets().isEmpty());
        assertEquals(0, death.getHero().getHp());
        assertFalse(death.getHero().isValid());
        assertTrue(world.isGameOver());

        WorldView stopped = world.step();
        assertTrue(stopped.getHeroBullets().isEmpty());
        assertEquals(0, stopped.getHero().getHp());
        assertEquals(256, stopped.getHero().getLocationX());
        assertEquals(400, stopped.getHero().getLocationY());

        CoreWorld alive = new CoreWorld();
        alive.setHeroShootCycle(3);
        alive.step();
        alive.step();
        assertShot(alive.step().getHeroBullets().get(0), 678);
    }

    @Test
    void changingTheCycleKeepsTheAccumulatedCount() {
        CoreWorld shortened = new CoreWorld();
        shortened.setHeroShootCycle(5);
        shortened.step();
        shortened.step();
        shortened.setHeroShootCycle(4);
        assertTrue(shortened.step().getHeroBullets().isEmpty());
        assertShot(shortened.step().getHeroBullets().get(0), 678);

        CoreWorld lengthened = new CoreWorld();
        lengthened.setHeroShootCycle(2);
        lengthened.step();
        lengthened.setHeroShootCycle(4);
        assertTrue(lengthened.step().getHeroBullets().isEmpty());
        assertTrue(lengthened.step().getHeroBullets().isEmpty());
        assertShot(lengthened.step().getHeroBullets().get(0), 678);
    }

    @Test
    void rejectedCycleLeavesBothPeriodAndCount() {
        CoreWorld world = new CoreWorld();
        world.setHeroShootCycle(4);
        world.step();
        world.step();
        world.step();

        assertThrows(IllegalArgumentException.class, () -> world.setHeroShootCycle(0));
        assertThrows(IllegalArgumentException.class, () -> world.setHeroShootCycle(-2));
        assertShot(world.step().getHeroBullets().get(0), 678);
    }

    @Test
    void newBulletJoinsTheSameStepCollision() {
        CoreWorld withoutShot = new CoreWorld();
        withoutShot.setHeroHitPoints(500);
        withoutShot.moveHero(200, 300);
        withoutShot.addMobEnemy(200, 280, 0, 0, 30);
        WorldView bodyOnly = withoutShot.step();
        assertEquals(0, bodyOnly.getHero().getHp());
        assertTrue(withoutShot.isGameOver());
        assertTrue(bodyOnly.getMobEnemies().isEmpty());
        assertTrue(bodyOnly.getHeroBullets().isEmpty());

        CoreWorld world = new CoreWorld();
        world.setHeroHitPoints(500);
        world.moveHero(200, 300);
        world.addMobEnemy(200, 280, 0, 0, 30);
        world.setHeroShootCycle(1);
        WorldView shot = world.step();

        assertEquals(500, shot.getHero().getHp());
        assertEquals(500, shot.getHero().getMaxHp());
        assertTrue(shot.getHero().isValid());
        assertFalse(world.isGameOver());
        assertEquals(200, shot.getHero().getLocationX());
        assertEquals(300, shot.getHero().getLocationY());
        assertTrue(shot.getMobEnemies().isEmpty());
        assertTrue(shot.getHeroBullets().isEmpty());
    }

    @Test
    void twoWorldsKeepSeparateCountersAndBullets() {
        CoreWorld first = new CoreWorld();
        CoreWorld second = new CoreWorld();
        first.setHeroShootCycle(2);
        second.setHeroShootCycle(3);

        first.step();
        second.step();
        assertShot(first.step().getHeroBullets().get(0), 678);
        assertTrue(second.view().getHeroBullets().isEmpty());

        second.step();
        assertTrue(second.view().getHeroBullets().isEmpty());
        assertEquals(678, first.view().getHeroBullets().get(0).getLocationY());

        assertShot(second.step().getHeroBullets().get(0), 678);
        assertEquals(1, first.view().getHeroBullets().size());
        assertEquals(678, first.view().getHeroBullets().get(0).getLocationY());
        assertEquals(30, first.view().getHeroBullets().get(0).getPower());
    }

    private static void assertShot(EntityView bullet, int y) {
        assertEquals(EntityKind.HERO_BULLET, bullet.getKind());
        assertEquals(256, bullet.getLocationX());
        assertEquals(y, bullet.getLocationY());
        assertEquals(30, bullet.getPower());
        assertTrue(bullet.isValid());
    }
}
