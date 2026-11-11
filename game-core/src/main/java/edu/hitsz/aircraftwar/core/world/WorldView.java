package edu.hitsz.aircraftwar.core.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一局在某一时刻的深不可变实体、英雄 HUD 和当步事件视图。
 *
 * <p>敌机、子弹和道具按加入顺序存放，事件按本步结算顺序存放。
 * 所有列表都复制为只读集合，元素是不可变的实体视图或事件。
 * 随后的步进不会改变历史快照。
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
        this.mobEnemies = immutableCopy(mobEnemies, "views");
        this.heroBullets = immutableCopy(heroBullets, "views");
        this.enemyBullets = immutableCopy(enemyBullets, "views");
        this.enemies = immutableCopy(enemies, "views");
        this.props = immutableCopy(props, "views");
        this.events = immutableCopy(events, "events");
        this.boss = boss;
        this.score = score;
        this.tick = tick;
        this.gameOver = gameOver;
    }

    private static <T> List<T> immutableCopy(List<T> values, String name) {
        if (values == null) {
            throw new IllegalArgumentException(name);
        }
        List<T> copy = new ArrayList<>(values);
        // 调用方的列表可能不支持查询 null，例如 List.of() 的返回值。
        if (copy.contains(null)) {
            throw new IllegalArgumentException(name);
        }
        // 使用 Android API 26 已有的集合方法。
        return Collections.unmodifiableList(copy);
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
     * 全部敌机的模拟顺序。{@link #getMobEnemies()} 只包含普通敌机。
     * 早期构造入口未接收全体敌机，沿用空列表。
     */
    public List<EntityView> getEnemies() {
        return enemies;
    }

    public List<EntityView> getProps() {
        return props;
    }

    /** 当前仍存活的 Boss，没有则为 {@code null}。CoreWorld 生成的视图也将它列入 {@link #getEnemies()}。 */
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
