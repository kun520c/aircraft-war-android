package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

class AuditCombatBoundaryTest {
    @Test
    void severalBulletsSettleBossOnceAndAnotherThresholdWaitsForNextStep() {
        CoreWorld world = new CoreWorld(4L);
        world.setBossRules(true, 10, 180);
        world.placeBossEnemy(256, 100, 30);
        world.addMobEnemy(30, 30, 0, 0, 10);
        world.addHeroBullet(256, 100, 0, 0, 30);
        world.addHeroBullet(256, 100, 0, 0, 30);
        world.addHeroBullet(30, 30, 0, 0, 10);
        WorldView killed = world.step();
        assertEquals(310, killed.getScore());
        assertNull(killed.getBoss());
        assertEquals(3, killed.getProps().size());
        assertEquals(List.of(WorldEventType.BULLET_HIT, WorldEventType.BOMB,
                WorldEventType.BOSS_DEFEATED, WorldEventType.BULLET_HIT), types(killed));
        assertEquals(1, world.step().getEnemies().size());
        // 上一步未消耗的第二发弹仍在场，下一步可命中新生成的 Boss。
        assertEquals(150, world.view().getBoss().getHp());
    }

    @Test
    void fatalEnemyBulletPreventsKillExperienceAndBloodPickupInTheSameStep() {
        CoreWorld world = new CoreWorld(1L);
        world.setHeroHitPoints(10);
        world.addEnemyBullet(256, 685, 0, 0, 10);
        world.addMobEnemy(30, 30, 0, 0, 10);
        world.addHeroBullet(30, 30, 0, 0, 10);
        world.placeProp(PropSimpleFactory.Type.BLOOD, 256, 682);
        WorldView death = world.step();
        assertEquals(0, death.getHero().getHp());
        assertEquals(0, death.getScore());
        assertEquals(1, death.getEnemies().size());
        assertEquals(1, death.getProps().size());
        assertEquals(List.of(WorldEventType.BULLET_HIT, WorldEventType.GAME_OVER), types(death));
    }

    @Test
    void finalInvincibleStepExpiresBeforeEnemyBulletAndBodyCollisions() {
        CoreWorld world = new CoreWorld(1L);
        world.startDash();
        for (int i = 0; i < 11; i++) world.step();
        world.addMobEnemy(256, 685, 0, 0, 30);
        world.addEnemyBullet(256, 685, 0, 0, 1000);
        WorldView death = world.step();
        assertTrue(death.isGameOver());
        assertEquals(1, death.getEnemies().size());
        assertEquals(0, death.getScore());
    }

    @Test
    void dashBlocksBulletButBossBodyStillKillsAndPreventsBloodPickup() {
        CoreWorld world = new CoreWorld(1L);
        world.placeBossEnemy(256, 660, 180);
        world.addEnemyBullet(256, 660, 0, 0, 1000);
        world.placeProp(PropSimpleFactory.Type.BLOOD, 256, 657);
        world.startDash();
        WorldView death = world.step();
        assertTrue(death.isGameOver());
        assertEquals(180, death.getBoss().getHp());
        assertEquals(0, death.getScore());
        assertEquals(1, death.getProps().size());
        assertTrue(death.getEnemyBullets().isEmpty());
    }

    @Test
    void bombSynchronouslyAffectsEveryEnemyTypeAndOnlyEnemyBullets() {
        CoreWorld world = new CoreWorld(1L);
        world.addMobEnemy(30, 100, 0, 0, 30);
        world.placeEliteEnemy(110, 100, 30);
        world.placeElitePlusEnemy(210, 100, 30);
        world.placeSuperEliteEnemy(310, 100, 61);
        world.placeBossEnemy(410, 100, 180);
        world.addEnemyBullet(20, 400, 0, 0, 10);
        world.addHeroBullet(450, 500, 0, 0, 10);
        world.placeProp(PropSimpleFactory.Type.BOMB, 256, 682);
        WorldView first = world.step();
        assertEquals(30, first.getScore());
        assertEquals(2, first.getEnemies().size());
        assertEquals(1, first.getEnemies().get(0).getHp());
        assertEquals(180, first.getBoss().getHp());
        assertTrue(first.getEnemies().stream().noneMatch(e -> e.getKind() == EntityKind.MOB_ENEMY));
        assertTrue(first.getProps().isEmpty());
        assertTrue(first.getEnemyBullets().isEmpty());
        assertEquals(1, first.getHeroBullets().size());
        assertEquals(List.of(WorldEventType.BOMB, WorldEventType.PROP_COLLECTED), types(first));
        assertEquals(EntityKind.BOMB_SUPPLY, first.getEvents().get(1).getPropKind());
        world.placeProp(PropSimpleFactory.Type.BOMB, 256, 682);
        assertEquals(30, world.step().getScore());
        assertEquals(1, world.view().getEnemies().get(0).getHp());
        assertTrue(world.step().getEvents().isEmpty());
    }

    @Test
    void lastFrozenTickPreventsShootingAndMovementUntilTheFollowingStep() {
        CoreWorld world = new CoreWorld(1L);
        world.placeEliteEnemy(80, 80, 30);
        world.placeProp(PropSimpleFactory.Type.FROZEN, 256, 682);
        WorldView pickup = world.step();
        assertTrue(pickup.getEnemies().get(0).isFrozen());
        assertEquals(90, pickup.getEnemies().get(0).getLocationY());
        assertEquals(List.of(WorldEventType.PROP_COLLECTED), types(pickup));

        world.setEnemyShootCycle(1);
        for (int i = 0; i < 99; i++) {
            WorldView frozen = world.step();
            assertTrue(frozen.getEnemies().get(0).isFrozen());
            assertEquals(90, frozen.getEnemies().get(0).getLocationY());
            assertTrue(frozen.getEnemyBullets().isEmpty());
        }
        WorldView last = world.step();
        assertTrue(last.getEnemyBullets().isEmpty());
        assertEquals(90, last.getEnemies().get(0).getLocationY());
        assertFalse(last.getEnemies().get(0).isFrozen());

        WorldView resumed = world.step();
        assertEquals(100, resumed.getEnemies().get(0).getLocationY());
        assertEquals(1, resumed.getEnemyBullets().size());
        assertEquals(107, resumed.getEnemyBullets().get(0).getLocationY());
    }

    @Test
    void edgeBossDropsStayInsideAndOldSnapshotCollectionsNeverChange() {
        CoreWorld world = new CoreWorld(1L);
        world.placeBossEnemy(0, 100, 30);
        world.addHeroBullet(1, 100, 0, 0, 30);
        WorldView before = world.view();
        WorldView defeated = world.step();
        assertEquals(List.of(20, 40, 60), defeated.getProps().stream()
                .map(EntityView::getLocationX).collect(Collectors.toList()));
        assertThrows(UnsupportedOperationException.class, () -> defeated.getProps().clear());
        assertThrows(UnsupportedOperationException.class, () -> defeated.getEvents().clear());
        assertThrows(UnsupportedOperationException.class, () -> before.getEnemies().clear());
        world.step();
        assertEquals(100, defeated.getProps().get(0).getLocationY());
        assertEquals(30, before.getBoss().getHp());
        assertEquals(1, before.getEnemies().size());
        assertEquals(3, defeated.getEvents().size());
    }

    @Test
    void multiLevelExperienceUsesCurrentHpAndLeavesStartingBloodCap() {
        HeroAircraft hero = new HeroAircraft(256, 685, 1000);
        hero.decreaseHp(500);
        assertEquals(3, hero.addExperience(95));
        assertEquals(5, hero.getExperience());
        assertEquals(1180, hero.getMaxHp());
        assertEquals(680, hero.getHp());
        assertEquals(1000, hero.getBloodCap());
        assertEquals(39, hero.getPower());
        hero.decreaseHp(1000);
        assertEquals(0, hero.addExperience(100));
        hero.increaseHp(100);
        assertEquals(0, hero.getHp());
    }

    private static List<WorldEventType> types(WorldView view) {
        return view.getEvents().stream().map(WorldEvent::getType).collect(Collectors.toList());
    }
}
