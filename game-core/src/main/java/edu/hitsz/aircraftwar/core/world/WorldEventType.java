package edu.hitsz.aircraftwar.core.world;

/**
 * 一步结算后交给外部的领域事实。
 * 对应旧 {@code GameObserver} 的六个无参通知，不包含音效或界面动作。
 */
public enum WorldEventType {
    BULLET_HIT,
    BOMB,
    GAME_OVER,
    BOSS_SPAWN,
    BOSS_DEFEATED,
    PROP_COLLECTED
}
