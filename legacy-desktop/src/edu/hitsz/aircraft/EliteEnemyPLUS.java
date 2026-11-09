package edu.hitsz.aircraft;

import edu.hitsz.application.Main;
import edu.hitsz.observer.PropObserver;
import edu.hitsz.strategy.StraightShootStrategy;

/**
 * 精锐敌机
 * 可射击（双发），蛇形左右移动，随机转向
 */
public class EliteEnemyPLUS extends AbstractAircraft implements PropObserver {

    private int moveDirection = 1;
    private int directionChangeCounter = 0;
    private final int DIRECTION_CHANGE_INTERVAL = 30;

    public EliteEnemyPLUS(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp);
        setShootStrategy(new StraightShootStrategy(false, 10));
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
        vanish();
    }

    @Override
    public void onFreeze() {
        freeze(75);
    }
}
