package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.difficulty.AbstractDifficultyRules;
import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.BossEnemy;
import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EliteEnemy;
import edu.hitsz.aircraftwar.core.entity.EliteEnemyPLUS;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.entity.MobEnemy;
import edu.hitsz.aircraftwar.core.entity.SuperEliteEnemy;
import edu.hitsz.aircraftwar.core.factory.AircraftFactory;
import edu.hitsz.aircraftwar.core.factory.BossEnemyFactory;
import edu.hitsz.aircraftwar.core.factory.EliteEnemyFactory;
import edu.hitsz.aircraftwar.core.factory.EliteEnemyPLUSFactory;
import edu.hitsz.aircraftwar.core.factory.MobEnemyFactory;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import edu.hitsz.aircraftwar.core.factory.SuperEliteEnemyFactory;
import edu.hitsz.aircraftwar.core.geometry.Geometry;
import edu.hitsz.aircraftwar.core.observer.PropObserver;
import edu.hitsz.aircraftwar.core.prop.AbstractProp;
import edu.hitsz.aircraftwar.core.prop.BombSupply;
import edu.hitsz.aircraftwar.core.prop.FireSupply;
import edu.hitsz.aircraftwar.core.prop.FrozenSupply;
import edu.hitsz.aircraftwar.core.prop.SuperFireSupply;
import edu.hitsz.aircraftwar.core.strategy.StraightShootStrategy;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.LongSupplier;

/**
 * 单机游戏世界（对应上学期 Windows 版 {@code edu.hitsz.application.Game} 的纯 Java 规则部分）。
 *
 * <p>相较于原版桌面 {@code Game}，本类只保留跨平台必需的五项迁移改动：
 * <ol>
 *   <li>移除 Swing/AWT 绘制、鼠标监听、Java Sound 与本地文本排行榜，保持纯 Java 11；</li>
 *   <li>取消 {@code HeroAircraft.getInstance()} 全局单例，改为每局独立持有英雄、实体列表与 {@link Random}；</li>
 *   <li>取消内置定时器，改为由 Android 游戏线程或 JUnit 测试主动调用 {@link #step()}（每步 40 ms）；</li>
 *   <li>使用 {@link LogicField}（512×768）与 {@link EntityKind} 逻辑尺寸替代图片宽高；</li>
 *   <li>每步输出不可变快照 {@link WorldView} 与事件列表 {@link WorldEvent}，交由 Android 层绘制与播音。</li>
 * </ol>
 *
 * <p>单帧主流程尽量沿用原版 {@code Game.step()} 的熟悉组织顺序：
 * {@code expireFireIfDue → spawnBoss → spawnEnemy → shootAction → bulletsMoveAction →
 * aircraftsMoveAction → crashCheckAction → postProcessAction → checkResultAction → snapshot}。
 */
public final class CoreWorld {
    // ==================== 一、本局状态字段（对应原 Game 成员变量） ====================

    private final Random random;
    private final HeroAircraft hero;
    /** 按加入顺序保存本局全部敌机（含 Boss），移动与碰撞统一遍历此列表。 */
    private final List<AbstractAircraft> enemyAircrafts = new ArrayList<>();
    private final List<Bullet> heroBullets = new ArrayList<>();
    private final List<Bullet> enemyBullets = new ArrayList<>();
    private final List<AbstractProp> props = new ArrayList<>();

    private boolean paused;
    private boolean gameOver;
    private int score;
    private int elapsedTicks;
    private int nextEventId = 1;

    // 射击与敌机生成计数（0 表示未配置周期，供手工布景测试使用）
    private int heroShootCycle;
    private int heroShootCounter;
    private int enemyShootCycle;
    private int enemyShootCounter;
    private int enemySpawnCycle;
    private int enemySpawnCounter;

    // 当前绑定的难度规则、敌机工厂与动态倍率
    private AbstractDifficultyRules difficulty;
    private EnemySpawnProfile spawnProfile;
    private AircraftFactory mobFactory;
    private AircraftFactory eliteFactory;
    private AircraftFactory elitePlusFactory;
    private AircraftFactory superEliteFactory;
    private double enemyHpMultiplier = 1.0;
    private double enemySpeedMultiplier = 1.0;
    private double propDropProbability = 0.9;

    // Boss 状态（单机击败 Boss 后可继续游戏并再次触发）
    private boolean bossEnabled;
    private int bossScoreInterval = 100;
    private int bossHp = 180;
    private double bossHpMultiplier = 1.0;
    private int lastBossScore;
    private int bossSpawnCount;
    private BossEnemy activeBoss;

    // 火力道具 8 秒计时（对应原 Game.FIRE_DURATION_NANOS，暂停期间自动扣除停顿时间）
    private final long fireDurationNanos = 8_000_000_000L;
    private LongSupplier clock = System::nanoTime;
    private long fireRemainingNanos;
    private long fireLastReadNanos;
    private boolean fireScheduled;

    // ==================== 二、Android 与测试核心对外入口 ====================

    /** 创建一局新的单机世界（英雄出生在逻辑坐标 (256, 685)）。 */
    public CoreWorld() {
        this(new Random());
    }

    /** 使用固定随机种子创建单机世界，便于测试确定性复现。 */
    public CoreWorld(long seed) {
        this(new Random(seed));
    }

    private CoreWorld(Random random) {
        if (random == null) {
            throw new IllegalArgumentException("random");
        }
        this.random = random;
        this.hero = new HeroAircraft(
                LogicField.WIDTH / 2,
                LogicField.HEIGHT - EntityKind.HERO_AIRCRAFT.height());
    }

    /**
     * 开局前绑定一档难度规则（模板方法立刻安装英雄血量、敌机工厂、Boss 规则与初始周期）。
     * 同一局不可重复更换难度，同一份规则实例也不能复用到第二局。
     */
    public void useDifficulty(AbstractDifficultyRules rules) {
        if (rules == null) {
            throw new IllegalArgumentException("difficulty");
        }
        if (difficulty != null) {
            throw new IllegalStateException("difficulty already bound");
        }
        if (elapsedTicks != 0 || gameOver) {
            throw new IllegalStateException("difficulty must be bound before the first step");
        }
        rules.install(this);
        this.difficulty = rules;
    }

    /** 是否已绑定难度规则（供模板安装防重入校验）。 */
    public boolean isDifficultyBound() {
        return difficulty != null;
    }

    /**
     * 将触屏换算后的逻辑坐标写入英雄机中心（对应原 {@code HeroController.mouseDragged}）。
     * 暂停、终局、冲刺中或坐标超出 [0, 512] × [0, 768] 时整次忽略。
     */
    public void moveHero(double x, double y) {
        if (paused || gameOver || hero.isDashing() || !acceptsPointer(x, y)) {
            return;
        }
        hero.setLocation(x, y);
    }

    /** 触发英雄冲刺技能（冷却/无敌/冲刺中由 {@link HeroAircraft#startDash()} 忽略）。 */
    public void startDash() {
        if (paused || gameOver) {
            return;
        }
        hero.startDash();
    }

    /**
     * 切换暂停状态（对应原 {@code Game.setPaused}）。
     * 暂停时先结算已消耗的火力持续时间；恢复时以当前时钟重新起算剩余火力时间。
     */
    public void setPaused(boolean paused) {
        if (gameOver || this.paused == paused) {
            return;
        }
        if (paused) {
            if (fireScheduled) {
                expireFireIfDue();
            }
        } else if (fireScheduled && fireRemainingNanos > 0L) {
            fireLastReadNanos = clock.getAsLong();
        }
        this.paused = paused;
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isGameOver() {
        return gameOver;
    }

    /**
     * 推进一逻辑步（40 ms），对应上学期桌面版 {@code Game.step()} 的主循环。
     *
     * <p>暂停或终局时直接返回当前快照（事件为空）；活动步先刷新本档动态难度，
     * 再依次执行生成、射击、移动、碰撞、清理与终局判断，最后返回当步不可变快照。
     */
    public WorldView step() {
        List<WorldEvent> events = new ArrayList<>();
        if (paused || gameOver) {
            return snapshot(events);
        }

        elapsedTicks++;
        if (difficulty != null) {
            try {
                difficulty.refresh(this);
            } catch (RuntimeException failure) {
                elapsedTicks--;
                throw failure;
            }
        }

        // 以下主循环顺序与上学期 Windows 版 Game.step() 保持一一对应：
        expireFireIfDue();          // 1. 火力 8 秒到期检查（到期先恢复直射，再进入本步射击）
        spawnBoss(events);          // 2. Boss 出场判断（原 Game.spawnBoss）
        spawnEnemy();               // 3. 普通/精英敌机生成（原 Game.spawnEnemy）
        shootAction();              // 4. 英雄与敌机射击（原 Game.shootAction）
        bulletsMoveAction();        // 5. 英雄弹与敌弹移动（原 Game.bulletsMoveAction）
        aircraftsMoveAction();      // 6. 英雄、敌机与道具移动（原 Game.aircraftsMoveAction）
        crashCheckAction(events);   // 7. 碰撞结算与道具拾取（原 Game.crashCheckAction）
        postProcessAction();        // 8. 清理失效实体与 Boss 标记（原 Game.postProcessAction）
        checkResultAction(events);  // 9. 终局判断（原 Game.checkResultAction）
        return snapshot(events);    // 10. 复制不可变快照交给 Android 绘制与音效层
    }

    /** 读取当前只读快照（不推进游戏，事件列表为空，适合重绘或查看当前状态）。 */
    public WorldView view() {
        return snapshot(new ArrayList<>());
    }

    // ==================== 三、单帧主循环 Action 方法（对照原 Game.java） ====================

    /** 对应原 {@code Game.spawnBoss}：达到分数间隔且场上无活 Boss、未超敌机上限时生成 Boss。 */
    private void spawnBoss(List<WorldEvent> events) {
        int capacity = spawnProfile == null ? 5 : spawnProfile.getMaxAlive();
        if (!bossEnabled || activeBoss != null || score - lastBossScore < bossScoreInterval
                || enemyAircrafts.size() >= capacity) {
            return;
        }
        BossEnemy boss = new BossEnemyFactory(bossHp, random).createAircraft(LogicField.WIDTH / 2, 100);
        boss.scaleHp(bossHpMultiplier);
        enemyAircrafts.add(boss);
        activeBoss = boss;
        bossSpawnCount++;
        events.add(event(WorldEventType.BOSS_SPAWN));
    }

    /** 对应原 {@code Game.spawnEnemy}：按周期和随机阈值通过工厂方法创建敌机并应用难度倍率。 */
    private void spawnEnemy() {
        if (spawnProfile == null || enemySpawnCycle <= 0) {
            return;
        }
        if (enemySpawnCounter < Integer.MAX_VALUE) {
            enemySpawnCounter++;
        }
        if (enemySpawnCounter < enemySpawnCycle || enemyAircrafts.size() >= spawnProfile.getMaxAlive()) {
            return;
        }
        enemySpawnCounter = 0;

        double typeRoll = random.nextDouble();
        AircraftFactory factory;
        int width;
        if (typeRoll < spawnProfile.getAceThreshold()) {
            factory = superEliteFactory;
            width = EntityKind.SUPER_ELITE_ENEMY.width();
        } else if (typeRoll < spawnProfile.getElitePlusThreshold()) {
            factory = elitePlusFactory;
            width = EntityKind.ELITE_ENEMY_PLUS.width();
        } else if (typeRoll < spawnProfile.getEliteThreshold()) {
            factory = eliteFactory;
            width = EntityKind.ELITE_ENEMY.width();
        } else {
            factory = mobFactory;
            width = EntityKind.MOB_ENEMY.width();
        }
        int locationX = Geometry.truncateTowardZero(random.nextDouble() * (LogicField.WIDTH - width));
        int locationY = Geometry.truncateTowardZero(random.nextDouble() * LogicField.HEIGHT * 0.05);
        AbstractAircraft enemy = factory.createAircraft(locationX, locationY);
        enemy.scaleHp(enemyHpMultiplier);
        enemy.scaleSpeed(enemySpeedMultiplier);
        enemyAircrafts.add(enemy);
    }

    /**
     * 对应原 {@code Game.shootAction}：先判定英雄射击，再判定未冻结的有效敌机射击。
     * 周期拆分为英雄与敌机各自计数，以落实课程难度递进要求。
     */
    private void shootAction() {
        if (heroShootCycle > 0 && ++heroShootCounter >= heroShootCycle) {
            heroShootCounter = 0;
            heroBullets.addAll(hero.shoot());
        }
        if (enemyShootCycle > 0 && ++enemyShootCounter >= enemyShootCycle) {
            enemyShootCounter = 0;
            for (AbstractAircraft enemy : enemyAircrafts) {
                if (!enemy.notValid() && !enemy.isFrozen()) {
                    enemyBullets.addAll(enemy.shoot());
                }
            }
        }
    }

    /** 对应原 {@code Game.bulletsMoveAction}：新发射的子弹在当步立刻移动一次。 */
    private void bulletsMoveAction() {
        for (Bullet bullet : heroBullets) {
            bullet.forward();
        }
        for (Bullet bullet : enemyBullets) {
            bullet.forward();
        }
    }

    /** 对应原 {@code Game.aircraftsMoveAction}：依次推进英雄、敌机与掉落道具。 */
    private void aircraftsMoveAction() {
        hero.forward();
        for (AbstractAircraft enemy : enemyAircrafts) {
            enemy.forward();
        }
        for (AbstractProp prop : props) {
            prop.forward();
        }
    }

    /**
     * 对应原 {@code Game.crashCheckAction}：依次结算敌弹命中、英雄弹命中、机身碰撞与道具拾取。
     * 致命敌弹或致命撞机立即短路返回，防止英雄死亡同帧继续得分或吃血包回血。
     */
    private void crashCheckAction(List<WorldEvent> events) {
        if (resolveEnemyBulletHits(events)) {
            return;
        }
        resolveHeroBulletHits(events);
        if (resolveAircraftCollisions(events)) {
            return;
        }
        collectOverlappingProps(events);
    }

    /** 结算敌弹命中英雄（对应原 {@code Game.resolveEnemyBulletHits}），致死返回 true 触发短路。 */
    private boolean resolveEnemyBulletHits(List<WorldEvent> events) {
        for (Bullet bullet : enemyBullets) {
            if (bullet.notValid() || !hero.crash(bullet)) {
                continue;
            }
            if (!hero.isInvincible()) {
                hero.decreaseHp(bullet.getPower());
            }
            bullet.vanish();
            events.add(event(WorldEventType.BULLET_HIT));
            if (hero.notValid()) {
                return true;
            }
        }
        return false;
    }

    /** 结算英雄弹命中敌机（对应原 {@code Game.resolveHeroBulletHits}），击毁后走计分与掉落。 */
    private void resolveHeroBulletHits(List<WorldEvent> events) {
        for (Bullet bullet : heroBullets) {
            if (bullet.notValid()) {
                continue;
            }
            for (AbstractAircraft enemy : enemyAircrafts) {
                if (enemy.notValid() || !enemy.crash(bullet)) {
                    continue;
                }
                enemy.decreaseHp(bullet.getPower());
                bullet.vanish();
                events.add(event(WorldEventType.BULLET_HIT));
                if (enemy.notValid()) {
                    awardKill(enemy, events, true);
                }
                break;
            }
        }
    }

    /** 结算英雄与敌机机身碰撞（对应原 {@code Game.resolveAircraftCollisions}），致死返回 true。 */
    private boolean resolveAircraftCollisions(List<WorldEvent> events) {
        for (AbstractAircraft enemy : enemyAircrafts) {
            if (enemy.notValid() || !hero.crash(enemy)) {
                continue;
            }
            boolean boss = enemy instanceof BossEnemy;
            if (!boss && (hero.isDashing() || hero.isPreRestoreInvincible())) {
                enemy.vanish();
                awardKill(enemy, events, false);
                continue;
            }
            if (boss || !hero.isInvincible()) {
                if (!hero.isInvincible()) {
                    enemy.vanish();
                }
                hero.decreaseHp(Integer.MAX_VALUE);
                return true;
            }
        }
        return false;
    }

    /** 拾取与英雄重叠的道具（对应原 {@code Game.collectOverlappingProps}）。 */
    private void collectOverlappingProps(List<WorldEvent> events) {
        for (AbstractProp prop : props) {
            if (prop.notValid() || !hero.crash(prop)) {
                continue;
            }
            applyPropEffect(prop, events);
            events.add(WorldEvent.propCollected(nextEventId++, elapsedTicks, prop.getKind()));
            prop.vanish();
        }
    }

    /**
     * 对应原 {@code Game.applyPropEffect}：
     * 炸弹/冰冻先向道具注册场上有效敌机与敌弹作为观察者，再通过 {@code prop.activate(hero)} 触发通知；
     * 火力道具通过策略模式切换英雄弹道并启动 8 秒单调时钟。
     */
    private void applyPropEffect(AbstractProp prop, List<WorldEvent> events) {
        boolean bomb = prop instanceof BombSupply;
        if (bomb || prop instanceof FrozenSupply) {
            boolean[] armed = new boolean[enemyAircrafts.size()];
            for (int i = 0; i < enemyAircrafts.size(); i++) {
                AbstractAircraft enemy = enemyAircrafts.get(i);
                if (enemy.notValid() || !(enemy instanceof PropObserver)) {
                    continue;
                }
                prop.addObserver((PropObserver) enemy);
                armed[i] = bomb;
            }
            for (Bullet bullet : enemyBullets) {
                if (!bullet.notValid() && bullet.getKind() == EntityKind.ENEMY_BULLET) {
                    prop.addObserver(bullet);
                }
            }
            prop.activate(hero);
            if (bomb) {
                for (int i = 0; i < armed.length; i++) {
                    AbstractAircraft enemy = enemyAircrafts.get(i);
                    if (armed[i] && enemy.notValid() && !(enemy instanceof BossEnemy)) {
                        awardKill(enemy, events, false);
                    }
                }
                events.add(event(WorldEventType.BOMB));
            }
            return;
        }
        prop.activate(hero);
        if (prop instanceof FireSupply || prop instanceof SuperFireSupply) {
            armFire();
        }
    }

    /** 击毁计分、加经验升级与道具掉落（Boss 100 分，普通敌机 10 分，每升一级额外加 200 分）。 */
    private void awardKill(AbstractAircraft enemy, List<WorldEvent> events, boolean drop) {
        addScore(enemy instanceof BossEnemy ? 100 : 10);
        int levelsGained = hero.addExperience(experienceOf(enemy));
        if (levelsGained > 0) {
            addScore((long) levelsGained * 200);
        }
        if (enemy instanceof BossEnemy) {
            handleBossDefeat((BossEnemy) enemy, events);
            return;
        }
        if (!drop) {
            return;
        }
        PropSimpleFactory.Type[] pool = dropPool(enemy);
        if (pool == null || random.nextDouble() >= propDropProbability) {
            return;
        }
        props.add(PropSimpleFactory.createProp(
                pool[random.nextInt(pool.length)],
                enemy.getLocationX(),
                enemy.getLocationY()));
    }

    /** 对应原 {@code Game.handleBossDefeat}：重置活跃 Boss、记录下一次出场基线分、发事件并掉三件道具。 */
    private void handleBossDefeat(BossEnemy boss, List<WorldEvent> events) {
        if (boss != activeBoss) {
            return;
        }
        activeBoss = null;
        lastBossScore = score;
        events.add(event(WorldEventType.BOMB));
        events.add(event(WorldEventType.BOSS_DEFEATED));
        int dropSpacing = 20;
        int sideMargin = 2 * dropSpacing;
        int dropCenter = Math.max(sideMargin, Math.min(LogicField.WIDTH - sideMargin, boss.getLocationX()));
        PropSimpleFactory.Type[] pool = PropSimpleFactory.Type.values();
        for (int i = 0; i < boss.getPropDropCount(); i++) {
            PropSimpleFactory.Type type = pool[random.nextInt(pool.length)];
            props.add(PropSimpleFactory.createProp(
                    type,
                    dropCenter + i * dropSpacing - dropSpacing,
                    boss.getLocationY()));
        }
    }

    /** 对应原 {@code Game.postProcessAction}：移除本步失效的子弹、敌机、道具并同步活跃 Boss 引用。 */
    private void postProcessAction() {
        enemyBullets.removeIf(FlyingObject::notValid);
        heroBullets.removeIf(FlyingObject::notValid);
        enemyAircrafts.removeIf(FlyingObject::notValid);
        props.removeIf(FlyingObject::notValid);
        if (activeBoss != null && activeBoss.notValid()) {
            activeBoss = null;
        }
    }

    /** 对应原 {@code Game.checkResultAction}：英雄血量归零时冻结终局并发出 {@code GAME_OVER} 事件。 */
    private void checkResultAction(List<WorldEvent> events) {
        if (hero.getHp() <= 0) {
            gameOver = true;
            events.add(event(WorldEventType.GAME_OVER));
        }
    }

    /** 重置火力强化 8 秒计时（再次拾取普通或超级火力均重新计 8 秒）。 */
    private void armFire() {
        fireRemainingNanos = fireDurationNanos;
        fireLastReadNanos = clock.getAsLong();
        fireScheduled = true;
    }

    /** 检查火力 8 秒是否到期，到期后自动切回直射策略（替代原版后台调度线程）。 */
    private void expireFireIfDue() {
        if (!fireScheduled) {
            return;
        }
        long now = clock.getAsLong();
        long elapsed = now - fireLastReadNanos;
        if (elapsed < 0) {
            return;
        }
        fireLastReadNanos = now;
        if (elapsed >= fireRemainingNanos) {
            fireScheduled = false;
            fireRemainingNanos = 0L;
            fireLastReadNanos = 0L;
            hero.setShootStrategy(new StraightShootStrategy(true));
        } else {
            fireRemainingNanos -= elapsed;
        }
    }

    /** 复制本步全部实体的不可变视图，避免 UI 线程直接接触内部可变对象。 */
    private WorldView snapshot(List<WorldEvent> events) {
        EntityView bossView = activeBoss == null ? null : EntityView.of(activeBoss);
        return new WorldView(
                EntityView.of(hero),
                entityViews(heroBullets),
                entityViews(enemyBullets),
                gameOver,
                entityViews(enemyAircrafts),
                score,
                elapsedTicks,
                events,
                bossView,
                entityViews(props),
                HeroStatusView.of(hero));
    }

    private static List<EntityView> entityViews(List<? extends FlyingObject> entities) {
        List<EntityView> views = new ArrayList<>(entities.size());
        for (FlyingObject entity : entities) {
            views.add(EntityView.of(entity));
        }
        return views;
    }

    private WorldEvent event(WorldEventType type) {
        return new WorldEvent(nextEventId++, elapsedTicks, type);
    }

    /** 分数上限饱和保护，防止极端高分溢出为负数。 */
    private void addScore(long reward) {
        score = (int) Math.min((long) score + reward, Integer.MAX_VALUE);
    }

    private static int experienceOf(AbstractAircraft enemy) {
        if (enemy instanceof BossEnemy) return 20;
        if (enemy instanceof SuperEliteEnemy) return 5;
        if (enemy instanceof EliteEnemyPLUS) return 4;
        if (enemy instanceof EliteEnemy) return 3;
        if (enemy instanceof MobEnemy) return 2;
        return 0;
    }

    private static PropSimpleFactory.Type[] dropPool(AbstractAircraft enemy) {
        if (enemy instanceof SuperEliteEnemy) {
            return PropSimpleFactory.Type.values();
        }
        if (enemy instanceof EliteEnemyPLUS) {
            return new PropSimpleFactory.Type[] {
                    PropSimpleFactory.Type.BLOOD,
                    PropSimpleFactory.Type.FIRE,
                    PropSimpleFactory.Type.SUPER_FIRE,
                    PropSimpleFactory.Type.BOMB
            };
        }
        if (enemy instanceof EliteEnemy) {
            return new PropSimpleFactory.Type[] {
                    PropSimpleFactory.Type.BLOOD,
                    PropSimpleFactory.Type.FIRE,
                    PropSimpleFactory.Type.SUPER_FIRE
            };
        }
        return null;
    }

    private void requireOpenWorld() {
        if (gameOver) {
            throw new IllegalStateException("world has ended");
        }
    }

    private static boolean isPositiveFinite(double value) {
        return Double.isFinite(value) && value > 0;
    }

    private static boolean acceptsPointer(double x, double y) {
        return Double.isFinite(x)
                && Double.isFinite(y)
                && x >= 0
                && x <= LogicField.WIDTH
                && y >= 0
                && y <= LogicField.HEIGHT;
    }

    // ==================== 四、供难度模板与单元测试使用的配置、查询与布景入口 ====================
    // 说明：Android 正式客户端只需调用上方第二节入口（useDifficulty / moveHero / startDash / setPaused / step / view）。
    // 以下方法供 AbstractDifficultyRules 写入难度参数以及 JUnit 行为测试构造可控场景。

    public void setHeroHitPoints(int hp) {
        requireOpenWorld();
        if (elapsedTicks != 0) {
            throw new IllegalStateException("initial hit points must precede play");
        }
        hero.setHitPoints(hp);
    }

    public void setHeroShootCycle(int cycle) {
        requireOpenWorld();
        if (cycle <= 0) {
            throw new IllegalArgumentException("hero shoot cycle must be positive: " + cycle);
        }
        this.heroShootCycle = cycle;
    }

    public void setEnemyShootCycle(int cycle) {
        requireOpenWorld();
        if (cycle <= 0) {
            throw new IllegalArgumentException("enemy shoot cycle must be positive: " + cycle);
        }
        this.enemyShootCycle = cycle;
    }

    public void setEnemySpawnCycle(int cycle) {
        requireOpenWorld();
        if (cycle <= 0) {
            throw new IllegalArgumentException("enemy spawn cycle must be positive: " + cycle);
        }
        this.enemySpawnCycle = cycle;
    }

    public void setEnemySpawnProfile(EnemySpawnProfile profile) {
        requireOpenWorld();
        if (profile == null) {
            throw new IllegalArgumentException("profile");
        }
        profile.validateHpMultiplier(enemyHpMultiplier);
        this.spawnProfile = profile;
        this.mobFactory = new MobEnemyFactory(profile.getMobHp());
        this.eliteFactory = new EliteEnemyFactory(profile.getEliteHp());
        this.elitePlusFactory = new EliteEnemyPLUSFactory(profile.getElitePlusHp(), random);
        this.superEliteFactory = new SuperEliteEnemyFactory(profile.getSuperEliteHp(), random);
    }

    public void setEnemySpawnMultipliers(double hpMultiplier, double speedMultiplier) {
        requireOpenWorld();
        validateEnemySpawnMultipliers(hpMultiplier, speedMultiplier);
        this.enemyHpMultiplier = hpMultiplier;
        this.enemySpeedMultiplier = speedMultiplier;
    }

    public void validateEnemySpawnMultipliers(double hpMultiplier, double speedMultiplier) {
        if (!isPositiveFinite(hpMultiplier) || !isPositiveFinite(speedMultiplier)) {
            throw new IllegalArgumentException("spawn multipliers must be positive and finite");
        }
        if (spawnProfile != null) {
            spawnProfile.validateHpMultiplier(hpMultiplier);
        }
    }

    public void setBossRules(boolean enabled, int scoreInterval, int hp) {
        requireOpenWorld();
        if (scoreInterval <= 0) {
            throw new IllegalArgumentException("boss score interval must be positive: " + scoreInterval);
        }
        if (hp <= 0) {
            throw new IllegalArgumentException("boss hit points must be positive: " + hp);
        }
        AbstractAircraft.scaledPositiveHitPoints(hp, bossHpMultiplier);
        this.bossEnabled = enabled;
        this.bossScoreInterval = scoreInterval;
        this.bossHp = hp;
    }

    public void setBossHpMultiplier(double multiplier) {
        requireOpenWorld();
        validateBossHpMultiplier(multiplier);
        this.bossHpMultiplier = multiplier;
    }

    public void validateBossHpMultiplier(double multiplier) {
        AbstractAircraft.scaledPositiveHitPoints(bossHp, multiplier);
    }

    public void setPropDropProbability(double probability) {
        requireOpenWorld();
        if (!Double.isFinite(probability) || probability < 0 || probability > 1) {
            throw new IllegalArgumentException("prop probability must be finite and between 0 and 1");
        }
        this.propDropProbability = probability;
    }

    public void setTimeSource(LongSupplier clock) {
        requireOpenWorld();
        if (clock == null) {
            throw new IllegalArgumentException("clock");
        }
        if (elapsedTicks != 0) {
            throw new IllegalStateException("time source must be configured before play");
        }
        this.clock = clock;
    }

    public double getPropDropProbability() { return propDropProbability; }
    public int getElapsedTicks() { return elapsedTicks; }
    public int getBossSpawnCount() { return bossSpawnCount; }
    public int getEnemySpawnCycle() { return enemySpawnCycle; }
    public int getHeroShootCycle() { return heroShootCycle; }
    public int getEnemyShootCycle() { return enemyShootCycle; }
    public double getEnemyHpMultiplier() { return enemyHpMultiplier; }
    public double getEnemySpeedMultiplier() { return enemySpeedMultiplier; }
    public double getBossHpMultiplier() { return bossHpMultiplier; }
    public boolean isBossEnabled() { return bossEnabled; }
    public int getBossScoreInterval() { return bossScoreInterval; }

    public void addMobEnemy(int locationX, int locationY, int speedX, int speedY) {
        requireOpenWorld();
        enemyAircrafts.add(new MobEnemy(locationX, locationY, speedX, speedY));
    }

    public void addMobEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        requireOpenWorld();
        enemyAircrafts.add(new MobEnemy(locationX, locationY, speedX, speedY, hp));
    }

    public void addMobEnemyFromFactory(int locationX, int locationY, int hp) {
        requireOpenWorld();
        enemyAircrafts.add(new MobEnemyFactory(hp).createAircraft(locationX, locationY));
    }

    public void placeEliteEnemy(int locationX, int locationY, int hp) {
        requireOpenWorld();
        enemyAircrafts.add(new EliteEnemyFactory(hp).createAircraft(locationX, locationY));
    }

    public void placeElitePlusEnemy(int locationX, int locationY, int hp) {
        requireOpenWorld();
        enemyAircrafts.add(new EliteEnemyPLUSFactory(hp, random).createAircraft(locationX, locationY));
    }

    public void placeSuperEliteEnemy(int locationX, int locationY, int hp) {
        requireOpenWorld();
        enemyAircrafts.add(new SuperEliteEnemyFactory(hp, random).createAircraft(locationX, locationY));
    }

    public void placeBossEnemy(int locationX, int locationY, int hp) {
        requireOpenWorld();
        if (activeBoss != null) {
            throw new IllegalStateException("a boss is already active");
        }
        BossEnemy boss = new BossEnemyFactory(hp, random).createAircraft(locationX, locationY);
        enemyAircrafts.add(boss);
        activeBoss = boss;
    }

    public void placeProp(PropSimpleFactory.Type type, int locationX, int locationY) {
        requireOpenWorld();
        props.add(PropSimpleFactory.createProp(type, locationX, locationY));
    }

    public void addHeroBullet(int locationX, int locationY, int speedX, int speedY) {
        addHeroBullet(locationX, locationY, speedX, speedY, 0);
    }

    public void addHeroBullet(int locationX, int locationY, int speedX, int speedY, int power) {
        requireOpenWorld();
        heroBullets.add(new Bullet(EntityKind.HERO_BULLET, locationX, locationY, speedX, speedY, power));
    }

    public void addEnemyBullet(int locationX, int locationY, int speedX, int speedY) {
        addEnemyBullet(locationX, locationY, speedX, speedY, 0);
    }

    public void addEnemyBullet(int locationX, int locationY, int speedX, int speedY, int power) {
        requireOpenWorld();
        enemyBullets.add(new Bullet(EntityKind.ENEMY_BULLET, locationX, locationY, speedX, speedY, power));
    }
}
