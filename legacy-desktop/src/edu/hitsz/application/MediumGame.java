package edu.hitsz.application;

import java.awt.image.BufferedImage;

/**
 * 普通难度：有Boss，随游戏时间逐步增难
 * 每30秒：敌机生成加速、敌机HP提升
 */
public class MediumGame extends Game {

    @Override
    public String getDifficulty() { return "MEDIUM"; }

    @Override
    protected int getDifficultyStep() { return getElapsedSeconds() / 30; }

    @Override
    protected double getEnemySpawnCycle() {
        int step = getDifficultyStep();
        return Math.max(10, 20 - step);
    }

    @Override
    protected double getShootCycle() { return 20; }

    @Override
    protected boolean hasBoss() { return true; }

    @Override
    protected int getBossScoreInterval() { return 100; }

    @Override
    protected int getBossHp() { return 180; }

    @Override
    protected double getEnemyHpMultiplier() {
        int step = getDifficultyStep();
        return 1.0 + step * 0.1;
    }

    @Override
    protected double getEnemySpeedMultiplier() {
        // 每30秒敌机速度提升5%
        int step = getDifficultyStep();
        return 1.0 + step * 0.05;
    }

    @Override
    protected BufferedImage getBackgroundImage() { return ImageManager.BACKGROUND_IMAGE_MEDIUM; }
}
