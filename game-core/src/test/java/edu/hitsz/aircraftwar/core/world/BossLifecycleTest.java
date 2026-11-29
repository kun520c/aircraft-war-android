package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BossLifecycleTest {
    @Test
    void bossAppearsOnceAfterTheScoreIntervalAndStaysUntilDefeated() {
        CoreWorld world = new CoreWorld(4L);
        world.setBossRules(true, 10, 180);
        world.addMobEnemy(40, 40, 0, 0, 30);
        world.addHeroBullet(40, 40, 0, 0, 30);

        WorldView kill = world.step();
        assertEquals(1, kill.getTick());
        assertEquals(10, kill.getScore());
        assertNull(kill.getBoss());
        assertEquals(1, kill.getEvents().size());
        assertEquals(WorldEventType.BULLET_HIT, kill.getEvents().get(0).getType());
        assertTrue(world.view().getEvents().isEmpty());

        WorldView spawned = world.step();
        assertEquals(2, spawned.getTick());
        assertEquals(EntityKind.BOSS_ENEMY, spawned.getBoss().getKind());
        assertEquals(180, spawned.getBoss().getHp());
        assertEquals(100, spawned.getBoss().getLocationY());
        assertEquals(1, spawned.getEvents().size());
        assertEquals(WorldEventType.BOSS_SPAWN, spawned.getEvents().get(0).getType());
        assertEquals(1, spawned.getEnemies().size());

        WorldView stillThere = world.step();
        assertTrue(stillThere.getEvents().isEmpty());
        assertEquals(180, stillThere.getBoss().getHp());
        assertEquals(1, stillThere.getEnemies().size());
        assertEquals(100, stillThere.getBoss().getLocationY());
    }

    @Test
    void bulletDefeatScoresOnceDropsThreePropsAndDoesNotEndTheMatch() {
        CoreWorld world = new CoreWorld(4L);
        world.setBossRules(true, 10, 180);
        world.placeBossEnemy(256, 100, 180);
        world.addHeroBullet(256, 100, 0, 0, 50);

        WorldView wounded = world.step();
        assertEquals(130, wounded.getBoss().getHp());
        assertEquals(0, wounded.getScore());
        assertEquals(1, wounded.getEvents().size());
        assertEquals(WorldEventType.BULLET_HIT, wounded.getEvents().get(0).getType());
        assertTrue(wounded.getProps().isEmpty());
        assertTrue(wounded.getHero().isValid());

        int bossX = wounded.getBoss().getLocationX();
        int bossY = wounded.getBoss().getLocationY();
        world.addHeroBullet(bossX, bossY, 0, 0, 200);
        WorldView defeated = world.step();
        // 100 分击毁奖励，外加 20 点经验升 1 级的 200 分。旧结算在记下次 Boss 分差之前加上升级分。
        assertEquals(300, defeated.getScore());
        assertNull(defeated.getBoss());
        assertTrue(defeated.getEnemies().isEmpty());
        assertEquals(3, defeated.getProps().size());
        assertEquals(3, defeated.getEvents().size());
        assertEquals(WorldEventType.BULLET_HIT, defeated.getEvents().get(0).getType());
        assertEquals(WorldEventType.BOMB, defeated.getEvents().get(1).getType());
        assertEquals(WorldEventType.BOSS_DEFEATED, defeated.getEvents().get(2).getType());
        assertEquals(2, defeated.getEvents().get(0).getEventId());
        assertEquals(3, defeated.getEvents().get(1).getEventId());
        assertEquals(4, defeated.getEvents().get(2).getEventId());
        assertTrue(!defeated.isGameOver());
        assertEquals(100, defeated.getProps().get(0).getLocationY());
        assertEquals(20, defeated.getProps().get(1).getLocationX() - defeated.getProps().get(0).getLocationX());
        assertEquals(20, defeated.getProps().get(2).getLocationX() - defeated.getProps().get(1).getLocationX());

        Random random = new Random(4L);
        random.nextDouble();
        PropSimpleFactory.Type[] pool = PropSimpleFactory.Type.values();
        for (int i = 0; i < 3; i++) {
            assertEquals(kind(pool[random.nextInt(pool.length)]), defeated.getProps().get(i).getKind());
        }

        WorldView quiet = world.step();
        assertTrue(quiet.getEvents().isEmpty());
        assertEquals(300, quiet.getScore());
        assertEquals(103, quiet.getProps().get(0).getLocationY());
        assertNull(quiet.getBoss());

        world.addMobEnemy(20, 20, 0, 0, 10);
        world.addHeroBullet(20, 20, 0, 0, 10);
        WorldView anotherKill = world.step();
        assertEquals(310, anotherKill.getScore());
        assertNull(anotherKill.getBoss());
        WorldView secondBoss = world.step();
        assertEquals(EntityKind.BOSS_ENEMY, secondBoss.getBoss().getKind());
        assertEquals(WorldEventType.BOSS_SPAWN, secondBoss.getEvents().get(0).getType());
    }

    @Test
    void rammingBossKillsTheHeroWithoutRewardOrDefeatEvent() {
        CoreWorld world = new CoreWorld(2L);
        world.setBossRules(true, 10, 180);
        world.placeBossEnemy(256, 100, 180);
        world.moveHero(256, 100);

        WorldView crashed = world.step();
        assertTrue(crashed.isGameOver());
        assertEquals(0, crashed.getScore());
        assertTrue(crashed.getProps().isEmpty());
        assertNull(crashed.getBoss());
        assertEquals(1, crashed.getEvents().size());
        assertEquals(WorldEventType.GAME_OVER, crashed.getEvents().get(0).getType());
        assertTrue(world.step().getEvents().isEmpty());
        assertEquals(0, world.view().getScore());
    }

    @Test
    void fullScreenAndDisabledRulesBlockTheEntrance() throws Exception {
        CoreWorld blocked = new CoreWorld(1L);
        blocked.setBossRules(true, 10, 180);
        for (int i = 0; i < 5; i++) {
            blocked.addMobEnemy(30 + i * 20, 20, 0, 0, 20);
        }
        Field score = CoreWorld.class.getDeclaredField("score");
        score.setAccessible(true);
        score.setInt(blocked, 50);
        assertNull(blocked.step().getBoss());

        CoreWorld disabled = new CoreWorld(1L);
        disabled.setBossRules(true, 10, 200);
        assertThrows(IllegalArgumentException.class, () -> disabled.setBossRules(false, 0, 200));
        disabled.setBossRules(false, 10, 200);
        score.setInt(disabled, 50);
        assertNull(disabled.step().getBoss());

        CoreWorld scaled = new CoreWorld(1L);
        scaled.setBossRules(true, 10, 200);
        scaled.setBossHpMultiplier(1.5);
        score.setInt(scaled, 10);
        WorldView boss = scaled.step();
        assertEquals(300, boss.getBoss().getHp());
        assertEquals(300, boss.getBoss().getMaxHp());
    }

    @Test
    void gameOverEventIsEmittedOnce() {
        CoreWorld world = new CoreWorld(1L);
        world.addEnemyBullet(256, 685, 0, 0, 5000);
        WorldView death = world.step();
        assertTrue(death.isGameOver());
        assertEquals(2, death.getEvents().size());
        assertEquals(WorldEventType.BULLET_HIT, death.getEvents().get(0).getType());
        assertEquals(WorldEventType.GAME_OVER, death.getEvents().get(1).getType());
        assertEquals(1, death.getTick());
        WorldView stopped = world.step();
        assertTrue(stopped.getEvents().isEmpty());
        assertEquals(1, stopped.getTick());
        assertTrue(stopped.isGameOver());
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
