package edu.hitsz.aircraft;

import edu.hitsz.application.Main;
import edu.hitsz.observer.PropObserver;
import edu.hitsz.strategy.CircleShootStrategy;

/**
 * BOSS敌机
 * 实现环射弹道（同时发射20颗子弹，呈环形）
 * 悬浮于界面上方左右移动，分数达到设定阈值时出现
 */
public class BossEnemy extends AbstractAircraft implements PropObserver {

    private int moveDirection = 1;
    private int directionChangeCounter = 0;
    private final int DIRECTION_CHANGE_INTERVAL = 40;

    public BossEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp);
        power = 4;
        setShootStrategy(new CircleShootStrategy(false));
        this.moveDirection = Math.random() > 0.5 ? 1 : -1;
    }

    @Override
    public void forward() {
        directionChangeCounter++;

        if (directionChangeCounter >= DIRECTION_CHANGE_INTERVAL) {
            if (Math.random() < 0.15) {
                moveDirection = -moveDirection;
            }
            directionChangeCounter = 0;
        }

        locationX += speedX * moveDirection;

        if (locationX <= 0) {
            moveDirection = 1;
            locationX = 1;
        } else if (locationX >= Main.WINDOW_WIDTH) {
            moveDirection = -1;
            locationX = Main.WINDOW_WIDTH - 1;
        }

    }

    public boolean shouldDropProp() {
        return true;
    }

    public int getPropDropCount() {
        return 3;
    }

    @Override
    public void onBomb() {
        // Boss is immune.
    }

    @Override
    public void onFreeze() {
        // Boss is immune.
    }
}
