package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 普通难度。数值来自 {@code MediumGame} 和 {@code Game} 的默认钩子。
 * 每 30 个逻辑秒，生成周期变为 {@code max(10, 20 - step)}，生命倍率 {@code 1 + step * 0.1}，
 * 速度倍率 {@code 1 + step * 0.05}。M11 正式默认：英雄固定 20，敌机 {@code max(14, 20 - step)}。
 * 英雄固定 20 是批准的工程配置，与 Lab1 部分表述有差异，课程验收仍须人工确认。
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
    protected int enemyShootCycle(int difficultyStep) {
        return Math.max(14, 20 - difficultyStep);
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
