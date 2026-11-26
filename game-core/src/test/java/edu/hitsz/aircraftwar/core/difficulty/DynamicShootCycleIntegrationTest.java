package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.WorldView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import static org.junit.jupiter.api.Assertions.*;

/** 公开入口推进真实循环。验证三档正式射击数值、暂停与失败边界。 */
class DynamicShootCycleIntegrationTest {
    @ParameterizedTest
    @EnumSource(Difficulty.class)
    void defaultsFollowApprovedRulesThroughProgressionsAndSaturation(Difficulty difficulty) {
        AbstractDifficultyRules rules = defaults(difficulty);
        CoreWorld world = safeWorld(rules);
        // 替换 M10 临时兼容断言，保留原边界并扩展到 s=6、10、20 及边界前后。
        // tick、逻辑秒、普通英雄/敌机、困难英雄/敌机；简单始终 24/24。
        int[][] expected = {
                {0, 0, 20, 20, 14, 14}, {1, 0, 20, 20, 14, 14}, {749, 29, 20, 20, 14, 14},
                {750, 30, 20, 19, 15, 13}, {751, 30, 20, 19, 15, 13}, {1499, 59, 20, 19, 15, 13},
                {1500, 60, 20, 18, 16, 12}, {4499, 179, 20, 15, 19, 9},
                {4500, 180, 20, 14, 20, 8}, {4501, 180, 20, 14, 20, 8},
                {7499, 299, 20, 14, 23, 8}, {7500, 300, 20, 14, 24, 8},
                {7501, 300, 20, 14, 24, 8}, {15000, 600, 20, 14, 24, 8}
        };
        for (int[] row : expected) {
            advanceTo(world, row[0]);
            assertEquals(row[1], AbstractDifficultyRules.elapsedSeconds(world.getElapsedTicks()));
            int column = difficulty == Difficulty.MEDIUM ? 2 : 4;
            assertCycles(world, difficulty == Difficulty.EASY ? 24 : row[column],
                    difficulty == Difficulty.EASY ? 24 : row[column + 1]);
        }
    }

    @Test
    void directApplyBindsTheDefaultRulesToTheRealFrameLoop() {
        CoreWorld world = new CoreWorld(1L);
        HardDifficultyRules rules = new HardDifficultyRules();
        rules.apply(world);
        fillSpawnCapacity(world, rules);

        advanceTo(world, 749);
        assertCycles(world, 14, 14);
        assertEquals(750, world.step().getTick());
        assertCycles(world, 15, 13);
    }

    @Test
    void defaultHardHeroKeepsAccumulatedCountWhenCycleLengthens() throws Exception {
        CoreWorld world = safeWorld(new HardDifficultyRules());
        advanceTo(world, 749); // 上一次射击是 tick742，已经累计7步。
        assertEquals(7, counter(world, "heroShootCounter"));
        assertEquals(750, world.step().getTick());
        assertCycles(world, 15, 13);
        assertEquals(8, counter(world, "heroShootCounter"));
        advanceTo(world, 756); // 旧周期14已到，但新周期15尚未到。
        assertEquals(14, counter(world, "heroShootCounter"));
        assertTrue(world.view().getHeroBullets().stream().noneMatch(b -> b.getLocationY() == 678));
        WorldView shot = world.step();
        assertEquals(757, shot.getTick());
        assertEquals(1, shot.getHeroBullets().stream().filter(b -> b.getLocationY() == 678).count());
        assertEquals(0, counter(world, "heroShootCounter"));
        world.step();
        assertEquals(1, counter(world, "heroShootCounter"));
    }

    @ParameterizedTest
    @CsvSource({"MEDIUM,749,9,759,207", "HARD,749,7,755,167", "MEDIUM,1499,18,1500,117"})
    void defaultEnemyShorteningKeepsCountAndFiresOneMovedRound(
            Difficulty difficulty, int beforeTick, int beforeCount, int shotTick, int bulletY) throws Exception {
        CoreWorld world = safeWorld(defaults(difficulty));
        advanceTo(world, beforeTick);
        assertEquals(beforeCount, counter(world, "enemyShootCounter"));
        world.placeEliteEnemy(100, 100, 10000);
        while (world.getElapsedTicks() < shotTick - 1) {
            assertTrue(world.step().getEnemyBullets().isEmpty());
            assertEquals(beforeCount + world.getElapsedTicks() - beforeTick, counter(world, "enemyShootCounter"));
        }
        WorldView shot = world.step();
        // tick1500 的累计19超过新周期18，仍仅发一轮，不补发或保留余数。
        assertEquals(shotTick, shot.getTick());
        assertEquals(1, shot.getEnemyBullets().size());
        assertEquals(bulletY, shot.getEnemyBullets().get(0).getLocationY());
        assertEquals(0, counter(world, "enemyShootCounter"));
        assertEquals(1, world.step().getEnemyBullets().size());
        assertEquals(1, counter(world, "enemyShootCounter"));
    }

    @ParameterizedTest
    @EnumSource(Difficulty.class)
    void defaultPauseAt749PreservesCyclesCountersAndBullets(Difficulty difficulty) throws Exception {
        CoreWorld world = safeWorld(defaults(difficulty));
        advanceTo(world, 749);
        WorldView before = world.view();
        int hero = counter(world, "heroShootCounter");
        int enemy = counter(world, "enemyShootCounter");
        int initial = difficulty == Difficulty.EASY ? 24 : difficulty == Difficulty.MEDIUM ? 20 : 14;
        world.setPaused(true);
        for (int i = 0; i < 1000; i++) {
            WorldView held = world.step();
            assertEquals(749, held.getTick());
            assertEquals(before.getHeroBullets(), held.getHeroBullets());
            assertEquals(before.getEnemyBullets(), held.getEnemyBullets());
            assertTrue(held.getEvents().isEmpty());
        }
        assertCycles(world, initial, initial);
        assertCounters(world, hero, enemy);
        world.setPaused(false);
        assertEquals(750, world.step().getTick());
        assertCycles(world, difficulty == Difficulty.EASY ? 24 : difficulty == Difficulty.MEDIUM ? 20 : 15,
                difficulty == Difficulty.EASY ? 24 : difficulty == Difficulty.MEDIUM ? 19 : 13);
        assertCounters(world, hero + 1, enemy + 1);
    }

    @ParameterizedTest
    @EnumSource(Difficulty.class)
    void defaultGameOverBefore750StopsCyclesCountersAndNewBullets(Difficulty difficulty) throws Exception {
        CoreWorld world = safeWorld(defaults(difficulty));
        advanceTo(world, 748);
        world.addEnemyBullet(256, 685, 0, 0, Integer.MAX_VALUE);
        WorldView ended = world.step();
        assertTrue(ended.isGameOver());
        int hero = counter(world, "heroShootCounter");
        int enemy = counter(world, "enemyShootCounter");
        int cycle = difficulty == Difficulty.EASY ? 24 : difficulty == Difficulty.MEDIUM ? 20 : 14;
        for (int i = 0; i < 1000; i++) {
            WorldView stopped = world.step();
            assertEquals(749, stopped.getTick());
            assertEquals(ended.getHeroBullets(), stopped.getHeroBullets());
            assertEquals(ended.getEnemyBullets(), stopped.getEnemyBullets());
            assertTrue(stopped.getEvents().isEmpty());
        }
        assertCycles(world, cycle, cycle);
        assertCounters(world, hero, enemy);
    }

    @ParameterizedTest
    @EnumSource(Difficulty.class)
    void frozenEnemyDoesNotShootUnderDefaultCycles(Difficulty difficulty) throws Exception {
        CoreWorld world = safeWorld(defaults(difficulty));
        advanceTo(world, 748);
        world.placeEliteEnemy(100, 100, 10000);
        world.placeProp(PropSimpleFactory.Type.FROZEN, 256, 682);
        WorldView pickup = world.step();
        assertTrue(pickup.getEnemies().get(pickup.getEnemies().size() - 1).isFrozen());
        advanceTo(world, 800); // 已跨过750边界及多轮射击，冰冻仍在。
        assertTrue(world.view().getEnemyBullets().isEmpty());
        assertTrue(world.view().getEnemies().get(world.view().getEnemies().size() - 1).isFrozen());
        assertTrue(counter(world, "enemyShootCounter") < world.getEnemyShootCycle());
        advanceTo(world, 869); // 冻结100步后，三档均至少迎来一次新的射击机会。
        assertFalse(world.view().getEnemyBullets().isEmpty());
    }

    @Test
    void bothCountersAlsoHandleDirectShorteningAndLengtheningWithoutReset() throws Exception {
        CoreWorld world = new CoreWorld(1L);
        world.setHeroShootCycle(20);
        world.setEnemyShootCycle(20);
        world.placeEliteEnemy(100, 100, 10000);
        advanceTo(world, 10);
        world.setHeroShootCycle(3);
        world.setEnemyShootCycle(3);
        assertCounters(world, 10, 10);
        WorldView shot = world.step();
        assertEquals(1, shot.getHeroBullets().size());
        assertEquals(1, shot.getEnemyBullets().size());
        assertCounters(world, 0, 0);
        world.step();
        world.setHeroShootCycle(5);
        world.setEnemyShootCycle(5);
        assertCounters(world, 1, 1);
        advanceTo(world, 15);
        assertCounters(world, 4, 4);
        assertEquals(1, world.view().getHeroBullets().size());
        assertEquals(1, world.view().getEnemyBullets().size());
        WorldView second = world.step();
        assertEquals(2, second.getHeroBullets().size());
        assertEquals(2, second.getEnemyBullets().size());
        assertCounters(world, 0, 0);
    }

    @ParameterizedTest
    @EnumSource(Difficulty.class)
    void difficultyInstancesCannotBeSharedAndUseTheSameFinalFlow(Difficulty difficulty) throws Exception {
        AbstractDifficultyRules rules = defaults(difficulty);
        safeWorld(rules);
        CoreWorld other = new CoreWorld(2L);
        assertThrows(IllegalStateException.class, () -> other.useDifficulty(rules));
        assertCycles(other, 0, 0);
        assertEquals(1000, other.view().getHero().getHp());
        other.useDifficulty(defaults(difficulty));
        assertEquals(AbstractDifficultyRules.class, rules.getClass().getMethod("advanceFrame",
                AbstractDifficultyRules.Frame.class).getDeclaringClass());
        assertTrue(Modifier.isFinal(AbstractDifficultyRules.class.getMethod("advanceFrame",
                AbstractDifficultyRules.Frame.class).getModifiers()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedBoundaryDoesNotConsumeTickCountersClockOrAnyNewConfiguration(boolean throwing)
            throws Exception {
        boolean[] reject = {true};
        int[] reads = {0};
        CoreWorld world = new CoreWorld(1L);
        world.setTimeSource(() -> { reads[0]++; return 0L; });
        AbstractDifficultyRules difficulty = new AbstractDifficultyRules() {
            public Difficulty difficulty() { return Difficulty.MEDIUM; }
            protected int difficultyStep(int seconds) { return seconds / 30; }
            protected int enemySpawnCycle(int step) { return 20; }
            protected int heroShootCycle(int step) { return step == 0 ? 1000 : 2000; }
            protected int enemyShootCycle(int step) {
                if (step == 0) return 1000;
                if (!reject[0]) return 2;
                if (throwing) throw new IllegalArgumentException("controlled rule failure");
                return -1;
            }
            protected boolean hasBoss() { return true; }
            protected int bossScoreInterval() { return 100; }
        };
        world.useDifficulty(difficulty);
        fillSpawnCapacity(world, difficulty);
        world.placeProp(edu.hitsz.aircraftwar.core.factory.PropSimpleFactory.Type.SUPER_FIRE, 256, 685);
        advanceTo(world, 749);
        int clockReads = reads[0];
        int spawnCounter = counter(world, "enemySpawnCounter");
        assertThrows(IllegalArgumentException.class, world::step);
        assertEquals(749, world.getElapsedTicks());
        assertCounters(world, 749, 749);
        assertEquals(spawnCounter, counter(world, "enemySpawnCounter"));
        assertEquals(clockReads, reads[0]);
        assertCycles(world, 1000, 1000);
        assertEquals(20, world.getEnemySpawnCycle());
        assertEquals(1.0, world.getEnemyHpMultiplier());
        assertEquals(1.0, world.getEnemySpeedMultiplier());
        assertEquals(1.0, world.getBossHpMultiplier());
        assertTrue(world.view().getHeroBullets().isEmpty());
        reject[0] = false;
        assertEquals(750, world.step().getTick());
        assertCycles(world, 2000, 2);
        assertCounters(world, 750, 0);
    }

    private static AbstractDifficultyRules defaults(Difficulty difficulty) {
        switch (difficulty) {
            case EASY: return new EasyDifficultyRules();
            case MEDIUM: return new MediumDifficultyRules();
            case HARD: return new HardDifficultyRules();
            default: throw new AssertionError(difficulty);
        }
    }

    private static CoreWorld safeWorld(AbstractDifficultyRules rules) {
        CoreWorld world = new CoreWorld(1L);
        world.setTimeSource(() -> 0L);
        world.useDifficulty(rules);
        fillSpawnCapacity(world, rules);
        return world;
    }

    // 静止、场外普通敌机占满生成容量，隔离随机战斗致死；不跳过任何主循环阶段。
    private static void fillSpawnCapacity(CoreWorld world, AbstractDifficultyRules rules) {
        for (int i = 0; i < rules.getSpawnProfile().getMaxAlive(); i++) {
            world.addMobEnemy(50, -1000, 0, 0, 10000);
        }
    }

    private static void advanceTo(CoreWorld world, int target) {
        while (world.getElapsedTicks() < target) {
            assertFalse(world.isGameOver());
            world.step();
        }
        assertEquals(target, world.getElapsedTicks());
    }

    private static void assertCycles(CoreWorld world, int hero, int enemy) {
        assertEquals(hero, world.getHeroShootCycle());
        assertEquals(enemy, world.getEnemyShootCycle());
    }

    private static void assertCounters(CoreWorld world, int hero, int enemy) throws Exception {
        assertEquals(hero, counter(world, "heroShootCounter"));
        assertEquals(enemy, counter(world, "enemyShootCounter"));
    }

    // 仅只读反射核对隐藏计数；所有状态均由公开 API 与实际 step 形成。
    private static int counter(CoreWorld world, String name) throws Exception {
        Field field = CoreWorld.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(world);
    }
}
