package edu.hitsz.aircraftwar.core.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 终局是只读边界；输入可忽略，配置或实体写入明确拒绝。 */
class TerminalWorldTest {
    @Test
    void hitPointsAreOnlyAnInitialConfiguration() {
        CoreWorld world = new CoreWorld();
        world.setPaused(true);
        world.step();
        world.setHeroHitPoints(100);
        world.setPaused(false);
        world.addEnemyBullet(256, 685, 0, 0, 20);
        WorldView hit = world.step();
        assertEquals(1, hit.getEvents().size());
        assertEquals(WorldEventType.BULLET_HIT, hit.getEvents().get(0).getType());
        assertThrows(IllegalStateException.class, () -> world.setHeroHitPoints(100));
        world.setPaused(true);
        assertThrows(IllegalStateException.class, () -> world.setHeroHitPoints(100));
        assertEquals(80, world.view().getHero().getHp());
    }

    @Test
    void movementAndPauseCannotChangeTheTerminalState() {
        CoreWorld world = ended();
        EntityView dead = world.view().getHero();
        world.moveHero(10, 20);
        world.setPaused(true);
        assertEquals(dead, world.step().getHero());
        assertFalse(world.isPaused());
        assertTrue(world.isGameOver());
    }

    @Test
    void entityAndConfigurationWritesAreRejectedAfterGameOver() {
        CoreWorld world = ended();
        WorldView before = world.view();
        assertThrows(IllegalStateException.class, () -> world.addMobEnemy(10, 10, 0, 0));
        assertThrows(IllegalStateException.class, () -> world.addMobEnemy(10, 10, 0, 0, 30));
        assertThrows(IllegalStateException.class, () -> world.addMobEnemyFromFactory(10, 10, 30));
        assertThrows(IllegalStateException.class, () -> world.addHeroBullet(10, 10, 0, 0));
        assertThrows(IllegalStateException.class, () -> world.addEnemyBullet(10, 10, 0, 0, 1));
        assertThrows(IllegalStateException.class, () -> world.setHeroHitPoints(1000));
        assertThrows(IllegalStateException.class, () -> world.setHeroShootCycle(1));
        assertEquals(before.getHero(), world.view().getHero());
        assertEquals(before.getEnemies(), world.view().getEnemies());
        assertEquals(before.getHeroBullets(), world.view().getHeroBullets());
        assertEquals(before.getEnemyBullets(), world.view().getEnemyBullets());
    }

    private static CoreWorld ended() {
        CoreWorld world = new CoreWorld();
        world.addEnemyBullet(256, 685, 0, 0, 1000);
        assertTrue(world.step().isGameOver());
        return world;
    }
}
