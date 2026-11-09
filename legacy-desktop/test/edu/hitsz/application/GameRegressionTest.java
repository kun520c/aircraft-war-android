package edu.hitsz.application;

import edu.hitsz.aircraft.*;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.bullet.*;
import edu.hitsz.factory.*;
import edu.hitsz.factory.PropSimpleFactory.Type;
import edu.hitsz.observer.GameObserver;
import edu.hitsz.prop.*;
import edu.hitsz.strategy.CircleShootStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class GameRegressionTest {
    private final List<Game> games = new ArrayList<>();
    private final HeroAircraft hero = HeroAircraft.getInstance();

    @AfterEach
    void stopGames() throws Exception {
        onEdt(() -> games.forEach(Game::stop));
    }

    @Test
    void factoriesAndStrategiesPreserveEveryFlightPattern() {
        List<AbstractAircraft> enemies = List.of(new MobEnemyFactory(20).createAircraft(250, 100),
                new EliteEnemyFactory(20).createAircraft(250, 100),
                new EliteEnemyPLUSFactory(20).createAircraft(250, 100),
                new SuperEliteEnemyFactory(20).createAircraft(250, 100),
                new BossEnemyFactory(20).createAircraft(250, 100));
        assertEquals(List.of(MobEnemy.class, EliteEnemy.class, EliteEnemyPLUS.class, SuperEliteEnemy.class,
                BossEnemy.class), enemies.stream().map(Object::getClass).collect(java.util.stream.Collectors.toList()));
        int[] counts = {0, 1, 2, 3, 20};
        for (int i = 0; i < counts.length; i++) {
            List<BaseBullet> bullets = enemies.get(i).shoot();
            assertEquals(counts[i], bullets.size());
            for (BaseBullet bullet : bullets) {
                assertInstanceOf(EnemyBullet.class, bullet);
                assertEquals(i == 4 ? 4 : 10, bullet.getPower());
                assertEquals(102, bullet.getLocationY());
            }
        }
        List<BaseBullet> dual = enemies.get(2).shoot();
        assertEquals(240, dual.get(0).getLocationX());
        assertEquals(260, dual.get(1).getLocationX());
        assertEquals(15, dual.get(0).getSpeedY());
        assertEquals(13, enemies.get(3).shoot().get(0).getSpeedY());
        List<BaseBullet> circle = enemies.get(4).shoot();
        assertEquals(5, circle.get(5).getSpeedY());
        assertEquals(-3, circle.get(15).getSpeedY());
    }

    @Test
    void simpleFactoryCreatesEachSupplyAtItsRequestedPosition() {
        List<Class<?>> classes = List.of(BloodSupply.class, FireSupply.class, SuperFireSupply.class,
                BombSupply.class, FrozenSupply.class);
        for (Type type : Type.values()) {
            AbstractProp prop = PropSimpleFactory.createProp(type, 100, 160);
            assertEquals(classes.get(type.ordinal()), prop.getClass());
            assertEquals(100, prop.getLocationX());
            prop.forward();
            assertEquals(163, prop.getLocationY());
        }
    }

    @Test
    void hitPathUsesEachAllowedDropPoolAndExactlyThreeForBoss() throws Exception {
        onEdt(() -> {
            DropRandom random = new DropRandom();
            Game game = track(new TestGame(random, new ManualScheduler(), System::nanoTime));
            assertDropPool(game, () -> new EliteEnemy(250, 100, 0, 10, 1),
                    Set.of(BloodSupply.class, FireSupply.class, SuperFireSupply.class));
            assertDropPool(game, () -> new EliteEnemyPLUS(250, 100, 2, 10, 1),
                    Set.of(BloodSupply.class, FireSupply.class, SuperFireSupply.class, BombSupply.class));
            assertDropPool(game, () -> new SuperEliteEnemy(250, 100, 1, 8, 1),
                    Set.of(BloodSupply.class, FireSupply.class, SuperFireSupply.class, BombSupply.class,
                            FrozenSupply.class));
            random.probability = 0.999;
            defeat(game, new EliteEnemy(250, 100, 0, 10, 1));
            assertTrue(props(game).isEmpty());
            defeat(game, new MobEnemy(250, 100, 0, 10, 1));
            assertTrue(props(game).isEmpty());
            defeat(game, new BossEnemy(5, 100, 2, 0, 1));
            assertEquals(3, props(game).size());
            assertEquals(3, props(game).stream().map(AbstractProp::getLocationX).distinct().count());
            assertTrue(props(game).stream().allMatch(prop -> prop.getLocationX() >= 20));
        });
    }

    @Test
    void bombPickupNotifiesOnlyLiveTargetsAndScoresOnlyNewDeaths() throws Exception {
        onEdt(() -> {
            Game game = track(new EasyGame());
            AbstractAircraft mob = new MobEnemy(100, 100, 0, 10, 25);
            AbstractAircraft elite = new EliteEnemy(100, 100, 0, 10, 25);
            AbstractAircraft elitePlus = new EliteEnemyPLUS(100, 100, 2, 10, 25);
            AbstractAircraft ace = new SuperEliteEnemy(100, 100, 1, 8, 25);
            AbstractAircraft boss = new BossEnemy(100, 100, 2, 0, 180);
            AbstractAircraft alreadyDead = new MobEnemy(100, 100, 0, 10, 25);
            alreadyDead.vanish();
            enemies(game).addAll(List.of(mob, elite, elitePlus, ace, boss, alreadyDead));
            EnemyBullet enemyBullet = new EnemyBullet(100, 100, 0, 5, 10);
            bullets(game, "enemyBullets").add(enemyBullet);
            BombSupply bomb = new BombSupply(hero.getLocationX(), hero.getLocationY(), 0, 3);
            props(game).add(bomb);

            collide(game);
            assertTrue(mob.notValid() && elite.notValid() && elitePlus.notValid() && enemyBullet.notValid());
            assertEquals(1, ace.getHp());
            assertFalse(ace.notValid());
            assertEquals(180, boss.getHp());
            assertEquals(30, field(game, "score"));
            assertTrue(bomb.notValid());
            assertEquals(1, props(game).size());
            assertTrue(((List<?>) get(AbstractProp.class, bomb, "observers")).isEmpty());
            collide(game);
            assertEquals(30, field(game, "score"));
        });
    }

    @Test
    void freezePickupExpiresByTypeAndRepeatedPickupExtendsWithoutSticking() throws Exception {
        onEdt(() -> {
            Game game = track(new EasyGame());
            AbstractAircraft mob = new MobEnemy(256, 100, 0, 1, 25);
            AbstractAircraft elite = new EliteEnemy(256, 100, 0, 2, 25);
            AbstractAircraft elitePlus = new EliteEnemyPLUS(256, 100, 2, 2, 25);
            AbstractAircraft ace = new SuperEliteEnemy(256, 100, 1, 4, 25);
            AbstractAircraft boss = new BossEnemy(256, 100, 2, 0, 180);
            EnemyBullet enemyBullet = new EnemyBullet(256, 100, 0, 5, 10);
            enemies(game).addAll(List.of(mob, elite, elitePlus, ace, boss));
            bullets(game, "enemyBullets").add(enemyBullet);
            pickUpFreeze(game);

            advance(elitePlus, 74);
            assertTrue(elitePlus.isFrozen());
            assertEquals(100, elitePlus.getLocationY());
            set(game, "enemyShootCounter", 23);
            invoke(game, "shootAction");
            assertEquals(24, bullets(game, "enemyBullets").size());
            advance(elitePlus, 1);
            assertFalse(elitePlus.isFrozen());
            assertEquals(100, elitePlus.getLocationY());
            advance(elitePlus, 1);
            assertEquals(102, elitePlus.getLocationY());

            advance(elite, 100);
            assertFalse(elite.isFrozen());
            assertEquals(100, elite.getLocationY());
            advance(enemyBullet, 125);
            assertFalse(enemyBullet.isFrozen());
            assertEquals(100, enemyBullet.getLocationY());
            advance(enemyBullet, 1);
            assertEquals(105, enemyBullet.getLocationY());

            advance(ace, 125);
            assertEquals(350, ace.getLocationY());
            assertFalse(ace.isSlowed());
            advance(ace, 1);
            assertEquals(354, ace.getLocationY());

            assertFalse(boss.isFrozen());
            assertFalse(boss.isSlowed());
            advance(mob, 300);
            assertTrue(mob.isFrozen());
            assertEquals(100, mob.getLocationY());

            pickUpFreeze(game);
            advance(elitePlus, 30);
            pickUpFreeze(game);
            advance(elitePlus, 74);
            assertTrue(elitePlus.isFrozen());
            advance(elitePlus, 1);
            assertFalse(elitePlus.isFrozen());
            assertEquals(102, elitePlus.getLocationY());
            set(game, "enemyShootCounter", 23);
            invoke(game, "shootAction");
            assertEquals(49, bullets(game, "enemyBullets").size());
        });
    }

    @Test
    void oneBulletCannotHitTwoEnemiesOrScoreTwice() throws Exception {
        onEdt(() -> {
            Game game = track(new EasyGame());
            AbstractAircraft first = new MobEnemy(250, 100, 0, 10, 30);
            AbstractAircraft second = new MobEnemy(250, 100, 0, 10, 30);
            enemies(game).addAll(List.of(first, second));
            HeroBullet bullet = new HeroBullet(250, 100, 0, -5, 30);
            bullets(game, "heroBullets").add(bullet);
            collide(game);
            collide(game);
            assertTrue(first.notValid());
            assertTrue(bullet.notValid());
            assertEquals(30, second.getHp());
            assertEquals(10, field(game, "score"));
        });
    }

    @Test
    void bodyCollisionWorksWithoutPlayerBulletsAndRetainsDashRule() throws Exception {
        onEdt(() -> {
            Game game = track(new EasyGame());
            AbstractAircraft first = new MobEnemy(hero.getLocationX(), hero.getLocationY(), 0, 10, 25);
            enemies(game).add(first);
            hero.startDash();
            collide(game);
            assertTrue(first.notValid());
            assertEquals(10, field(game, "score"));
            assertEquals(1200, hero.getHp());

            hero.resetForGame(1200);
            AbstractAircraft second = new MobEnemy(hero.getLocationX(), hero.getLocationY(), 0, 10, 25);
            enemies(game).add(second);
            props(game).add(new BloodSupply(hero.getLocationX(), hero.getLocationY(), 0, 3));
            collide(game);
            assertTrue(second.notValid());
            assertTrue(hero.notValid());
            assertEquals(0, hero.getHp());
        });
    }

    @Test
    void deadEnemiesCannotCollideAndLethalBulletCannotBeUndoneByHealing() throws Exception {
        onEdt(() -> {
            Game game = track(new EasyGame());
            AbstractAircraft enemy = new MobEnemy(hero.getLocationX(), hero.getLocationY(), 0, 10, 25);
            enemy.vanish();
            enemies(game).add(enemy);
            collide(game);
            assertEquals(1200, hero.getHp());
            EnemyBullet lethal = new EnemyBullet(hero.getLocationX(), hero.getLocationY(), 0, 5, 2000);
            bullets(game, "enemyBullets").add(lethal);
            props(game).add(new BloodSupply(hero.getLocationX(), hero.getLocationY(), 0, 3));
            collide(game);
            assertEquals(0, hero.getHp());
            assertFalse(props(game).get(0).notValid());
        });
    }

    @Test
    void healingSupplyCapsAtStartingHpWithoutRemovingUpgradeHp() throws Exception {
        onEdt(() -> {
            Game game = track(new EasyGame());
            hero.addExperience(20);
            assertEquals(1260, hero.getMaxHp());
            pickUp(game, new BloodSupply(hero.getLocationX(), hero.getLocationY(), 0, 3));
            assertEquals(1260, hero.getHp());
            hero.decreaseHp(70);
            pickUp(game, new BloodSupply(hero.getLocationX(), hero.getLocationY(), 0, 3));
            assertEquals(1200, hero.getHp());
            assertEquals(1260, hero.getMaxHp());
        });
    }

    @Test
    void singleInstanceIsFullyResetForNextRound() throws Exception {
        onEdt(() -> {
            Game easy = track(new EasyGame());
            hero.setLocation(100, 400);
            hero.addExperience(24);
            hero.setShootStrategy(new CircleShootStrategy(true));
            hero.startDash();
            advance(hero, 12);
            hero.decreaseHp(Integer.MAX_VALUE);
            easy.stop();

            track(new HardGame());
            assertSame(hero, HeroAircraft.getInstance());
            assertFalse(hero.notValid());
            assertFalse(hero.isInvincible());
            assertEquals(800, hero.getHp());
            assertEquals(800, hero.getMaxHp());
            assertEquals(0, hero.getLevel());
            assertEquals(0, hero.getExperience());
            assertEquals(30, hero.getPower());
            assertEquals(125, hero.getCooldownDuration());
            assertEquals(0, hero.getCooldownTicks());
            assertEquals(1, hero.shoot().size());
            assertEquals(Main.WINDOW_WIDTH / 2, hero.getLocationX());
            assertEquals(Main.WINDOW_HEIGHT - ImageManager.HERO_IMAGE.getHeight(), hero.getLocationY());
        });
    }

    @Test
    void fireResetUsesLatestPickupAndOnlyCountsUnpausedTime() throws Exception {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicLong clock = new AtomicLong();
        Game[] game = new Game[1];
        onEdt(() -> {
            game[0] = track(new TestGame(new Random(0), scheduler, clock::get));
            pickUp(game[0], new FireSupply(hero.getLocationX(), hero.getLocationY(), 0, 3));
            assertEquals(3, hero.shoot().size());
            clock.set(TimeUnit.SECONDS.toNanos(2));
            pickUp(game[0], new SuperFireSupply(hero.getLocationX(), hero.getLocationY(), 0, 3));
            assertEquals(20, hero.shoot().size());
            assertTrue(scheduler.jobs.get(0).isCancelled());
        });
        scheduler.tasks.get(0).run();
        onEdt(() -> {
            assertEquals(20, hero.shoot().size());
            clock.set(TimeUnit.SECONDS.toNanos(5));
            game[0].setPaused(true);
            assertTrue(scheduler.jobs.get(1).isCancelled());
        });
        scheduler.tasks.get(1).run();
        onEdt(() -> {
            assertEquals(20, hero.shoot().size());
            clock.set(TimeUnit.SECONDS.toNanos(50));
            game[0].setPaused(false);
            assertEquals(TimeUnit.SECONDS.toNanos(5), scheduler.lastDelay);
        });
        scheduler.tasks.get(2).run();
        onEdt(() -> assertEquals(1, hero.shoot().size()));
    }

    @Test
    void queuedOldRoundExpiryCannotReplaceNewRoundFire() throws Exception {
        ManualScheduler scheduler = new ManualScheduler();
        onEdt(() -> {
            Game oldGame = track(new TestGame(new Random(0), scheduler, System::nanoTime));
            pickUp(oldGame, new FireSupply(hero.getLocationX(), hero.getLocationY(), 0, 3));
            oldGame.stop();
            Game newGame = track(new TestGame(new Random(0), new ManualScheduler(), System::nanoTime));
            pickUp(newGame, new SuperFireSupply(hero.getLocationX(), hero.getLocationY(), 0, 3));
            assertTrue(scheduler.isShutdown());
        });
        scheduler.tasks.get(0).run();
        onEdt(() -> assertEquals(20, hero.shoot().size()));
    }

    @Test
    void pauseAndPaintingDoNotAdvanceSimulation() throws Exception {
        onEdt(() -> {
            Game game = track(new EasyGame());
            game.step();
            game.setPaused(true);
            BufferedImage image = new BufferedImage(512, 768, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            try {
                game.paint(graphics);
                game.paint(graphics);
            } finally {
                graphics.dispose();
            }
            game.step();
            assertEquals(1, game.elapsedTicks);
            assertEquals(1, field(game, "backGroundTop"));
            game.setPaused(false);
            game.step();
            assertEquals(2, game.elapsedTicks);
        });
    }

    @Test
    void difficultiesKeepTheirOwnParametersAndOnlyHardChangesShotCadence() throws Exception {
        onEdt(() -> {
            Game easy = track(new EasyGame());
            Game medium = track(new MediumGame());
            Game hard = track(new HardGame());
            assertEquals(List.of(4, 5, 7), List.of(easy.getEnemyMaxNumber(), medium.getEnemyMaxNumber(),
                    hard.getEnemyMaxNumber()));
            assertTrue(easy.getAceThreshold() < medium.getAceThreshold());
            assertTrue(medium.getAceThreshold() < hard.getAceThreshold());
            assertEquals(28, easy.getEnemySpawnCycle());
            assertEquals(20, medium.getEnemySpawnCycle());
            assertEquals(12, hard.getEnemySpawnCycle());
            easy.elapsedTicks = medium.elapsedTicks = hard.elapsedTicks = 750;
            assertEquals(28, easy.getEnemySpawnCycle());
            assertEquals(1, easy.getEnemyHpMultiplier());
            assertEquals(19, medium.getEnemySpawnCycle());
            assertEquals(1.1, medium.getEnemyHpMultiplier());
            assertEquals(1.05, medium.getEnemySpeedMultiplier());
            assertEquals(20, medium.getShootCycle());
            assertEquals(20, medium.getEnemyShootCycle());
            assertEquals(10, hard.getEnemySpawnCycle());
            assertEquals(13, hard.getShootCycle());
            assertEquals(13, hard.getEnemyShootCycle());
        });
    }

    @Test
    void realBossSpawnsRespectCapacityAndKeepMediumHpConstant() throws Exception {
        onEdt(() -> {
            Game easy = track(new EasyGame());
            set(easy, "score", 1000);
            easy.step();
            assertNull(field(easy, "activeBoss"));

            Game medium = track(new MediumGame());
            set(medium, "score", 100);
            medium.elapsedTicks = 1500;
            for (int i = 0; i < medium.getEnemyMaxNumber(); i++) {
                enemies(medium).add(new MobEnemy(100, 100, 0, 10, 30));
            }
            medium.step();
            assertNull(field(medium, "activeBoss"));
            enemies(medium).remove(0);
            medium.step();
            assertEquals(medium.getEnemyMaxNumber(), enemies(medium).size());
            assertEquals(180, ((BossEnemy) field(medium, "activeBoss")).getMaxHp());

            Game hard = track(new HardGame());
            set(hard, "score", 120);
            hard.step();
            assertEquals(250, ((BossEnemy) field(hard, "activeBoss")).getMaxHp());
            ((BossEnemy) field(hard, "activeBoss")).vanish();
            hard.step();
            hard.step();
            assertEquals(325, ((BossEnemy) field(hard, "activeBoss")).getMaxHp());
        });
    }

    @Test
    void difficultyProgressIsLoggedOnceAndFractionalSpeedAffectsActualMovement() throws Exception {
        onEdt(() -> {
            Game medium = track(new MediumGame());
            medium.elapsedTicks = 749;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            PrintStream original = System.out;
            try (PrintStream capture = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
                System.setOut(capture);
                medium.step();
                medium.step();
            } finally {
                System.setOut(original);
            }
            String log = bytes.toString(StandardCharsets.UTF_8);
            assertEquals(1, log.lines().count());
            assertTrue(log.contains("[MEDIUM]") && log.contains("30s") && log.contains("1.05"));
            AbstractAircraft enemy = new EliteEnemy(200, 100, 0, 10, 25);
            enemy.scaleSpeed(medium.getEnemySpeedMultiplier());
            advance(enemy, 2);
            assertEquals(121, enemy.getLocationY());
        });
    }

    private Game track(Game game) throws ReflectiveOperationException {
        games.add(game);
        ((List<?>) field(game, "observers")).clear();
        return game;
    }

    private static void advance(AbstractFlyingObject object, int steps) {
        for (int i = 0; i < steps; i++) object.forward();
    }

    private static void assertDropPool(Game game, java.util.function.Supplier<AbstractAircraft> enemy,
                                       Set<Class<?>> expected) throws Exception {
        Set<Class<?>> seen = new HashSet<>();
        for (int i = 0; i < expected.size(); i++) {
            defeat(game, enemy.get());
            assertEquals(1, props(game).size());
            seen.add(props(game).get(0).getClass());
        }
        assertEquals(expected, seen);
    }

    private static void defeat(Game game, AbstractAircraft enemy) throws Exception {
        enemies(game).clear();
        props(game).clear();
        bullets(game, "heroBullets").clear();
        enemies(game).add(enemy);
        bullets(game, "heroBullets").add(new HeroBullet(enemy.getLocationX(), enemy.getLocationY(), 0, -5, 30));
        collide(game);
        assertTrue(enemy.notValid());
    }

    private void pickUpFreeze(Game game) throws Exception {
        pickUp(game, new FrozenSupply(hero.getLocationX(), hero.getLocationY(), 0, 3));
    }

    private static void pickUp(Game game, AbstractProp prop) throws Exception {
        props(game).add(prop);
        collide(game);
        assertTrue(prop.notValid());
    }

    private static void collide(Game game) throws Exception {
        invoke(game, "crashCheckAction");
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractAircraft> enemies(Game game) throws ReflectiveOperationException {
        return (List<AbstractAircraft>) field(game, "enemyAircrafts");
    }

    @SuppressWarnings("unchecked")
    private static List<BaseBullet> bullets(Game game, String name) throws ReflectiveOperationException {
        return (List<BaseBullet>) field(game, name);
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractProp> props(Game game) throws ReflectiveOperationException {
        return (List<AbstractProp>) field(game, "props");
    }

    private static Object field(Game game, String name) throws ReflectiveOperationException {
        return get(Game.class, game, name);
    }

    private static Object get(Class<?> owner, Object object, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static void set(Game game, String name, int value) throws ReflectiveOperationException {
        Field field = Game.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setInt(game, value);
    }

    private static void invoke(Game game, String name) throws ReflectiveOperationException {
        Method method = Game.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(game);
    }

    private static void onEdt(org.junit.jupiter.api.function.Executable action) throws Exception {
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.execute();
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    private static final class TestGame extends Game {
        TestGame(Random random, ScheduledExecutorService scheduler, java.util.function.LongSupplier clock) {
            super(random, scheduler, clock);
        }

        @Override public String getDifficulty() { return "TEST"; }
        @Override protected double getEnemySpawnCycle() { return 1000; }
        @Override protected double getShootCycle() { return 1000; }
        @Override protected boolean hasBoss() { return false; }
        @Override protected int getBossScoreInterval() { return 100; }
    }

    private static final class DropRandom extends Random {
        private int draw;
        private double probability;

        @Override public double nextDouble() { return probability; }
        @Override public int nextInt(int bound) { return draw++ % bound; }
    }

    private static final class ManualScheduler extends ScheduledThreadPoolExecutor {
        private final List<Runnable> tasks = new ArrayList<>();
        private final List<ScheduledFuture<?>> jobs = new ArrayList<>();
        private long lastDelay;

        ManualScheduler() { super(1); }

        @Override
        public ScheduledFuture<?> schedule(Runnable task, long delay, TimeUnit unit) {
            tasks.add(task);
            lastDelay = unit.toNanos(delay);
            ScheduledFuture<?> future = super.schedule(() -> {}, 1, TimeUnit.DAYS);
            jobs.add(future);
            return future;
        }
    }
}
