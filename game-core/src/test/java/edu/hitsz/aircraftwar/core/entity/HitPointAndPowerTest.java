package edu.hitsz.aircraftwar.core.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HitPointAndPowerTest {
    @Test
    void explicitInitialHitPointsAreBothCurrentAndMaximum() {
        HeroAircraft hero = new HeroAircraft(10, 20, 640);
        MobEnemy mob = new MobEnemy(30, 40, 1, 2, 45);

        assertEquals(640, hero.getHp());
        assertEquals(640, hero.getMaxHp());
        assertFalse(hero.notValid());
        assertEquals(45, mob.getHp());
        assertEquals(45, mob.getMaxHp());
        assertFalse(mob.notValid());
        assertEquals(AbstractAircraft.class, HeroAircraft.class.getSuperclass());
        assertEquals(AbstractAircraft.class, MobEnemy.class.getSuperclass());
        assertEquals(FlyingObject.class, AbstractAircraft.class.getSuperclass());
        assertEquals(FlyingObject.class, Bullet.class.getSuperclass());
    }

    @Test
    void nonFatalDamageLowersOnlyCurrentHitPoints() {
        HeroAircraft hero = new HeroAircraft(0, 0, 1000);
        MobEnemy mob = new MobEnemy(0, 0, 0, 0, 30);

        hero.decreaseHp(30);
        mob.decreaseHp(10);

        assertEquals(970, hero.getHp());
        assertEquals(1000, hero.getMaxHp());
        assertFalse(hero.notValid());
        assertEquals(20, mob.getHp());
        assertEquals(30, mob.getMaxHp());
        assertFalse(mob.notValid());
    }

    @Test
    void damageThatReachesExactlyZeroInvalidatesTheAircraft() {
        HeroAircraft hero = new HeroAircraft(0, 0, 1000);
        MobEnemy mob = new MobEnemy(0, 0, 0, 0, 25);

        hero.decreaseHp(1000);
        mob.decreaseHp(25);

        assertEquals(0, hero.getHp());
        assertEquals(1000, hero.getMaxHp());
        assertTrue(hero.notValid());
        assertEquals(0, mob.getHp());
        assertEquals(25, mob.getMaxHp());
        assertTrue(mob.notValid());
    }

    @Test
    void excessDamageStopsAtZero() {
        HeroAircraft hero = new HeroAircraft(0, 0, 1000);
        MobEnemy mob = new MobEnemy(0, 0, 0, 0, 30);

        hero.decreaseHp(2000);
        mob.decreaseHp(Integer.MAX_VALUE);

        assertEquals(0, hero.getHp());
        assertTrue(hero.notValid());
        assertEquals(0, mob.getHp());
        assertTrue(mob.notValid());
    }

    @Test
    void hitPointsOfTwoAircraftStayIndependent() {
        HeroAircraft first = new HeroAircraft(256, 685, 800);
        HeroAircraft second = new HeroAircraft(256, 685, 800);
        MobEnemy firstMob = new MobEnemy(1, 2, 0, 1, 40);
        MobEnemy secondMob = new MobEnemy(1, 2, 0, 1, 40);

        first.decreaseHp(50);
        firstMob.decreaseHp(40);

        assertEquals(750, first.getHp());
        assertEquals(800, second.getHp());
        assertEquals(800, second.getMaxHp());
        assertFalse(second.notValid());
        assertEquals(0, firstMob.getHp());
        assertTrue(firstMob.notValid());
        assertEquals(40, secondMob.getHp());
        assertFalse(secondMob.notValid());
    }

    @Test
    void replacingHitPointsWritesBothValuesWithoutReviving() {
        HeroAircraft hero = new HeroAircraft(0, 0, 100);
        hero.decreaseHp(100);
        hero.setHitPoints(80);

        assertEquals(80, hero.getHp());
        assertEquals(80, hero.getMaxHp());
        assertTrue(hero.notValid());
    }

    @Test
    void eachBulletKeepsThePowerItWasGiven() {
        Bullet unspecified = new Bullet(EntityKind.ENEMY_BULLET, 1, 2, 0, 5);
        Bullet heroBullet = new Bullet(EntityKind.HERO_BULLET, 3, 4, 0, -5, 30);
        Bullet enemyBullet = new Bullet(EntityKind.ENEMY_BULLET, 5, 6, 0, 5, 4);

        assertEquals(0, unspecified.getPower());
        assertEquals(30, heroBullet.getPower());
        assertEquals(4, enemyBullet.getPower());
        assertEquals(EntityKind.HERO_BULLET, heroBullet.getKind());
        assertEquals(EntityKind.ENEMY_BULLET, enemyBullet.getKind());
    }

    @Test
    void zeroOrNegativeInitialHitPointsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new HeroAircraft(0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new HeroAircraft(0, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> new MobEnemy(0, 0, 0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new MobEnemy(0, 0, 0, 1, -5));

        HeroAircraft hero = new HeroAircraft(0, 0, 40);
        MobEnemy mob = new MobEnemy(0, 0, 0, 0, 15);
        assertThrows(IllegalArgumentException.class, () -> hero.setHitPoints(0));
        assertThrows(IllegalArgumentException.class, () -> hero.setHitPoints(-2));
        assertThrows(IllegalArgumentException.class, () -> mob.setHitPoints(Integer.MIN_VALUE));
        assertEquals(40, hero.getHp());
        assertEquals(40, hero.getMaxHp());
        assertFalse(hero.notValid());
        assertEquals(15, mob.getHp());
        assertEquals(15, mob.getMaxHp());
        assertFalse(mob.notValid());
    }

    @Test
    void negativeDamageDoesNotIncreaseHitPoints() {
        HeroAircraft hero = new HeroAircraft(0, 0, 40);
        MobEnemy mob = new MobEnemy(0, 0, 0, 0, 15);

        assertThrows(IllegalArgumentException.class, () -> hero.decreaseHp(-1));
        assertThrows(IllegalArgumentException.class, () -> mob.decreaseHp(Integer.MIN_VALUE));
        hero.decreaseHp(0);
        mob.decreaseHp(0);

        assertEquals(40, hero.getHp());
        assertEquals(40, hero.getMaxHp());
        assertFalse(hero.notValid());
        assertEquals(15, mob.getHp());
        assertFalse(mob.notValid());
    }

    @Test
    void bulletPowerMayBeZeroButNotNegative() {
        Bullet explicitZero = new Bullet(EntityKind.HERO_BULLET, 1, 2, 0, -1, 0);
        Bullet compatibilityZero = new Bullet(EntityKind.ENEMY_BULLET, 1, 2, 0, 1);

        assertEquals(0, explicitZero.getPower());
        assertEquals(0, compatibilityZero.getPower());
        assertFalse(explicitZero.notValid());
        assertThrows(IllegalArgumentException.class,
                () -> new Bullet(EntityKind.HERO_BULLET, 1, 2, 0, -1, -1));
        assertThrows(IllegalArgumentException.class,
                () -> new Bullet(EntityKind.ENEMY_BULLET, 1, 2, 0, 1, -4));
    }
}
