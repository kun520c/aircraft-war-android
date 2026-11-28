package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SharedWorldMovementTest {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final double EPSILON = 1e-9;
    private final SharedWorld world = SharedWorld.create("movement", List.of(A, B), 1000);

    @ParameterizedTest
    @CsvSource({"1,0", "1,1", "0.12,-0.53", "-0.8,-0.4", "0.10000000000000002,0"})
    void allDirectionsOutsideDeadZoneTravelOneFixedDistance(double x, double y) {
        PlayerAircraftView before = world.playerView(A);
        move(A, x, y);
        PlayerAircraftView after = world.playerView(A);
        double dx = after.getX() - before.getX();
        double dy = after.getY() - before.getY();
        assertEquals(9.6, Math.hypot(dx, dy), EPSILON);
        assertEquals(x / Math.hypot(x, y), dx / 9.6, EPSILON);
        assertEquals(y / Math.hypot(x, y), dy / 9.6, EPSILON);
    }

    @ParameterizedTest
    @CsvSource({"0,0", "0.1,0", "0.06,0.08", "0.04,-0.04", "0,-0.1"})
    void radialDeadZoneIncludesBoundaryAndZero(double x, double y) {
        PlayerAircraftView before = world.playerView(A);
        assertTrue(JoystickDirection.fromAxes(x, y).isCentered());
        move(A, x, y);
        assertCenter(A, before.getX(), before.getY());
    }

    @Test
    void accumulatesSubunitMotionAlongSmallMinorAxisAndPreservesOldSnapshot() {
        SharedWorldView initial = world.snapshot();
        JoystickDirection nearlyVertical = JoystickDirection.fromAxes(0.01, -1);
        for (int step = 0; step < 10; step++) {
            world.movePlayer(A, nearlyVertical);
            move(B, 1, 0);
        }
        assertCenter(A, 170 + nearlyVertical.getX() * 96, 685 + nearlyVertical.getY() * 96);
        assertCenter(B, 437, 685);
        assertEquals(170, initial.getPlayers().get(0).getX());
        assertEquals(685, initial.getPlayers().get(0).getY());
        assertEquals(341, initial.getPlayers().get(1).getX());
    }

    @Test
    void clampsFullRectanglesOnAllEdgesAndCanImmediatelyReverseAtTheBoundary() {
        for (int step = 0; step < 120; step++) {
            move(A, -1, -1);
            move(B, 1, 1);
        }
        assertCenter(A, 50, 41.5);
        assertCenter(B, LogicField.WIDTH - 50, LogicField.HEIGHT - 41.5);
        assertEquals(42, world.playerView(A).getAircraft().getLocationY());
        assertEquals(726, world.playerView(B).getAircraft().getLocationY());

        move(A, 1, 1);
        move(B, -1, -1);
        double diagonal = 9.6 / Math.sqrt(2);
        assertCenter(A, 50 + diagonal, 41.5 + diagonal);
        assertCenter(B, LogicField.WIDTH - 50 - diagonal, LogicField.HEIGHT - 41.5 - diagonal);
    }

    @Test
    void offlineDirectionClampsAtTheEdgeAndAdoptedCenterStaysStill() {
        JoystickDirection left = JoystickDirection.fromAxes(-1, 0);
        world.step(Map.of(A, left, B, left), Map.of());
        world.step(Map.of(B, JoystickDirection.fromAxes(0, 0)), Map.of());
        for (int i = 0; i < 16; i++) world.step(Map.of(), Map.of(), Set.of());
        assertCenter(A, 50, 685);
        assertCenter(B, 331.4, 685);
        assertEquals(50, world.playerView(A).getAircraft().getLocationX());
    }

    @Test
    void centeredPlayerFinishesInvincibilityAndStartsCooldownWithoutRestoringPosition() {
        JoystickDirection center = JoystickDirection.fromAxes(0, 0);
        world.step(Map.of(A, center), Map.of(A, center));
        for (int i = 1; i < SharedWorld.DASH_DURATION; i++) world.step(Map.of(), Map.of());
        double y = world.playerView(A).getY();
        assertTrue(y < 685);
        assertEquals(SharedWorld.DASH_INVINCIBLE_TICKS, world.playerView(A).getInvincibleTicks());
        for (int i = 0; i < SharedWorld.DASH_INVINCIBLE_TICKS; i++) world.step(Map.of(), Map.of());
        assertEquals(y, world.playerView(A).getY(), EPSILON);
        assertEquals(SharedWorld.DASH_COOLDOWN, world.playerView(A).getCooldownTicks());
        world.step(Map.of(), Map.of());
        assertEquals(SharedWorld.DASH_COOLDOWN - 1, world.playerView(A).getCooldownTicks());
    }

    @Test
    void deadAndUnknownPlayersCannotMove() {
        world.step(Map.of(A, JoystickDirection.fromAxes(1, 0)), Map.of());
        world.applyDamage(A, 1000);
        world.step(Map.of(), Map.of(), Set.of(B));
        move(A, -1, -1);
        assertCenter(A, 179.6, 685);
        assertThrows(IllegalArgumentException.class, () -> move(UUID.randomUUID(), 1, 0));
        assertCenter(B, 341, 685);
    }

    @Test
    void rejectsInvalidAxesWithoutChangingPositions() {
        assertThrows(IllegalArgumentException.class, () -> move(A, Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> move(A, 0, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> move(A, -1.01, 0));
        assertCenter(A, 170, 685);
    }

    private void move(UUID id, double x, double y) {
        world.movePlayer(id, JoystickDirection.fromAxes(x, y));
    }

    private void assertCenter(UUID id, double x, double y) {
        assertEquals(x, world.playerView(id).getX(), EPSILON);
        assertEquals(y, world.playerView(id).getY(), EPSILON);
    }
}
