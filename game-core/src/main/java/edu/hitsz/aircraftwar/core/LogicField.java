package edu.hitsz.aircraftwar.core;

/**
 * 逻辑战场。宽高对应桌面 {@code Main.WINDOW_WIDTH} 与 {@code WINDOW_HEIGHT}。
 * 原点在左上角，x 向右为正，y 向下为正。这里不再创建 Swing 窗口。
 */
public final class LogicField {
    /** 一次活动游戏步代表的逻辑毫秒数。 */
    public static final int STEP_MILLIS = 40;
    public static final int WIDTH = 512;
    public static final int HEIGHT = 768;

    private LogicField() {
    }
}
