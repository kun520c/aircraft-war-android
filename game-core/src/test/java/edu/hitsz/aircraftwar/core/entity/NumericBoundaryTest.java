package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.EnemySpawnProfile;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Field;
import static org.junit.jupiter.api.Assertions.*;

class NumericBoundaryTest {
    @Test
    void healingUsesWideAdditionBeforeClamping() {
        HeroAircraft hero = new HeroAircraft(256, 685, Integer.MAX_VALUE);
        hero.decreaseHp(10);
        hero.increaseHp(Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, hero.getHp());
        assertFalse(hero.notValid());
    }

    @Test
    void largeExperienceRewardsKeepTheExactRemainderAcrossCalls() {
        HeroAircraft hero = new HeroAircraft(256, 685, 1000);
        hero.addExperience(19);
        hero.addExperience(Integer.MAX_VALUE);
        hero.addExperience(Integer.MAX_VALUE);
        long spent = 5L * hero.getLevel() * hero.getLevel() + 15L * hero.getLevel();
        assertEquals(19L + 2L * Integer.MAX_VALUE, spent + hero.getExperience());
        assertTrue(hero.getExperience() >= 0);
        assertTrue(hero.getExperience() < hero.getExperienceToNextLevel());
    }

    @Test
    void levelingNearTheIntegerLimitKeepsPositiveHealth() {
        HeroAircraft hero = new HeroAircraft(256, 685, Integer.MAX_VALUE - 10);
        hero.addExperience(20);
        assertEquals(Integer.MAX_VALUE, hero.getMaxHp());
        assertEquals(Integer.MAX_VALUE, hero.getHp());
        assertEquals(33, hero.getPower());
    }

    @Test
    void invalidHpScalingCannotCreateALiveZeroHpAircraft() {
        MobEnemy enemy = new MobEnemy(10, 10, 0, 0, 30);
        for (double factor : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY, 0.001}) {
            assertThrows(IllegalArgumentException.class, () -> enemy.scaleHp(factor));
            assertEquals(30, enemy.getHp());
            assertEquals(30, enemy.getMaxHp());
        }
    }

    @Test
    void invalidSpawnScalingIsRejectedBeforeAnySpawnOrConfigChange() {
        CoreWorld world = new CoreWorld(1L);
        world.setEnemySpawnProfile(new EnemySpawnProfile(5, 30, 30, 30, 30, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> world.setEnemySpawnMultipliers(0.001, 1));
        assertThrows(IllegalArgumentException.class, () -> world.setBossHpMultiplier(0.001));
        assertEquals(1.0, world.getEnemyHpMultiplier());
        assertEquals(1.0, world.getBossHpMultiplier());
        assertTrue(world.view().getEnemies().isEmpty());
    }

    @Test
    void scoreCannotWrapAndMakeSnapshotConstructionFailAfterAKill() throws Exception {
        CoreWorld world = new CoreWorld(1L);
        Field score = CoreWorld.class.getDeclaredField("score");
        score.setAccessible(true);
        score.setInt(world, Integer.MAX_VALUE - 5);
        world.addMobEnemy(50, 50, 0, 0, 10);
        world.addHeroBullet(50, 50, 0, 0, 10);
        assertEquals(Integer.MAX_VALUE, world.step().getScore());
    }

    @Test
    void aFullEnemySlotCannotOverflowTheReadySpawnCounter() throws Exception {
        CoreWorld world = new CoreWorld(1L);
        world.setEnemySpawnProfile(new EnemySpawnProfile(1, 30, 30, 30, 30, 0, 0, 0));
        world.setEnemySpawnCycle(2);
        world.addMobEnemy(50, 50, 0, 0, 10);
        Field counter = CoreWorld.class.getDeclaredField("enemySpawnCounter");
        counter.setAccessible(true);
        counter.setInt(world, Integer.MAX_VALUE);
        world.addHeroBullet(50, 50, 0, 0, 10);
        world.step();
        assertEquals(1, world.step().getEnemies().size());
    }
}
