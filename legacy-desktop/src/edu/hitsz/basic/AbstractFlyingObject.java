package edu.hitsz.basic;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.application.ImageManager;
import edu.hitsz.application.Main;

import java.awt.image.BufferedImage;

/**
 * 可飞行对象的基类
 * @author hitsz
 */
public abstract class AbstractFlyingObject {

    //locationX,locationY为图片中心位置坐标
    protected int locationX;
    protected int locationY;

    // x,y轴移动速度
    protected int speedX;
    protected int speedY;

    //图片, null 表示未设置
    protected BufferedImage image = null;

    //x 轴长度，根据图片尺寸获得, -1 表示未设置
    protected int width = -1;

    //y 轴长度，根据图片尺寸获得, -1 表示未设置
    protected int height = -1;

    //有效（生存）标记，标记为 false的对象会在下次刷新时清除
    protected boolean isValid = true;

    // 状态按逻辑步计时，Integer.MAX_VALUE 表示永久冻结。
    private int freezeTicks;
    private int slowTicks;
    private double slowFactor = 1.0;
    private double speedScale = 1.0;
    private double remainderX;
    private double remainderY;

    public AbstractFlyingObject() {
    }

    public AbstractFlyingObject(int locationX, int locationY, int speedX, int speedY) {
        this.locationX = locationX;
        this.locationY = locationY;
        this.speedX = speedX;
        this.speedY = speedY;
    }

    /**
     * 可飞行对象根据速度移动
     * 若飞行对象触碰到横向边界，横向速度反向
     * 冰冻期间速度归零，不移动
     */
    public void forward() {
        if (move(1) && (locationX <= 0 || locationX >= Main.WINDOW_WIDTH)) {
            speedX = -speedX;
            remainderX = 0;
        }
    }

    /** 直线和蛇形移动共用一步位移计算，冻结时不消耗减速步数。 */
    protected boolean move(int horizontalDirection) {
        if (freezeTicks > 0) {
            if (freezeTicks != Integer.MAX_VALUE) freezeTicks--;
            return false;
        }

        double factor = movementFactor();
        double deltaX = horizontalDirection * speedX * factor + remainderX;
        double deltaY = speedY * factor + remainderY;
        int stepX = (int) deltaX;
        int stepY = (int) deltaY;
        locationX += stepX;
        locationY += stepY;
        // 保留不足一像素的位移，让小幅速度变化能在后续步中累积生效。
        remainderX = deltaX - stepX;
        remainderY = deltaY - stepY;
        if (slowTicks > 0) slowTicks--;
        return true;
    }

    private double movementFactor() {
        return speedScale * (slowTicks > 0 ? slowFactor : 1.0);
    }

    public void freeze(int ticks) {
        freezeTicks = Math.max(freezeTicks, ticks);
    }

    public void slow(int ticks, double factor) {
        slowTicks = Math.max(slowTicks, ticks);
        slowFactor = factor;
    }

    public void scaleSpeed(double factor) {
        speedScale *= factor;
    }

    /**
     * 以图片中心和尺寸判断命中。飞机的纵向判定高度减半，边界相切不算命中。
     */
    public boolean crash(AbstractFlyingObject other) {
        int ownHeightDivisor = this instanceof AbstractAircraft ? 2 : 1;
        int otherHeightDivisor = other instanceof AbstractAircraft ? 2 : 1;
        int otherX = other.getLocationX();
        int otherY = other.getLocationY();
        int otherWidth = other.getWidth();
        int otherHeight = other.getHeight();

        return otherX + (otherWidth + getWidth()) / 2 > locationX
                && otherX - (otherWidth + getWidth()) / 2 < locationX
                && otherY + (otherHeight / otherHeightDivisor + getHeight() / ownHeightDivisor) / 2 > locationY
                && otherY - (otherHeight / otherHeightDivisor + getHeight() / ownHeightDivisor) / 2 < locationY;
    }

    public int getLocationX() {
        return locationX;
    }

    public int getLocationY() {
        return locationY;
    }

    public void setLocation(double locationX, double locationY){
        this.locationX = (int) locationX;
        this.locationY = (int) locationY;
    }

    public int getSpeedY() {
        return isFrozen() ? 0 : (int) (speedY * movementFactor());
    }

    public BufferedImage getImage() {
        if (image == null){
            image = ImageManager.get(this);
        }
        return image;
    }

    public int getWidth() {
        if (width == -1){
            // 若未设置，则查询图片宽度并设置
            width = ImageManager.get(this).getWidth();
        }
        return width;
    }

    public int getHeight() {
        if (height == -1){
            // 若未设置，则查询图片高度并设置
            height = ImageManager.get(this).getHeight();
        }
        return height;
    }


    /**
     * 标记消失
     * isValid = false.
     * notValid() => true.
     */
    public void vanish() {
        isValid = false;
    }

    public boolean notValid() {
        return !this.isValid;
    }

    /** 是否处于冰冻状态 */
    public boolean isFrozen() {
        return freezeTicks > 0;
    }

    /** 是否处于减速状态 */
    public boolean isSlowed() {
        return slowTicks > 0;
    }

}

