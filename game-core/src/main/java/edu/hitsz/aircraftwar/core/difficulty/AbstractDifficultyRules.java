package edu.hitsz.aircraftwar.core.difficulty;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.EnemySpawnProfile;
import edu.hitsz.aircraftwar.core.world.WorldView;

/**
 * 三档难度共享的完整游戏流程模板与参数钩子。
 *
 * <p>{@link #advanceFrame(Frame)} 固定真实游戏阶段及致命碰撞的短路顺序；
 * {@link #apply(CoreWorld)} 固定参数安装与更新，子类只覆盖数值钩子。
 * 它不持有敌机、子弹或英雄，唯一的战场仍是 {@link CoreWorld}。
 *
 * <p>骨架顺序：首次安装静态参数，然后按当前递进刷新周期和倍率。
 * 静态参数的钩子顺序是英雄生命、敌机数量和基础生命、抽样阈值、Boss 资格、
 * Boss 分数间隔、Boss 基础生命、道具概率。
 * 动态参数的钩子顺序是递进值、敌机生成周期、英雄射击周期、敌机射击周期、
 * 敌机生命倍率、敌机速度倍率、Boss 生命倍率。
 * 动态数值先全部读出，再写入世界；某个钩子拒绝非法值时，本轮动态参数保持原样。
 *
 * <p>时间来自世界已经累计的活跃步。40 毫秒一步，秒数是
 * {@code (int) (elapsedTicks * 40L / 1000)}，与旧 {@code Game.getElapsedSeconds} 一致。
 * 暂停和结束后世界不再加步，因此这里也不会把递进往前推。
 */
public abstract class AbstractDifficultyRules {
    private CoreWorld bound;
    private boolean installed;

    public abstract Difficulty difficulty();

    /**
     * 一次调用最多推进一帧。世界的私有上下文执行阶段，子类不能覆写或重排骨架。
     * 暂停、终局只复制快照；配置失败只撤回尚未进入战斗的 tick。
     */
    public final WorldView advanceFrame(Frame frame) {
        if (frame == null) {
            throw new IllegalArgumentException("frame");
        }
        if (frame.isActive()) {
            frame.beginTick();
            try {
                frame.updateDifficulty(this);
            } catch (RuntimeException failure) {
                frame.rollbackTick();
                throw failure;
            }
            // M10 已批准：本步射击前读取火力时钟，到期先恢复直射；真实8秒及暂停续时不变。
            frame.expireFire();
            frame.spawnBoss();
            frame.spawnEnemies();
            frame.shootHero();
            frame.shootEnemies();
            frame.moveHeroBullets();
            frame.moveEnemyBullets();
            frame.moveHero();
            frame.moveEnemies();
            frame.moveProps();
            if (!frame.resolveEnemyBulletHits()) {
                frame.resolveHeroBulletHits();
                if (!frame.resolveAircraftCollisions()) {
                    frame.collectProps();
                }
            }
            frame.cleanInvalidObjects();
            frame.checkGameOver();
        }
        return frame.snapshot();
    }

    /**
     * 跨包执行桥，不是外部世界操作 API。所有阶段仅 protected，无实体/世界读取方法。
     * CoreWorld 的实现为私有内部类，实例只在 step 内交给 final 模板，不交给难度钩子。
     * 外部即使实现自己的上下文，也不能取得或推进任何 CoreWorld 的内部阶段。
     */
    public abstract static class Frame {
        protected Frame() { }

        protected abstract boolean isActive();
        protected abstract void beginTick();
        protected abstract void rollbackTick();
        protected abstract void updateDifficulty(AbstractDifficultyRules rules);
        protected abstract void expireFire();
        protected abstract void spawnBoss();
        protected abstract void spawnEnemies();
        protected abstract void shootHero();
        protected abstract void shootEnemies();
        protected abstract void moveHeroBullets();
        protected abstract void moveEnemyBullets();
        protected abstract void moveHero();
        protected abstract void moveEnemies();
        protected abstract void moveProps();
        protected abstract boolean resolveEnemyBulletHits();
        protected abstract void resolveHeroBulletHits();
        protected abstract boolean resolveAircraftCollisions();
        protected abstract void collectProps();
        protected abstract void cleanInvalidObjects();
        protected abstract void checkGameOver();
        protected abstract WorldView snapshot();
    }

    /** 首次应用通过世界绑定难度；此后只更新已绑定世界的动态参数。 */
    public final void apply(CoreWorld world) {
        if (world == null) {
            throw new IllegalArgumentException("world");
        }
        if (bound == null) {
            bindThroughWorld(world);
            return;
        }
        if (bound != world) {
            throw new IllegalStateException("difficulty rules belong to one world");
        }
        if (world.isGameOver()) {
            throw new IllegalStateException("difficulty cannot be applied after game over");
        }
        applyParameters(world);
    }

    private void bindThroughWorld(CoreWorld world) {
        // 先登记候选世界。useDifficulty 通过唯一绑定检查后回调 apply，此时只安装参数。
        bound = world;
        try {
            world.useDifficulty(this);
        } finally {
            if (!installed) {
                bound = null;
            }
        }
    }

    private void applyParameters(CoreWorld world) {
        // 所有钩子和校验先完成；失败不能安装半套参数或占用规则实例。
        int initialHeroHp = 0;
        EnemySpawnProfile profile = null;
        boolean boss = false;
        int interval = 0;
        int initialBossHp = 0;
        double probability = 0;
        if (!installed) {
            initialHeroHp = heroMaxHp();
            profile = spawnProfile();
            boss = hasBoss();
            interval = bossScoreInterval();
            initialBossHp = bossHp();
            probability = propProbability();
            requirePositive(initialHeroHp, "hero hp");
            requirePositive(interval, "boss interval");
            requirePositive(initialBossHp, "boss hp");
            if (!Double.isFinite(probability) || probability < 0 || probability > 1) {
                throw new IllegalArgumentException("prop probability must be between 0 and 1");
            }
        }
        int step = difficultyStep(elapsedSeconds(world.getElapsedTicks()));
        int spawnCycle = enemySpawnCycle(step);
        int heroCycle = heroShootCycle(step);
        int enemyCycle = enemyShootCycle(step);
        double hpMultiplier = enemyHpMultiplier(step);
        double speedMultiplier = enemySpeedMultiplier(step);
        double bossMultiplier = bossHpMultiplier(world.getBossSpawnCount());
        requirePositive(spawnCycle, "enemy spawn cycle");
        requirePositive(heroCycle, "hero shoot cycle");
        requirePositive(enemyCycle, "enemy shoot cycle");
        requireFactor(hpMultiplier, "enemy hp multiplier");
        requireFactor(speedMultiplier, "enemy speed multiplier");
        requireFactor(bossMultiplier, "boss hp multiplier");
        if (!installed) {
            profile.validateHpMultiplier(hpMultiplier);
            AbstractAircraft.scaledPositiveHitPoints(initialBossHp, bossMultiplier);
            // 先清除开局手动倍率，避免新静态参数被旧倍率交叉校验；上述整套参数已验证。
            world.setEnemySpawnMultipliers(1.0, 1.0);
            world.setBossHpMultiplier(1.0);
            world.setHeroHitPoints(initialHeroHp);
            world.setEnemySpawnProfile(profile);
            world.setBossRules(boss, interval, initialBossHp);
            world.setPropDropProbability(probability);
        } else {
            world.validateEnemySpawnMultipliers(hpMultiplier, speedMultiplier);
            world.validateBossHpMultiplier(bossMultiplier);
        }
        world.setEnemySpawnCycle(spawnCycle);
        world.setHeroShootCycle(heroCycle);
        world.setEnemyShootCycle(enemyCycle);
        world.setEnemySpawnMultipliers(hpMultiplier, speedMultiplier);
        world.setBossHpMultiplier(bossMultiplier);
        installed = true;
    }

    /** 旧 {@code Game.getElapsedSeconds}。 */
    public static int elapsedSeconds(int elapsedTicks) {
        if (elapsedTicks < 0) {
            throw new IllegalArgumentException("elapsed ticks must not be negative: " + elapsedTicks);
        }
        return (int) (elapsedTicks * 40L / 1000L);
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

    /** 旧 {@code Game.getDifficultyStep} 的默认值。普通和困难按 30 秒覆盖。 */
    protected int difficultyStep(int elapsedSeconds) {
        return 0;
    }

    /** 旧 {@code Game.getHeroMaxHp}。 */
    protected int heroMaxHp() {
        return 1000;
    }

    /** 旧 {@code Game.getEnemyMaxNumber}。 */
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

    /** 旧 {@code Game.getPropProbability}，供本局击毁掉落使用。 */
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

    /** 旧 {@code Game.getEnemyShootCycle}：没有单独覆盖时与英雄周期相同。 */
    protected int enemyShootCycle(int difficultyStep) {
        return heroShootCycle(difficultyStep);
    }

    protected abstract int enemySpawnCycle(int difficultyStep);

    protected abstract int heroShootCycle(int difficultyStep);

    protected abstract boolean hasBoss();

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
