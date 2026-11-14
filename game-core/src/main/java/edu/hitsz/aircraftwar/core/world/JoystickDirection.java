package edu.hitsz.aircraftwar.core.world;

/** Ordinary movement direction in the shared world. X grows right and Y grows down. */
public final class JoystickDirection {
    public static final double DEAD_ZONE = 0.1;
    private static final JoystickDirection CENTER = new JoystickDirection(0, 0);

    private final double x;
    private final double y;

    private JoystickDirection(double x, double y) {
        this.x = x;
        this.y = y;
    }

    public static JoystickDirection fromAxes(double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x) > 1 || Math.abs(y) > 1) {
            throw new IllegalArgumentException("joystick axes must be finite and within [-1, 1]");
        }
        double length = Math.hypot(x, y);
        return length <= DEAD_ZONE ? CENTER : new JoystickDirection(x / length, y / length);
    }

    public boolean isCentered() {
        return this == CENTER;
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }
}
