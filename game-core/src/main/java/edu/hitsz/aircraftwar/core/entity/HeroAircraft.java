package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.strategy.StraightShootStrategy;

/**
 * 一名玩家的英雄机。每次 {@code new} 得到独立实例，没有 {@code getInstance}。
 *
 * <p>桌面 {@code HeroAircraft} 在类加载时创建唯一静态对象，另一个 {@code Game} 和两种火力道具都会改到它。
 * 服务端一个进程里有多个房间，每个房间的玩家必须各自持有一架英雄。
 * 坐标、生命、冻结、减速、冲刺和这架英雄自己的直射策略都在这个对象上。
 * 调用方传入中心坐标，本类不从图片高度推算出生位置。
 *
 * <p>旧英雄把 {@code power} 和 {@code direction} 又声明了一遍，并覆盖 {@code shoot()} 去读子类字段。
 * 父类那一对字段仍是 10 和 1，但英雄的发射路径读不到它们。
 * 这里只保留父类字段，构造时写成 30 和 -1，再走父类那条委托。
 * 策略实际收到的威力、方向、纵向速度和中心与旧覆盖方法相同。
 */
public final class HeroAircraft extends AbstractAircraft {
    /**
     * 沿用旧静态对象在 {@code resetForGame} 之前的构造参数 1000。
     *
     * <p>简单模式的 1200 和困难模式的 800 由难度模板在开局写入，不在这个构造里选择。
     * 升级加的是最大生命，不改血包上限。需要直接指定血量时使用
     * {@link #HeroAircraft(int, int, int)} 或 {@link #setHitPoints(int)}。
     */
    public HeroAircraft(int locationX, int locationY) {
        this(locationX, locationY, 1000);
    }

    /** 当前生命和最大生命都等于调用方给出的正数初始值。射击威力和方向不随这个血量改变。 */
    public HeroAircraft(int locationX, int locationY, int hp) {
        super(EntityKind.HERO_AIRCRAFT, locationX, locationY, 0, 0, hp);
        this.power = 30;
        this.direction = -1;
        this.bloodCap = hp;
        setShootStrategy(new StraightShootStrategy(true));
    }

    /**
     * 血包允许补到的上限。来自开局生命，不是升级后的最大生命。
     * {@link #setHitPoints(int)} 会把它改成新的开局值；{@link #increaseHp(int)} 不会。
     */
    public int getBloodCap() {
        return bloodCap;
    }

    /**
     * 增加当前生命，不超过最大生命。
     * 已失效的英雄不会因此复活，最大生命和血包上限都不变。
     * 负数不是治疗，直接拒绝。
     */
    public void increaseHp(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("heal must not be negative: " + amount);
        }
        if (notValid() || amount == 0) {
            return;
        }
        hp = (int) Math.min((long) hp + amount, maxHp);
    }

    @Override
    public void setHitPoints(int hp) {
        super.setHitPoints(hp);
        this.bloodCap = hp;
    }

    public int getLevel() {
        return level;
    }

    public int getExperience() {
        return experience;
    }

    /** 旧 {@code level * 10 + 20}。 */
    public int getExperienceToNextLevel() {
        return (int) Math.min((long) level * 10 + 20, Integer.MAX_VALUE);
    }

    /**
     * 增加经验并连续升级。返回这次升了几级。
     * 每级最大生命 +60、当前生命最多 +60、威力 +3、冲刺冷却 -5，冷却不低于 25。
     * 血包上限不动。
     */
    public int addExperience(int amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("experience must not be negative: " + amount);
        }
        if (notValid() || amount == 0) {
            return 0;
        }
        long remaining = (long) experience + amount;
        int levelsGained = 0;
        while (remaining >= getExperienceToNextLevel() && level < Integer.MAX_VALUE) {
            remaining -= getExperienceToNextLevel();
            level++;
            levelsGained++;
            maxHp = (int) Math.min((long) maxHp + hpGainPerLevel, Integer.MAX_VALUE);
            hp = (int) Math.min((long) hp + hpGainPerLevel, maxHp);
            power = (int) Math.min((long) power + 3, Integer.MAX_VALUE);
            cooldownDuration = Math.max(cooldownMin, cooldownDuration - cooldownReduction);
        }
        experience = (int) Math.min(remaining, Integer.MAX_VALUE);
        return levelsGained;
    }

    /** 冷却、冲刺和无敌都为 0 才能开始。记下冲刺前的中心。 */
    public void startDash() {
        if (cooldownTicks > 0 || dashTicks > 0 || invincibleTicks > 0) {
            return;
        }
        preDashX = getLocationX();
        preDashY = getLocationY();
        isDashing = true;
        dashTicks = dashDuration;
    }

    public boolean isDashing() {
        return isDashing;
    }

    public boolean isInvincible() {
        return isDashing || invincibleTicks > 0;
    }

    /** 冲刺已经结束，并且无敌计数还大于 4。这个窗口里可以撞掉普通敌机。 */
    public boolean isPreRestoreInvincible() {
        return !isDashing && invincibleTicks > invincibleTicksAtRestore;
    }

    public int getCooldownTicks() {
        return cooldownTicks;
    }

    public int getCooldownDuration() {
        return cooldownDuration;
    }

    public int getDashTicks() {
        return dashTicks;
    }

    public int getDashDuration() {
        return dashDuration;
    }

    /**
     * 冲刺中的位移不走基类 {@code move}。
     * 先把剩余冲刺步减 1，再向上移动 25，中心小于 0 时停在 0。
     * 冲刺走完的同一步进入 6 步无敌。无敌减到 4 时回到冲刺前的位置。
     * 无敌减到 0 的同一步才开始冷却。没有冲刺时仍处理冻结和减速。
     */
    @Override
    public void forward() {
        if (dashTicks > 0) {
            dashTicks--;
            int nextY = getLocationY() + dashSpeedY;
            if (nextY < 0) {
                nextY = 0;
            }
            setLocation(getLocationX(), nextY);
            if (dashTicks == 0) {
                isDashing = false;
                invincibleTicks = invincibleDuration;
            }
            return;
        }
        super.forward();
        if (invincibleTicks > 0) {
            invincibleTicks--;
            if (invincibleTicks == invincibleTicksAtRestore) {
                setLocation(preDashX, preDashY);
            }
            if (invincibleTicks == 0) {
                cooldownTicks = cooldownDuration;
            }
            return;
        }
        if (cooldownTicks > 0) {
            cooldownTicks--;
        }
    }

    /** 血包上限。升级可以抬高最大生命，但不能把这个开局上限一起抬高。 */
    private int bloodCap;
    private int level;
    private int experience;
    private boolean isDashing;
    private int dashTicks;
    private int invincibleTicks;
    private int preDashX;
    private int preDashY;
    private int cooldownTicks;
    private int cooldownDuration = 125;
    private final int hpGainPerLevel = 60;
    private final int dashDuration = 6;
    private final int dashSpeedY = -25;
    private final int invincibleDuration = 6;
    private final int invincibleTicksAtRestore = 4;
    private final int cooldownReduction = 5;
    private final int cooldownMin = 25;
}
