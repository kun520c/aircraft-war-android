package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.EnemySpawnProfile;
import java.util.Objects;

/** 只读取旧难度的数值钩子，不创建单英雄世界、不绑定 CoreWorld。每局独占。 */
public final class SharedBattleRules {
    private final AbstractDifficultyRules rules;

    public SharedBattleRules(Difficulty difficulty) {
        switch (Objects.requireNonNull(difficulty, "difficulty")) {
            case EASY: rules = new EasyDifficultyRules(); break;
            case MEDIUM: rules = new MediumDifficultyRules(); break;
            case HARD: rules = new HardDifficultyRules(); break;
            default: throw new IllegalArgumentException("difficulty");
        }
    }

    public Difficulty difficulty() { return rules.difficulty(); }
    public int heroHp() { return rules.heroMaxHp(); }
    public EnemySpawnProfile enemies() { return rules.getSpawnProfile(); }
    public boolean hasBoss() { return rules.hasBoss(); }
    public int bossHp() { return rules.bossHp(); }
    public int bossScore() { return rules.bossScoreInterval(); }
    public int spawnCycle(long tick) { return rules.enemySpawnCycle(progression(tick)); }
    public int heroShootCycle(long tick) { return rules.heroShootCycle(progression(tick)); }
    public int enemyShootCycle(long tick) { return rules.enemyShootCycle(progression(tick)); }
    public double enemyHpMultiplier(long tick) { return rules.enemyHpMultiplier(progression(tick)); }
    public double enemySpeedMultiplier(long tick) { return rules.enemySpeedMultiplier(progression(tick)); }

    private int progression(long tick) {
        // 饱和逻辑秒数，避免长局计时转 int 回绕；不使用墙钟或静态随机源。
        return rules.difficultyStep((int) Math.min(Integer.MAX_VALUE, tick / 25));
    }
}
