package edu.hitsz.aircraftwar.core.difficulty;

/**
 * 无状态、不可变的递减周期：{@code max(minCycle, initialCycle - decrement * step)}。
 * 周期以逻辑步计，周期越短，射击越快。普通和困难难度的无参构造提供默认参数。
 */
public final class DecreasingShootCycle implements ShootCycleRule {
    private final int initialCycle;
    private final int decrement;
    private final int minCycle;

    public DecreasingShootCycle(int initialCycle, int decrement, int minCycle) {
        if (initialCycle <= 0 || decrement <= 0 || minCycle <= 0 || minCycle > initialCycle) {
            throw new IllegalArgumentException("require initialCycle > 0, decrement > 0, 0 < minCycle <= initialCycle");
        }
        this.initialCycle = initialCycle;
        this.decrement = decrement;
        this.minCycle = minCycle;
    }

    @Override
    public int cycle(int difficultyStep) {
        if (difficultyStep < 0) {
            throw new IllegalArgumentException("difficulty step must not be negative: " + difficultyStep);
        }
        return (int) Math.max(minCycle, initialCycle - (long) decrement * difficultyStep);
    }
}
