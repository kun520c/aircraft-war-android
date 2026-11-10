package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DashProgressionTest {
    @Test
    void dashMovesUpThenRestoresAndStartsCooldownAfterInvulnerability() throws Exception {
        CoreWorld world = new CoreWorld(1L);
        world.startDash();
        int[] dashY = {660, 635, 610, 585, 560, 535};
        for (int i = 0; i < dashY.length; i++) {
            WorldView view = world.step();
            assertEquals(256, view.getHero().getLocationX());
            assertEquals(dashY[i], view.getHero().getLocationY());
            assertEquals(1000, view.getHero().getHp());
            if (i < dashY.length - 1) {
                world.moveHero(20, 20);
                assertEquals(256, world.view().getHero().getLocationX());
                assertEquals(dashY[i], world.view().getHero().getLocationY());
            }
        }
        HeroAircraft hero = hero(world);
        assertFalse(hero.isDashing());
        assertEquals(0, hero.getDashTicks());
        assertTrue(hero.isInvincible());
        assertTrue(hero.isPreRestoreInvincible());
        world.moveHero(100, 535);
        assertEquals(100, world.view().getHero().getLocationX());
        world.startDash();
        WorldView stillForward = world.step();
        assertEquals(100, stillForward.getHero().getLocationX());
        assertEquals(535, stillForward.getHero().getLocationY());
        WorldView restored = world.step();
        assertEquals(256, restored.getHero().getLocationX());
        assertEquals(685, restored.getHero().getLocationY());
        assertTrue(hero.isInvincible());
        assertFalse(hero.isPreRestoreInvincible());
        for (int i = 0; i < 3; i++) {
            world.step();
        }
        WorldView cooldownStarted = world.step();
        assertEquals(685, cooldownStarted.getHero().getLocationY());
        assertFalse(hero.isInvincible());
        assertEquals(125, hero.getCooldownTicks());
        world.step();
        assertEquals(124, hero.getCooldownTicks());
        world.startDash();
        assertEquals(0, hero.getDashTicks());
        world.setPaused(true);
        for (int i = 0; i < 10; i++) {
            world.step();
        }
        assertEquals(124, hero.getCooldownTicks());
        world.setPaused(false);

        CoreWorld low = new CoreWorld(1L);
        low.moveHero(256, 10);
        low.startDash();
        assertEquals(0, low.step().getHero().getLocationY());

        CoreWorld dead = new CoreWorld(1L);
        dead.addEnemyBullet(256, 685, 0, 0, 5000);
        WorldView death = dead.step();
        assertTrue(death.isGameOver());
        dead.startDash();
        assertEquals(685, dead.step().getHero().getLocationY());
        assertEquals(0, hero(dead).getDashTicks());
    }

    @Test
    void invulnerabilityDestroysOrdinaryEnemiesAndStillBlocksBoss() throws Exception {
        CoreWorld ram = new CoreWorld(2L);
        ram.setPropDropProbability(1);
        ram.addMobEnemy(256, 660, 0, 0, 30);
        ram.startDash();
        WorldView dashed = ram.step();
        assertTrue(dashed.getMobEnemies().isEmpty());
        assertEquals(10, dashed.getScore());
        assertTrue(dashed.getProps().isEmpty());
        assertEquals(1000, dashed.getHero().getHp());
        ram.addEnemyBullet(256, dashed.getHero().getLocationY(), 0, 0, 400);
        WorldView grazed = ram.step();
        assertTrue(grazed.getEnemyBullets().isEmpty());
        assertEquals(1000, grazed.getHero().getHp());

        CoreWorld boss = new CoreWorld(2L);
        boss.placeBossEnemy(256, 660, 180);
        boss.startDash();
        WorldView crashed = boss.step();
        assertTrue(crashed.isGameOver());
        assertEquals(0, crashed.getScore());
        assertEquals(180, crashed.getBoss().getHp());
        assertTrue(crashed.getHero().getHp() == 0);

        CoreWorld later = new CoreWorld(2L);
        later.startDash();
        for (int i = 0; i < 6; i++) {
            later.step();
        }
        later.addMobEnemy(256, 535, 0, 0, 20);
        WorldView removed = later.step();
        assertTrue(removed.getMobEnemies().isEmpty());
        assertEquals(10, removed.getScore());
        assertEquals(1000, removed.getHero().getHp());
        later.step();
        later.addMobEnemy(256, 685, 0, 0, 20);
        WorldView passed = later.step();
        assertEquals(1, passed.getMobEnemies().size());
        assertEquals(1000, passed.getHero().getHp());
        assertEquals(10, passed.getScore());
    }

    @Test
    void shotKillsScoreOnceDropByPoolAndLevelUpKeepsTheBloodCap() throws Exception {
        HeroAircraft hero = new HeroAircraft(0, 0, 1000);
        hero.decreaseHp(100);
        assertEquals(1, hero.addExperience(20));
        assertEquals(0, hero.getExperience());
        assertEquals(1, hero.getLevel());
        assertEquals(1060, hero.getMaxHp());
        assertEquals(960, hero.getHp());
        assertEquals(33, hero.getPower());
        assertEquals(120, hero.getCooldownDuration());
        assertEquals(1000, hero.getBloodCap());
        for (int i = 0; i < 20; i++) {
            hero.addExperience(hero.getExperienceToNextLevel());
        }
        assertEquals(21, hero.getLevel());
        assertEquals(25, hero.getCooldownDuration());
        assertEquals(30 + 21 * 3, hero.getPower());
        assertEquals(1000, hero.getBloodCap());

        CoreWorld mob = new CoreWorld(3L);
        mob.setPropDropProbability(1);
        mob.addMobEnemy(40, 40, 0, 0, 10);
        mob.addHeroBullet(40, 40, 0, 0, 10);
        mob.addHeroBullet(40, 40, 0, 0, 10);
        WorldView once = mob.step();
        assertEquals(10, once.getScore());
        assertTrue(once.getProps().isEmpty());
        assertEquals(2, hero(mob).getExperience());

        CoreWorld elite = new CoreWorld(8L);
        elite.setPropDropProbability(1);
        elite.placeEliteEnemy(200, 200, 20);
        elite.addHeroBullet(200, 210, 0, 0, 50);
        WorldView dropped = elite.step();
        assertEquals(10, dropped.getScore());
        assertEquals(1, dropped.getProps().size());
        assertEquals(200, dropped.getProps().get(0).getLocationX());
        assertEquals(210, dropped.getProps().get(0).getLocationY());
        Random random = new Random(8L);
        assertTrue(random.nextDouble() < 1);
        PropSimpleFactory.Type[] pool = {
                PropSimpleFactory.Type.BLOOD,
                PropSimpleFactory.Type.FIRE,
                PropSimpleFactory.Type.SUPER_FIRE
        };
        assertEquals(kind(pool[random.nextInt(pool.length)]), dropped.getProps().get(0).getKind());

        CoreWorld blocked = new CoreWorld(8L);
        blocked.setPropDropProbability(0);
        blocked.placeEliteEnemy(200, 200, 20);
        blocked.addHeroBullet(200, 210, 0, 0, 50);
        assertTrue(blocked.step().getProps().isEmpty());

        CoreWorld boss = new CoreWorld(4L);
        boss.placeBossEnemy(256, 100, 30);
        boss.addHeroBullet(256, 100, 0, 0, 30);
        WorldView defeated = boss.step();
        assertEquals(300, defeated.getScore());
        assertEquals(1, hero(boss).getLevel());
        assertEquals(33, hero(boss).getPower());
        assertEquals(1060, defeated.getHero().getMaxHp());
        assertEquals(1060, defeated.getHero().getHp());
        assertEquals(1000, hero(boss).getBloodCap());
        assertEquals(3, defeated.getProps().size());
    }

    private static HeroAircraft hero(CoreWorld world) throws Exception {
        Field field = CoreWorld.class.getDeclaredField("hero");
        field.setAccessible(true);
        return (HeroAircraft) field.get(world);
    }

    private static EntityKind kind(PropSimpleFactory.Type type) {
        switch (type) {
            case BLOOD:
                return EntityKind.BLOOD_SUPPLY;
            case FIRE:
                return EntityKind.FIRE_SUPPLY;
            case SUPER_FIRE:
                return EntityKind.SUPER_FIRE_SUPPLY;
            case BOMB:
                return EntityKind.BOMB_SUPPLY;
            case FROZEN:
                return EntityKind.FROZEN_SUPPLY;
            default:
                throw new AssertionError(type);
        }
    }
}
