package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.EnemySpawnProfile;

/**
 * 三档难度共享的模板方法抽象基类（对应上学期 {@code Game} 中的难度钩子体系）。
 *
 * <p>上学期由 {@code EasyGame}、{@code MediumGame}、{@code HardGame} 继承 {@code Game} 覆写难度参数；
 * 迁到跨平台 {@code game-core} 后，为让单机 {@link CoreWorld} 和实验五/六双人联机
 * {@link edu.hitsz.aircraftwar.core.world.SharedWorld} 共用同一套三档数值，将难度规则独立为本类：
 * <ul>
 *   <li>{@link #apply(CoreWorld)}、{@link #install(CoreWorld)}、{@link #refresh(CoreWorld)} 为
 *       {@code final} 模板方法，固定静态参数安装与动态难度刷新的顺序和原子校验；</li>
 *   <li>{@link EasyDifficultyRules}、{@link MediumDifficultyRules}、{@link HardDifficultyRules}
 *       作为具体子类，覆写各自的血量、生成周期、射击周期、Boss 间隔与递进倍率钩子。</li>
 * </ul>
 *
 * <p>本类不持有敌机、子弹或英雄实例，单机一帧主流程直接写在 {@link CoreWorld#step()} 中，
 * 不再通过额外的跨包桥接类层层转发。
 */
public abstract class AbstractDifficultyRules {
    /** 已绑定的单机世界；每份规则实例只服务一局，避免两局串用状态。 */
    private CoreWorld bound;

    /** 根据菜单选择的难度枚举创建对应规则实例，可直接传入 {@link CoreWorld#useDifficulty}。 */
    public static AbstractDifficultyRules create(Difficulty difficulty) {
        if (difficulty == null) {
            throw new IllegalArgumentException("difficulty");
        }
        switch (difficulty) {
            case EASY:
                return new EasyDifficultyRules();
            case MEDIUM:
                return new MediumDifficultyRules();
            case HARD:
                return new HardDifficultyRules();
            default:
                throw new IllegalArgumentException("difficulty");
        }
    }

    public abstract Difficulty difficulty();

    /**
     * 模板方法总入口：首次调用将本规则绑定并安装到单机世界，后续调用只刷新当前步的动态难度参数。
     */
    public final void apply(CoreWorld world) {
        if (world == null) {
            throw new IllegalArgumentException("world");
        }
        if (bound == null) {
            world.useDifficulty(this);
        } else {
            refresh(world);
        }
    }

    /**
     * 开局安装模板方法（由 {@link CoreWorld#useDifficulty} 调用）。
     *
     * <p>固定钩子读取顺序：英雄血量 → 敌机数量与各机型基础血量/抽样阈值 → Boss 开关/分差/基础血量
     * → 道具掉率 → 初始动态周期与倍率。先全部校验通过，再一次性写入世界，保证安装失败时不留下半成品状态。
     */
    public final void install(CoreWorld world) {
        if (world == null) {
            throw new IllegalArgumentException("world");
        }
        if (bound != null) {
            throw new IllegalStateException("difficulty rules already bound");
        }
        if (world.isDifficultyBound() || world.getElapsedTicks() != 0 || world.isGameOver()) {
            throw new IllegalStateException("difficulty must be bound once before the first step");
        }
        int initialHeroHp = heroMaxHp();
        EnemySpawnProfile profile = spawnProfile();
        boolean boss = hasBoss();
        int interval = bossScoreInterval();
        int initialBossHp = bossHp();
        double probability = propProbability();
        requirePositive(initialHeroHp, "hero hp");
        requirePositive(interval, "boss interval");
        requirePositive(initialBossHp, "boss hp");
        if (!Double.isFinite(probability) || probability < 0 || probability > 1) {
            throw new IllegalArgumentException("prop probability must be between 0 and 1");
        }

        DynamicParameters next = new DynamicParameters(world);
        profile.validateHpMultiplier(next.hpMultiplier);
        AbstractAircraft.scaledPositiveHitPoints(initialBossHp, next.bossMultiplier);

        // 先复位倍率，再依次写入静态与动态参数，避免与开局前手工倍率冲突。
        world.setEnemySpawnMultipliers(1.0, 1.0);
        world.setBossHpMultiplier(1.0);
        world.setHeroHitPoints(initialHeroHp);
        world.setEnemySpawnProfile(profile);
        world.setBossRules(boss, interval, initialBossHp);
        world.setPropDropProbability(probability);
        next.writeTo(world);
        bound = world;
    }

    /**
     * 逐帧动态刷新模板方法（由 {@link CoreWorld#step()} 在每个活动步开头调用）。
     *
     * <p>按当前活跃逻辑步计算递进档位，先读完并校验所有动态钩子，再一次性写回世界。
     */
    public final void refresh(CoreWorld world) {
        if (world == null || bound == null || bound != world || world.isGameOver()) {
            throw new IllegalStateException("refresh requires the bound, open world");
        }
        DynamicParameters next = new DynamicParameters(world);
        world.validateEnemySpawnMultipliers(next.hpMultiplier, next.speedMultiplier);
        world.validateBossHpMultiplier(next.bossMultiplier);
        next.writeTo(world);
    }

    /** 暂存并校验单步全部动态参数，确保钩子抛出非法值时不会只改一半世界状态。 */
    private final class DynamicParameters {
        final int spawnCycle;
        final int heroCycle;
        final int enemyCycle;
        final double hpMultiplier;
        final double speedMultiplier;
        final double bossMultiplier;

        DynamicParameters(CoreWorld world) {
            int step = difficultyStep(elapsedSeconds(world.getElapsedTicks()));
            spawnCycle = enemySpawnCycle(step);
            heroCycle = heroShootCycle(step);
            enemyCycle = enemyShootCycle(step);
            hpMultiplier = enemyHpMultiplier(step);
            speedMultiplier = enemySpeedMultiplier(step);
            bossMultiplier = bossHpMultiplier(world.getBossSpawnCount());
            requirePositive(spawnCycle, "enemy spawn cycle");
            requirePositive(heroCycle, "hero shoot cycle");
            requirePositive(enemyCycle, "enemy shoot cycle");
            requireFactor(hpMultiplier, "enemy hp multiplier");
            requireFactor(speedMultiplier, "enemy speed multiplier");
            requireFactor(bossMultiplier, "boss hp multiplier");
        }

        void writeTo(CoreWorld world) {
            world.setEnemySpawnCycle(spawnCycle);
            world.setHeroShootCycle(heroCycle);
            world.setEnemyShootCycle(enemyCycle);
            world.setEnemySpawnMultipliers(hpMultiplier, speedMultiplier);
            world.setBossHpMultiplier(bossMultiplier);
        }
    }

    /** 对应旧 {@code Game.getElapsedSeconds()}：每步 40 ms，暂停不累加逻辑步。 */
    public static int elapsedSeconds(int elapsedTicks) {
        if (elapsedTicks < 0) {
            throw new IllegalArgumentException("elapsed ticks must not be negative: " + elapsedTicks);
        }
        return (int) ((long) elapsedTicks * LogicField.STEP_MILLIS / 1000L);
    }

    public final EnemySpawnProfile getSpawnProfile() {
        return spawnProfile();
    }

    protected final EnemySpawnProfile spawnProfile() {
        return new EnemySpawnProfile(
                enemyMaxNumber(),
                mobHp(),
                eliteHp(),
                elitePlusHp(),
                superEliteHp(),
                aceThreshold(),
                elitePlusThreshold(),
                eliteThreshold());
    }

    // ==================== 模板钩子方法（对应原版 Game 的难度钩子） ====================

    /** 难度递进档位（普通/困难每 30 秒加 1，对应旧 {@code Game.getDifficultyStep}）。 */
    protected int difficultyStep(int elapsedSeconds) {
        return 0;
    }

    /** 英雄机初始最大血量（对应旧 {@code Game.getHeroMaxHp}）。 */
    protected int heroMaxHp() {
        return 1000;
    }

    /** 屏幕同时存活的敌机上限（对应旧 {@code Game.getEnemyMaxNumber}）。 */
    protected int enemyMaxNumber() {
        return 5;
    }

    protected int mobHp() {
        return 30;
    }

    protected int eliteHp() {
        return 30;
    }

    protected int elitePlusHp() {
        return 30;
    }

    protected int superEliteHp() {
        return 30;
    }

    protected double aceThreshold() {
        return 0.10;
    }

    protected double elitePlusThreshold() {
        return 0.30;
    }

    protected double eliteThreshold() {
        return 0.60;
    }

    protected int bossHp() {
        return 180;
    }

    /** 击毁敌机后的道具掉落概率（对应旧 {@code Game.getPropProbability}）。 */
    protected double propProbability() {
        return 0.9;
    }

    protected double enemyHpMultiplier(int difficultyStep) {
        return 1.0;
    }

    protected double enemySpeedMultiplier(int difficultyStep) {
        return 1.0;
    }

    protected double bossHpMultiplier(int bossSpawnCount) {
        return 1.0;
    }

    /** 敌机射击周期；子类未单独覆写时默认与英雄射击周期一致。 */
    protected int enemyShootCycle(int difficultyStep) {
        return heroShootCycle(difficultyStep);
    }

    protected abstract int enemySpawnCycle(int difficultyStep);

    protected abstract int heroShootCycle(int difficultyStep);

    protected boolean hasBoss() {
        return difficulty().isBossEnabled();
    }

    protected abstract int bossScoreInterval();

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
    }

    private static void requireFactor(double factor, String name) {
        if (!Double.isFinite(factor) || factor <= 0) {
            throw new IllegalArgumentException(name + " must be positive and finite");
        }
    }
}
