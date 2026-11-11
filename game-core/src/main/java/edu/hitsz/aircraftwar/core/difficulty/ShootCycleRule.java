package edu.hitsz.aircraftwar.core.difficulty;

/**
 * 某一档难度在某个递进值下使用的射击周期。
 *
 * <p>困难模式英雄周期延长的方向已批准，增量和上限尚未批准；
 * 普通模式英雄周期是否递进、敌机周期的最终动态数值也还没有批准。
 * 模板只在固定位置读取这个规则，不把某一次测试里的临时公式写成课程规则。
 * 返回值必须是正数，单位是逻辑步。模板传入非负递进值。
 * 规则应为无副作用的数值计算；内置固定、递增、递减实现均不可变，可跨局复用。
 * 有状态的 {@link AbstractDifficultyRules} 本身仍必须每局独占。
 */
public interface ShootCycleRule {
    int cycle(int difficultyStep);
}
