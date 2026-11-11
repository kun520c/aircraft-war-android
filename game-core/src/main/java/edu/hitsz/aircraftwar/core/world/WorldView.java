package edu.hitsz.aircraftwar.core.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一局在某一时刻的深不可变实体、英雄 HUD 和当步事件视图。
 *
 * <p>英雄固定有一架。普通敌机、英雄弹和敌弹按创建顺序分别存放。
 * 所有列表都先复制到新的 {@link ArrayList}，再用
 * {@code Collections.unmodifiableList} 包装。这里不用 {@code List.copyOf}：
 * 核心按 Java 11 编译，但项目选择的 Android API 26 上不一定有这个方法。
 * 列表元素是 {@link EntityView}，不是仍在模拟中的实体。
 * {@code gameOver} 是当时的对局结束标记，之后英雄死亡不会改掉已经返回的视图。
 */
public final class WorldView {
    private final EntityView hero;
    private final HeroStatusView heroStatus;
    private final List<EntityView> mobEnemies;
    private final List<EntityView> heroBullets;
    private final List<EntityView> enemyBullets;
    private final List<EntityView> enemies;
    private final List<EntityView> props;
    private final List<WorldEvent> events;
    private final EntityView boss;
    private final int score;
    private final int tick;
    private final boolean gameOver;

    public WorldView(
            EntityView hero,
            List<EntityView> mobEnemies,
            List<EntityView> heroBullets,
            List<EntityView> enemyBullets) {
        this(hero, mobEnemies, heroBullets, enemyBullets, false, new ArrayList<EntityView>());
    }

    public WorldView(
            EntityView hero,
            List<EntityView> mobEnemies,
            List<EntityView> heroBullets,
            List<EntityView> enemyBullets,
            boolean gameOver) {
        this(hero, mobEnemies, heroBullets, enemyBullets, gameOver, new ArrayList<EntityView>());
    }

    public WorldView(
            EntityView hero,
            List<EntityView> mobEnemies,
            List<EntityView> heroBullets,
            List<EntityView> enemyBullets,
            boolean gameOver,
            List<EntityView> enemies) {
        this(hero, mobEnemies, heroBullets, enemyBullets, gameOver, enemies,
                0, 0, new ArrayList<WorldEvent>(), null, new ArrayList<EntityView>());
    }

    public WorldView(
            EntityView hero,
            List<EntityView> mobEnemies,
            List<EntityView> heroBullets,
            List<EntityView> enemyBullets,
            boolean gameOver,
            List<EntityView> enemies,
            int score,
            int tick,
            List<WorldEvent> events,
            EntityView boss,
            List<EntityView> props) {
        this(hero, mobEnemies, heroBullets, enemyBullets, gameOver, enemies,
                score, tick, events, boss, props, null);
    }

    /** 完整快照构造；旧构造函数没有 HUD 数据，沿用 null 表示缺失而不推测等级/技能状态。 */
    public WorldView(
            EntityView hero,
            List<EntityView> mobEnemies,
            List<EntityView> heroBullets,
            List<EntityView> enemyBullets,
            boolean gameOver,
            List<EntityView> enemies,
            int score,
            int tick,
            List<WorldEvent> events,
            EntityView boss,
            List<EntityView> props,
            HeroStatusView heroStatus) {
        if (hero == null) {
            throw new IllegalArgumentException("hero");
        }
        if (score < 0 || tick < 0) {
            throw new IllegalArgumentException("score or tick");
        }
        this.hero = hero;
        this.heroStatus = heroStatus;
        this.mobEnemies = copy(mobEnemies);
        this.heroBullets = copy(heroBullets);
        this.enemyBullets = copy(enemyBullets);
        this.enemies = copy(enemies);
        this.props = copy(props);
        this.events = copyEvents(events);
        this.boss = boss;
        this.score = score;
        this.tick = tick;
        this.gameOver = gameOver;
    }

    private static List<WorldEvent> copyEvents(List<WorldEvent> events) {
        if (events == null || events.contains(null)) {
            throw new IllegalArgumentException("events");
        }
        return Collections.unmodifiableList(new ArrayList<>(events));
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

    /**
     * 英雄领域状态。CoreWorld.view()/step() 始终提供完整值，包括未配置难度的世界。
     * 仅使用旧构造函数或显式传 null 手工构造的快照没有此数据，返回 null。
     */
    public HeroStatusView getHeroStatus() {
        return heroStatus;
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

    /**
     * 全部敌机的模拟顺序，包含普通敌机。
     * {@link #getMobEnemies()} 仍然只返回普通敌机，供原来的视图测试使用。
     */
    public List<EntityView> getEnemies() {
        return enemies;
    }

    public List<EntityView> getProps() {
        return props;
    }

    /** 当前仍存活的 Boss。没有 Boss 时是 {@code null}。它同时也在 {@link #getEnemies()} 里。 */
    public EntityView getBoss() {
        return boss;
    }

    public List<WorldEvent> getEvents() {
        return events;
    }

    public int getScore() {
        return score;
    }

    public int getTick() {
        return tick;
    }

    public boolean isGameOver() {
        return gameOver;
    }
}
