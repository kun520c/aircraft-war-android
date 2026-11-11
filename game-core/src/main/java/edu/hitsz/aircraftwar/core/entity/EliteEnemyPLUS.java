package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.observer.PropObserver;
import edu.hitsz.aircraftwar.core.strategy.StraightShootStrategy;

import java.util.Random;

/**
 * 精锐敌机：向下并蛇形横向移动，双排直射。
 *
 * <p>位移直接复制旧 {@code EliteEnemyPLUS.forward}。冻结时只调用 {@code move}，
 * 不增加转向计数，也不把中心钳回场内。未冻结时每 30 步以 0.4 的概率反向，
 * 然后按当前方向移动；中心触及或越过 0 或 512 时钳到 1 或 511。
 * 这里不用基类 {@code forward} 的反弹，也不和 Boss 的整步相加共用一个方法。
 * 随机数来自构造时传入的本局 {@link Random}，不调用 {@code Math.random()}。
 */
public final class EliteEnemyPLUS extends AbstractAircraft implements PropObserver {
    /** 实验六“静止 3 秒”，按 40 毫秒一步换算。 */
    static final int FREEZE_TICKS = 75;
    private static final int DIRECTION_CHANGE_INTERVAL = 30;
    private static final double TURN_PROBABILITY = 0.4;

    private final Random random;
    private int moveDirection = 1;
    private int directionChangeCounter;

    public EliteEnemyPLUS(int locationX, int locationY, int speedX, int speedY, int hp, Random random) {
        super(EntityKind.ELITE_ENEMY_PLUS, locationX, locationY, speedX, speedY, hp);
        if (random == null) {
            throw new IllegalArgumentException("random");
        }
        this.random = random;
        setShootStrategy(new StraightShootStrategy(false, 10));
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
        vanish();
    }

    @Override
    public void onFreeze() {
        freeze(FREEZE_TICKS);
    }
}
