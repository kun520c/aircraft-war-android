package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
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
    void directionPersistsUntilRecenteredAndClampsAtTheEdge() {
        JoystickDirection left = JoystickDirection.fromAxes(-1, 0);
        world.setDirection(A, left);
        world.setDirection(B, left);
        world.step();
        world.setDirection(B, JoystickDirection.fromAxes(0, 0));
        for (int i = 0; i < 17; i++) world.step();
        assertCenter(A, 50, 685);
        assertCenter(B, 331.4, 685);
        assertEquals(50, world.playerView(A).getAircraft().getLocationX());
    }

    @Test
    void centeredPlayerFinishesInvincibilityRestoresPreDashPositionAndStartsCooldown() {
        JoystickDirection center = JoystickDirection.fromAxes(0, 0);
        world.setDirection(A, center);
        double startY = world.playerView(A).getY();
        world.dash(A);
        world.step();
        for (int i = 1; i < SharedWorld.DASH_DURATION; i++) world.step();
        double y = world.playerView(A).getY();
        assertTrue(y < startY);
        assertEquals(SharedWorld.DASH_INVINCIBLE_TICKS, world.playerView(A).getInvincibleTicks());
        world.step(); // 无敌 6 → 5：还在冲刺终点
        assertEquals(SharedWorld.DASH_INVINCIBLE_TICKS - 1, world.playerView(A).getInvincibleTicks());
        assertEquals(y, world.playerView(A).getY(), EPSILON);
        world.step(); // 无敌 5 → 4：和单机一样弹回冲刺前的位置
        assertEquals(SharedWorld.DASH_RESTORE_AT_INVINCIBLE, world.playerView(A).getInvincibleTicks());
        assertEquals(startY, world.playerView(A).getY(), EPSILON);
        for (int i = 0; i < SharedWorld.DASH_RESTORE_AT_INVINCIBLE; i++) world.step();
        assertEquals(startY, world.playerView(A).getY(), EPSILON);
        assertEquals(SharedWorld.DASH_COOLDOWN, world.playerView(A).getCooldownTicks());
        world.step();
        assertEquals(SharedWorld.DASH_COOLDOWN - 1, world.playerView(A).getCooldownTicks());
    }

    @Test
    void directionalDashAlsoReturnsToPreDashPosition() {
        world.setDirection(A, JoystickDirection.fromAxes(1, 0));
        double startX = world.playerView(A).getX();
        world.dash(A);
        world.setDirection(A, JoystickDirection.fromAxes(0, 0));
        for (int i = 0; i < SharedWorld.DASH_DURATION; i++) world.step();
        assertTrue(world.playerView(A).getX() > startX);
        world.step();
        world.step(); // 无敌计数到 4 → 回到冲刺前
        assertEquals(startX, world.playerView(A).getX(), EPSILON);
        assertEquals(685, world.playerView(A).getY(), EPSILON);
    }

    @Test
    void deadAndUnknownPlayersCannotMove() {
        world.setDirection(A, JoystickDirection.fromAxes(1, 0));
        world.step();
        world.applyDamage(A, 1000);
        world.step();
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
