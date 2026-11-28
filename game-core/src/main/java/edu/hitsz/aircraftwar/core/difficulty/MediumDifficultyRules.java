package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 普通难度。单机与共享战场共用下列周期，单位为逻辑步。
 * 每 30 个逻辑秒，生成周期变为 {@code max(10, 20 - step)}，生命倍率 {@code 1 + step * 0.1}，
 * 速度倍率 {@code 1 + step * 0.05}。英雄周期延长至最多 24 步，敌机周期缩短至最少 14 步。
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
        return Math.min(24, 20 + difficultyStep);
    }

    @Override
    protected int enemyShootCycle(int difficultyStep) {
        return Math.max(14, 20 - difficultyStep);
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
