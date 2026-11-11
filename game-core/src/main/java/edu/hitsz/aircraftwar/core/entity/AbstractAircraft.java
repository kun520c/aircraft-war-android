package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.strategy.ShootStrategy;

import java.util.ArrayList;
import java.util.List;

/**
 * 飞机共有的生命值和射击委托。
 *
 * <p>对应桌面 {@code AbstractAircraft} 的 {@code hp}、{@code maxHp}、{@code decreaseHp} 和 {@code shoot()}。
 * 英雄和五类敌机继承本类；子弹、道具使用 {@link FlyingObject}。
 * 回血、经验和难度倍率不在这里。射击策略由具体飞机在构造时组合进来；没有策略时返回空列表。
 */
public abstract class AbstractAircraft extends FlyingObject {
    /** 最大生命。扣血不改变它。 */
    protected int maxHp;
    /** 当前生命。归零时保持为 0。 */
    protected int hp;
    /**
     * 当前弹道。为空时 {@link #shoot()} 返回空列表。
     * 普通敌机不设置它，因此不会射击。
     */
    protected ShootStrategy shootStrategy;
    /** 1 表示向下，-1 表示向上。没有单独声明时沿用旧父类初值 1。 */
    protected int direction = 1;
    /** 没有单独声明时沿用旧父类初值 10。英雄构造时改成 30。 */
    protected int power = 10;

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

    /**
     * 按倍数缩放最大生命和当前生命。
     * 截断方式与旧 {@code AbstractAircraft.scaleHp} 相同，是向零的 {@code (int)}。
     * 非有限、非正或把活体生命截断到 0 的倍率拒绝，防止出现仍可射击的零生命飞机。
     */
    public void scaleHp(double factor) {
        int scaledMax = scaledPositiveHitPoints(maxHp, factor);
        int scaledHp = hp == 0 ? 0 : scaledPositiveHitPoints(hp, factor);
        this.maxHp = scaledMax;
        this.hp = scaledHp;
    }

    /** 校验生成配置时也复用同一截断规则，不创建或修改实体。 */
    public static int scaledPositiveHitPoints(int hp, double factor) {
        if (hp <= 0 || !Double.isFinite(factor) || factor <= 0 || (int) (hp * factor) <= 0) {
            throw new IllegalArgumentException("scaled hit points must remain positive");
        }
        return (int) (hp * factor);
    }

    public void setShootStrategy(ShootStrategy strategy) {
        this.shootStrategy = strategy;
    }

    public int getDirection() {
        return direction;
    }

    public int getPower() {
        return power;
    }

    /**
     * 把本机中心、有效纵速、方向和威力交给当前策略。
     *
     * <p>对应桌面 {@code AbstractAircraft.shoot()}。纵速使用 {@link #getSpeedY()}，
     * 冻结时是 0。没有策略时返回新的空列表，不返回 {@code null}。
     * 这里不切换火力，也不在一段时间后恢复直射。
     */
    public List<Bullet> shoot() {
        if (shootStrategy == null) {
            return new ArrayList<>();
        }
        return shootStrategy.shoot(getLocationX(), getLocationY(), getSpeedY(), direction, power);
    }

    private static int requirePositiveHitPoints(int hp) {
        if (hp <= 0) {
            throw new IllegalArgumentException("hit points must be positive: " + hp);
        }
        return hp;
    }
}
