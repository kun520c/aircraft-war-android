package edu.hitsz.aircraft;

import edu.hitsz.application.Main;
import edu.hitsz.observer.PropObserver;
import edu.hitsz.strategy.ScatterShootStrategy;

/**
 * 超级精英敌机
 * 实现散射弹道，并且能够左右移动，在移动过程中随机转向
 */
public class SuperEliteEnemy extends AbstractAircraft implements PropObserver {

    private int moveDirection = 1;
    private int directionChangeCounter = 0;
    private final int DIRECTION_CHANGE_INTERVAL = 30;

    public SuperEliteEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp);
        this.setShootStrategy(new ScatterShootStrategy(false));
        this.moveDirection = Math.random() > 0.5 ? 1 : -1;
    }

    @Override
    public void forward() {
        if (isFrozen()) {
            move(moveDirection);
            return;
        }
        directionChangeCounter++;

        if (directionChangeCounter >= DIRECTION_CHANGE_INTERVAL) {
            if (Math.random() < 0.4) {
                moveDirection = -moveDirection;
            }
            directionChangeCounter = 0;
        }
        move(moveDirection);

        if (locationX <= 0) {
            moveDirection = 1;
            locationX = 1;
        } else if (locationX >= Main.WINDOW_WIDTH) {
            moveDirection = -1;
            locationX = Main.WINDOW_WIDTH - 1;
        }

        if (locationY >= Main.WINDOW_HEIGHT) {
            vanish();
        }
    }

    @Override
    public void onBomb() {
        decreaseHp(Math.min(60, hp - 1));
    }

    @Override
    public void onFreeze() {
        slow(125, 0.5);
    }
}
