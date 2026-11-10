package edu.hitsz.aircraftwar.core.entity;

/**
 * 飞机共有的生命值。
 *
 * <p>对应桌面 {@code AbstractAircraft} 的 {@code hp}、{@code maxHp} 和 {@code decreaseHp}。
 * 英雄机和普通敌机继承本类。子弹、道具和其他尚未迁移的敌机仍直接使用 {@link FlyingObject}，
 * 不把射击、回血、经验和难度倍率提前放进这个父类。
 */
public abstract class AbstractAircraft extends FlyingObject {
    /** 最大生命。扣血不改变它。 */
    protected int maxHp;
    /** 当前生命。归零时保持为 0。 */
    protected int hp;

    protected AbstractAircraft(EntityKind kind, int locationX, int locationY, int speedX, int speedY, int hp) {
        super(kind, locationX, locationY, speedX, speedY);
        int initial = requirePositiveHitPoints(hp);
        this.hp = initial;
        this.maxHp = initial;
    }

    /**
     * 扣除非负伤害。结果不小于 0；降到 0 时飞机失效。
     * 0 伤害保持原生命和有效状态。负数不是伤害，直接拒绝，避免借此增加生命。
     * 合法伤害仍用 {@code int} 减法，过量时先得到负数再写成 0。
     */
    public void decreaseHp(int decrease) {
        if (decrease < 0) {
            throw new IllegalArgumentException("damage must not be negative: " + decrease);
        }
        hp -= decrease;
        if (hp <= 0) {
            hp = 0;
            vanish();
        }
    }

    public int getHp() {
        return hp;
    }

    public int getMaxHp() {
        return maxHp;
    }

    /**
     * 写入开局使用的初始生命。当前生命和最大生命都等于这个正数。
     *
     * <p>只对应 {@code HeroAircraft.resetForGame} 里给生命赋值的两行，供创建后、战斗前配置。
     * 它不补血，不重开一局，也不清除失效标记，因此不能当作回血或复活。
     * 0 和负数抛出 {@link IllegalArgumentException}，调用前的生命和有效状态保持不变。
     */
    public void setHitPoints(int hp) {
        int initial = requirePositiveHitPoints(hp);
        this.maxHp = initial;
        this.hp = initial;
    }

    private static int requirePositiveHitPoints(int hp) {
        if (hp <= 0) {
            throw new IllegalArgumentException("hit points must be positive: " + hp);
        }
        return hp;
    }
}
