package edu.hitsz.aircraftwar.core.difficulty;

/**
 * 某一档难度在某个递进值下使用的射击周期。
 *
 * <p>困难模式英雄周期的延长公式、普通模式英雄周期是否递进、敌机周期的动态公式都还没有批准。
 * 模板只在固定位置读取这个规则，不把某一次测试里的临时公式写成课程规则。
 * 返回值必须是正数，单位是逻辑步。
 */
public interface ShootCycleRule {
    int cycle(int difficultyStep);
}
