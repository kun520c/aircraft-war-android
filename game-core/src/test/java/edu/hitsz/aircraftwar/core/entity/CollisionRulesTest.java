package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.geometry.Geometry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
        FlyingObject left = collisionObject(leftKind);
        FlyingObject right = collisionObject(rightKind);
        left.setLocation(200, 200);
        right.setLocation(200 + deltaX, 200 + deltaY);
        assertAll(
                caseName,
                () -> assertEquals(hit, left.crash(right), "left vs right"),
                () -> assertEquals(hit, right.crash(left), "right vs left"));
    }

    @ParameterizedTest
    @CsvSource({"2147483647, -1", "-2147483648, 1"})
    void extremeCentersKeepCollisionSymmetricAndExcludeEdgeContact(int edge, int inward) {
        FlyingObject left = FlyingObject.sizedAircraft(5, 5);
        FlyingObject right = FlyingObject.sizedAircraft(7, 7);
        left.setLocation(edge, edge);

        right.setLocation(edge + 5 * inward, edge + inward);
        assertTrue(left.crash(right), "left vs right overlap");
        assertTrue(right.crash(left), "right vs left overlap");

        right.setLocation(edge + 6 * inward, edge + inward);
        assertFalse(left.crash(right), "left vs right horizontal contact");
        assertFalse(right.crash(left), "right vs left horizontal contact");

        right.setLocation(edge + 5 * inward, edge + 2 * inward);
        assertFalse(left.crash(right), "left vs right vertical contact");
        assertFalse(right.crash(left), "right vs left vertical contact");
    }

    @Test
    void largeWidthsAreAddedBeforeHalvingWithoutOverflow() {
        FlyingObject left = FlyingObject.sizedAircraft(Integer.MAX_VALUE, 5);
        FlyingObject right = FlyingObject.sizedAircraft(Integer.MAX_VALUE, 7);
        left.setLocation(0, 200);

        right.setLocation(Integer.MAX_VALUE - 1, 200);
        assertTrue(left.crash(right));
        assertTrue(right.crash(left));

        right.setLocation(Integer.MAX_VALUE, 200);
        assertFalse(left.crash(right));
        assertFalse(right.crash(left));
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
    void sizedAircraftCarryNoImageKind() {
        FlyingObject aircraft = FlyingObject.sizedAircraft(5, 5);
        assertNull(aircraft.getKind());
        assertTrue(aircraft.isAircraft());
        assertEquals(5, aircraft.getWidth());
        assertEquals(5, aircraft.getHeight());
        assertFalse(new FlyingObject(EntityKind.HERO_BULLET, 0, 0).isAircraft());
        assertFalse(new FlyingObject(EntityKind.FIRE_SUPPLY, 0, 0).isAircraft());
    }

    private static FlyingObject collisionObject(String kind) {
        if ("OddAircraft5x5".equals(kind)) {
            return FlyingObject.sizedAircraft(5, 5);
        }
        if ("OddAircraft7x7".equals(kind)) {
            return FlyingObject.sizedAircraft(7, 7);
        }
        EntityKind entityKind = EntityKind.fromSimpleName(kind);
        if (entityKind == null) {
            throw new IllegalArgumentException("Unknown collision object " + kind);
        }
        return new FlyingObject(entityKind, 0, 0);
    }
}
