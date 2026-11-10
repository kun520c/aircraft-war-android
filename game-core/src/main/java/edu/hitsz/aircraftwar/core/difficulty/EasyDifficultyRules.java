package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 简单难度。数值来自 {@code EasyGame}：无 Boss，生成 28 步，射击 24 步，
 * 英雄 1200，四类敌机生命都是 25，上限 4，掉率 0.95，阈值 0.07/0.25/0.55。
 * 递进值保持 0，周期不随时间变化。
 */
public final class EasyDifficultyRules extends AbstractDifficultyRules {
    @Override
    public Difficulty difficulty() {
        return Difficulty.EASY;
    }

    @Override
    protected int heroMaxHp() {
        return 1200;
    }

    @Override
    protected int enemyMaxNumber() {
        return 4;
    }

    @Override
    protected int mobHp() {
        return 25;
    }

    @Override
    protected int eliteHp() {
        return 25;
    }

    @Override
    protected int elitePlusHp() {
        return 25;
    }

    @Override
    protected int superEliteHp() {
        return 25;
    }

    @Override
    protected double aceThreshold() {
        return 0.07;
    }

    @Override
    protected double elitePlusThreshold() {
        return 0.25;
    }

    @Override
    protected double eliteThreshold() {
        return 0.55;
    }

    @Override
    protected double propProbability() {
        return 0.95;
    }

    @Override
    protected int enemySpawnCycle(int difficultyStep) {
        return 28;
    }

    @Override
    protected int heroShootCycle(int difficultyStep) {
        return 24;
    }

    @Override
    protected boolean hasBoss() {
        return false;
    }

    @Override
    protected int bossScoreInterval() {
        return 100;
    }
}
