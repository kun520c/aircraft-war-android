package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnemySpawnAndShootTest {
    @Test
    void fixedSeedMobSequenceMatchesTheLegacyDrawOrder() {
        long seed = 42L;
        CoreWorld world = mobWorld(seed, 1, 2, 1.0, 1.0);
        List<List<int[]>> expected = simulateMobs(seed, 1, 2, 6, 10, 30);
        for (int i = 0; i < 6; i++) {
            WorldView view = world.step();
            assertEquals(expectedPositions(expected, i), positions(view.getEnemies()));
            assertTrue(view.getEnemies().stream().allMatch(e -> e.getKind() == EntityKind.MOB_ENEMY));
            assertTrue(view.getEnemyBullets().isEmpty());
        }
    }

    @Test
    void sameSeedWorldsMatchAndDoNotConsumeEachOthersRandom() {
        long seed = 99L;
        CoreWorld first = mobWorld(seed, 1, 3, 1.0, 1.0);
        CoreWorld second = mobWorld(seed, 1, 3, 1.0, 1.0);
        List<String> firstTrace = new ArrayList<>();
        List<String> secondTrace = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            firstTrace.add(signature(first.step()));
            secondTrace.add(signature(second.step()));
        }
        assertEquals(firstTrace, secondTrace);

        CoreWorld busy = mobWorld(seed, 1, 3, 1.0, 1.0);
        busy.step();
        busy.step();
        busy.step();
        CoreWorld quiet = mobWorld(seed, 1, 3, 1.0, 1.0);
        CoreWorld reference = mobWorld(seed, 1, 3, 1.0, 1.0);
        assertEquals(signature(reference.step()), signature(quiet.step()));
        assertEquals(1, quiet.view().getEnemies().size());
    }

    @Test
    void spawnOrderIsTypeThenXThenYThenDirection() {
        CoreWorld elite = new CoreWorld(7L);
        elite.setEnemySpawnCycle(1);
        elite.setEnemyShootCycle(1);
        elite.setEnemySpawnProfile(new EnemySpawnProfile(4, 30, 25, 40, 50, 0, 0, 1));
        WorldView eliteView = elite.step();
        Random eliteRandom = new Random(7L);
        eliteRandom.nextDouble();
        int eliteX = (int) (eliteRandom.nextDouble() * (LogicField.WIDTH - EntityKind.ELITE_ENEMY.width()));
        int eliteY = (int) (eliteRandom.nextDouble() * LogicField.HEIGHT * 0.05);
        EntityView spawnedElite = eliteView.getEnemies().get(0);
        assertEquals(EntityKind.ELITE_ENEMY, spawnedElite.getKind());
        assertEquals(25, spawnedElite.getHp());
        assertEquals(eliteX, spawnedElite.getLocationX());
        assertEquals(eliteY + 10, spawnedElite.getLocationY());
        assertEquals(1, eliteView.getEnemyBullets().size());
        assertEquals(eliteX, eliteView.getEnemyBullets().get(0).getLocationX());
        assertEquals(eliteY + 17, eliteView.getEnemyBullets().get(0).getLocationY());
        assertEquals(10, eliteView.getEnemyBullets().get(0).getPower());
        assertTrue(eliteView.getEnemies().stream().noneMatch(e -> e.getKind() == EntityKind.MOB_ENEMY));

        CoreWorld ace = new CoreWorld(7L);
        ace.setEnemySpawnCycle(1);
        ace.setEnemyShootCycle(1);
        ace.setEnemySpawnProfile(new EnemySpawnProfile(2, 30, 30, 30, 45, 1, 1, 1));
        WorldView aceView = ace.step();
        Random aceRandom = new Random(7L);
        aceRandom.nextDouble();
        int aceX = (int) (aceRandom.nextDouble() * (LogicField.WIDTH - EntityKind.SUPER_ELITE_ENEMY.width()));
        int aceY = (int) (aceRandom.nextDouble() * LogicField.HEIGHT * 0.05);
        int direction = aceRandom.nextDouble() > 0.5 ? 1 : -1;
        int movedX = aceX + direction;
        if (movedX <= 0) {
            movedX = 1;
        } else if (movedX >= LogicField.WIDTH) {
            movedX = LogicField.WIDTH - 1;
        }
        assertEquals(EntityKind.SUPER_ELITE_ENEMY, aceView.getEnemies().get(0).getKind());
        assertEquals(45, aceView.getEnemies().get(0).getHp());
        assertEquals(movedX, aceView.getEnemies().get(0).getLocationX());
        assertEquals(aceY + 8, aceView.getEnemies().get(0).getLocationY());
        assertEquals(3, aceView.getEnemyBullets().size());
    }

    @Test
    void capacityStopsSpawningWithoutResettingTheCounter() throws Exception {
        CoreWorld world = mobWorld(3L, 3, 1, 1.0, 1.0);
        for (int i = 0; i < 6; i++) {
            world.step();
        }
        assertEquals(1, world.view().getEnemies().size());
        assertEquals(3, spawnCounter(world));

        EntityView mob = world.view().getEnemies().get(0);
        world.addHeroBullet(mob.getLocationX(), mob.getLocationY() + 10, 0, 0, 100);
        world.step();
        assertEquals(0, world.view().getEnemies().size());
        assertEquals(4, spawnCounter(world));
        world.step();
        assertEquals(1, world.view().getEnemies().size());
        assertEquals(0, spawnCounter(world));
    }

    @Test
    void spawnCycleAndMultipliersKeepTheirPreviousValuesWhenRejected() {
        CoreWorld world = new CoreWorld(11L);
        world.setEnemySpawnCycle(4);
        world.setEnemySpawnMultipliers(2.0, 2.0);
        assertThrows(IllegalArgumentException.class, () -> world.setEnemySpawnCycle(0));
        assertThrows(IllegalArgumentException.class, () -> world.setEnemySpawnCycle(-2));
        assertThrows(IllegalArgumentException.class, () -> world.setEnemySpawnMultipliers(Double.NaN, 2.0));
        assertThrows(IllegalArgumentException.class, () -> world.setEnemySpawnMultipliers(0, 2.0));
        assertThrows(IllegalArgumentException.class, () -> new EnemySpawnProfile(0, 30, 30, 30, 30, 0, 0, 0));
        world.setEnemySpawnProfile(new EnemySpawnProfile(3, 30, 30, 30, 30, 0, 0, 0));

        WorldView tooEarly = null;
        for (int i = 0; i < 3; i++) {
            tooEarly = world.step();
            assertTrue(tooEarly.getEnemies().isEmpty());
        }
        WorldView spawned = world.step();
        Random random = new Random(11L);
        random.nextDouble();
        int x = (int) (random.nextDouble() * (LogicField.WIDTH - EntityKind.MOB_ENEMY.width()));
        int y = (int) (random.nextDouble() * LogicField.HEIGHT * 0.05);
        assertEquals(1, spawned.getEnemies().size());
        assertEquals(60, spawned.getEnemies().get(0).getHp());
        assertEquals(60, spawned.getEnemies().get(0).getMaxHp());
        assertEquals(x, spawned.getEnemies().get(0).getLocationX());
        assertEquals(y + 20, spawned.getEnemies().get(0).getLocationY());
    }

    @Test
    void placedAircraftShootInListOrderAndNewBulletsMoveThisStep() {
        CoreWorld world = new CoreWorld(1L);
        world.placeEliteEnemy(100, 200, 30);
        world.placeElitePlusEnemy(160, 180, 40);
        world.placeSuperEliteEnemy(220, 160, 50);
        world.placeBossEnemy(300, 120, 180);
        world.placeEliteEnemy(400, 200, 30);
        ((AbstractAircraft) enemies(world).get(0)).freeze(1);
        world.setEnemyShootCycle(1);

        WorldView shot = world.step();
        assertEquals(200, shot.getEnemies().get(0).getLocationY());
        assertEquals(26, shot.getEnemyBullets().size());
        assertEquals(190, shot.getEnemies().get(1).getLocationY());
        assertTrue(shot.getHeroBullets().isEmpty());
        EntityView firstBullet = shot.getEnemyBullets().get(0);
        assertEquals(150, firstBullet.getLocationX());
        assertEquals(197, firstBullet.getLocationY());
        assertEquals(10, shot.getEnemyBullets().get(25).getPower());
        assertEquals(4, shot.getEnemyBullets().get(5).getPower());
    }

    @Test
    void freezeAndInvalidEnemiesDoNotShootWhileSlowDoes() throws Exception {
        CoreWorld frozen = new CoreWorld(1L);
        frozen.placeEliteEnemy(100, 200, 30);
        frozen.placeEliteEnemy(300, 200, 30);
        ((AbstractAircraft) enemies(frozen).get(0)).freeze(1);
        frozen.setEnemyShootCycle(1);
        WorldView held = frozen.step();
        assertEquals(1, held.getEnemyBullets().size());
        assertEquals(300, held.getEnemyBullets().get(0).getLocationX());
        assertEquals(217, held.getEnemyBullets().get(0).getLocationY());
        assertEquals(200, held.getEnemies().get(0).getLocationY());
        WorldView released = frozen.step();
        assertEquals(3, released.getEnemyBullets().size());

        CoreWorld invalid = new CoreWorld(1L);
        invalid.placeEliteEnemy(100, 200, 30);
        invalid.placeEliteEnemy(300, 200, 30);
        ((AbstractAircraft) enemies(invalid).get(0)).vanish();
        invalid.setEnemyShootCycle(1);
        WorldView skipped = invalid.step();
        assertEquals(1, skipped.getEnemies().size());
        assertEquals(1, skipped.getEnemyBullets().size());
        assertEquals(300, skipped.getEnemyBullets().get(0).getLocationX());

        CoreWorld slowed = new CoreWorld(1L);
        slowed.placeSuperEliteEnemy(180, 200, 80);
        ((edu.hitsz.aircraftwar.core.entity.SuperEliteEnemy) enemies(slowed).get(0)).onFreeze();
        slowed.setEnemyShootCycle(1);
        WorldView stillShooting = slowed.step();
        assertEquals(3, stillShooting.getEnemyBullets().size());
        assertEquals(204, stillShooting.getEnemies().get(0).getLocationY());
        assertEquals(211, stillShooting.getEnemyBullets().get(0).getLocationY());
        assertTrue(stillShooting.getEnemies().get(0).isSlowed());
    }

    @Test
    void pauseAndGameOverDoNotAdvanceSpawnOrShooting() {
        CoreWorld paused = mobWorld(5L, 1, 4, 1.0, 1.0);
        paused.setPaused(true);
        assertTrue(paused.step().getEnemies().isEmpty());
        paused.setPaused(false);
        assertEquals(1, paused.step().getEnemies().size());

        CoreWorld shooting = new CoreWorld(1L);
        shooting.placeEliteEnemy(120, 220, 30);
        shooting.setEnemyShootCycle(3);
        assertThrows(IllegalArgumentException.class, () -> shooting.setEnemyShootCycle(0));
        shooting.step();
        shooting.setPaused(true);
        shooting.step();
        shooting.setPaused(false);
        assertTrue(shooting.step().getEnemyBullets().isEmpty());
        assertEquals(1, shooting.step().getEnemyBullets().size());

        CoreWorld over = new CoreWorld(1L);
        over.placeEliteEnemy(120, 220, 30);
        over.setEnemyShootCycle(2);
        over.addEnemyBullet(256, 685, 0, 0, 5000);
        WorldView death = over.step();
        assertTrue(death.isGameOver());
        int bullets = death.getEnemyBullets().size();
        WorldView stopped = over.step();
        assertEquals(bullets, stopped.getEnemyBullets().size());
        assertEquals(death.getEnemies().get(0).getLocationY(), stopped.getEnemies().get(0).getLocationY());
        assertTrue(stopped.isGameOver());
    }

    @Test
    void mobsDoNotProduceBulletsAndGameOverDoesNotSpawnAgain() {
        CoreWorld world = mobWorld(8L, 1, 5, 1.0, 1.0);
        world.setEnemyShootCycle(1);
        world.addEnemyBullet(256, 685, 0, 0, 5000);
        WorldView death = world.step();
        assertTrue(death.isGameOver());
        assertEquals(1, death.getEnemies().size());
        assertEquals(EntityKind.MOB_ENEMY, death.getEnemies().get(0).getKind());
        long spawnedBullets = death.getEnemyBullets().stream()
                .filter(bullet -> bullet.getLocationY() != 685)
                .count();
        assertEquals(0, spawnedBullets);
        WorldView stopped = world.step();
        assertEquals(1, stopped.getEnemies().size());
        assertEquals(death.getEnemies().get(0).getLocationX(), stopped.getEnemies().get(0).getLocationX());
        assertEquals(death.getEnemies().get(0).getLocationY(), stopped.getEnemies().get(0).getLocationY());
    }

    private static CoreWorld mobWorld(long seed, int cycle, int maxAlive, double hpScale, double speedScale) {
        CoreWorld world = new CoreWorld(seed);
        world.setEnemySpawnCycle(cycle);
        world.setEnemySpawnMultipliers(hpScale, speedScale);
        world.setEnemySpawnProfile(new EnemySpawnProfile(maxAlive, 30, 30, 30, 30, 0, 0, 0));
        return world;
    }

    private static List<List<int[]>> simulateMobs(
            long seed, int cycle, int maxAlive, int steps, int stepY, int hp) {
        Random random = new Random(seed);
        List<int[]> alive = new ArrayList<>();
        List<List<int[]>> history = new ArrayList<>();
        int counter = 0;
        for (int step = 0; step < steps; step++) {
            counter++;
            if (counter >= cycle && alive.size() < maxAlive) {
                counter = 0;
                random.nextDouble();
                int x = (int) (random.nextDouble() * (LogicField.WIDTH - EntityKind.MOB_ENEMY.width()));
                int y = (int) (random.nextDouble() * LogicField.HEIGHT * 0.05);
                alive.add(new int[] {x, y, hp});
            }
            List<int[]> next = new ArrayList<>();
            for (int[] mob : alive) {
                mob[1] += stepY;
                if (mob[1] < LogicField.HEIGHT) {
                    next.add(mob);
                }
            }
            alive = next;
            history.add(copy(alive));
        }
        return history;
    }

    private static List<int[]> copy(List<int[]> source) {
        List<int[]> copy = new ArrayList<>();
        for (int[] mob : source) {
            copy.add(new int[] {mob[0], mob[1], mob[2]});
        }
        return copy;
    }

    private static List<String> expectedPositions(List<List<int[]>> history, int step) {
        List<String> positions = new ArrayList<>();
        for (int[] mob : history.get(step)) {
            positions.add(mob[0] + "," + mob[1] + "," + mob[2]);
        }
        return positions;
    }

    private static List<String> positions(List<EntityView> enemies) {
        List<String> positions = new ArrayList<>();
        for (EntityView enemy : enemies) {
            positions.add(enemy.getLocationX() + "," + enemy.getLocationY() + "," + enemy.getHp());
        }
        return positions;
    }

    private static String signature(WorldView view) {
        return positions(view.getEnemies()).toString() + "/" + positions(view.getEnemyBullets());
    }

    private static int spawnCounter(CoreWorld world) throws Exception {
        Field field = CoreWorld.class.getDeclaredField("enemySpawnCounter");
        field.setAccessible(true);
        return field.getInt(world);
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractAircraft> enemies(CoreWorld world) {
        try {
            Field field = CoreWorld.class.getDeclaredField("enemyAircrafts");
            field.setAccessible(true);
            return (List<AbstractAircraft>) field.get(world);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
