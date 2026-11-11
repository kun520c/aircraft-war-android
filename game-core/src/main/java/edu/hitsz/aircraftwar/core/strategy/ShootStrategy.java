package edu.hitsz.aircraftwar.core.strategy;

import edu.hitsz.aircraftwar.core.entity.Bullet;

import java.util.List;

/**
 * 可替换的射击策略。
 *
 * <p>对应桌面 {@code edu.hitsz.strategy.ShootStrategy}。参数仍是射手中心、射手纵向速度、
 * 发射方向和威力。返回核心 {@link Bullet}，用实体种类区分英雄弹和敌弹，
 * 不再构造依赖图片和 {@code Main} 窗口常量的 {@code HeroBullet}、{@code EnemyBullet}。
 * 这是策略模式。难度的模板方法要单独做，不能把本接口当成难度骨架。
 */
public interface ShootStrategy {
    List<Bullet> shoot(int locationX, int locationY, int speedY, int direction, int power);
}
