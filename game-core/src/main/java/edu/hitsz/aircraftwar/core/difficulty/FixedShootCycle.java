package edu.hitsz.aircraftwar.core.difficulty;

/**
 * 不随递进变化的正数周期。
 * 旧 {@code EasyGame}、{@code MediumGame} 的常量周期用它表达。
 * 困难模式在公式批准前也先用它保住一个正数，而不是复制缩短公式。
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
