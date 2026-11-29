package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.entity.MobEnemy;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import edu.hitsz.aircraftwar.core.observer.PropObserver;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.EntityView;
import edu.hitsz.aircraftwar.core.world.WorldEventType;
import edu.hitsz.aircraftwar.core.world.WorldView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PropEffectTest {
    @Test
    void simpleFactoryCreatesAllFivePropsWithLegacySizesAndMotion() {
        CoreWorld world = new CoreWorld(1L);
        world.placeProp(PropSimpleFactory.Type.BLOOD, 40, 100);
        world.placeProp(PropSimpleFactory.Type.FIRE, 80, 110);
        world.placeProp(PropSimpleFactory.Type.SUPER_FIRE, 120, 120);
        world.placeProp(PropSimpleFactory.Type.BOMB, 160, 130);
        world.placeProp(PropSimpleFactory.Type.FROZEN, 200, 140);
        WorldView placed = world.view();
        assertEquals(5, placed.getProps().size());
        assertProp(placed.getProps().get(0), EntityKind.BLOOD_SUPPLY, 40, 100);
        assertProp(placed.getProps().get(1), EntityKind.FIRE_SUPPLY, 80, 110);
        assertProp(placed.getProps().get(2), EntityKind.SUPER_FIRE_SUPPLY, 120, 120);
        assertProp(placed.getProps().get(3), EntityKind.BOMB_SUPPLY, 160, 130);
        assertProp(placed.getProps().get(4), EntityKind.FROZEN_SUPPLY, 200, 140);

        WorldView moved = world.step();
        assertEquals(103, moved.getProps().get(0).getLocationY());
        assertEquals(113, moved.getProps().get(1).getLocationY());
        assertEquals(123, moved.getProps().get(2).getLocationY());
        assertEquals(133, moved.getProps().get(3).getLocationY());
        assertEquals(143, moved.getProps().get(4).getLocationY());
        assertEquals(40, moved.getProps().get(0).getLocationX());
        assertTrue(moved.getEvents().isEmpty());
    }

    @Test
    void bloodHealsOnceUpToTheOpeningCapAndCannotRevive() {
        HeroAircraft hero = new HeroAircraft(0, 0, 100);
        hero.decreaseHp(40);
        new BloodSupply(0, 0).activate(hero);
        assertEquals(90, hero.getHp());
        assertEquals(100, hero.getMaxHp());
        assertEquals(100, hero.getBloodCap());
        hero.decreaseHp(5);
        new BloodSupply(0, 0).activate(hero);
        assertEquals(100, hero.getHp());
        new BloodSupply(0, 0).activate(hero);
        assertEquals(100, hero.getHp());
        assertThrows(IllegalArgumentException.class, () -> hero.increaseHp(-1));
        hero.decreaseHp(100);
        hero.increaseHp(30);
        assertEquals(0, hero.getHp());
        assertTrue(hero.notValid());

        CoreWorld world = new CoreWorld(1L);
        world.setHeroHitPoints(100);
        world.addEnemyBullet(256, 685, 0, 0, 40);
        world.placeProp(PropSimpleFactory.Type.BLOOD, 256, 685);
        WorldView healed = world.step();
        assertEquals(90, healed.getHero().getHp());
        assertEquals(100, healed.getHero().getMaxHp());
        assertTrue(healed.getProps().isEmpty());
        assertEquals(2, healed.getEvents().size());
        assertEquals(WorldEventType.BULLET_HIT, healed.getEvents().get(0).getType());
        assertEquals(WorldEventType.PROP_COLLECTED, healed.getEvents().get(1).getType());

        world.placeProp(PropSimpleFactory.Type.BLOOD, 256, 685);
        WorldView second = world.step();
        assertEquals(100, second.getHero().getHp());
        world.placeProp(PropSimpleFactory.Type.BLOOD, 40, 100);
        WorldView missed = world.step();
        assertEquals(100, missed.getHero().getHp());
        assertEquals(1, missed.getProps().size());

        CoreWorld dead = new CoreWorld(1L);
        dead.setHeroHitPoints(50);
        dead.addEnemyBullet(256, 685, 0, 0, 50);
        dead.placeProp(PropSimpleFactory.Type.BLOOD, 256, 685);
        WorldView death = dead.step();
        assertTrue(death.isGameOver());
        assertEquals(0, death.getHero().getHp());
        assertEquals(1, death.getProps().size());
        assertTrue(death.getEvents().stream().noneMatch(event -> event.getType() == WorldEventType.PROP_COLLECTED));
        assertTrue(dead.step().getProps().size() == 1);
    }

    @Test
    void bombNotifiesEachEnemyOnceAndScoresOnlyDestroyedTargets() {
        CoreWorld world = new CoreWorld(2L);
        world.addMobEnemy(30, 30, 0, 0, 20);
        world.placeEliteEnemy(70, 40, 30);
        world.placeElitePlusEnemy(110, 40, 40);
        world.placeSuperEliteEnemy(150, 40, 80);
        world.placeSuperEliteEnemy(190, 40, 1);
        world.placeBossEnemy(40, 40, 180);
        world.addEnemyBullet(120, 200, 0, 0, 15);
        world.addHeroBullet(400, 400, 0, 0, 15);
        world.placeProp(PropSimpleFactory.Type.BOMB, 256, 685);

        WorldView boom = world.step();
        assertTrue(boom.getEnemies().stream().noneMatch(e -> e.getKind() == EntityKind.MOB_ENEMY));
        assertEquals(3, boom.getEnemies().size());
        assertEquals(EntityKind.SUPER_ELITE_ENEMY, boom.getEnemies().get(0).getKind());
        assertEquals(20, boom.getEnemies().get(0).getHp());
        assertEquals(1, boom.getEnemies().get(1).getHp());
        assertEquals(EntityKind.BOSS_ENEMY, boom.getEnemies().get(2).getKind());
        assertEquals(180, boom.getEnemies().get(2).getHp());
        assertTrue(boom.getEnemyBullets().isEmpty());
        assertEquals(1, boom.getHeroBullets().size());
        assertEquals(30, boom.getScore());
        assertEquals(WorldEventType.BOMB, boom.getEvents().get(0).getType());
        assertEquals(WorldEventType.PROP_COLLECTED, boom.getEvents().get(1).getType());
        assertTrue(boom.getProps().isEmpty());

        int[] calls = new int[1];
        BombSupply bomb = new BombSupply(0, 0);
        bomb.addObserver(new PropObserver() {
            @Override
            public boolean notValid() {
                return false;
            }

            @Override
            public void onBomb() {
                calls[0]++;
            }

            @Override
            public void onFreeze() {
                calls[0]++;
            }
        });
        bomb.activate(null);
        bomb.activate(null);
        assertEquals(1, calls[0]);
        MobEnemy later = new MobEnemy(1, 1, 0, 0, 10);
        bomb.addObserver(later);
        bomb.activate(null);
        assertTrue(later.notValid());
    }

    @Test
    void freezeUsesEachEnemyEffectAndTheLastFrozenStepDoesNotMove() {
        CoreWorld world = new CoreWorld(3L);
        world.addMobEnemy(30, 80, 0, 6, 20);
        world.placeEliteEnemy(80, 80, 30);
        world.placeElitePlusEnemy(140, 80, 30);
        world.placeSuperEliteEnemy(200, 80, 30);
        world.placeBossEnemy(40, 40, 180);
        world.addEnemyBullet(220, 400, 0, 4, 5);
        world.placeProp(PropSimpleFactory.Type.FROZEN, 256, 685);

        WorldView frozen = world.step();
        EntityView mob = frozen.getEnemies().get(0);
        EntityView elite = enemy(frozen, EntityKind.ELITE_ENEMY);
        EntityView plus = enemy(frozen, EntityKind.ELITE_ENEMY_PLUS);
        EntityView ace = enemy(frozen, EntityKind.SUPER_ELITE_ENEMY);
        EntityView boss = frozen.getBoss();
        EntityView bullet = frozen.getEnemyBullets().get(0);
        assertTrue(mob.isFrozen());
        assertTrue(elite.isFrozen());
        assertTrue(plus.isFrozen());
        assertFalse(ace.isFrozen());
        assertTrue(ace.isSlowed());
        assertFalse(boss.isFrozen());
        assertFalse(boss.isSlowed());
        assertTrue(bullet.isFrozen());
        assertEquals(86, mob.getLocationY());
        assertEquals(90, elite.getLocationY());
        assertEquals(404, bullet.getLocationY());

        world.setPaused(true);
        for (int i = 0; i < 200; i++) {
            world.step();
        }
        WorldView paused = world.view();
        assertEquals(86, paused.getEnemies().get(0).getLocationY());
        assertTrue(paused.getEnemies().get(0).isFrozen());
        assertEquals(90, enemy(paused, EntityKind.ELITE_ENEMY).getLocationY());
        assertTrue(enemy(paused, EntityKind.ELITE_ENEMY).isFrozen());
        assertEquals(404, paused.getEnemyBullets().get(0).getLocationY());
        world.setPaused(false);
        WorldView stillSlowed = world.step();
        assertEquals(92, enemy(stillSlowed, EntityKind.SUPER_ELITE_ENEMY).getLocationY());
        assertTrue(enemy(stillSlowed, EntityKind.SUPER_ELITE_ENEMY).isSlowed());
        assertEquals(90, enemy(stillSlowed, EntityKind.ELITE_ENEMY).getLocationY());

        CoreWorld bulletWorld = new CoreWorld(5L);
        bulletWorld.addEnemyBullet(220, 400, 0, 4, 5);
        bulletWorld.placeProp(PropSimpleFactory.Type.FROZEN, 256, 685);
        bulletWorld.step();
        for (int i = 0; i < 124; i++) {
            WorldView still = bulletWorld.step();
            assertEquals(404, still.getEnemyBullets().get(0).getLocationY());
            assertTrue(still.getEnemyBullets().get(0).isFrozen());
        }
        WorldView lastFrozen = bulletWorld.step();
        assertEquals(404, lastFrozen.getEnemyBullets().get(0).getLocationY());
        assertFalse(lastFrozen.getEnemyBullets().get(0).isFrozen());
        assertEquals(408, bulletWorld.step().getEnemyBullets().get(0).getLocationY());
    }

    @Test
    void fireAndSuperFireSwitchTheHeroStrategyOnce() {
        CoreWorld fire = new CoreWorld(4L);
        fire.setHeroShootCycle(1);
        fire.placeProp(PropSimpleFactory.Type.FIRE, 256, 685);
        WorldView straight = fire.step();
        assertEquals(1, straight.getHeroBullets().size());
        assertTrue(straight.getProps().isEmpty());
        WorldView scatter = fire.step();
        assertEquals(4, scatter.getHeroBullets().size());

        CoreWorld superFire = new CoreWorld(4L);
        superFire.setHeroShootCycle(1);
        superFire.placeProp(PropSimpleFactory.Type.SUPER_FIRE, 256, 685);
        superFire.step();
        WorldView circle = superFire.step();
        assertEquals(21, circle.getHeroBullets().size());
    }

    private static void assertProp(EntityView prop, EntityKind kind, int x, int y) {
        assertEquals(kind, prop.getKind());
        assertEquals(kind.width(), prop.getWidth());
        assertEquals(kind.height(), prop.getHeight());
        assertEquals(x, prop.getLocationX());
        assertEquals(y, prop.getLocationY());
        assertTrue(prop.isValid());
    }

    private static EntityView enemy(WorldView view, EntityKind kind) {
        for (EntityView enemy : view.getEnemies()) {
            if (enemy.getKind() == kind) {
                return enemy;
            }
        }
        throw new AssertionError(kind);
    }
}
