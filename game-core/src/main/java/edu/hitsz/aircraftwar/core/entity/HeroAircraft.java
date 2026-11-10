package edu.hitsz.aircraftwar.core.entity;

/**
 * 一名玩家的英雄机。每次 {@code new} 得到独立实例，没有 {@code getInstance}。
 *
 * <p>桌面 {@code HeroAircraft} 在类加载时创建唯一静态对象，另一个 {@code Game} 和两种火力道具都会改到它。
 * 服务端一个进程里有多个房间，每个房间的玩家必须各自持有一架英雄。
 * 坐标、生命、冻结和减速都在这个对象上。射击、冲刺和升级仍留在后续任务；
 * 调用方传入中心坐标，本类不从图片高度推算出生位置。
 */
public final class HeroAircraft extends AbstractAircraft {
    /**
     * 沿用旧静态对象在 {@code resetForGame} 之前的构造参数 1000。
     *
     * <p>简单模式的 1200、困难模式的 800，以及升级时增加的生命，都还没有迁入。
     * 本构造不读取难度，也不在这三档里选择。需要本局明确血量时使用
     * {@link #HeroAircraft(int, int, int)} 或 {@link #setHitPoints(int)}。
     */
    public HeroAircraft(int locationX, int locationY) {
        this(locationX, locationY, 1000);
    }

    /** 当前生命和最大生命都等于调用方给出的正数初始值。 */
    public HeroAircraft(int locationX, int locationY, int hp) {
        super(EntityKind.HERO_AIRCRAFT, locationX, locationY, 0, 0, hp);
    }
}
