package edu.hitsz.application;

import java.awt.image.BufferedImage;

/**
 * 简单难度：无Boss，敌机生成慢，英雄HP高，道具掉率高
 */
public class EasyGame extends Game {

    @Override
    public String getDifficulty() { return "EASY"; }

    @Override
    protected double getEnemySpawnCycle() { return 28; }

    @Override
    protected double getShootCycle() { return 24; }

    @Override
    protected boolean hasBoss() { return false; }

    @Override
    protected int getBossScoreInterval() { return 100; }

    @Override
    protected int getMobHp() { return 25; }

    @Override
    protected int getEliteHp() { return 25; }

    @Override
    protected int getElitePLUSHp() { return 25; }

    @Override
    protected int getSuperEliteHp() { return 25; }

    @Override
    protected double getPropProbability() { return 0.95; }

    @Override
    protected int getHeroMaxHp() { return 1200; }

    @Override
    protected int getEnemyMaxNumber() { return 4; }

    @Override
    protected double getAceThreshold() { return 0.07; }

    @Override
    protected double getElitePlusThreshold() { return 0.25; }

    @Override
    protected double getEliteThreshold() { return 0.55; }

    @Override
    protected BufferedImage getBackgroundImage() { return ImageManager.BACKGROUND_IMAGE_EASY; }
}
