package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;

/**
 * 困难难度。生成周期、生命、速度、Boss 间隔和 Boss 生命倍率来自 {@code HardGame}。
 * 每 30 个逻辑秒，生成周期为 {@code max(6, 12 - step * 2)}，
 * 敌机生命 {@code 1 + step * 0.15}，速度 {@code 1 + step * 0.10}。
 * Boss 基础生命 250，倍率 {@code 1 + bossSpawnCount * 0.3}，在召唤前读取当前次数。
 *
 * <p>英雄射击周期的方向是随递进延长。旧 {@code HardGame.getShootCycle()} 的
 * {@code max(8, 14 - step)} 是缩短，禁止当作新规则。
 * M11 正式默认：英雄 {@code min(24, 14 + step)}，敌机 {@code max(8, 14 - step)}。
 * 双策略构造继续允许调用方显式选择其他周期。
 */
public final class HardDifficultyRules extends AbstractDifficultyRules {
    private final ShootCycleRule heroShoot;
    private final ShootCycleRule enemyShoot;

    public HardDifficultyRules() {
        this(new IncreasingShootCycle(14, 1, 24), new DecreasingShootCycle(14, 1, 8));
    }

    public HardDifficultyRules(ShootCycleRule heroShoot, ShootCycleRule enemyShoot) {
        if (heroShoot == null || enemyShoot == null) {
            throw new IllegalArgumentException("shoot cycle rule");
        }
        this.heroShoot = heroShoot;
        this.enemyShoot = enemyShoot;
    }

    @Override
    public Difficulty difficulty() {
        return Difficulty.HARD;
    }

    @Override
    protected int difficultyStep(int elapsedSeconds) {
        return elapsedSeconds / 30;
    }

    @Override
    protected int heroMaxHp() {
        return 800;
    }

    @Override
    protected int enemyMaxNumber() {
        return 7;
    }

    @Override
    protected int mobHp() {
        return 45;
    }

    @Override
    protected int eliteHp() {
        return 50;
    }

    @Override
    protected int elitePlusHp() {
        return 50;
    }

    @Override
    protected int superEliteHp() {
        return 60;
    }

    @Override
    protected int bossHp() {
        return 250;
    }

    @Override
    protected double propProbability() {
        return 0.7;
    }

    @Override
    protected double aceThreshold() {
        return 0.13;
    }

    @Override
    protected double elitePlusThreshold() {
        return 0.35;
    }

    @Override
    protected double eliteThreshold() {
        return 0.65;
    }

    @Override
    protected int enemySpawnCycle(int difficultyStep) {
        return Math.max(6, 12 - difficultyStep * 2);
    }

    @Override
    protected int heroShootCycle(int difficultyStep) {
        return heroShoot.cycle(difficultyStep);
    }

    @Override
    protected int enemyShootCycle(int difficultyStep) {
        return enemyShoot.cycle(difficultyStep);
    }

    @Override
    protected double bossHpMultiplier(int bossSpawnCount) {
        return 1.0 + bossSpawnCount * 0.3;
    }

    @Override
    protected double enemyHpMultiplier(int difficultyStep) {
        return 1.0 + difficultyStep * 0.15;
    }

    @Override
    protected double enemySpeedMultiplier(int difficultyStep) {
        return 1.0 + difficultyStep * 0.10;
    }

    @Override
    protected boolean hasBoss() {
        return true;
    }

    @Override
    protected int bossScoreInterval() {
        return 120;
    }
}
