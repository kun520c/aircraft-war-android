package edu.hitsz.aircraftwar.core.difficulty;

/**
 * 不随递进变化的正数周期。
 * 普通模式默认英雄周期及调用方显式选择的固定周期用它表达。
 */
public final class FixedShootCycle implements ShootCycleRule {
    private final int cycle;

    public FixedShootCycle(int cycle) {
        if (cycle <= 0) {
            throw new IllegalArgumentException("shoot cycle must be positive: " + cycle);
        }
        this.cycle = cycle;
    }

    @Override
    public int cycle(int difficultyStep) {
        return cycle;
    }
}
