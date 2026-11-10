package edu.hitsz.migration;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.aircraft.MobEnemy;
import edu.hitsz.application.ImageManager;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.bullet.EnemyBullet;
import edu.hitsz.bullet.HeroBullet;
import edu.hitsz.prop.FireSupply;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.CsvSource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyGeometryTest {
    @ParameterizedTest(name = "{0}")
    @CsvFileSource(files = "fixtures/M00A_SPRITES.csv", numLinesToSkip = 1)
    void spriteDimensionsMatchFilesAndLegacyImageLookup(
            String legacyClass, String imagePath, int width, int height) throws IOException {
        BufferedImage file = ImageIO.read(Path.of(imagePath).toFile());
        BufferedImage mapped = ImageManager.get(legacyClass);
        assertNotNull(file, imagePath);
        assertNotNull(mapped, legacyClass);
        assertAll(
                () -> assertEquals(width, file.getWidth(), "file width"),
                () -> assertEquals(height, file.getHeight(), "file height"),
                () -> assertEquals(width, mapped.getWidth(), "mapped width"),
                () -> assertEquals(height, mapped.getHeight(), "mapped height"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvFileSource(files = "fixtures/M00A_COLLISIONS.csv", numLinesToSkip = 1)
    void collisionThresholdsAreStrictAndSymmetric(
            String caseName, String leftKind, String rightKind, int deltaX, int deltaY, boolean hit) {
        AbstractFlyingObject left = collisionObject(leftKind);
        AbstractFlyingObject right = collisionObject(rightKind);
        left.setLocation(200, 200);
        right.setLocation(200 + deltaX, 200 + deltaY);
        assertAll(caseName,
                () -> assertEquals(hit, left.crash(right), "left vs right"),
                () -> assertEquals(hit, right.crash(left), "right vs left"));
    }

    @ParameterizedTest
    @CsvSource({"12.9, -3.9, 12, -3", "-12.9, 3.9, -12, 3", "-0.9, 0.9, 0, 0"})
    void setLocationTruncatesTowardZero(double x, double y, int expectedX, int expectedY) {
        MobEnemy mob = new MobEnemy(200, 200, 0, 0, 25);
        mob.setLocation(x, y);
        assertPosition(mob, expectedX, expectedY);
    }

    @ParameterizedTest
    @CsvSource({"3, -3, 0", "1, -3, -2", "509, 3, 512", "511, 3, 514"})
    void mobBouncesAtHorizontalLimitsWithoutClamping(int startX, int velocityX, int bounceX) {
        MobEnemy mob = new MobEnemy(startX, 100, velocityX, 2, 25);
        mob.forward();
        assertPosition(mob, bounceX, 102);
        assertFalse(mob.notValid());
        mob.forward();
        assertPosition(mob, startX, 104);
    }

    @Test
    void mobVanishesWhenItsCenterReachesTheBottom() {
        MobEnemy mob = new MobEnemy(200, 766, 0, 1, 25);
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
        EnemyBullet bullet = new EnemyBullet(x, y, velocityX, velocityY, 10);
        bullet.forward();
        assertFalse(bullet.notValid());
        bullet.forward();
        assertPosition(bullet, boundaryX, boundaryY);
        assertTrue(bullet.notValid());
    }

    @Test
    void upwardBulletSurvivesAtTheBottom() {
        HeroBullet bullet = new HeroBullet(200, 769, 0, -1, 30);
        bullet.forward();
        assertPosition(bullet, 200, 768);
        assertFalse(bullet.notValid());
    }

    @Test
    void fractionalMovementCarriesOverOnBothAxes() {
        MobEnemy mob = new MobEnemy(100, 100, 1, -1, 25);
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
        MobEnemy mob = new MobEnemy(100, 100, 4, 2, 25);
        mob.slow(2, 0.5);
        mob.freeze(2);

        mob.forward();
        assertPosition(mob, 100, 100);
        assertTrue(mob.isFrozen());
        mob.forward();
        assertPosition(mob, 100, 100);
        assertFalse(mob.isFrozen());
        assertTrue(mob.isSlowed());

        mob.forward();
        assertPosition(mob, 102, 101);
        assertTrue(mob.isSlowed());
        mob.forward();
        assertPosition(mob, 104, 102);
        assertFalse(mob.isSlowed());
        mob.forward();
        assertPosition(mob, 108, 104);
    }

    private static AbstractFlyingObject collisionObject(String kind) {
        switch (kind) {
            case "HeroAircraft": return HeroAircraft.getInstance();
            case "MobEnemy": return new MobEnemy(0, 0, 0, 0, 25);
            case "HeroBullet": return new HeroBullet(0, 0, 0, 0, 30);
            case "FireSupply": return new FireSupply(0, 0, 0, 0);
            case "OddAircraft5x5": return new SizedAircraft(5, 5);
            case "OddAircraft7x7": return new SizedAircraft(7, 7);
            default: throw new IllegalArgumentException("Unknown collision object " + kind);
        }
    }

    private static void assertPosition(AbstractFlyingObject object, int x, int y) {
        assertAll(
                () -> assertEquals(x, object.getLocationX(), "center x"),
                () -> assertEquals(y, object.getLocationY(), "center y"));
    }

    private static final class SizedAircraft extends AbstractAircraft {
        private SizedAircraft(int width, int height) {
            super(0, 0, 0, 0, 1);
            this.width = width;
            this.height = height;
        }
    }
}
