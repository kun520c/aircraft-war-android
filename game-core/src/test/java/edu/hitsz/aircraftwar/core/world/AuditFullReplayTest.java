package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.difficulty.EasyDifficultyRules;
import edu.hitsz.aircraftwar.core.difficulty.HardDifficultyRules;
import edu.hitsz.aircraftwar.core.difficulty.MediumDifficultyRules;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import static org.junit.jupiter.api.Assertions.*;

/** 除逐步快照外还比较隐藏计数、余量、方向、火力状态与 Random 状态。 */
class AuditFullReplayTest {
    @ParameterizedTest
    @CsvSource({"EASY,1", "EASY,11", "EASY,20261111", "MEDIUM,1", "MEDIUM,11", "MEDIUM,20261111",
            "HARD,1", "HARD,11", "HARD,20261111"})
    void fullStateAndEventsReplayDespiteAnUnrelatedWorldConsumingExtraRandomness(Difficulty difficulty, long seed)
            throws Exception {
        AtomicLong clock = new AtomicLong();
        CoreWorld left = setup(difficulty, seed, clock);
        CoreWorld right = setup(difficulty, seed, clock);
        CoreWorld noisy = new CoreWorld(seed);
        EnumSet<WorldEventType> seen = EnumSet.noneOf(WorldEventType.class);
        boolean sawDash = false;
        for (int i = 0; i < 1600; i++) {
            clock.addAndGet(40_000_000L);
            input(left, i);
            input(right, i);
            WorldView a = left.step();
            // 第三局不断消耗初始方向及随机转向，不能影响另两局。
            noisy.placeSuperEliteEnemy(20, 760, 30);
            noisy.step();
            WorldView b = right.step();
            assertEquals(fingerprint(a), fingerprint(b), "snapshot at input " + i);
            assertEquals(fingerprint(left), fingerprint(right), "internal state at input " + i);
            sawDash |= a.getHeroStatus().isDashing();
            a.getEvents().forEach(e -> seen.add(e.getType()));
            assertEquals(a.getEnemies().stream().filter(e -> e.getKind()
                    == edu.hitsz.aircraftwar.core.entity.EntityKind.MOB_ENEMY).collect(java.util.stream.Collectors.toList()),
                    a.getMobEnemies());
            if (a.getBoss() != null) assertTrue(a.getEnemies().contains(a.getBoss()));
        }
        assertEquals(1552, left.getElapsedTicks()); // 1600次输入扣除48次暂停步，跨越两次递进。
        assertFalse(left.isGameOver());
        assertTrue(sawDash);
        assertTrue(left.view().getHeroStatus().getLevel() > 0);
        assertEquals(difficulty == Difficulty.EASY ? 24 : difficulty == Difficulty.MEDIUM ? 20 : 16,
                left.getHeroShootCycle());
        assertEquals(difficulty == Difficulty.EASY ? 24 : difficulty == Difficulty.MEDIUM ? 18 : 12,
                left.getEnemyShootCycle());
        assertTrue(seen.containsAll(EnumSet.of(WorldEventType.BULLET_HIT,
                WorldEventType.PROP_COLLECTED, WorldEventType.BOMB)));
        if (difficulty == Difficulty.EASY) {
            assertFalse(seen.contains(WorldEventType.BOSS_SPAWN));
            assertEquals(0, left.getBossSpawnCount());
        } else {
            assertTrue(seen.containsAll(EnumSet.of(WorldEventType.BOSS_SPAWN, WorldEventType.BOSS_DEFEATED)));
        }
        assertNotEquals(fingerprint(noisy), fingerprint(left));

        left.setPaused(false);
        right.setPaused(false);
        assertFalse(left.view().getHeroStatus().isInvincible());
        EntityView hero = left.view().getHero();
        left.addEnemyBullet(hero.getLocationX(), hero.getLocationY(), 0, 0, Integer.MAX_VALUE);
        right.addEnemyBullet(hero.getLocationX(), hero.getLocationY(), 0, 0, Integer.MAX_VALUE);
        clock.addAndGet(40_000_000L);
        WorldView ended = left.step();
        assertEquals(fingerprint(ended), fingerprint(right.step()));
        assertTrue(ended.isGameOver());
        assertEquals(WorldEventType.GAME_OVER, ended.getEvents().get(ended.getEvents().size() - 1).getType());
        for (int i = 0; i < 20; i++) {
            clock.addAndGet(40_000_000L);
            // 时钟推进不是世界状态变更；在同一时间基准下核对终局不再产生副作用。
            String terminalState = fingerprint(left);
            assertTrue(left.step().getEvents().isEmpty());
            assertTrue(right.step().getEvents().isEmpty());
            assertEquals(terminalState, fingerprint(left));
            assertEquals(fingerprint(left), fingerprint(right));
        }
    }

    private static CoreWorld setup(Difficulty difficulty, long seed, AtomicLong clock) {
        CoreWorld world = new CoreWorld(seed);
        world.setTimeSource(clock::get);
        switch (difficulty) {
            case EASY: world.useDifficulty(new EasyDifficultyRules()); break;
            case MEDIUM: world.useDifficulty(new MediumDifficultyRules()); break;
            case HARD: world.useDifficulty(new HardDifficultyRules()); break;
            default: throw new AssertionError(difficulty);
        }
        world.setHeroHitPoints(1_000_000);
        return world;
    }

    private static void input(CoreWorld world, int i) {
        world.setPaused(i % 100 >= 97);
        if (world.isPaused()) return;
        world.moveHero(256 + (i % 15), 730);
        if (i % 151 == 0) world.startDash();
        if (i % 7 == 0) {
            world.placeEliteEnemy(80, 80, 30);
            world.addHeroBullet(80, 90, 0, 0, 30);
        }
        if (i % 40 == 0) {
            EntityView hero = world.view().getHero();
            world.placeProp(PropSimpleFactory.Type.values()[(i / 40) % 5],
                    hero.getLocationX(), hero.getLocationY() - 3);
        }
        EntityView boss = world.view().getBoss();
        if (boss != null && i % 13 == 0) {
            world.addHeroBullet(boss.getLocationX(), boss.getLocationY(), 0, 0, 10000);
        }
    }

    private static String fingerprint(Object value) throws Exception {
        StringBuilder out = new StringBuilder();
        append(value, out, new IdentityHashMap<>());
        return out.toString();
    }

    private static void append(Object value, StringBuilder out, IdentityHashMap<Object, Integer> seen)
            throws Exception {
        if (value == null || value instanceof Number || value instanceof Boolean || value instanceof Enum<?>) {
            out.append(value).append(';');
            return;
        }
        if (seen.containsKey(value)) { out.append("ref:").append(seen.get(value)); return; }
        seen.put(value, seen.size());
        if (value instanceof Random) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream stream = new ObjectOutputStream(bytes)) { stream.writeObject(value); }
            out.append(Base64.getEncoder().encodeToString(bytes.toByteArray()));
        } else if (value instanceof LongSupplier) {
            out.append("clock:").append(((LongSupplier) value).getAsLong());
        } else if (value instanceof Iterable<?>) {
            out.append('[');
            for (Object item : (Iterable<?>) value) append(item, out, seen);
            out.append(']');
        } else {
            out.append(value.getClass().getName()).append('{');
            List<Field> fields = new ArrayList<>();
            for (Class<?> type = value.getClass(); type != Object.class; type = type.getSuperclass()) {
                for (Field f : type.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers())) fields.add(f);
            }
            fields.sort(Comparator.comparing(f -> f.getDeclaringClass().getName() + "." + f.getName()));
            for (Field field : fields) {
                field.setAccessible(true);
                out.append(field.getName()).append('=');
                append(field.get(value), out, seen);
            }
            out.append('}');
        }
    }
}
