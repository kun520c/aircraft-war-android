package edu.hitsz.aircraftwar.core.entity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MotionRulesTest {
    @ParameterizedTest
    @CsvSource({"3, -3, 0", "1, -3, -2", "509, 3, 512", "511, 3, 514"})
    void mobBouncesAtHorizontalLimitsWithoutClamping(int startX, int velocityX, int bounceX) {
        MobEnemy mob = new MobEnemy(startX, 100, velocityX, 2);
        mob.forward();
        assertPosition(mob, bounceX, 102);
        assertFalse(mob.notValid());
        mob.forward();
        assertPosition(mob, startX, 104);
    }

    @Test
    void mobVanishesWhenItsCenterReachesTheBottom() {
        MobEnemy mob = new MobEnemy(200, 766, 0, 1);
        mob.forward();
        assertPosition(mob, 200, 767);
        assertFalse(mob.notValid());
        mob.forward();
        assertPosition(mob, 200, 768);
        assertTrue(mob.notValid());
    }

    @ParameterizedTest
    @CsvSource({
            "2, 100, -1, 0, 0, 100",
            "510, 100, 1, 0, 512, 100",
            "200, 2, 0, -1, 200, 0",
            "200, 766, 0, 1, 200, 768"
    })
    void bulletVanishesAtTheBoundary(int x, int y, int velocityX, int velocityY,
                                    int boundaryX, int boundaryY) {
        Bullet bullet = new Bullet(EntityKind.ENEMY_BULLET, x, y, velocityX, velocityY);
        bullet.forward();
        assertFalse(bullet.notValid());
        bullet.forward();
        assertPosition(bullet, boundaryX, boundaryY);
        assertTrue(bullet.notValid());
    }

    @Test
    void upwardBulletSurvivesAtTheBottom() {
        Bullet bullet = new Bullet(EntityKind.HERO_BULLET, 200, 769, 0, -1);
        bullet.forward();
        assertPosition(bullet, 200, 768);
        assertFalse(bullet.notValid());
    }

    @Test
    void fractionalMovementCarriesOverOnBothAxes() {
        MobEnemy mob = new MobEnemy(100, 100, 1, -1);
        mob.scaleSpeed(0.5);
        mob.forward();
        assertPosition(mob, 100, 100);
        mob.forward();
        assertPosition(mob, 101, 99);
        mob.forward();
        assertPosition(mob, 101, 99);
        mob.forward();
        assertPosition(mob, 102, 98);
    }

    @Test
    void finalFrozenStepStillDoesNotMoveAndSlowStepsArePreserved() {
        MobEnemy mob = new MobEnemy(100, 100, 4, 2);
        mob.slow(2, 0.5);
        mob.freeze(2);

        mob.forward();
        assertPosition(mob, 100, 100);
        assertTrue(mob.isFrozen());
        assertEquals(0, mob.getSpeedY());
        mob.forward();
        assertPosition(mob, 100, 100);
        assertFalse(mob.isFrozen());
        assertTrue(mob.isSlowed());
        assertEquals(1, mob.getSpeedY());

        mob.forward();
        assertPosition(mob, 102, 101);
        assertTrue(mob.isSlowed());
        mob.forward();
        assertPosition(mob, 104, 102);
        assertFalse(mob.isSlowed());
        assertEquals(2, mob.getSpeedY());
        mob.forward();
        assertPosition(mob, 108, 104);
    }

    @Test
    void permanentFreezeNeverMovesAndDoesNotConsumeSlow() {
        MobEnemy mob = new MobEnemy(100, 100, 4, 2);
        mob.slow(3, 0.5);
        mob.freeze(FlyingObject.PERMANENT_FREEZE_TICKS);
        for (int step = 0; step < 5; step++) {
            mob.forward();
        }
        assertPosition(mob, 100, 100);
        assertTrue(mob.isFrozen());
        assertTrue(mob.isSlowed());
        assertEquals(0, mob.getSpeedY());
        assertFalse(mob.notValid());
    }

    @Test
    void frozenBulletStillAppliesItsOwnBoundaryCheck() {
        Bullet outside = new Bullet(EntityKind.ENEMY_BULLET, 0, 100, -1, 0);
        outside.freeze(5);
        assertFalse(outside.notValid());
        outside.forward();
        assertPosition(outside, 0, 100);
        assertTrue(outside.notValid());
        assertTrue(outside.isFrozen());

        Bullet inside = new Bullet(EntityKind.HERO_BULLET, 2, 100, -1, 0);
        inside.freeze(2);
        inside.forward();
        assertPosition(inside, 2, 100);
        assertFalse(inside.notValid());
        assertTrue(inside.isFrozen());
    }

    private static void assertPosition(FlyingObject object, int x, int y) {
        assertAll(
                () -> assertEquals(x, object.getLocationX(), "center x"),
                () -> assertEquals(y, object.getLocationY(), "center y"));
    }
}
