package edu.hitsz.aircraftwar.core.difficulty;

/**
 * 某一档难度在某个递进值下使用的射击周期。
 *
 * <p>M11 单机默认数值由各难度无参构造安装；显式注入仍可选择其他配置。
 * 模板只在固定位置读取这个规则，通用算法与测试探针不定义课程数值。
 * 返回值必须是正数，单位是逻辑步。模板传入非负递进值。
 * 规则应为无副作用的数值计算；内置固定、递增、递减实现均不可变，可跨局复用。
 * 有状态的 {@link AbstractDifficultyRules} 本身仍必须每局独占。
 */
public interface ShootCycleRule {
    int cycle(int difficultyStep);
}
