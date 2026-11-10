package edu.hitsz.aircraftwar.core.factory;

import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;

/**
 * 按工厂方法创建一架飞机。
 *
 * <p>对应桌面 {@code AircraftFactory}。调用方提供出生中心，具体工厂决定种类、速度和生命。
 * 返回核心飞机，不返回依赖图片的桌面 {@code AbstractAircraft}。
 * 随机选机型和道具简单工厂都不在这里。
 */
public interface AircraftFactory {
    AbstractAircraft createAircraft(int locationX, int locationY);
}
