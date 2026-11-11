package edu.hitsz.aircraftwar.core.difficulty;

/**
 * 无状态、不可变的递增周期：{@code min(maxCycle, initialCycle + increment * step)}。
 * 单位均为逻辑步；周期越长，射击越慢。参数由调用方明确指定，不代表已批准的难度数值。
 */
public final class IncreasingShootCycle implements ShootCycleRule {
    private final int initialCycle;
    private final int increment;
    private final int maxCycle;

    public IncreasingShootCycle(int initialCycle, int increment, int maxCycle) {
        if (initialCycle <= 0 || increment <= 0 || maxCycle < initialCycle) {
            throw new IllegalArgumentException("require initialCycle > 0, increment > 0, maxCycle >= initialCycle");
        }
        this.initialCycle = initialCycle;
        this.increment = increment;
        this.maxCycle = maxCycle;
    }

    @Override
    public int cycle(int difficultyStep) {
        if (difficultyStep < 0) {
            throw new IllegalArgumentException("difficulty step must not be negative: " + difficultyStep);
        }
        // 正 int 的乘积及加法均可由 long 容纳；先提升再乘，钳制后才转回 int。
        return (int) Math.min(maxCycle, initialCycle + (long) increment * difficultyStep);
    }
}
