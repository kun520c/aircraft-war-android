package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.EnemySpawnProfile;

/**
 * 三档数值由同包的难度类定义，具体规则方法是 protected。
 * SharedWorld 通过这里取值，既能沿用单机规则，也不用创建单机世界。
 */
public final class SharedBattleRules {
    private final AbstractDifficultyRules rules;

    public SharedBattleRules(Difficulty difficulty) {
        rules = AbstractDifficultyRules.create(difficulty);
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
        // 联机步数是 long，复用按 int 步数计算的单机逻辑秒，超长局仍保持最高难度。
        int ticks = (int) Math.min(tick, Integer.MAX_VALUE);
        return rules.difficultyStep(AbstractDifficultyRules.elapsedSeconds(ticks));
    }
}
