package edu.hitsz.aircraftwar.core.world;

/**
 * 敌机随机生成使用的固定参数。
 *
 * <p>概率沿用旧 {@code Game.spawnEnemy} 的抽样顺序：王牌、精锐、精英、普通。
 * 三个阈值是累积上限，不是各自的独立概率。具体数值由难度规则以后填入，
 * 这里不写死简单、普通或困难的某一套。
 */
public final class EnemySpawnProfile {
    private final int maxAlive;
    private final int mobHp;
    private final int eliteHp;
    private final int elitePlusHp;
    private final int superEliteHp;
    private final double aceThreshold;
    private final double elitePlusThreshold;
    private final double eliteThreshold;

    public EnemySpawnProfile(
            int maxAlive,
            int mobHp,
            int eliteHp,
            int elitePlusHp,
            int superEliteHp,
            double aceThreshold,
            double elitePlusThreshold,
            double eliteThreshold) {
        if (maxAlive <= 0) {
            throw new IllegalArgumentException("max alive must be positive: " + maxAlive);
        }
        requirePositive(mobHp, "mob hp");
        requirePositive(eliteHp, "elite hp");
        requirePositive(elitePlusHp, "elite plus hp");
        requirePositive(superEliteHp, "super elite hp");
        requireFinite(aceThreshold, "ace threshold");
        requireFinite(elitePlusThreshold, "elite plus threshold");
        requireFinite(eliteThreshold, "elite threshold");
        if (aceThreshold < 0 || eliteThreshold > 1
                || aceThreshold > elitePlusThreshold || elitePlusThreshold > eliteThreshold) {
            throw new IllegalArgumentException("thresholds must satisfy 0 <= ace <= plus <= elite <= 1");
        }
        this.maxAlive = maxAlive;
        this.mobHp = mobHp;
        this.eliteHp = eliteHp;
        this.elitePlusHp = elitePlusHp;
        this.superEliteHp = superEliteHp;
        this.aceThreshold = aceThreshold;
        this.elitePlusThreshold = elitePlusThreshold;
        this.eliteThreshold = eliteThreshold;
    }

    /** 在写入配置前校验四种敌机都不会缩放成零生命。 */
    public void validateHpMultiplier(double multiplier) {
        edu.hitsz.aircraftwar.core.entity.AbstractAircraft.scaledPositiveHitPoints(mobHp, multiplier);
        edu.hitsz.aircraftwar.core.entity.AbstractAircraft.scaledPositiveHitPoints(eliteHp, multiplier);
        edu.hitsz.aircraftwar.core.entity.AbstractAircraft.scaledPositiveHitPoints(elitePlusHp, multiplier);
        edu.hitsz.aircraftwar.core.entity.AbstractAircraft.scaledPositiveHitPoints(superEliteHp, multiplier);
    }

    public int getMaxAlive() {
        return maxAlive;
    }

    public int getMobHp() {
        return mobHp;
    }

    public int getEliteHp() {
        return eliteHp;
    }

    public int getElitePlusHp() {
        return elitePlusHp;
    }

    public int getSuperEliteHp() {
        return superEliteHp;
    }

    public double getAceThreshold() {
        return aceThreshold;
    }

    public double getElitePlusThreshold() {
        return elitePlusThreshold;
    }

    public double getEliteThreshold() {
        return eliteThreshold;
    }

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }
}
