package edu.hitsz.aircraftwar.core.entity;

/** 飞机、子弹、道具三类。碰撞只用它决定纵向高度是否先除以 2。 */
public enum EntityCategory {
    AIRCRAFT,
    BULLET,
    PROP
}
