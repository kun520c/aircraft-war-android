package edu.hitsz.application;

import java.awt.image.BufferedImage;

/**
 * 困难难度：Boss强化，随游戏时间大幅增难
 * 每30秒：敌机生成加速、敌机HP提升、双方射击加速
 */
public class HardGame extends Game {

    @Override
    public String getDifficulty() { return "HARD"; }

    @Override
    protected int getDifficultyStep() { return getElapsedSeconds() / 30; }

    @Override
    protected double getEnemySpawnCycle() {
        int step = getDifficultyStep();
        return Math.max(6, 12 - step * 2);
    }

    @Override
    protected double getShootCycle() {
        // 困难难度：双方射击周期也随时间递减
        int step = getDifficultyStep();
        return Math.max(8, 14 - step);
    }

    @Override
    protected boolean hasBoss() { return true; }

    @Override
    protected int getBossScoreInterval() { return 120; }

    @Override
    protected int getMobHp() { return 45; }

    @Override
    protected int getEliteHp() { return 50; }

    @Override
    protected int getElitePLUSHp() { return 50; }

    @Override
    protected int getSuperEliteHp() { return 60; }

    @Override
    protected int getBossHp() { return 250; }

    @Override
    protected double getBossHpMultiplier() {
        // 每次召唤 Boss，HP 递增 30%
        return 1.0 + bossSpawnCount * 0.3;
    }

    @Override
    protected double getEnemyHpMultiplier() {
        int step = getDifficultyStep();
        return 1.0 + step * 0.15;
    }

    @Override
    protected double getEnemySpeedMultiplier() {
        // 每30秒敌机速度提升10%
        int step = getDifficultyStep();
        return 1.0 + step * 0.10;
    }

    @Override
    protected double getPropProbability() { return 0.7; }

    @Override
    protected int getHeroMaxHp() { return 800; }

    @Override
    protected int getEnemyMaxNumber() { return 7; }

    @Override
    protected double getAceThreshold() { return 0.13; }

    @Override
    protected double getElitePlusThreshold() { return 0.35; }

    @Override
    protected double getEliteThreshold() { return 0.65; }

    @Override
    protected BufferedImage getBackgroundImage() { return ImageManager.BACKGROUND_IMAGE_HARD; }
}
