package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorldLifecycleBoundaryTest {
    @Test
    void duplicateBossPlacementIsRejectedBeforeConsumingRandomness() {
        CoreWorld world = new CoreWorld(3L);
        CoreWorld control = new CoreWorld(3L);
        world.placeBossEnemy(256, 100, 180);
        control.placeBossEnemy(256, 100, 180);
        assertThrows(IllegalStateException.class, () -> world.placeBossEnemy(400, 100, 180));
        world.placeElitePlusEnemy(80, 100, 30);
        control.placeElitePlusEnemy(80, 100, 30);
        for (int i = 0; i < 50; i++) {
            assertEquals(control.step().getEnemies(), world.step().getEnemies());
            assertEquals(1, world.view().getEnemies().stream()
                    .filter(e -> e.getKind() == edu.hitsz.aircraftwar.core.entity.EntityKind.BOSS_ENEMY).count());
        }
    }

    @Test
    void initialHitPointsCannotHealAnAlreadyRunningOrPausedGame() {
        CoreWorld world = new CoreWorld(1L);
        world.addEnemyBullet(256, 685, 0, 0, 100);
        world.step();
        assertThrows(IllegalStateException.class, () -> world.setHeroHitPoints(1000));
        world.setPaused(true);
        assertThrows(IllegalStateException.class, () -> world.setHeroHitPoints(1000));
        assertEquals(900, world.view().getHero().getHp());
    }

    @Test
    void newMigrationEntryPointsAlsoRespectGameOver() {
        CoreWorld world = new CoreWorld(1L);
        world.addEnemyBullet(256, 685, 0, 0, 1000);
        world.step();
        assertThrows(IllegalStateException.class, () -> world.placeEliteEnemy(20, 20, 30));
        assertThrows(IllegalStateException.class, () -> world.placeElitePlusEnemy(20, 20, 30));
        assertThrows(IllegalStateException.class, () -> world.placeSuperEliteEnemy(20, 20, 30));
        assertThrows(IllegalStateException.class, () -> world.placeBossEnemy(20, 20, 180));
        assertThrows(IllegalStateException.class, () -> world.placeProp(PropSimpleFactory.Type.BLOOD, 20, 20));
        assertThrows(IllegalStateException.class, () -> world.setEnemyShootCycle(1));
        assertThrows(IllegalStateException.class, () -> world.setEnemySpawnCycle(1));
        assertThrows(IllegalStateException.class, () -> world.setBossRules(true, 10, 180));
        assertThrows(IllegalStateException.class, () -> world.setBossHpMultiplier(2));
        assertThrows(IllegalStateException.class, () -> world.setEnemySpawnMultipliers(2, 2));
        assertThrows(IllegalStateException.class, () -> world.setPropDropProbability(1));
        assertThrows(IllegalStateException.class, () -> world.setTimeSource(() -> 0));
        assertTrue(world.step().getEvents().isEmpty());
        assertTrue(world.view().getEnemies().isEmpty());
        assertTrue(world.view().getProps().isEmpty());
    }
}
