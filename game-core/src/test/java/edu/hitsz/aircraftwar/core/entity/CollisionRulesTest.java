package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.geometry.Geometry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CollisionRulesTest {
    @ParameterizedTest(name = "{0}")
    @CsvFileSource(files = "../docs/core-migration/M00A_COLLISIONS.csv", numLinesToSkip = 1)
    void collisionThresholdsAreStrictAndSymmetric(
            String caseName,
            String leftKind,
            String rightKind,
            int deltaX,
            int deltaY,
            boolean hit) {
        if ("OddAircraft5x5".equals(leftKind)) {
            assertEquals("OddAircraft7x7", rightKind);
            assertGeometry(hit, 200, 200, 5, 5, 200 + deltaX, 200 + deltaY, 7, 7);
            return;
        }
        FlyingObject left = new FlyingObject(DesktopKinds.fromShortName(leftKind), 200, 200);
        FlyingObject right = new FlyingObject(DesktopKinds.fromShortName(rightKind), 200 + deltaX, 200 + deltaY);
        assertAll(
                caseName,
                () -> assertEquals(hit, left.crash(right), "left vs right"),
                () -> assertEquals(hit, right.crash(left), "right vs left"));
    }

    @ParameterizedTest
    @CsvSource({"2147483647, -1", "-2147483648, 1"})
    void extremeCentersKeepCollisionSymmetricAndExcludeEdgeContact(int edge, int inward) {
        assertGeometry(true, edge, edge, 5, 5, edge + 5 * inward, edge + inward, 7, 7);
        assertGeometry(false, edge, edge, 5, 5, edge + 6 * inward, edge + inward, 7, 7);
        assertGeometry(false, edge, edge, 5, 5, edge + 5 * inward, edge + 2 * inward, 7, 7);
    }

    @Test
    void largeWidthsAreAddedBeforeHalvingWithoutOverflow() {
        int width = Integer.MAX_VALUE;
        assertGeometry(true, 0, 200, width, 5, width - 1, 200, width, 7);
        assertGeometry(false, 0, 200, width, 5, width, 200, width, 7);
    }

    private static void assertGeometry(boolean hit, int x, int y, int w, int h,
            int otherX, int otherY, int otherW, int otherH) {
        assertEquals(hit, Geometry.overlaps(x, y, w, h, true, otherX, otherY, otherW, otherH, true));
        assertEquals(hit, Geometry.overlaps(otherX, otherY, otherW, otherH, true, x, y, w, h, true));
    }

    @ParameterizedTest
    @CsvSource({"12.9, -3.9, 12, -3", "-12.9, 3.9, -12, 3", "-0.9, 0.9, 0, 0"})
    void setLocationTruncatesTowardZero(double x, double y, int expectedX, int expectedY) {
        FlyingObject mob = new FlyingObject(EntityKind.MOB_ENEMY, 200, 200);
        assertEquals(expectedX, Geometry.truncateTowardZero(x));
        assertEquals(expectedY, Geometry.truncateTowardZero(y));
        mob.setLocation(x, y);
        assertEquals(expectedX, mob.getLocationX(), "center x");
        assertEquals(expectedY, mob.getLocationY(), "center y");
    }

    @Test
    void entitiesRequireAKind() {
        assertThrows(IllegalArgumentException.class, () -> new FlyingObject(null, 0, 0));
        assertTrue(new FlyingObject(EntityKind.HERO_AIRCRAFT, 0, 0).isAircraft());
        assertFalse(new FlyingObject(EntityKind.HERO_BULLET, 0, 0).isAircraft());
        assertFalse(new FlyingObject(EntityKind.FIRE_SUPPLY, 0, 0).isAircraft());
    }
}
