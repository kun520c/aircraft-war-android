package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.observer.PropObserver;
import edu.hitsz.aircraftwar.core.strategy.ScatterShootStrategy;

import java.util.Random;

/**
 * 王牌敌机：散射，蛇形横向移动，炸弹只掉血。
 *
 * <p>横向规则与精锐相同，但速度、弹道、炸弹和冰冻都按王牌自己的旧方法实现，
 * 不抽成通用蛇形组件。初始方向和转向使用构造时传入的 {@link Random}。
 * 炸弹伤害是 {@code min(60, hp - 1)}：最多 60，并且不会降到 1 以下。
 * 生命已经不大于 1 时不再扣血，避免旧式减法在生命为 0 时算出负数。
 * 冰冻实际是 125 步、系数 0.5 的减速，对应实验六的 5 秒。
 */
public final class SuperEliteEnemy extends AbstractAircraft implements PropObserver {
    /** 实验六“减速 5 秒”，按 40 毫秒一步换算。 */
    static final int SLOW_TICKS = 125;
    static final double SLOW_FACTOR = 0.5;
    /** 旧 {@code SuperEliteEnemy.onBomb} 的单次上限，已经确认为本项目规则。 */
    static final int BOMB_DAMAGE_CAP = 60;
    private static final int DIRECTION_CHANGE_INTERVAL = 30;
    private static final double TURN_PROBABILITY = 0.4;

    private final Random random;
    private int moveDirection = 1;
    private int directionChangeCounter;

    public SuperEliteEnemy(int locationX, int locationY, int speedX, int speedY, int hp, Random random) {
        super(EntityKind.SUPER_ELITE_ENEMY, locationX, locationY, speedX, speedY, hp);
        if (random == null) {
            throw new IllegalArgumentException("random");
        }
        this.random = random;
        setShootStrategy(new ScatterShootStrategy(false));
        this.moveDirection = this.random.nextDouble() > 0.5 ? 1 : -1;
    }

    public int getMoveDirection() {
        return moveDirection;
    }

    public int getDirectionChangeCounter() {
        return directionChangeCounter;
    }

    @Override
    public void forward() {
        if (isFrozen()) {
            move(moveDirection);
            return;
        }
        directionChangeCounter++;
        if (directionChangeCounter >= DIRECTION_CHANGE_INTERVAL) {
            if (random.nextDouble() < TURN_PROBABILITY) {
                moveDirection = -moveDirection;
            }
            directionChangeCounter = 0;
        }
        move(moveDirection);
        if (getLocationX() <= 0) {
            moveDirection = 1;
            setCenterX(1);
        } else if (getLocationX() >= LogicField.WIDTH) {
            moveDirection = -1;
            setCenterX(LogicField.WIDTH - 1);
        }
        if (getLocationY() >= LogicField.HEIGHT) {
            vanish();
        }
    }

    @Override
    public void onBomb() {
        int damage = Math.min(BOMB_DAMAGE_CAP, hp - 1);
        if (damage <= 0) {
            return;
        }
        decreaseHp(damage);
    }

    @Override
    public void onFreeze() {
        slow(SLOW_TICKS, SLOW_FACTOR);
    }
}
