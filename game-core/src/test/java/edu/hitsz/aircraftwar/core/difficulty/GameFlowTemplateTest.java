package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.WorldView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class GameFlowTemplateTest {
    static Stream<AbstractDifficultyRules> difficulties() {
        return Stream.of(new EasyDifficultyRules(), new MediumDifficultyRules(), new HardDifficultyRules());
    }

    private static List<String> fullOrder() {
        return Arrays.asList("active", "tick", "difficulty", "fire", "boss", "spawn", "heroShoot",
                "enemyShoot", "heroBullets", "enemyBullets", "hero", "enemies", "props",
                "enemyHits", "heroHits", "aircraftHits", "collect", "clean", "gameOver", "snapshot");
    }

    @ParameterizedTest
    @MethodSource("difficulties")
    void allThreeDifficultiesInheritTheSameFinalStageOrder(AbstractDifficultyRules rules) throws Exception {
        Method template = rules.getClass().getMethod("advanceFrame", AbstractDifficultyRules.Frame.class);
        assertSame(AbstractDifficultyRules.class, template.getDeclaringClass());
        assertTrue(Modifier.isFinal(template.getModifiers()));
        assertSame(AbstractDifficultyRules.class, rules.getClass().getSuperclass());
        RecordingFrame frame = new RecordingFrame();
        assertSame(frame.result, rules.advanceFrame(frame));
        assertSame(rules, frame.rules);
        assertEquals(fullOrder(), frame.calls);
    }

    @ParameterizedTest
    @ValueSource(strings = {"paused", "ended"})
    void inactiveFrameOnlyReadsGateAndSnapshot(String state) {
        RecordingFrame frame = new RecordingFrame();
        frame.paused = state.equals("paused");
        frame.ended = state.equals("ended");
        new EasyDifficultyRules().advanceFrame(frame);
        assertEquals(Arrays.asList("active", "snapshot"), frame.calls);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void lethalHitSkipsLaterCombatButAlwaysCleansAndFinishes(boolean enemyBullet) {
        RecordingFrame frame = new RecordingFrame();
        frame.lethalBullet = enemyBullet;
        frame.lethalAircraft = !enemyBullet;
        new MediumDifficultyRules().advanceFrame(frame);
        List<String> expected = new ArrayList<>(fullOrder());
        expected.remove("collect");
        if (enemyBullet) {
            expected.remove("heroHits");
            expected.remove("aircraftHits");
        }
        assertEquals(expected, frame.calls);
    }

    @Test
    void rejectedDifficultyRollsBackTickBeforeAnyGameStage() {
        RecordingFrame frame = new RecordingFrame();
        frame.rejectDifficulty = true;
        assertThrows(IllegalArgumentException.class, () -> new HardDifficultyRules().advanceFrame(frame));
        assertEquals(Arrays.asList("active", "tick", "difficulty", "rollback"), frame.calls);
    }

    @Test
    void executionBridgeDoesNotExposeWorldStagesOrAWorldContext() {
        assertTrue(Modifier.isAbstract(AbstractDifficultyRules.class.getModifiers()));
        assertTrue(Modifier.isFinal(CoreWorld.class.getModifiers()));
        for (Method stage : AbstractDifficultyRules.Frame.class.getDeclaredMethods()) {
            assertTrue(Modifier.isProtected(stage.getModifiers()), stage.toString());
        }
        for (Method api : CoreWorld.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(api.getModifiers())) continue;
            assertFalse(AbstractDifficultyRules.Frame.class.isAssignableFrom(api.getReturnType()), api.toString());
            for (Class<?> parameter : api.getParameterTypes()) {
                assertFalse(AbstractDifficultyRules.Frame.class.isAssignableFrom(parameter), api.toString());
            }
            if (api.getParameterCount() == 0 && fullOrder().contains(api.getName())) {
                fail("public stage: " + api);
            }
        }
        Class<?> bridge = Arrays.stream(CoreWorld.class.getDeclaredClasses())
                .filter(AbstractDifficultyRules.Frame.class::isAssignableFrom).findFirst().orElseThrow();
        assertTrue(Modifier.isPrivate(bridge.getModifiers()));
        assertTrue(Modifier.isFinal(bridge.getModifiers()));
    }

    @Test
    void nullContextIsRejectedWithoutBindingRules() {
        AbstractDifficultyRules rules = new EasyDifficultyRules();
        assertThrows(IllegalArgumentException.class, () -> rules.advanceFrame(null));
        CoreWorld world = new CoreWorld(1L);
        world.useDifficulty(rules);
        assertEquals(1, world.step().getTick());
    }

    /** 测试替身只记调用；不持有可执行的生产世界上下文，也无需公开阶段。 */
    private static final class RecordingFrame extends AbstractDifficultyRules.Frame {
        final List<String> calls = new ArrayList<>();
        final WorldView result = new CoreWorld(1L).view();
        AbstractDifficultyRules rules;
        boolean paused;
        boolean ended;
        boolean lethalBullet;
        boolean lethalAircraft;
        boolean rejectDifficulty;

        protected boolean isActive() { calls.add("active"); return !paused && !ended; }
        protected void beginTick() { calls.add("tick"); }
        protected void rollbackTick() { calls.add("rollback"); }
        protected void updateDifficulty(AbstractDifficultyRules value) {
            calls.add("difficulty");
            rules = value;
            if (rejectDifficulty) throw new IllegalArgumentException("test configuration");
        }
        protected void expireFire() { calls.add("fire"); }
        protected void spawnBoss() { calls.add("boss"); }
        protected void spawnEnemies() { calls.add("spawn"); }
        protected void shootHero() { calls.add("heroShoot"); }
        protected void shootEnemies() { calls.add("enemyShoot"); }
        protected void moveHeroBullets() { calls.add("heroBullets"); }
        protected void moveEnemyBullets() { calls.add("enemyBullets"); }
        protected void moveHero() { calls.add("hero"); }
        protected void moveEnemies() { calls.add("enemies"); }
        protected void moveProps() { calls.add("props"); }
        protected boolean resolveEnemyBulletHits() { calls.add("enemyHits"); return lethalBullet; }
        protected void resolveHeroBulletHits() { calls.add("heroHits"); }
        protected boolean resolveAircraftCollisions() { calls.add("aircraftHits"); return lethalAircraft; }
        protected void collectProps() { calls.add("collect"); }
        protected void cleanInvalidObjects() { calls.add("clean"); }
        protected void checkGameOver() { calls.add("gameOver"); }
        protected WorldView snapshot() { calls.add("snapshot"); return result; }
    }
}
