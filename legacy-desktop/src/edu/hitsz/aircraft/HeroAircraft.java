package edu.hitsz.aircraft;

import edu.hitsz.application.ImageManager;
import edu.hitsz.application.Main;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.strategy.StraightShootStrategy;

import java.util.LinkedList;
import java.util.List;

/**
 * 英雄飞机，游戏玩家操控
 * @author hitsz
 */
public class HeroAircraft extends AbstractAircraft {

    private static final HeroAircraft singleton = new HeroAircraft(Main.WINDOW_WIDTH / 2,
            Main.WINDOW_HEIGHT - ImageManager.HERO_IMAGE.getHeight() ,
            0, 0, 1000);

    private static final int INITIAL_BULLET_POWER = 30;
    private static final int HP_GAIN_PER_LEVEL = 60;

    private int power = INITIAL_BULLET_POWER;

    //子弹射击方向 (向上发射：-1，向下发射：1)
    private int direction = -1;

    // ==================== 等级系统 ====================
    /** 当前等级 */
    private int level = 0;
    /** 当前经验值 */
    private int experience = 0;

    /** 获取当前等级 */
    public int getLevel() { return level; }
    /** 获取当前经验值 */
    public int getExperience() { return experience; }
    /** 获取升级所需经验 */
    public int getExperienceToNextLevel() { return level * 10 + 20; }

    /** 获得经验并处理升级，返回升级次数 */
    public int addExperience(int amount) {
        experience += amount;
        int levelsGained = 0;
        while (experience >= getExperienceToNextLevel()) {
            experience -= getExperienceToNextLevel();
            level++;
            levelsGained++;
            maxHp += HP_GAIN_PER_LEVEL;
            hp = Math.min(hp + HP_GAIN_PER_LEVEL, maxHp);
            power += 3;
            cooldownDuration = Math.max(COOLDOWN_MIN, cooldownDuration - COOLDOWN_REDUCTION);
        }
        return levelsGained;
    }

    /** 子弹威力 */
    public int getPower() { return power; }

    // ==================== 冲刺技能 ====================
    /** 是否正在冲刺 */
    private boolean isDashing = false;
    /** 冲刺剩余帧数 */
    private int dashTicks = 0;
    /** 冲刺持续时间（帧数，6帧 ≈ 240ms） */
    private static final int DASH_DURATION = 6;
    /** 冲刺速度（向上） */
    private static final int DASH_SPEED_Y = -25;
    /** 冲刺后无敌剩余帧数 */
    private int invincibleTicks = 0;
    /** 冲刺后无敌持续时间（6帧 = 0.24s @ 25fps，复位前2帧 + 复位后4帧） */
    private static final int INVINCIBLE_DURATION = 6;
    private static final int INVINCIBLE_TICKS_AT_RESTORE = 4;
    /** 冲刺前位置（用于无敌中途复位） */
    private int preDashX, preDashY;
    /** 冷却剩余帧数 */
    private int cooldownTicks = 0;
    private static final int INITIAL_COOLDOWN_TICKS = 125;
    /** 当前等级下的冷却总步数。 */
    private int cooldownDuration = INITIAL_COOLDOWN_TICKS;
    /** 每次升级冷却减少量（5帧 = 0.2s） */
    private static final int COOLDOWN_REDUCTION = 5;
    /** 冷却最低值（25帧 = 1s） */
    private static final int COOLDOWN_MIN = 25;

    private HeroAircraft(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp);
        this.setShootStrategy(new StraightShootStrategy(true));
    }

    public static HeroAircraft getInstance() {
        return singleton;
    }

    /** 启动冲刺（仅在未冷却时有效） */
    public void startDash() {
        if (cooldownTicks > 0 || dashTicks > 0 || invincibleTicks > 0) return;
        preDashX = this.locationX;
        preDashY = this.locationY;
        isDashing = true;
        dashTicks = DASH_DURATION;
    }

    /** 是否正在冲刺中 */
    public boolean isDashing() {
        return isDashing;
    }

    /** 是否处于无敌状态（冲刺中 或 冲刺后短暂无敌） */
    public boolean isInvincible() {
        return isDashing || invincibleTicks > 0;
    }

    /** 是否处于无敌前期（复位前，可撞击摧毁非Boss敌机） */
    public boolean isPreRestoreInvincible() {
        return !isDashing && invincibleTicks > INVINCIBLE_TICKS_AT_RESTORE;
    }

    /** 冷却剩余帧数 */
    public int getCooldownTicks() {
        return cooldownTicks;
    }

    /** 冷却总帧数（随等级动态变化） */
    public int getCooldownDuration() {
        return cooldownDuration;
    }

    /** 冲刺剩余帧数 */
    public int getDashTicks() {
        return dashTicks;
    }

    /** 冲刺总帧数 */
    public int getDashDuration() {
        return DASH_DURATION;
    }

    @Override
    public void forward() {
        // 冲刺移动
        if (dashTicks > 0) {
            dashTicks--;
            locationY += DASH_SPEED_Y;
            if (locationY < 0) locationY = 0;
            if (dashTicks == 0) {
                isDashing = false;
                invincibleTicks = INVINCIBLE_DURATION;
            }
        } else if (invincibleTicks > 0) {
            invincibleTicks--;
            // 先回到冲刺起点，剩余无敌时间内仍能挡住敌弹。
            if (invincibleTicks == INVINCIBLE_TICKS_AT_RESTORE) {
                this.locationX = preDashX;
                this.locationY = preDashY;
            }
            if (invincibleTicks == 0) {
                cooldownTicks = cooldownDuration;
            }
        } else if (cooldownTicks > 0) {
            cooldownTicks--;
        }
    }

    @Override
    public List<BaseBullet> shoot() {
        // 委托给策略模式，支持弹道切换
        if (shootStrategy != null) {
            return shootStrategy.shoot(
                    this.getLocationX(),
                    this.getLocationY(),
                    this.getSpeedY(),
                    this.direction,
                    this.power
            );
        }
        return new LinkedList<>();
    }

    public void increaseHp(int healAmount) {
        int newHp = Math.min(this.hp + healAmount, this.maxHp);
        this.hp = newHp;
    }

    public void resetForGame(int maxHp) {
        this.maxHp = maxHp;
        this.hp = maxHp;
        this.isValid = true;
        this.locationX = Main.WINDOW_WIDTH / 2;
        this.locationY = Main.WINDOW_HEIGHT - ImageManager.HERO_IMAGE.getHeight();
        this.level = 0;
        this.experience = 0;
        this.power = INITIAL_BULLET_POWER;
        this.isDashing = false;
        this.dashTicks = 0;
        this.invincibleTicks = 0;
        this.cooldownTicks = 0;
        this.cooldownDuration = INITIAL_COOLDOWN_TICKS;
        this.setShootStrategy(new StraightShootStrategy(true));
    }
}
