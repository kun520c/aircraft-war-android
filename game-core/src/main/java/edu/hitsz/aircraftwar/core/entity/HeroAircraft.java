package edu.hitsz.aircraftwar.core.entity;

/**
 * 一名玩家的英雄机。每次 {@code new} 得到独立实例，没有 {@code getInstance}。
 *
 * <p>桌面 {@code HeroAircraft} 在类加载时创建唯一静态对象，另一个 {@code Game} 和两种火力道具都会改到它。
 * 服务端一个进程里有多个房间，每个房间的玩家必须各自持有一架英雄。
 * 坐标、冻结和减速都在这个对象上。出生点、血量、射击、冲刺和升级留到后续任务；
 * 调用方传入中心坐标，本类不从图片高度推算出生位置。
 */
public final class HeroAircraft extends FlyingObject {
    public HeroAircraft(int locationX, int locationY) {
        super(EntityKind.HERO_AIRCRAFT, locationX, locationY, 0, 0);
    }
}
