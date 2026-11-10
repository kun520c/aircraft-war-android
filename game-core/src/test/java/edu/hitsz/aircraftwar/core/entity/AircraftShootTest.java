package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.strategy.CircleShootStrategy;
import edu.hitsz.aircraftwar.core.strategy.ScatterShootStrategy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AircraftShootTest {
    @Test
    void heroUsesStraightShotWithLegacyPowerAndDirection() {
        HeroAircraft hero = new HeroAircraft(256, 685);

        assertEquals(30, hero.getPower());
        assertEquals(-1, hero.getDirection());
        assertEquals(1000, hero.getHp());
        List<Bullet> bullets = hero.shoot();

        assertEquals(1, bullets.size());
        assertEquals(EntityKind.HERO_BULLET, bullets.get(0).getKind());
        assertEquals(30, bullets.get(0).getPower());
        assertEquals(256, bullets.get(0).getLocationX());
        assertEquals(683, bullets.get(0).getLocationY());
        bullets.get(0).forward();
        assertEquals(256, bullets.get(0).getLocationX());
        assertEquals(678, bullets.get(0).getLocationY());
        assertEquals(256, hero.getLocationX());
        assertEquals(685, hero.getLocationY());
        assertEquals(1000, hero.getHp());
        assertNotSame(bullets.get(0), hero.shoot().get(0));
    }

    @Test
    void explicitHitPointsDoNotChangeTheInitialShot() {
        HeroAircraft hero = new HeroAircraft(8, 9, 400);

        assertEquals(400, hero.getHp());
        assertEquals(30, hero.getPower());
        assertEquals(-1, hero.getDirection());
        Bullet bullet = hero.shoot().get(0);
        assertEquals(8, bullet.getLocationX());
        assertEquals(7, bullet.getLocationY());
        assertEquals(30, bullet.getPower());
    }

    @Test
    void heroDelegatesToTheStrategyItHolds() {
        HeroAircraft hero = new HeroAircraft(200, 100);
        hero.setShootStrategy(new ScatterShootStrategy(true));
        List<Bullet> fan = hero.shoot();

        assertEquals(3, fan.size());
        assertEquals(180, fan.get(0).getLocationX());
        assertEquals(200, fan.get(1).getLocationX());
        assertEquals(220, fan.get(2).getLocationX());
        assertEquals(98, fan.get(0).getLocationY());
        assertEquals(30, fan.get(1).getPower());
        fan.get(0).forward();
        assertEquals(178, fan.get(0).getLocationX());
        assertEquals(93, fan.get(0).getLocationY());

        hero.setShootStrategy(new CircleShootStrategy(true));
        List<Bullet> ring = hero.shoot();
        assertEquals(20, ring.size());
        for (Bullet bullet : ring) {
            assertEquals(EntityKind.HERO_BULLET, bullet.getKind());
            assertEquals(200, bullet.getLocationX());
            assertEquals(98, bullet.getLocationY());
            assertEquals(30, bullet.getPower());
        }
        ring.get(5).forward();
        assertEquals(200, ring.get(5).getLocationX());
        assertEquals(101, ring.get(5).getLocationY());
        ring.get(15).forward();
        assertEquals(200, ring.get(15).getLocationX());
        assertEquals(93, ring.get(15).getLocationY());
    }

    @Test
    void eachHeroKeepsItsOwnStrategy() {
        HeroAircraft first = new HeroAircraft(256, 685);
        HeroAircraft second = new HeroAircraft(10, 20, 800);
        first.setShootStrategy(new CircleShootStrategy(true));

        assertNotSame(first, second);
        assertEquals(20, first.shoot().size());
        List<Bullet> straight = second.shoot();
        assertEquals(1, straight.size());
        assertEquals(10, straight.get(0).getLocationX());
        assertEquals(18, straight.get(0).getLocationY());
        assertEquals(30, straight.get(0).getPower());
        assertEquals(800, second.getHp());
    }

    @Test
    void mobWithoutStrategyShootsNothing() {
        MobEnemy first = new MobEnemy(5, 6, 0, 10, 30);
        MobEnemy second = new MobEnemy(5, 6, 0, 10, 30);

        assertTrue(first.shoot().isEmpty());
        assertTrue(first.shoot().isEmpty());
        assertTrue(second.shoot().isEmpty());
        assertEquals(30, first.getHp());
        assertEquals(6, first.getLocationY());
        assertNotSame(first, second);
    }
}
