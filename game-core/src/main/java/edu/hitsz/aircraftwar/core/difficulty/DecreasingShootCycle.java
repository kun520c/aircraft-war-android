package edu.hitsz.aircraftwar.core.difficulty;

/**
 * 无状态、不可变的递减周期：{@code max(minCycle, initialCycle - decrement * step)}。
 * 单位均为逻辑步；周期越短，射击越快。敌机最终递减量和下限由调用方在批准后配置。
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
