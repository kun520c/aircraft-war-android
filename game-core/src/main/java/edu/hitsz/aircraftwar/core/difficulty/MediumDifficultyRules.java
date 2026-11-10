package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 普通难度。数值来自 {@code MediumGame} 和 {@code Game} 的默认钩子。
 * 每 30 个逻辑秒，生成周期变为 {@code max(10, 20 - step)}，生命倍率 {@code 1 + step * 0.1}，
 * 速度倍率 {@code 1 + step * 0.05}。英雄和敌机射击都保持 20。
 * 普通模式的射击周期要不要再随时间变化尚未批准，这里不额外加一条递进。
 */
public final class MediumDifficultyRules extends AbstractDifficultyRules {
    @Override
    public Difficulty difficulty() {
        return Difficulty.MEDIUM;
    }

    @Override
    protected int difficultyStep(int elapsedSeconds) {
        return elapsedSeconds / 30;
    }

    @Override
    protected int enemySpawnCycle(int difficultyStep) {
        return Math.max(10, 20 - difficultyStep);
    }

    @Override
    protected int heroShootCycle(int difficultyStep) {
        return 20;
    }

    @Override
    protected boolean hasBoss() {
        return true;
    }

    @Override
    protected int bossScoreInterval() {
        return 100;
    }

    @Override
    protected double enemyHpMultiplier(int difficultyStep) {
        return 1.0 + difficultyStep * 0.1;
    }

    @Override
    protected double enemySpeedMultiplier(int difficultyStep) {
        return 1.0 + difficultyStep * 0.05;
    }
}
