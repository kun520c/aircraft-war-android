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
        this.hp = hp;
        this.maxHp = hp;
    }

    /**
     * 扣除生命。结果不小于 0；降到 0 时飞机失效。
     * 运算和旧方法一样使用 {@code int} 减法，过量伤害先变成负数再被写成 0。
     */
    public void decreaseHp(int decrease) {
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
     * 把当前生命和最大生命写成同一个明确数值。
     *
     * <p>只对应 {@code HeroAircraft.resetForGame} 里的两行赋值。
     * 不恢复坐标，不清除已经失效的标记，也不处理等级、威力或冲刺。
     * 这不是 {@code increaseHp}，不会按旧上限截断。
     */
    public void setHitPoints(int hp) {
        this.maxHp = hp;
        this.hp = hp;
    }
}
