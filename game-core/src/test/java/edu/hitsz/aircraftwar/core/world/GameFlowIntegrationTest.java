package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.difficulty.EasyDifficultyRules;
import edu.hitsz.aircraftwar.core.difficulty.MediumDifficultyRules;
import edu.hitsz.aircraftwar.core.difficulty.HardDifficultyRules;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class GameFlowIntegrationTest {
    @ParameterizedTest
    @ValueSource(strings = {"manual", "easy", "medium", "hard"})
    void realWorldUsesTheSameLethalShortCircuitAndInactiveGates(String mode) {
        CoreWorld world = new CoreWorld(41L);
        if (mode.equals("easy")) world.useDifficulty(new EasyDifficultyRules());
        if (mode.equals("medium")) world.useDifficulty(new MediumDifficultyRules());
        if (mode.equals("hard")) world.useDifficulty(new HardDifficultyRules());
        world.addMobEnemy(100, 100, 0, 1, 30);
        world.addHeroBullet(100, 102, 0, -1, 30);
        world.addEnemyBullet(256, 680, 0, 5, 5000);
        world.placeProp(PropSimpleFactory.Type.BLOOD, 256, 682);
        world.addHeroBullet(1, 10, -1, 0, 0); // 移动后失效，致命分支仍须清理。
        WorldView before = world.view();
        world.setPaused(true);
        WorldView held = world.step();
        assertEquals(before.getHero(), held.getHero());
        assertEquals(before.getEnemies(), held.getEnemies());
        assertEquals(before.getHeroBullets(), held.getHeroBullets());
        assertEquals(before.getEnemyBullets(), held.getEnemyBullets());
        assertEquals(before.getProps(), held.getProps());
        assertEquals(0, held.getTick());
        assertTrue(held.getEvents().isEmpty());
        world.setPaused(false);
        WorldView death = world.step();
        assertTrue(death.isGameOver());
        assertEquals(1, death.getTick());
        assertEquals(0, death.getScore());
        assertEquals(30, death.getEnemies().get(0).getHp());
        assertEquals(101, death.getEnemies().get(0).getLocationY());
        assertEquals(1, death.getHeroBullets().size());
        assertEquals(101, death.getHeroBullets().get(0).getLocationY());
        assertTrue(death.getEnemyBullets().isEmpty());
        assertEquals(1, death.getProps().size());
        assertEquals(685, death.getProps().get(0).getLocationY());
        assertEquals(Arrays.asList(WorldEventType.BULLET_HIT, WorldEventType.GAME_OVER), death.getEvents().stream()
                .map(WorldEvent::getType).collect(Collectors.toList()));
        WorldView stopped = world.step();
        assertEquals(death.getTick(), stopped.getTick());
        assertEquals(death.getHero(), stopped.getHero());
        assertEquals(death.getEnemies(), stopped.getEnemies());
        assertEquals(death.getHeroBullets(), stopped.getHeroBullets());
        assertEquals(death.getProps(), stopped.getProps());
        assertTrue(stopped.getEvents().isEmpty());
    }

    @Test
    void unconfiguredWorldKeepsManualMovementWithoutInstallingADifficulty() {
        CoreWorld world = new CoreWorld(1L);
        world.addMobEnemy(80, 100, 2, 3, 30);
        world.addHeroBullet(300, 400, 0, -5, 0);
        WorldView view = world.step();
        assertEquals(1, view.getTick());
        assertEquals(1000, view.getHero().getHp());
        assertEquals(82, view.getEnemies().get(0).getLocationX());
        assertEquals(103, view.getEnemies().get(0).getLocationY());
        assertEquals(395, view.getHeroBullets().get(0).getLocationY());
        assertEquals(0, world.getEnemySpawnCycle());
        assertEquals(0, world.getHeroShootCycle());
        assertEquals(0, world.getEnemyShootCycle());
        assertFalse(world.isBossEnabled());
    }

    @Test
    void bossRewardsAndOrderedEventsPrecedeNextFramesSpawnCheck() {
        CoreWorld world = new CoreWorld(2L);
        world.setBossRules(true, 100, 180);
        world.placeBossEnemy(256, 100, 30);
        world.addHeroBullet(256, 100, 0, 0, 30);
        WorldView defeat = world.step();
        assertEquals(300, defeat.getScore());
        assertNull(defeat.getBoss());
        assertEquals(3, defeat.getProps().size());
        assertEquals(Arrays.asList(WorldEventType.BULLET_HIT, WorldEventType.BOMB, WorldEventType.BOSS_DEFEATED),
                defeat.getEvents().stream().map(WorldEvent::getType).collect(Collectors.toList()));
        for (int i = 0; i < 3; i++) {
            assertEquals(i + 1, defeat.getEvents().get(i).getEventId());
            assertEquals(1, defeat.getEvents().get(i).getTick());
        }
        assertNull(world.step().getBoss()); // 升级奖励也已计入 lastBossScore，不能再次召唤。
    }
}
