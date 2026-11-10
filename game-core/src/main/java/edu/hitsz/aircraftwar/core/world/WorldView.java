package edu.hitsz.aircraftwar.core.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一局在某一时刻的只读实体视图。
 *
 * <p>英雄固定有一架。普通敌机、英雄弹和敌弹按创建顺序分别存放。
 * 三个列表都先复制到新的 {@link ArrayList}，再用
 * {@code Collections.unmodifiableList} 包装。这里不用 {@code List.copyOf}：
 * 核心按 Java 11 编译，但项目选择的 Android API 26 上不一定有这个方法。
 * 列表元素是 {@link EntityView}，不是仍在模拟中的实体。
 * {@code gameOver} 是当时的对局结束标记，之后英雄死亡不会改掉已经返回的视图。
 */
public final class WorldView {
    private final EntityView hero;
    private final List<EntityView> mobEnemies;
    private final List<EntityView> heroBullets;
    private final List<EntityView> enemyBullets;
    private final boolean gameOver;

    public WorldView(
            EntityView hero,
            List<EntityView> mobEnemies,
            List<EntityView> heroBullets,
            List<EntityView> enemyBullets) {
        this(hero, mobEnemies, heroBullets, enemyBullets, false);
    }

    public WorldView(
            EntityView hero,
            List<EntityView> mobEnemies,
            List<EntityView> heroBullets,
            List<EntityView> enemyBullets,
            boolean gameOver) {
        if (hero == null) {
            throw new IllegalArgumentException("hero");
        }
        this.hero = hero;
        this.mobEnemies = copy(mobEnemies);
        this.heroBullets = copy(heroBullets);
        this.enemyBullets = copy(enemyBullets);
        this.gameOver = gameOver;
    }

    private static List<EntityView> copy(List<EntityView> views) {
        if (views == null || views.contains(null)) {
            throw new IllegalArgumentException("views");
        }
        return Collections.unmodifiableList(new ArrayList<>(views));
    }

    public EntityView getHero() {
        return hero;
    }

    public List<EntityView> getMobEnemies() {
        return mobEnemies;
    }

    public List<EntityView> getHeroBullets() {
        return heroBullets;
    }

    public List<EntityView> getEnemyBullets() {
        return enemyBullets;
    }

    public boolean isGameOver() {
        return gameOver;
    }
}
