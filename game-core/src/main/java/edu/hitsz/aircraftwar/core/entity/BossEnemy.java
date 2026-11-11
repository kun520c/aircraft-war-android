package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.observer.PropObserver;
import edu.hitsz.aircraftwar.core.strategy.CircleShootStrategy;

import java.util.Random;

/**
 * Boss：只在横向按自身速度和方向移动，环射，免疫炸弹和冰冻。
 *
 * <p>不调用 {@link FlyingObject#forward()} 或 {@code move}。每步先处理 40 步一次、
 * 概率 0.15 的随机转向，再执行 {@code locationX += speedX * moveDirection}，
 * 中心触及或越过边界时钳到 1 或 511。没有横向余量，速度缩放也不参与这一步。
 * {@code onFreeze} 为空，因此观察者通知不会让它停下；即便外部调用了 {@code freeze}，
 * 这个位移也不读取冻结计数。工厂给 Boss 配置纵速 0；移动时中心 y 不变，也不会因触底而失效。
 */
public final class BossEnemy extends AbstractAircraft implements PropObserver {
    private static final int DIRECTION_CHANGE_INTERVAL = 40;
    private static final double TURN_PROBABILITY = 0.15;

    private final Random random;
    private int moveDirection = 1;
    private int directionChangeCounter;

    public BossEnemy(int locationX, int locationY, int speedX, int speedY, int hp, Random random) {
        super(EntityKind.BOSS_ENEMY, locationX, locationY, speedX, speedY, hp);
        if (random == null) {
            throw new IllegalArgumentException("random");
        }
        this.random = random;
        this.power = 4;
        setShootStrategy(new CircleShootStrategy(false));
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
        directionChangeCounter++;
        if (directionChangeCounter >= DIRECTION_CHANGE_INTERVAL) {
            if (random.nextDouble() < TURN_PROBABILITY) {
                moveDirection = -moveDirection;
            }
            directionChangeCounter = 0;
        }
        setCenterX(getLocationX() + getSpeedX() * moveDirection);
        if (getLocationX() <= 0) {
            moveDirection = 1;
            setCenterX(1);
        } else if (getLocationX() >= LogicField.WIDTH) {
            moveDirection = -1;
            setCenterX(LogicField.WIDTH - 1);
        }
    }

    /** Boss 固定掉落三件道具。生成仍由击毁结算调用，不在移动时发生。 */
    public int getPropDropCount() {
        return 3;
    }

    @Override
    public void onBomb() {
        // Boss 对炸弹免疫。
    }

    @Override
    public void onFreeze() {
        // Boss 对冰冻免疫。
    }
}
