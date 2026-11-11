package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.HeroAircraft;

import java.util.Objects;

/**
 * 英雄在快照时刻的领域/HUD 状态。只保存基本类型，不保留英雄、策略或世界引用。
 * 坐标、当前/最大生命仍读取 WorldView.getHero()，不在此重复。
 * 这不是存档或网络协议；改变世界不会改变已经返回的值。
 */
public final class HeroStatusView {
    private final int level;
    private final int experience;
    private final int experienceToNextLevel;
    private final int power;
    private final boolean dashing;
    private final boolean invincible;
    private final int dashTicks;
    private final int dashDuration;
    private final int cooldownTicks;
    private final int cooldownDuration;
    private final boolean preRestoreInvincible;
    private final int bloodCap;

    public HeroStatusView(
            int level,
            int experience,
            int experienceToNextLevel,
            int power,
            boolean dashing,
            boolean invincible,
            int dashTicks,
            int dashDuration,
            int cooldownTicks,
            int cooldownDuration,
            boolean preRestoreInvincible,
            int bloodCap) {
        if (level < 0 || experience < 0 || experienceToNextLevel <= 0 || power < 0
                || dashTicks < 0 || dashDuration <= 0 || dashTicks > dashDuration
                || cooldownTicks < 0 || cooldownDuration <= 0 || bloodCap <= 0) {
            throw new IllegalArgumentException("hero status values");
        }
        this.level = level;
        this.experience = experience;
        this.experienceToNextLevel = experienceToNextLevel;
        this.power = power;
        this.dashing = dashing;
        this.invincible = invincible;
        this.dashTicks = dashTicks;
        this.dashDuration = dashDuration;
        this.cooldownTicks = cooldownTicks;
        this.cooldownDuration = cooldownDuration;
        this.preRestoreInvincible = preRestoreInvincible;
        this.bloodCap = bloodCap;
    }

    static HeroStatusView of(HeroAircraft hero) {
        return new HeroStatusView(
                hero.getLevel(),
                hero.getExperience(),
                hero.getExperienceToNextLevel(),
                hero.getPower(),
                hero.isDashing(),
                hero.isInvincible(),
                hero.getDashTicks(),
                hero.getDashDuration(),
                hero.getCooldownTicks(),
                hero.getCooldownDuration(),
                hero.isPreRestoreInvincible(),
                hero.getBloodCap());
    }

    /** 当前等级，初始为 0。 */
    public int getLevel() { return level; }

    /** 当前等级内已累积经验；升级时扣除对应阈值。 */
    public int getExperience() { return experience; }

    /** 从当前等级升到下一级的完整经验阈值，不是尚差的经验。 */
    public int getExperienceToNextLevel() { return experienceToNextLevel; }

    /** 英雄当前射击威力；EntityView 的 power 仍只表示子弹威力。 */
    public int getPower() { return power; }

    /** 当前是否正在冲刺。 */
    public boolean isDashing() { return dashing; }

    /** 冲刺中或冲刺后的无敌窗口；Boss 碰撞仍可能致命。 */
    public boolean isInvincible() { return invincible; }

    /** 冲刺剩余活跃逻辑步，暂停不递减。 */
    public int getDashTicks() { return dashTicks; }

    /** 每次冲刺总步数，当前规则为 6。 */
    public int getDashDuration() { return dashDuration; }

    /** 当前冷却剩余步数；无敌结束当步才开始冷却。 */
    public int getCooldownTicks() { return cooldownTicks; }

    /** 当前等级下下一次冷却的总步数；升级可能使其小于尚未结束的旧冷却。 */
    public int getCooldownDuration() { return cooldownDuration; }

    /** 冲刺结束后、位置复位前的无敌窗口；其中可撞毁非 Boss 敌机。 */
    public boolean isPreRestoreInvincible() { return preRestoreInvincible; }

    /** 开局血包恢复上限；升级提高 maxHp 时此值不变。 */
    public int getBloodCap() { return bloodCap; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof HeroStatusView)) return false;
        HeroStatusView that = (HeroStatusView) other;
        return level == that.level
                && experience == that.experience
                && experienceToNextLevel == that.experienceToNextLevel
                && power == that.power
                && dashing == that.dashing
                && invincible == that.invincible
                && dashTicks == that.dashTicks
                && dashDuration == that.dashDuration
                && cooldownTicks == that.cooldownTicks
                && cooldownDuration == that.cooldownDuration
                && preRestoreInvincible == that.preRestoreInvincible
                && bloodCap == that.bloodCap;
    }

    @Override
    public int hashCode() {
        return Objects.hash(level, experience, experienceToNextLevel, power, dashing, invincible,
                dashTicks, dashDuration, cooldownTicks, cooldownDuration, preRestoreInvincible, bloodCap);
    }
}
