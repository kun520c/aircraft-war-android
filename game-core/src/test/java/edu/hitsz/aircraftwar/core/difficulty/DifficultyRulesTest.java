package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.EnemySpawnProfile;
import edu.hitsz.aircraftwar.core.world.EntityView;
import edu.hitsz.aircraftwar.core.world.WorldView;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DifficultyRulesTest {
    @Test
    void threeDifficultiesKeepTheirOwnHeroesCyclesAndBossRules() {
        CoreWorld easy = bind(1L, new EasyDifficultyRules());
        CoreWorld medium = bind(1L, new MediumDifficultyRules());
        CoreWorld hard = bind(1L, new HardDifficultyRules());

        assertEquals(Difficulty.EASY, new EasyDifficultyRules().difficulty());
        assertEquals(Difficulty.MEDIUM, new MediumDifficultyRules().difficulty());
        assertEquals(Difficulty.HARD, new HardDifficultyRules().difficulty());
        assertEquals(1200, easy.view().getHero().getHp());
        assertEquals(1200, easy.view().getHero().getMaxHp());
        assertEquals(1000, medium.view().getHero().getHp());
        assertEquals(800, hard.view().getHero().getHp());
        assertEquals(28, easy.getEnemySpawnCycle());
        assertEquals(24, easy.getHeroShootCycle());
        assertEquals(24, easy.getEnemyShootCycle());
        assertEquals(20, medium.getEnemySpawnCycle());
        assertEquals(20, medium.getHeroShootCycle());
        assertEquals(20, medium.getEnemyShootCycle());
        assertEquals(12, hard.getEnemySpawnCycle());
        assertEquals(14, hard.getHeroShootCycle());
        assertEquals(14, hard.getEnemyShootCycle());
        assertEquals(0.95, easy.getPropDropProbability(), 0.0);
        assertEquals(0.9, medium.getPropDropProbability(), 0.0);
        assertEquals(0.7, hard.getPropDropProbability(), 0.0);
        assertFalse(easy.isBossEnabled());
        assertTrue(medium.isBossEnabled());
        assertTrue(hard.isBossEnabled());
        assertEquals(100, easy.getBossScoreInterval());
        assertEquals(100, medium.getBossScoreInterval());
        assertEquals(120, hard.getBossScoreInterval());

        EnemySpawnProfile easyProfile = new EasyDifficultyRules().getSpawnProfile();
        EnemySpawnProfile mediumProfile = new MediumDifficultyRules().getSpawnProfile();
        EnemySpawnProfile hardProfile = new HardDifficultyRules().getSpawnProfile();
        assertEquals(4, easyProfile.getMaxAlive());
        assertEquals(25, easyProfile.getMobHp());
        assertEquals(25, easyProfile.getEliteHp());
        assertEquals(25, easyProfile.getSuperEliteHp());
        assertEquals(0.07, easyProfile.getAceThreshold(), 0.0);
        assertEquals(0.25, easyProfile.getElitePlusThreshold(), 0.0);
        assertEquals(0.55, easyProfile.getEliteThreshold(), 0.0);
        assertEquals(5, mediumProfile.getMaxAlive());
        assertEquals(30, mediumProfile.getMobHp());
        assertEquals(0.10, mediumProfile.getAceThreshold(), 0.0);
        assertEquals(0.30, mediumProfile.getElitePlusThreshold(), 0.0);
        assertEquals(0.60, mediumProfile.getEliteThreshold(), 0.0);
        assertEquals(7, hardProfile.getMaxAlive());
        assertEquals(45, hardProfile.getMobHp());
        assertEquals(50, hardProfile.getEliteHp());
        assertEquals(50, hardProfile.getElitePlusHp());
        assertEquals(60, hardProfile.getSuperEliteHp());
        assertEquals(0.13, hardProfile.getAceThreshold(), 0.0);
        assertEquals(0.35, hardProfile.getElitePlusThreshold(), 0.0);
        assertEquals(0.65, hardProfile.getEliteThreshold(), 0.0);
    }

    @Test
    void spawnAndShootFollowTheConstantCyclesBeforeAnyProgression() {
        CoreWorld easy = bind(4L, new EasyDifficultyRules());
        WorldView firstShot = null;
        WorldView firstEnemy = null;
        for (int tick = 1; tick <= 28; tick++) {
            WorldView view = easy.step();
            if (tick < 24) {
                assertEquals(0, view.getHeroBullets().size());
            }
            if (tick == 24) {
                firstShot = view;
            }
            if (tick < 28) {
                assertEquals(0, view.getEnemies().size());
            }
            if (tick == 28) {
                firstEnemy = view;
            }
        }
        assertEquals(1, firstShot.getHeroBullets().size());
        assertEquals(0, firstShot.getEnemyBullets().size());
        assertEquals(1, firstEnemy.getEnemies().size());
        assertEquals(25, firstEnemy.getEnemies().get(0).getHp());
        assertEquals(25, firstEnemy.getEnemies().get(0).getMaxHp());

        CoreWorld medium = bind(4L, new MediumDifficultyRules());
        WorldView mediumEnemy = stepUntil(medium, 20);
        assertEquals(1, mediumEnemy.getEnemies().size());
        assertEquals(30, mediumEnemy.getEnemies().get(0).getHp());
        assertEquals(1, mediumEnemy.getHeroBullets().size());

        CoreWorld hard = bind(4L, new HardDifficultyRules());
        WorldView hardEnemy = stepUntil(hard, 12);
        assertEquals(1, hardEnemy.getEnemies().size());
        assertEquals(0, hardEnemy.getHeroBullets().size());
        assertEquals(expectedHardBaseHp(4L), hardEnemy.getEnemies().get(0).getHp());
    }

    @Test
    void progressionWaitsForActiveTicksAndPauseDoesNotAdvanceIt() throws Exception {
        CoreWorld paused = bind(3L, new MediumDifficultyRules());
        stepUntil(paused, 5);
        paused.setPaused(true);
        for (int i = 0; i < 20; i++) {
            paused.step();
        }
        assertEquals(5, paused.getElapsedTicks());
        assertEquals(20, paused.getEnemySpawnCycle());
        assertEquals(1.0, paused.getEnemyHpMultiplier(), 0.0);
        paused.setPaused(false);
        paused.step();
        assertEquals(6, paused.getElapsedTicks());
        assertEquals(20, paused.getHeroShootCycle());
        assertEquals(20, paused.getEnemyShootCycle());

        CoreWorld medium = bind(6L, new MediumDifficultyRules());
        setInt(medium, "elapsedTicks", 749);
        setInt(medium, "enemySpawnCounter", 18);
        WorldView scaled = medium.step();
        assertEquals(750, medium.getElapsedTicks());
        assertEquals(30, AbstractDifficultyRules.elapsedSeconds(750));
        assertEquals(19, medium.getEnemySpawnCycle());
        assertEquals(1.1, medium.getEnemyHpMultiplier(), 1.0e-9);
        assertEquals(1.05, medium.getEnemySpeedMultiplier(), 1.0e-9);
        assertEquals(20, medium.getHeroShootCycle());
        // M11 替换迁移期固定默认值；生成、生命、速度及暂停断言保留。
        assertEquals(19, medium.getEnemyShootCycle());
        assertEquals(33, scaled.getEnemies().get(0).getHp());

        CoreWorld hard = bind(6L, new HardDifficultyRules());
        setInt(hard, "elapsedTicks", 749);
        setInt(hard, "enemySpawnCounter", 9);
        WorldView hardScaled = hard.step();
        assertEquals(10, hard.getEnemySpawnCycle());
        assertEquals(15, hard.getHeroShootCycle());
        assertEquals(13, hard.getEnemyShootCycle());
        assertEquals(1.15, hard.getEnemyHpMultiplier(), 1.0e-9);
        assertEquals(1.10, hard.getEnemySpeedMultiplier(), 1.0e-9);
        assertEquals((int) (expectedHardBaseHp(6L) * 1.15), hardScaled.getEnemies().get(0).getHp());
    }

    @Test
    void hardShootCyclesStayConfigurableAndDoNotCopyTheShorteningFormula() throws Exception {
        CoreWorld held = bind(2L, new HardDifficultyRules());
        setInt(held, "elapsedTicks", 750);
        held.step();
        assertEquals(15, held.getHeroShootCycle());
        assertEquals(13, held.getEnemyShootCycle());
        assertEquals(10, held.getEnemySpawnCycle());

        ShootCycleRule lengtheningProbe = new ShootCycleRule() {
            @Override
            public int cycle(int difficultyStep) {
                return 14 + difficultyStep;
            }
        };
        HardDifficultyRules rules = new HardDifficultyRules(lengtheningProbe, new FixedShootCycle(14));
        CoreWorld probed = new CoreWorld(2L);
        probed.useDifficulty(rules);
        setInt(probed, "elapsedTicks", 750);
        probed.step();
        assertEquals(15, probed.getHeroShootCycle());
        assertEquals(14, probed.getEnemyShootCycle());

        ShootCycleRule zeroAfterStart = new ShootCycleRule() {
            @Override
            public int cycle(int difficultyStep) {
                return difficultyStep == 0 ? 14 : 0;
            }
        };
        HardDifficultyRules rejected = new HardDifficultyRules(zeroAfterStart, new FixedShootCycle(14));
        CoreWorld stable = new CoreWorld(2L);
        stable.useDifficulty(rejected);
        setInt(stable, "elapsedTicks", 750);
        assertThrows(IllegalArgumentException.class, () -> rejected.apply(stable));
        assertEquals(14, stable.getHeroShootCycle());
        assertEquals(12, stable.getEnemySpawnCycle());
    }

    @Test
    void bossEligibilityAndHardHpMultiplierFollowTheTemplate() throws Exception {
        CoreWorld easy = bind(8L, new EasyDifficultyRules());
        setInt(easy, "score", 500);
        assertNull(easy.step().getBoss());

        CoreWorld medium = bind(8L, new MediumDifficultyRules());
        setInt(medium, "score", 100);
        WorldView mediumBoss = medium.step();
        assertEquals(EntityKind.BOSS_ENEMY, mediumBoss.getBoss().getKind());
        assertEquals(180, mediumBoss.getBoss().getHp());

        CoreWorld early = bind(8L, new HardDifficultyRules());
        setInt(early, "score", 119);
        assertNull(early.step().getBoss());

        CoreWorld hard = bind(8L, new HardDifficultyRules());
        setInt(hard, "score", 120);
        WorldView first = hard.step();
        assertEquals(250, first.getBoss().getHp());
        assertEquals(250, first.getBoss().getMaxHp());
        assertEquals(1, hard.getBossSpawnCount());
        assertEquals(1.0, hard.getBossHpMultiplier(), 0.0);
        hard.step();
        assertEquals(1.3, hard.getBossHpMultiplier(), 1.0e-9);
        assertEquals(250, hard.view().getBoss().getHp());
    }

    @Test
    void templateAppliesStaticHooksOnceAndDynamicHooksInOrder() {
        List<String> calls = new ArrayList<String>();
        AbstractDifficultyRules rules = new AbstractDifficultyRules() {
            @Override
            public Difficulty difficulty() {
                return Difficulty.EASY;
            }

            @Override
            protected int heroMaxHp() {
                calls.add("heroHp");
                return 1000;
            }

            @Override
            protected int enemyMaxNumber() {
                calls.add("max");
                return 4;
            }

            @Override
            protected int mobHp() {
                calls.add("mob");
                return 25;
            }

            @Override
            protected int eliteHp() {
                calls.add("elite");
                return 25;
            }

            @Override
            protected int elitePlusHp() {
                calls.add("plus");
                return 25;
            }

            @Override
            protected int superEliteHp() {
                calls.add("super");
                return 25;
            }

            @Override
            protected double aceThreshold() {
                calls.add("ace");
                return 0.1;
            }

            @Override
            protected double elitePlusThreshold() {
                calls.add("plusThreshold");
                return 0.3;
            }

            @Override
            protected double eliteThreshold() {
                calls.add("eliteThreshold");
                return 0.6;
            }

            @Override
            protected boolean hasBoss() {
                calls.add("boss");
                return false;
            }

            @Override
            protected int bossScoreInterval() {
                calls.add("interval");
                return 100;
            }

            @Override
            protected int bossHp() {
                calls.add("bossHp");
                return 180;
            }

            @Override
            protected double propProbability() {
                calls.add("prop");
                return 0.9;
            }

            @Override
            protected int difficultyStep(int elapsedSeconds) {
                calls.add("step");
                return 0;
            }

            @Override
            protected int enemySpawnCycle(int difficultyStep) {
                calls.add("spawn");
                return 28;
            }

            @Override
            protected int heroShootCycle(int difficultyStep) {
                calls.add("heroShoot");
                return 24;
            }

            @Override
            protected int enemyShootCycle(int difficultyStep) {
                calls.add("enemyShoot");
                return 24;
            }

            @Override
            protected double enemyHpMultiplier(int difficultyStep) {
                calls.add("hp");
                return 1;
            }

            @Override
            protected double enemySpeedMultiplier(int difficultyStep) {
                calls.add("speed");
                return 1;
            }

            @Override
            protected double bossHpMultiplier(int bossSpawnCount) {
                calls.add("bossMultiplier");
                return 1;
            }
        };
        CoreWorld world = new CoreWorld(1L);
        rules.apply(world);
        assertEquals(Arrays.asList(
                "heroHp", "max", "mob", "elite", "plus", "super",
                "ace", "plusThreshold", "eliteThreshold",
                "boss", "interval", "bossHp", "prop",
                "step", "spawn", "heroShoot", "enemyShoot", "hp", "speed", "bossMultiplier"),
                calls);
        calls.clear();
        rules.apply(world);
        assertEquals(Arrays.asList(
                "step", "spawn", "heroShoot", "enemyShoot", "hp", "speed", "bossMultiplier"),
                calls);
    }

    @Test
    void sameSeedReplaysMatchAndWorldsDoNotShareRulesOrRandomness() {
        List<String> first = new ArrayList<String>();
        CoreWorld left = bind(9L, new MediumDifficultyRules());
        for (int i = 0; i < 40; i++) {
            first.add(trace(left.step()));
        }
        CoreWorld right = bind(9L, new MediumDifficultyRules());
        for (int i = 0; i < 40; i++) {
            assertEquals(first.get(i), trace(right.step()));
        }
        String next = trace(left.step());
        assertEquals(next, trace(right.step()));

        CoreWorld easy = bind(9L, new EasyDifficultyRules());
        CoreWorld medium = bind(9L, new MediumDifficultyRules());
        CoreWorld hard = bind(9L, new HardDifficultyRules());
        String easyTrace = "";
        String mediumTrace = "";
        String hardTrace = "";
        for (int i = 0; i < 28; i++) {
            easyTrace = trace(easy.step());
            mediumTrace = trace(medium.step());
            hardTrace = trace(hard.step());
        }
        assertNotEquals(easyTrace, mediumTrace);
        assertNotEquals(easyTrace, hardTrace);
        assertEquals(1200, easy.view().getHero().getHp());
        assertEquals(1000, medium.view().getHero().getHp());
        assertEquals(800, hard.view().getHero().getHp());

        AbstractDifficultyRules shared = new EasyDifficultyRules();
        new CoreWorld(1L).useDifficulty(shared);
        assertThrows(IllegalStateException.class, () -> new CoreWorld(2L).useDifficulty(shared));
        CoreWorld once = new CoreWorld(3L);
        once.useDifficulty(new EasyDifficultyRules());
        assertThrows(IllegalStateException.class, () -> once.useDifficulty(new MediumDifficultyRules()));
        assertThrows(IllegalArgumentException.class, () -> new FixedShootCycle(0));
        assertThrows(IllegalArgumentException.class,
                () -> new HardDifficultyRules(null, new FixedShootCycle(14)));
    }

    @Test
    void elapsedSecondsUseTheLegacyFortyMillisecondTick() {
        assertEquals(0, AbstractDifficultyRules.elapsedSeconds(0));
        assertEquals(29, AbstractDifficultyRules.elapsedSeconds(749));
        assertEquals(30, AbstractDifficultyRules.elapsedSeconds(750));
        assertEquals(59, AbstractDifficultyRules.elapsedSeconds(1499));
        assertEquals(60, AbstractDifficultyRules.elapsedSeconds(1500));
    }

    private static CoreWorld bind(long seed, AbstractDifficultyRules rules) {
        CoreWorld world = new CoreWorld(seed);
        world.useDifficulty(rules);
        return world;
    }

    private static WorldView stepUntil(CoreWorld world, int tick) {
        WorldView view = null;
        for (int i = 0; i < tick; i++) {
            view = world.step();
        }
        return view;
    }

    private static int expectedHardBaseHp(long seed) {
        double roll = new Random(seed).nextDouble();
        if (roll < 0.13) {
            return 60;
        }
        if (roll < 0.35) {
            return 50;
        }
        if (roll < 0.65) {
            return 50;
        }
        return 45;
    }

    private static void setInt(CoreWorld world, String name, int value) throws Exception {
        Field field = CoreWorld.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setInt(world, value);
    }

    private static String trace(WorldView view) {
        StringBuilder builder = new StringBuilder();
        builder.append(view.getTick()).append('|');
        builder.append(view.getScore()).append('|');
        builder.append(view.getHero().getHp()).append('|');
        builder.append(view.isGameOver()).append('|');
        append(builder, view.getEnemies());
        append(builder, view.getHeroBullets());
        append(builder, view.getEnemyBullets());
        if (view.getBoss() == null) {
            builder.append("no-boss");
        } else {
            builder.append(view.getBoss().getHp());
        }
        return builder.toString();
    }

    private static void append(StringBuilder builder, List<EntityView> entities) {
        for (EntityView entity : entities) {
            builder.append(entity.getKind()).append('@');
            builder.append(entity.getLocationX()).append(',');
            builder.append(entity.getLocationY()).append(',');
            builder.append(entity.getHp()).append(';');
        }
        builder.append('#');
    }
}
