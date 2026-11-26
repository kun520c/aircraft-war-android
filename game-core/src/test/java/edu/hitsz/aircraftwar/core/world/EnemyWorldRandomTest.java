package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnemyWorldRandomTest {
    @Test
    void placedEnemiesUseFactoryMotionInsideTheOwningWorld() {
        CoreWorld world = new CoreWorld(5L);
        world.placeEliteEnemy(40, 50, 25);
        world.setPaused(true);
        WorldView paused = world.step();
        assertEquals(1, paused.getEnemies().size());
        assertEquals(EntityKind.ELITE_ENEMY, paused.getEnemies().get(0).getKind());
        assertEquals(40, paused.getEnemies().get(0).getLocationX());
        assertEquals(50, paused.getEnemies().get(0).getLocationY());
        assertTrue(paused.getEnemies().stream().noneMatch(e -> e.getKind() == EntityKind.MOB_ENEMY));

        world.setPaused(false);
        WorldView moved = world.step();
        assertEquals(40, moved.getEnemies().get(0).getLocationX());
        assertEquals(60, moved.getEnemies().get(0).getLocationY());
        assertEquals(25, moved.getEnemies().get(0).getHp());
    }

    @Test
    void rejectedPlacementDoesNotConsumeTheWorldRandom() {
        CoreWorld dirty = new CoreWorld(5L);
        assertThrows(IllegalArgumentException.class, () -> dirty.placeElitePlusEnemy(1, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> dirty.placeBossEnemy(1, 2, -3));
        dirty.placeElitePlusEnemy(40, 50, 30);
        CoreWorld clean = new CoreWorld(5L);
        clean.placeElitePlusEnemy(40, 50, 30);

        assertEquals(trace(dirty, 12), trace(clean, 12));
        assertTrue(dirty.view().getEnemies().stream().noneMatch(e -> e.getKind() == EntityKind.MOB_ENEMY));
    }

    @Test
    void sameSeedWorldsReplayAndDoNotDisturbEachOther() {
        assertEquals(traceMixed(123456789L), traceMixed(123456789L));

        CoreWorld left = mixed(123456789L);
        CoreWorld right = mixed(123456789L);
        CoreWorld control = mixed(123456789L);
        for (int i = 0; i < 20; i++) {
            left.step();
            right.step();
            control.step();
        }
        assertEquals(signature(right.view()), signature(control.view()));
        // 多消耗本局随机数，但保持单局最多一个活跃 Boss 的不变量。
        left.placeElitePlusEnemy(30, 90, 180);
        for (int i = 0; i < 25; i++) {
            left.step();
            right.step();
            control.step();
        }
        assertEquals(signature(right.view()), signature(control.view()));
        assertEquals(180, right.view().getEnemies().get(2).getHp());
        assertTrue(left.view().getEnemies().size() > right.view().getEnemies().size());
    }

    @Test
    void oneWorldCanDamageItsBossWithoutChangingAnotherWorld() {
        CoreWorld damaged = new CoreWorld(8L);
        CoreWorld intact = new CoreWorld(8L);
        damaged.placeBossEnemy(256, 100, 180);
        intact.placeBossEnemy(256, 100, 180);
        damaged.addHeroBullet(256, 100, 0, 0, 10);

        WorldView hit = damaged.step();
        WorldView other = intact.step();
        assertEquals(EntityKind.BOSS_ENEMY, hit.getEnemies().get(0).getKind());
        assertEquals(170, hit.getEnemies().get(0).getHp());
        assertEquals(180, other.getEnemies().get(0).getHp());
        assertEquals(hit.getEnemies().get(0).getLocationX(), other.getEnemies().get(0).getLocationX());
        assertEquals(100, hit.getEnemies().get(0).getLocationY());
        assertFalse(hit.isGameOver());
    }

    @Test
    void gameOverStopsBossMovementOnTheNextStep() {
        CoreWorld world = new CoreWorld(1L);
        world.placeBossEnemy(100, 100, 180);
        world.addEnemyBullet(256, 685, 0, 0, 5000);
        WorldView death = world.step();
        assertTrue(death.isGameOver());
        int x = death.getEnemies().get(0).getLocationX();
        int y = death.getEnemies().get(0).getLocationY();
        WorldView stopped = world.step();
        assertEquals(x, stopped.getEnemies().get(0).getLocationX());
        assertEquals(y, stopped.getEnemies().get(0).getLocationY());
        assertTrue(stopped.isGameOver());
    }

    private static CoreWorld mixed(long seed) {
        CoreWorld world = new CoreWorld(seed);
        world.placeElitePlusEnemy(120, 30, 33);
        world.placeSuperEliteEnemy(80, 40, 50);
        world.placeBossEnemy(256, 100, 180);
        return world;
    }

    private static List<String> traceMixed(long seed) {
        return trace(mixed(seed), 50);
    }

    private static List<String> trace(CoreWorld world, int steps) {
        List<String> frames = new ArrayList<>();
        frames.add(signature(world.view()));
        for (int i = 0; i < steps; i++) {
            frames.add(signature(world.step()));
        }
        return frames;
    }

    private static String signature(WorldView view) {
        StringBuilder builder = new StringBuilder();
        for (EntityView enemy : view.getEnemies()) {
            builder.append(enemy.getKind()).append('@')
                    .append(enemy.getLocationX()).append(',')
                    .append(enemy.getLocationY()).append(',')
                    .append(enemy.getHp()).append('|');
        }
        return builder.toString();
    }
}
