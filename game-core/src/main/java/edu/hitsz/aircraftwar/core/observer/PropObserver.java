package edu.hitsz.aircraftwar.core.observer;

/**
 * 炸弹和冰冻在当前逻辑步内通知的对象。
 *
 * <p>对应桌面 {@code PropObserver}。每种敌机和敌弹自己实现效果。
 * 道具激活时同步调用，不把效果改写成世界里的一串类型判断。
 */
public interface PropObserver {
    boolean notValid();

    void onBomb();

    void onFreeze();
}
