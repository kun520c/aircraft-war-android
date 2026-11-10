package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.factory.AircraftFactory;
import edu.hitsz.aircraftwar.core.factory.BossEnemyFactory;
import edu.hitsz.aircraftwar.core.factory.EliteEnemyFactory;
import edu.hitsz.aircraftwar.core.factory.EliteEnemyPLUSFactory;
import edu.hitsz.aircraftwar.core.factory.SuperEliteEnemyFactory;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EliteAndBossAircraftTest {
    @Test
    void factoriesCreateIndependentAircraftWithLegacySpeedAndHitPoints() {
        EliteEnemy elite = (EliteEnemy) new EliteEnemyFactory().createAircraft(15, 25);
        EliteEnemy explicitElite = (EliteEnemy) new EliteEnemyFactory(44).createAircraft(16, 26);
        assertEquals(EntityKind.ELITE_ENEMY, elite.getKind());
        assertEquals(105, elite.getWidth());
        assertEquals(68, elite.getHeight());
        assertEquals(15, elite.getLocationX());
        assertEquals(25, elite.getLocationY());
        assertEquals(30, elite.getHp());
        assertEquals(30, elite.getMaxHp());
        assertEquals(0, elite.getSpeedX());
        assertEquals(10, elite.getSpeedY());
        assertEquals(44, explicitElite.getHp());
        elite.forward();
        assertEquals(15, elite.getLocationX());
        assertEquals(35, elite.getLocationY());
        assertEquals(26, explicitElite.getLocationY());

        ScriptedRandom random = new ScriptedRandom(0.9);
        EliteEnemyPLUS plus = (EliteEnemyPLUS) new EliteEnemyPLUSFactory(random).createAircraft(20, 30);
        assertEquals(EntityKind.ELITE_ENEMY_PLUS, plus.getKind());
        assertEquals(105, plus.getWidth());
        assertEquals(68, plus.getHeight());
        assertEquals(30, plus.getHp());
        assertEquals(2, plus.getSpeedX());
        assertEquals(10, plus.getSpeedY());
        assertEquals(1, plus.getMoveDirection());
        assertEquals(55, new EliteEnemyPLUSFactory(55, new ScriptedRandom(0.1)).createAircraft(1, 2).getHp());

        SuperEliteEnemy ace = (SuperEliteEnemy) new SuperEliteEnemyFactory(new ScriptedRandom(0.1)).createAircraft(8, 9);
        assertEquals(EntityKind.SUPER_ELITE_ENEMY, ace.getKind());
        assertEquals(100, ace.getWidth());
        assertEquals(83, ace.getHeight());
        assertEquals(1, ace.getSpeedX());
        assertEquals(8, ace.getSpeedY());
        assertEquals(-1, ace.getMoveDirection());
        assertEquals(70, new SuperEliteEnemyFactory(70, new ScriptedRandom(0.9)).createAircraft(1, 2).getHp());

        BossEnemy boss = (BossEnemy) new BossEnemyFactory(new ScriptedRandom(0.9)).createAircraft(200, 100);
        assertEquals(EntityKind.BOSS_ENEMY, boss.getKind());
        assertEquals(300, boss.getWidth());
        assertEquals(200, boss.getHeight());
        assertEquals(180, boss.getHp());
        assertEquals(180, boss.getMaxHp());
        assertEquals(2, boss.getSpeedX());
        assertEquals(0, boss.getSpeedY());
        assertEquals(4, boss.getPower());
        assertEquals(3, boss.getPropDropCount());
        assertEquals(250, new BossEnemyFactory(250, new ScriptedRandom(0.2)).createAircraft(1, 2).getHp());
    }

    @Test
    void nonPositiveHitPointsAndMissingRandomAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new EliteEnemyFactory(0));
        assertThrows(IllegalArgumentException.class, () -> new EliteEnemyPLUSFactory(-1, new Random(1)));
        assertThrows(IllegalArgumentException.class, () -> new SuperEliteEnemyFactory(0, new Random(1)));
        assertThrows(IllegalArgumentException.class, () -> new BossEnemyFactory(-4, new Random(1)));
        assertThrows(IllegalArgumentException.class, () -> new EliteEnemyPLUSFactory(30, null));
        assertThrows(IllegalArgumentException.class, () -> new SuperEliteEnemyFactory(null));
        assertThrows(IllegalArgumentException.class, () -> new BossEnemyFactory(null));
    }

    @Test
    void factoriesDoNotReuseOrExposeAircraft() throws Exception {
        Random shared = new Random(7);
        for (AircraftFactory factory : new AircraftFactory[] {
                new EliteEnemyFactory(40),
                new EliteEnemyPLUSFactory(40, shared),
                new SuperEliteEnemyFactory(40, shared),
                new BossEnemyFactory(40, shared)
        }) {
            AbstractAircraft first = factory.createAircraft(30, 40);
            AbstractAircraft second = factory.createAircraft(30, 40);
            assertNotSame(first, second);
            first.decreaseHp(5);
            first.setLocation(1, 2);
            assertEquals(35, first.getHp());
            assertEquals(40, second.getHp());
            assertEquals(30, second.getLocationX());
            assertEquals(40, second.getLocationY());
            for (Field field : factory.getClass().getDeclaredFields()) {
                assertTrue(Modifier.isPrivate(field.getModifiers()), field.getName());
                assertFalse(AbstractAircraft.class.isAssignableFrom(field.getType()), field.getName());
            }
        }
    }

    @Test
    void eachAircraftKeepsItsOwnShootPattern() {
        EliteEnemy elite = (EliteEnemy) new EliteEnemyFactory().createAircraft(100, 200);
        List<Bullet> straight = elite.shoot();
        assertEquals(1, straight.size());
        assertEquals(EntityKind.ENEMY_BULLET, straight.get(0).getKind());
        assertEquals(100, straight.get(0).getLocationX());
        assertEquals(202, straight.get(0).getLocationY());
        assertEquals(0, straight.get(0).getSpeedX());
        assertEquals(15, straight.get(0).getSpeedY());
        assertEquals(10, straight.get(0).getPower());

        EliteEnemyPLUS plus = (EliteEnemyPLUS) new EliteEnemyPLUSFactory(new ScriptedRandom(0.9))
                .createAircraft(100, 200);
        List<Bullet> pair = plus.shoot();
        assertEquals(2, pair.size());
        assertEquals(90, pair.get(0).getLocationX());
        assertEquals(110, pair.get(1).getLocationX());
        assertEquals(15, pair.get(0).getSpeedY());

        SuperEliteEnemy ace = (SuperEliteEnemy) new SuperEliteEnemyFactory(new ScriptedRandom(0.9))
                .createAircraft(100, 200);
        List<Bullet> fan = ace.shoot();
        assertEquals(3, fan.size());
        assertEquals(-2, fan.get(0).getSpeedX());
        assertEquals(0, fan.get(1).getSpeedX());
        assertEquals(2, fan.get(2).getSpeedX());
        assertEquals(90, fan.get(0).getLocationX());
        assertEquals(100, fan.get(1).getLocationX());
        assertEquals(110, fan.get(2).getLocationX());

        BossEnemy boss = (BossEnemy) new BossEnemyFactory(new ScriptedRandom(0.9)).createAircraft(100, 200);
        List<Bullet> ring = boss.shoot();
        assertEquals(20, ring.size());
        assertEquals(4, ring.get(0).getPower());
        assertEquals(4, ring.get(19).getPower());
        assertEquals(202, ring.get(0).getLocationY());
        assertTrue(new MobEnemy(1, 2, 0, 1, 30).shoot().isEmpty());
    }

    @Test
    void eliteBouncesWhileElitePlusClampsToTheInnerEdge() {
        EliteEnemy bouncing = new EliteEnemy(509, 10, 3, 0, 20);
        bouncing.forward();
        assertEquals(512, bouncing.getLocationX());
        bouncing.forward();
        assertEquals(509, bouncing.getLocationX());

        EliteEnemy outside = new EliteEnemy(1, 10, -3, 0, 20);
        outside.forward();
        assertEquals(-2, outside.getLocationX());
        outside.forward();
        assertEquals(1, outside.getLocationX());

        EliteEnemyPLUS clamped = new EliteEnemyPLUS(511, 10, 3, 0, 20, new ScriptedRandom(0.9));
        clamped.forward();
        assertEquals(511, clamped.getLocationX());
        assertEquals(-1, clamped.getMoveDirection());
        clamped.forward();
        assertEquals(508, clamped.getLocationX());

        EliteEnemyPLUS left = new EliteEnemyPLUS(1, 10, 3, 0, 20, new ScriptedRandom(0.5));
        assertEquals(-1, left.getMoveDirection());
        left.forward();
        assertEquals(1, left.getLocationX());
        assertEquals(1, left.getMoveDirection());
        left.forward();
        assertEquals(4, left.getLocationX());
    }

    @Test
    void frozenSnakeEnemyDoesNotTurnClampOrFallOffTheBottom() {
        EliteEnemyPLUS plus = new EliteEnemyPLUS(0, LogicField.HEIGHT, 2, 10, 30, new ScriptedRandom(0.5));
        assertEquals(-1, plus.getMoveDirection());
        plus.freeze(1);
        plus.forward();
        assertEquals(0, plus.getLocationX());
        assertEquals(LogicField.HEIGHT, plus.getLocationY());
        assertEquals(-1, plus.getMoveDirection());
        assertEquals(0, plus.getDirectionChangeCounter());
        assertFalse(plus.notValid());
        assertFalse(plus.isFrozen());

        plus.forward();
        assertTrue(plus.notValid());

        EliteEnemy elite = new EliteEnemy(10, LogicField.HEIGHT, 0, 0, 30);
        elite.freeze(5);
        elite.forward();
        assertTrue(elite.notValid());
    }

    @Test
    void sameSeedReplaysSnakeMotionAndSeparateRandomsStayIsolated() {
        List<Integer> first = tracePlus(88L);
        List<Integer> second = tracePlus(88L);
        assertEquals(first, second);

        EliteEnemyPLUS left = plusFromSeed(88L);
        EliteEnemyPLUS right = plusFromSeed(88L);
        for (int i = 0; i < 35; i++) {
            left.forward();
            right.forward();
        }
        assertEquals(left.getLocationX(), right.getLocationX());
        assertEquals(left.getLocationY(), right.getLocationY());
        assertEquals(left.getMoveDirection(), right.getMoveDirection());
        right.decreaseHp(4);
        assertEquals(33, left.getHp());
        assertEquals(29, right.getHp());
    }

    @Test
    void fractionalRemainderAccumulatesAcrossSteps() {
        EliteEnemyPLUS plus = new EliteEnemyPLUS(50, 20, 2, 10, 30, new ScriptedRandom(0.9));
        plus.scaleSpeed(0.3);
        plus.forward();
        assertEquals(50, plus.getLocationX());
        assertEquals(23, plus.getLocationY());
        plus.forward();
        assertEquals(51, plus.getLocationX());
        assertEquals(26, plus.getLocationY());
    }

    @Test
    void directionRollUsesStrictLegacyThresholds() {
        EliteEnemyPLUS stays = new EliteEnemyPLUS(100, 10, 2, 0, 30, new ScriptedRandom(0.9, 0.4));
        for (int i = 0; i < 30; i++) {
            stays.forward();
        }
        assertEquals(1, stays.getMoveDirection());
        assertEquals(0, stays.getDirectionChangeCounter());

        EliteEnemyPLUS turns = new EliteEnemyPLUS(100, 10, 2, 0, 30, new ScriptedRandom(0.9, 0.39));
        for (int i = 0; i < 30; i++) {
            turns.forward();
        }
        assertEquals(-1, turns.getMoveDirection());
    }

    @Test
    void bombAndFreezeFollowEachEnemyType() {
        MobEnemy mob = new MobEnemy(10, 20, 0, 5, 30);
        mob.onBomb();
        assertTrue(mob.notValid());
        MobEnemy frozenMob = new MobEnemy(10, 20, 0, 5, 30);
        frozenMob.onFreeze();
        for (int i = 0; i < 1000; i++) {
            frozenMob.forward();
        }
        assertTrue(frozenMob.isFrozen());
        assertEquals(10, frozenMob.getLocationX());
        assertEquals(20, frozenMob.getLocationY());

        EliteEnemy elite = new EliteEnemy(40, 50, 0, 10, 80);
        elite.onBomb();
        assertTrue(elite.notValid());
        EliteEnemy chilled = new EliteEnemy(40, 50, 0, 10, 80);
        chilled.onFreeze();
        for (int i = 0; i < 100; i++) {
            chilled.forward();
        }
        assertFalse(chilled.isFrozen());
        assertEquals(50, chilled.getLocationY());
        chilled.forward();
        assertEquals(60, chilled.getLocationY());

        EliteEnemyPLUS plus = new EliteEnemyPLUS(40, 50, 2, 10, 90, new ScriptedRandom(0.9));
        plus.onBomb();
        assertTrue(plus.notValid());
        EliteEnemyPLUS held = new EliteEnemyPLUS(40, 50, 2, 10, 90, new ScriptedRandom(0.9));
        held.onFreeze();
        for (int i = 0; i < 75; i++) {
            held.forward();
        }
        assertEquals(0, held.getDirectionChangeCounter());
        assertEquals(40, held.getLocationX());
        assertFalse(held.isFrozen());
        held.forward();
        assertEquals(1, held.getDirectionChangeCounter());

        SuperEliteEnemy ace = new SuperEliteEnemy(100, 0, 1, 8, 100, repeated(0.9, 8));
        ace.onBomb();
        assertEquals(40, ace.getHp());
        assertFalse(ace.notValid());
        SuperEliteEnemy barely = new SuperEliteEnemy(100, 0, 1, 8, 61, new ScriptedRandom(0.9));
        barely.onBomb();
        assertEquals(1, barely.getHp());
        assertFalse(barely.notValid());
        SuperEliteEnemy exact = new SuperEliteEnemy(100, 0, 1, 8, 60, new ScriptedRandom(0.9));
        exact.onBomb();
        assertEquals(1, exact.getHp());
        SuperEliteEnemy one = new SuperEliteEnemy(100, 0, 1, 8, 1, new ScriptedRandom(0.9));
        one.onBomb();
        assertEquals(1, one.getHp());
        assertFalse(one.notValid());
        SuperEliteEnemy dead = new SuperEliteEnemy(100, 0, 1, 8, 30, new ScriptedRandom(0.9));
        dead.decreaseHp(30);
        dead.onBomb();
        assertEquals(0, dead.getHp());
        assertTrue(dead.notValid());

        SuperEliteEnemy slowed = new SuperEliteEnemy(100, 0, 1, 8, 80, repeated(0.9, 8));
        slowed.onFreeze();
        assertTrue(slowed.isSlowed());
        assertFalse(slowed.isFrozen());
        for (int i = 0; i < 125; i++) {
            slowed.forward();
        }
        assertEquals(162, slowed.getLocationX());
        assertEquals(500, slowed.getLocationY());
        assertFalse(slowed.isSlowed());
        slowed.forward();
        assertEquals(163, slowed.getLocationX());
        assertEquals(508, slowed.getLocationY());

        BossEnemy boss = new BossEnemy(80, 90, 2, 0, 180, new ScriptedRandom(0.9));
        boss.onBomb();
        boss.onFreeze();
        assertEquals(180, boss.getHp());
        assertFalse(boss.isFrozen());
        assertFalse(boss.isSlowed());
        assertFalse(boss.notValid());
    }

    @Test
    void bossMovesLaterallyAndIgnoresFreezeScaleAndTheBottomEdge() {
        BossEnemy boss = new BossEnemy(100, 760, 2, 0, 180, new ScriptedRandom(0.9, 0.14));
        boss.scaleSpeed(10);
        boss.freeze(5);
        for (int i = 0; i < 39; i++) {
            boss.forward();
        }
        assertEquals(178, boss.getLocationX());
        assertEquals(760, boss.getLocationY());
        assertEquals(1, boss.getMoveDirection());
        assertTrue(boss.isFrozen());
        boss.forward();
        assertEquals(176, boss.getLocationX());
        assertEquals(-1, boss.getMoveDirection());
        assertEquals(0, boss.getDirectionChangeCounter());
        assertFalse(boss.notValid());

        BossEnemy straight = new BossEnemy(100, 80, 2, 0, 180, new ScriptedRandom(0.9, 0.15));
        for (int i = 0; i < 40; i++) {
            straight.forward();
        }
        assertEquals(180, straight.getLocationX());
        assertEquals(1, straight.getMoveDirection());

        BossEnemy rightEdge = new BossEnemy(511, 40, 2, 0, 100, new ScriptedRandom(0.9));
        rightEdge.forward();
        assertEquals(511, rightEdge.getLocationX());
        assertEquals(-1, rightEdge.getMoveDirection());
        rightEdge.forward();
        assertEquals(509, rightEdge.getLocationX());

        BossEnemy leftEdge = new BossEnemy(0, 40, 2, 0, 100, new ScriptedRandom(0.5));
        leftEdge.forward();
        assertEquals(1, leftEdge.getLocationX());
        assertEquals(1, leftEdge.getMoveDirection());
    }

    private static List<Integer> tracePlus(long seed) {
        EliteEnemyPLUS enemy = plusFromSeed(seed);
        List<Integer> trace = new java.util.ArrayList<>();
        trace.add(enemy.getLocationX());
        trace.add(enemy.getMoveDirection());
        for (int i = 0; i < 45; i++) {
            enemy.forward();
            trace.add(enemy.getLocationX());
            trace.add(enemy.getLocationY());
            trace.add(enemy.getMoveDirection());
        }
        return trace;
    }

    private static EliteEnemyPLUS plusFromSeed(long seed) {
        return new EliteEnemyPLUS(120, 40, 2, 10, 33, new Random(seed));
    }

    private static ScriptedRandom repeated(double value, int count) {
        double[] values = new double[count];
        for (int i = 0; i < count; i++) {
            values[i] = value;
        }
        return new ScriptedRandom(values);
    }

    private static final class ScriptedRandom extends Random {
        private final Queue<Double> values = new ArrayDeque<>();

        private ScriptedRandom(double... script) {
            for (double value : script) {
                values.add(value);
            }
        }

        @Override
        public double nextDouble() {
            if (values.isEmpty()) {
                throw new AssertionError("unexpected random draw");
            }
            return values.remove();
        }
    }
}
