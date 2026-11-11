package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.EnemySpawnProfile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DifficultyAtomicityTest {
    @Test
    void zeroHpScalingRejectsBothInitialAndDynamicConfigurationAtomically() {
        CoreWorld world = new CoreWorld(1L);
        double[] factor = {0.001};
        AbstractDifficultyRules rules = new AbstractDifficultyRules() {
            public Difficulty difficulty() { return Difficulty.HARD; }
            protected int heroMaxHp() { return 800; }
            protected int enemySpawnCycle(int step) { return 12; }
            protected int heroShootCycle(int step) { return 14; }
            protected boolean hasBoss() { return true; }
            protected int bossScoreInterval() { return 120; }
            protected double enemyHpMultiplier(int step) { return factor[0]; }
        };
        assertThrows(IllegalArgumentException.class, () -> world.useDifficulty(rules));
        assertEquals(1000, world.view().getHero().getHp());
        assertFalse(world.isBossEnabled());
        factor[0] = 1;
        world.useDifficulty(rules);
        factor[0] = 0.001;
        assertThrows(IllegalArgumentException.class, world::step);
        assertEquals(0, world.getElapsedTicks());
        assertEquals(1.0, world.getEnemyHpMultiplier());
    }

    @Test
    void invalidFirstDynamicHookDoesNotInstallStaticStateOrBindEitherObject() {
        CoreWorld world = new CoreWorld(1L);
        int[] cycle = {0};
        HardDifficultyRules rules = new HardDifficultyRules(s -> cycle[0], new FixedShootCycle(14));
        assertThrows(IllegalArgumentException.class, () -> world.useDifficulty(rules));
        assertEquals(1000, world.view().getHero().getHp());
        assertEquals(0, world.getEnemySpawnCycle());
        assertFalse(world.isBossEnabled());
        assertEquals(0.9, world.getPropDropProbability());
        cycle[0] = 14;
        new CoreWorld(2L).useDifficulty(rules);
        world.useDifficulty(new EasyDifficultyRules());
        assertEquals(1200, world.view().getHero().getHp());
    }

    @Test
    void invalidStaticHookDoesNotPartiallyChangeTheHeroOrProfile() {
        CoreWorld world = new CoreWorld(1L);
        AbstractDifficultyRules rules = new AbstractDifficultyRules() {
            public Difficulty difficulty() { return Difficulty.EASY; }
            protected int heroMaxHp() { return 1200; }
            protected int enemySpawnCycle(int step) { return 28; }
            protected int heroShootCycle(int step) { return 24; }
            protected boolean hasBoss() { return false; }
            protected int bossScoreInterval() { return 100; }
            protected double propProbability() { return Double.NaN; }
        };
        assertThrows(IllegalArgumentException.class, () -> world.useDifficulty(rules));
        assertEquals(1000, world.view().getHero().getHp());
        world.useDifficulty(new MediumDifficultyRules());
    }

    @Test
    void rejectedSharedRulesDoNotPoisonTheSecondWorld() {
        AbstractDifficultyRules rules = new EasyDifficultyRules();
        new CoreWorld(1L).useDifficulty(rules);
        CoreWorld other = new CoreWorld(1L);
        assertThrows(IllegalStateException.class, () -> other.useDifficulty(rules));
        other.useDifficulty(new MediumDifficultyRules());
        assertEquals(20, other.getHeroShootCycle());
    }

    @Test
    void aFailedDynamicStepDoesNotConsumeALogicalTick() {
        CoreWorld world = new CoreWorld(1L);
        int[] cycle = {14};
        world.useDifficulty(new HardDifficultyRules(s -> cycle[0], new FixedShootCycle(14)));
        cycle[0] = 0;
        assertThrows(IllegalArgumentException.class, world::step);
        assertEquals(0, world.getElapsedTicks());
        assertEquals(12, world.getEnemySpawnCycle());
        cycle[0] = 14;
        assertEquals(1, world.step().getTick());
    }

    @Test
    void probabilityThresholdsMustBeOrderedInsideTheUnitInterval() {
        for (double[] t : new double[][] {{-0.1, .3, .6}, {.1, .3, 1.1}, {.4, .3, .6}, {.1, .7, .6}}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new EnemySpawnProfile(5, 30, 30, 30, 30, t[0], t[1], t[2]));
        }
        assertDoesNotThrow(() -> new EnemySpawnProfile(5, 30, 30, 30, 30, 0, 0, 1));
    }
}
