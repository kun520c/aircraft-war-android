package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.WorldEvent;
import edu.hitsz.aircraftwar.core.world.WorldEventType;
import edu.hitsz.aircraftwar.core.world.WorldView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证三档难度继承 {@link AbstractDifficultyRules} 的 final 模板方法，
 * 以及 {@link CoreWorld#step()} 在暂停/终局、致命短路与动态刷新失败回滚下的真实阶段顺序。
 */
class GameFlowTemplateTest {
    static Stream<AbstractDifficultyRules> difficulties() {
        return Stream.of(new EasyDifficultyRules(), new MediumDifficultyRules(), new HardDifficultyRules());
    }

    @ParameterizedTest
    @MethodSource("difficulties")
    void allThreeDifficultiesInheritTheSameFinalTemplateMethods(AbstractDifficultyRules rules) throws Exception {
        assertSame(AbstractDifficultyRules.class, rules.getClass().getSuperclass());
        for (String name : Arrays.asList("apply", "install", "refresh")) {
            Method template = rules.getClass().getMethod(name, CoreWorld.class);
            assertSame(AbstractDifficultyRules.class, template.getDeclaringClass());
            assertTrue(Modifier.isFinal(template.getModifiers()));
        }
        CoreWorld world = new CoreWorld(1L);
        world.useDifficulty(rules);
        assertEquals(1, world.step().getTick());
    }

    @ParameterizedTest
    @ValueSource(strings = {"paused", "ended"})
    void inactiveWorldOnlyReturnsSnapshotWithoutAdvancing(String state) {
        CoreWorld world = new CoreWorld(1L);
        world.useDifficulty(new EasyDifficultyRules());
        if (state.equals("paused")) {
            world.setPaused(true);
            WorldView held = world.step();
            assertEquals(0, held.getTick());
            assertTrue(held.getEvents().isEmpty());
        } else {
            world.addEnemyBullet(256, 685, 0, 0, 5000);
            assertTrue(world.step().isGameOver());
            WorldView afterEnd = world.step();
            assertEquals(1, afterEnd.getTick());
            assertTrue(afterEnd.isGameOver());
            assertTrue(afterEnd.getEvents().isEmpty());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void lethalHitSkipsLaterCombatAndPropsButAlwaysCleansAndFinishes(boolean enemyBullet) {
        CoreWorld world = new CoreWorld(41L);
        world.useDifficulty(new MediumDifficultyRules());
        world.placeProp(PropSimpleFactory.Type.BLOOD, 256, 682);
        world.addHeroBullet(1, 10, -1, 0, 0); // 移动后越界失效，致命分支仍须清理。
        if (enemyBullet) {
            world.addMobEnemy(100, 100, 0, 1, 30);
            world.addHeroBullet(100, 102, 0, -1, 30);
            world.addEnemyBullet(256, 680, 0, 5, 5000);
        } else {
            world.addMobEnemy(256, 680, 0, 5, 30);
        }
        WorldView death = world.step();
        assertTrue(death.isGameOver());
        assertEquals(0, death.getScore());
        assertEquals(1, death.getProps().size()); // 致命分支跳过拾取，血包保留且未回血
        if (enemyBullet) {
            assertEquals(30, death.getEnemies().get(0).getHp());
            assertEquals(1, death.getHeroBullets().size()); // 越界弹已被清理，仅剩未结算的那发
            assertTrue(death.getEnemyBullets().isEmpty());
            assertEquals(Arrays.asList(WorldEventType.BULLET_HIT, WorldEventType.GAME_OVER),
                    death.getEvents().stream().map(WorldEvent::getType).collect(Collectors.toList()));
        } else {
            assertTrue(death.getHeroBullets().isEmpty());
            assertTrue(death.getEnemies().isEmpty());
            assertEquals(Arrays.asList(WorldEventType.GAME_OVER),
                    death.getEvents().stream().map(WorldEvent::getType).collect(Collectors.toList()));
        }
    }

    @Test
    void rejectedDifficultyRollsBackTickBeforeAnyGameStage() {
        int[] cycle = {14};
        AbstractDifficultyRules rules = new AbstractDifficultyRules() {
            @Override public Difficulty difficulty() { return Difficulty.HARD; }
            @Override protected int enemySpawnCycle(int step) { return 12; }
            @Override protected int heroShootCycle(int step) { return cycle[0]; }
            @Override protected int bossScoreInterval() { return 120; }
        };
        CoreWorld world = new CoreWorld(1L);
        world.useDifficulty(rules);
        cycle[0] = 0;
        assertThrows(IllegalArgumentException.class, world::step);
        assertEquals(0, world.getElapsedTicks());
    }

    @Test
    void nullWorldIsRejectedWithoutBindingRules() {
        AbstractDifficultyRules rules = new EasyDifficultyRules();
        assertThrows(IllegalArgumentException.class, () -> rules.apply(null));
        assertThrows(IllegalArgumentException.class, () -> rules.install(null));
        CoreWorld world = new CoreWorld(1L);
        world.useDifficulty(rules);
        assertEquals(1, world.step().getTick());
    }
}
