package edu.hitsz.application;

import edu.hitsz.aircraft.*;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.factory.*;
import edu.hitsz.factory.PropSimpleFactory.Type;
import edu.hitsz.observer.GameObserver;
import edu.hitsz.observer.PropObserver;
import edu.hitsz.observer.SoundEffectObserver;
import edu.hitsz.prop.*;
import edu.hitsz.strategy.StraightShootStrategy;

import javax.swing.*;
import javax.swing.Timer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.LongSupplier;

/**
 * 游戏主面板（抽象模板类）
 * 定义游戏流程骨架，难度相关的设置由子类通过钩子方法实现
 * @author hitsz
 */
public abstract class Game extends JPanel {

    private int backGroundTop = 0;

    // 观察者列表
    private final List<GameObserver> observers = new ArrayList<>();

    // 工厂（子类通过钩子方法配置）
    private final AircraftFactory mobEnemyFactory;
    private final AircraftFactory eliteEnemyFactory;
    private final AircraftFactory eliteEnemyPLUSFactory;
    private final AircraftFactory superEliteEnemyFactory;
    private final AircraftFactory bossEnemyFactory;
    private static final Type[] ELITE_DROPS = {Type.BLOOD, Type.FIRE, Type.SUPER_FIRE};
    private static final Type[] ELITE_PLUS_DROPS = {Type.BLOOD, Type.FIRE, Type.SUPER_FIRE, Type.BOMB};
    private static final Type[] ALL_DROPS = Type.values();

    private static final int TICK_MILLIS = 40;
    private static final long FIRE_DURATION_NANOS = TimeUnit.SECONDS.toNanos(8);
    private final Timer timer;
    private final Random random;

    private final HeroAircraft heroAircraft;
    private final List<AbstractAircraft> enemyAircrafts;
    private final List<BaseBullet> heroBullets;
    private final List<BaseBullet> enemyBullets;
    private final List<AbstractProp> props;
    private final List<DamageText> damageTexts;

    // 难度按逻辑步推进，暂停和重绘不累计时间。
    protected int elapsedTicks = 0;

    //Boss召唤次数
    protected int bossSpawnCount = 0;

    //敌机生成计数器
    private int enemySpawnCounter = 0;

    private int heroShootCounter;
    private int enemyShootCounter;
    private int lastDifficultyStep;

    //当前玩家分数
    private int score = 0;

    private boolean bossActive = false;
    private BossEnemy activeBoss = null;  // 当前活跃 Boss 引用，用于血条渲染
    private int lastBossScore = 0;

    //游戏结束标志
    private boolean gameOverFlag = false;

    //当前难度对应的背景图
    private BufferedImage backgroundImage;

    // 后台线程只负责等待到期，弹道和暂停状态由 EDT 更新。
    private final ScheduledExecutorService propScheduler;
    private final LongSupplier nanoTime;
    private ScheduledFuture<?> fireReset;
    private long fireGeneration;
    private long fireRemainingNanos;
    private long fireDeadline;
    private boolean started;
    private boolean stopped;
    private boolean paused;

    boolean isPaused() { return paused; }
    boolean isGameOver() { return gameOverFlag; }

    //暂停按钮区域（右上角）
    private static final int PAUSE_BTN_X = Main.WINDOW_WIDTH - 48;
    private static final int PAUSE_BTN_Y = 8;
    private static final int PAUSE_BTN_W = 36;
    private static final int PAUSE_BTN_H = 28;

    // ==================== 模板钩子方法（子类必须实现） ====================

    /** 难度名称 */
    public abstract String getDifficulty();
    /** 敌机生成周期（越小越快） */
    protected abstract double getEnemySpawnCycle();
    /** 射击周期（越小越快） */
    protected abstract double getShootCycle();
    protected double getEnemyShootCycle() { return getShootCycle(); }
    /** 是否有Boss */
    protected abstract boolean hasBoss();
    /** Boss出现分数间隔 */
    protected abstract int getBossScoreInterval();

    // ==================== 模板钩子方法（子类可选覆盖） ====================

    /** 普通敌机HP */
    protected int getMobHp() { return 30; }
    /** 精英敌机HP */
    protected int getEliteHp() { return 30; }
    /** 精英PLUS敌机HP */
    protected int getElitePLUSHp() { return 30; }
    /** 超级精英敌机HP */
    protected int getSuperEliteHp() { return 30; }
    /** Boss HP */
    protected int getBossHp() { return 180; }
    /** 道具掉落概率 */
    protected double getPropProbability() { return 0.9; }
    /** 英雄机最大HP */
    protected int getHeroMaxHp() { return 1000; }
    /** 背景图 */
    protected BufferedImage getBackgroundImage() { return ImageManager.BACKGROUND_IMAGE_EASY; }
    /** 屏幕敌机最大数量 */
    protected int getEnemyMaxNumber() { return 5; }
    /** 已运行秒数，供子类实现动态难度 */
    protected int getElapsedSeconds() { return (int) (elapsedTicks * (long) TICK_MILLIS / 1000); }
    protected int getDifficultyStep() { return 0; }

    // 按王牌、精锐、精英、普通的顺序划分随机区间，前三个值是累积上限。
    protected double getAceThreshold() { return 0.10; }
    protected double getElitePlusThreshold() { return 0.30; }
    protected double getEliteThreshold() { return 0.60; }
    /** 敌机HP倍率（用于随时间递增） */
    protected double getEnemyHpMultiplier() { return 1.0; }
    /** Boss HP倍率（用于随召唤次数递增） */
    protected double getBossHpMultiplier() { return 1.0; }
    /** 敌机速度倍率（用于随时间递增） */
    protected double getEnemySpeedMultiplier() { return 1.0; }

    // ==================== 构造函数 ====================

    protected Game() {
        this(new Random(), Executors.newSingleThreadScheduledExecutor(), System::nanoTime);
    }

    Game(Random random, ScheduledExecutorService propScheduler, LongSupplier nanoTime) {
        this.random = random;
        this.propScheduler = propScheduler;
        this.nanoTime = nanoTime;
        heroAircraft = HeroAircraft.getInstance();
        heroAircraft.resetForGame(getHeroMaxHp());

        // 工厂保存当前难度下各机型的基础血量。
        mobEnemyFactory = new MobEnemyFactory(getMobHp());
        eliteEnemyFactory = new EliteEnemyFactory(getEliteHp());
        eliteEnemyPLUSFactory = new EliteEnemyPLUSFactory(getElitePLUSHp());
        superEliteEnemyFactory = new SuperEliteEnemyFactory(getSuperEliteHp());
        bossEnemyFactory = new BossEnemyFactory(getBossHp());

        enemyAircrafts = new LinkedList<>();
        heroBullets = new LinkedList<>();
        enemyBullets = new LinkedList<>();
        props = new LinkedList<>();
        damageTexts = new LinkedList<>();

        this.backgroundImage = getBackgroundImage();

        new HeroController(this, heroAircraft);
        this.timer = new Timer(TICK_MILLIS, event -> step());
        this.timer.setInitialDelay(0);

        // 注册默认的音效观察者
        addObserver(new SoundEffectObserver());

        // 暂停按钮鼠标监听
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (gameOverFlag) return;
                int mx = e.getX(), my = e.getY();
                if (mx >= PAUSE_BTN_X && mx <= PAUSE_BTN_X + PAUSE_BTN_W
                        && my >= PAUSE_BTN_Y && my <= PAUSE_BTN_Y + PAUSE_BTN_H) {
                    setPaused(!paused);
                }
            }
        });
    }

    // ==================== 观察者模式 ====================

    public void addObserver(GameObserver observer) {
        observers.add(observer);
    }

    public void removeObserver(GameObserver observer) {
        observers.remove(observer);
    }

    private void notifyBulletHit() {
        for (GameObserver o : observers) o.onBulletHit();
    }

    private void notifyBombExplosion() {
        for (GameObserver o : observers) o.onBombExplosion();
    }

    private void notifyGameOver() {
        for (GameObserver o : observers) o.onGameOver();
    }

    private void notifyBossSpawn() {
        for (GameObserver o : observers) o.onBossSpawn();
    }

    private void notifyBossDefeated() {
        for (GameObserver o : observers) o.onBossDefeated();
    }

    private void notifyPropCollected() {
        for (GameObserver o : observers) o.onPropCollected();
    }

    // ==================== 游戏主流程（模板方法） ====================

    /**
     * 游戏启动入口，执行游戏逻辑
     */
    public final void action() {
        if (started || stopped) return;
        started = true;
        AudioManager.getInstance().playBGM("src/videos/bgm.wav");
        timer.start();
    }

    void step() {
        if (paused || stopped) return;
        elapsedTicks++;
        logDifficultyChange();
        spawnBoss();
        spawnEnemy();
        shootAction();
        bulletsMoveAction();
        aircraftsMoveAction();
        for (DamageText text : damageTexts) text.forward();
        crashCheckAction();
        postProcessAction();
        backGroundTop = (backGroundTop + 1) % Main.WINDOW_HEIGHT;
        repaint();
        checkResultAction();
    }

    private void logDifficultyChange() {
        int step = getDifficultyStep();
        if (step == lastDifficultyStep) return;
        lastDifficultyStep = step;
        System.out.printf(Locale.ROOT,
                "[%s] 难度递进 %ds：敌机生成 %.0f 步，速度 ×%.2f，血量 ×%.2f，玩家/敌机射击 %.0f/%.0f 步%n",
                getDifficulty(), getElapsedSeconds(), getEnemySpawnCycle(), getEnemySpeedMultiplier(),
                getEnemyHpMultiplier(), getShootCycle(), getEnemyShootCycle());
    }

    private void spawnEnemy() {
        enemySpawnCounter++;
        if (enemySpawnCounter < getEnemySpawnCycle() || enemyAircrafts.size() >= getEnemyMaxNumber()) return;
        enemySpawnCounter = 0;

        double typeRoll = random.nextDouble();
        AbstractAircraft enemy;
        if (typeRoll < getAceThreshold()) {
            enemy = createEnemy(superEliteEnemyFactory, ImageManager.SUPER_ELITE_ENEMY_IMAGE);
        } else if (typeRoll < getElitePlusThreshold()) {
            enemy = createEnemy(eliteEnemyPLUSFactory, ImageManager.ELITE_ENEMYPLUS_IMAGE);
        } else if (typeRoll < getEliteThreshold()) {
            enemy = createEnemy(eliteEnemyFactory, ImageManager.ELITE_ENEMY_IMAGE);
        } else {
            enemy = createEnemy(mobEnemyFactory, ImageManager.MOB_ENEMY_IMAGE);
        }
        enemy.scaleHp(getEnemyHpMultiplier());
        enemy.scaleSpeed(getEnemySpeedMultiplier());
        enemyAircrafts.add(enemy);
    }

    private AbstractAircraft createEnemy(AircraftFactory factory, BufferedImage image) {
        int x = (int) (random.nextDouble() * (Main.WINDOW_WIDTH - image.getWidth()));
        int y = (int) (random.nextDouble() * Main.WINDOW_HEIGHT * 0.05);
        return factory.createAircraft(x, y);
    }

    private void spawnBoss() {
        if (!hasBoss() || bossActive || score - lastBossScore < getBossScoreInterval()
                || enemyAircrafts.size() >= getEnemyMaxNumber()) return;

        BossEnemy boss = (BossEnemy) bossEnemyFactory.createAircraft(Main.WINDOW_WIDTH / 2, 100);
        boss.scaleHp(getBossHpMultiplier());
        enemyAircrafts.add(boss);
        bossActive = true;
        activeBoss = boss;
        bossSpawnCount++;
        notifyBossSpawn();
    }

    //***********************
    //      Action 各部分
    //***********************

    private void shootAction() {
        if (++heroShootCounter >= getShootCycle()) {
            heroShootCounter = 0;
            heroBullets.addAll(heroAircraft.shoot());
        }
        if (++enemyShootCounter >= getEnemyShootCycle()) {
            enemyShootCounter = 0;
            for (AbstractAircraft enemy : enemyAircrafts) {
                if (!enemy.notValid() && !enemy.isFrozen()) enemyBullets.addAll(enemy.shoot());
            }
        }
    }

    private void bulletsMoveAction() {
        for (BaseBullet bullet : heroBullets) {
            bullet.forward();
        }
        for (BaseBullet bullet : enemyBullets) {
            bullet.forward();
        }
    }

    private void aircraftsMoveAction() {
        heroAircraft.forward();
        for (AbstractAircraft enemyAircraft : enemyAircrafts) {
            enemyAircraft.forward();
        }
        for (AbstractProp prop : props) {
            prop.forward();
        }
    }

    private void crashCheckAction() {
        // 致命命中会结束本步的碰撞处理，避免死亡后继续得分或拾取回血道具。
        if (resolveEnemyBulletHits()) return;
        resolveHeroBulletHits();
        if (resolveAircraftCollisions()) return;
        collectOverlappingProps();
    }

    private boolean resolveEnemyBulletHits() {
        for (BaseBullet bullet : enemyBullets) {
            if (bullet.notValid() || !heroAircraft.crash(bullet)) continue;
            if (!heroAircraft.isInvincible()) heroAircraft.decreaseHp(bullet.getPower());
            bullet.vanish();
            if (heroAircraft.notValid()) return true;
        }
        return false;
    }

    private void resolveHeroBulletHits() {
        for (BaseBullet bullet : heroBullets) {
            if (bullet.notValid()) continue;
            for (AbstractAircraft enemy : enemyAircrafts) {
                if (enemy.notValid() || !enemy.crash(bullet)) continue;
                enemy.decreaseHp(bullet.getPower());
                bullet.vanish();
                notifyBulletHit();
                if (enemy instanceof BossEnemy) {
                    damageTexts.add(new DamageText(enemy.getLocationX(), enemy.getLocationY(), bullet.getPower()));
                }
                if (enemy.notValid()) handleShotDefeat(enemy);
                break;
            }
        }
    }

    private boolean resolveAircraftCollisions() {
        for (AbstractAircraft enemy : enemyAircrafts) {
            if (enemy.notValid() || !heroAircraft.crash(enemy)) continue;
            boolean boss = enemy instanceof BossEnemy;
            if (!boss && (heroAircraft.isDashing() || heroAircraft.isPreRestoreInvincible())) {
                enemy.vanish();
                awardDefeat(enemy);
            } else if (boss || !heroAircraft.isInvincible()) {
                if (!heroAircraft.isInvincible()) enemy.vanish();
                heroAircraft.decreaseHp(Integer.MAX_VALUE);
                return true;
            }
        }
        return false;
    }

    private void collectOverlappingProps() {
        for (AbstractProp prop : props) {
            if (!prop.notValid() && heroAircraft.crash(prop)) {
                applyPropEffect(prop);
                notifyPropCollected();
                prop.vanish();
            }
        }
    }

    private void awardDefeat(AbstractAircraft enemy) {
        score += enemy instanceof BossEnemy ? 100 : 10;
        grantKillExp(enemy);
    }

    private void handleShotDefeat(AbstractAircraft enemy) {
        awardDefeat(enemy);
        if (enemy instanceof BossEnemy) {
            handleBossDefeat((BossEnemy) enemy);
            return;
        }

        Type[] pool;
        if (enemy instanceof EliteEnemy) pool = ELITE_DROPS;
        else if (enemy instanceof EliteEnemyPLUS) pool = ELITE_PLUS_DROPS;
        else if (enemy instanceof SuperEliteEnemy) pool = ALL_DROPS;
        else return;

        if (random.nextDouble() < getPropProbability()) {
            generateProp(enemy.getLocationX(), enemy.getLocationY(), pool);
        }
    }

    private void handleBossDefeat(BossEnemy boss) {
        bossActive = false;
        activeBoss = null;
        // 击毁和升级得分已入账，从此时的分数开始累计下一只 Boss 的出场分差。
        lastBossScore = score;
        notifyBombExplosion();
        notifyBossDefeated();

        // 靠边击毁时也让三件道具落在画面内。
        int dropSpacing = 20;
        int sideMargin = 2 * dropSpacing;
        int dropCenter = Math.max(sideMargin, Math.min(Main.WINDOW_WIDTH - sideMargin, boss.getLocationX()));
        for (int i = 0; i < boss.getPropDropCount(); i++) {
            generateProp(dropCenter + i * dropSpacing - dropSpacing, boss.getLocationY(), ALL_DROPS);
        }
    }

    private void grantKillExp(AbstractAircraft enemy) {
        int experienceReward;
        if (enemy instanceof BossEnemy) experienceReward = 20;
        else if (enemy instanceof SuperEliteEnemy) experienceReward = 5;
        else if (enemy instanceof EliteEnemyPLUS) experienceReward = 4;
        else if (enemy instanceof EliteEnemy) experienceReward = 3;
        else if (enemy instanceof MobEnemy) experienceReward = 2;
        else return;

        int levelsGained = heroAircraft.addExperience(experienceReward);
        if (levelsGained > 0) {
            score += levelsGained * 200;
        }
    }

    private void generateProp(int x, int y, Type[] pool) {
        props.add(PropSimpleFactory.createProp(pool[random.nextInt(pool.length)], x, y));
    }

    private void applyPropEffect(AbstractProp prop) {
        boolean bomb = prop instanceof BombSupply;
        List<AbstractAircraft> bombTargets = registerAreaPropObservers(prop, bomb);
        prop.activate();
        if (prop instanceof BloodSupply) {
            int missingStartingHp = getHeroMaxHp() - heroAircraft.getHp();
            if (missingStartingHp > 0) {
                heroAircraft.increaseHp(Math.min(missingStartingHp, ((BloodSupply) prop).getHealAmount()));
            }
        } else if (prop instanceof FireSupply || prop instanceof SuperFireSupply) {
            cancelFireReset();
            fireRemainingNanos = FIRE_DURATION_NANOS;
            scheduleFireReset();
        } else if (bomb) {
            for (AbstractAircraft enemy : bombTargets) {
                if (enemy.notValid()) awardDefeat(enemy);
            }
            notifyBombExplosion();
        }
    }

    private List<AbstractAircraft> registerAreaPropObservers(AbstractProp prop, boolean bomb) {
        if (!bomb && !(prop instanceof FrozenSupply)) return Collections.emptyList();

        // 记录爆炸前仍有效的敌机，结算时只给这次新击毁的目标计分。
        List<AbstractAircraft> bombTargets = bomb ? new ArrayList<>() : Collections.emptyList();
        for (AbstractAircraft enemy : enemyAircrafts) {
            if (enemy.notValid() || !(enemy instanceof PropObserver)) continue;
            prop.addObserver((PropObserver) enemy);
            if (bomb) bombTargets.add(enemy);
        }
        for (BaseBullet bullet : enemyBullets) {
            if (!bullet.notValid() && bullet instanceof PropObserver) prop.addObserver((PropObserver) bullet);
        }
        return bombTargets;
    }

    private void cancelFireReset() {
        fireGeneration++;
        if (fireReset != null) {
            fireReset.cancel(false);
            fireReset = null;
        }
    }

    private void scheduleFireReset() {
        long generation = fireGeneration;
        fireDeadline = nanoTime.getAsLong() + fireRemainingNanos;
        fireReset = propScheduler.schedule(() -> SwingUtilities.invokeLater(() -> {
            if (stopped || paused || generation != fireGeneration) return;
            fireReset = null;
            fireRemainingNanos = 0;
            heroAircraft.setShootStrategy(new StraightShootStrategy(true));
        }), fireRemainingNanos, TimeUnit.NANOSECONDS);
    }

    void setPaused(boolean paused) {
        if (stopped || this.paused == paused) return;
        this.paused = paused;
        AudioManager.getInstance().setPaused(paused);
        if (paused) {
            timer.stop();
            if (fireReset != null) {
                fireRemainingNanos = Math.max(0, fireDeadline - nanoTime.getAsLong());
                cancelFireReset();
                if (fireRemainingNanos == 0) heroAircraft.setShootStrategy(new StraightShootStrategy(true));
            }
        } else {
            if (fireRemainingNanos > 0) scheduleFireReset();
            if (started) timer.start();
        }
        repaint();
    }

    void stop() {
        if (stopped) return;
        stopped = true;
        timer.stop();
        cancelFireReset();
        propScheduler.shutdownNow();
        AudioManager.getInstance().stopAll();
    }

    private void postProcessAction() {
        enemyBullets.removeIf(AbstractFlyingObject::notValid);
        heroBullets.removeIf(AbstractFlyingObject::notValid);
        enemyAircrafts.removeIf(AbstractFlyingObject::notValid);
        props.removeIf(AbstractFlyingObject::notValid);
        damageTexts.removeIf(DamageText::notValid);

        // 机身碰撞也可能让 Boss 失效，清理实体时同步在场标记。
        if (activeBoss != null && activeBoss.notValid()) {
            bossActive = false;
            activeBoss = null;
        }
    }

    private void checkResultAction() {
        if (heroAircraft.getHp() > 0 || gameOverFlag) return;

        gameOverFlag = true;
        stop();
        System.out.println("Game Over!");
        notifyGameOver();

        LeaderboardPanel leaderboard = new LeaderboardPanel(getDifficulty());
        Main.cardPanel.add(leaderboard.getMainPanel(), "Leaderboard");
        Main.cardLayout.show(Main.cardPanel, "Leaderboard");
        Main.cardPanel.remove(this);
        if (Main.gameInstance == this) Main.gameInstance = null;

        SwingUtilities.invokeLater(() -> {
            String playerName = JOptionPane.showInputDialog(
                    leaderboard.getMainPanel(),
                    "Game Over!\nFinal Score: " + score + "\nEnter your name:",
                    "Game Over",
                    JOptionPane.QUESTION_MESSAGE);
            if (playerName != null) {
                String name = playerName.trim();
                leaderboard.addNewRecordAndRefresh(name.isEmpty() ? "Anonymous" : name, score);
            }
        });
    }

    //***********************
    //      Paint 各部分
    //***********************

    @Override
    public void paint(Graphics g) {
        super.paint(g);
        g.drawImage(backgroundImage, 0, this.backGroundTop - Main.WINDOW_HEIGHT, null);
        g.drawImage(backgroundImage, 0, this.backGroundTop, null);
        paintCenteredSprites(g, enemyBullets);
        paintCenteredSprites(g, heroBullets);
        paintCenteredSprites(g, props);
        paintCenteredSprites(g, enemyAircrafts);

        g.drawImage(ImageManager.HERO_IMAGE,
                heroAircraft.getLocationX() - ImageManager.HERO_IMAGE.getWidth() / 2,
                heroAircraft.getLocationY() - ImageManager.HERO_IMAGE.getHeight() / 2, null);

        for (DamageText dt : damageTexts) dt.paint(g);

        paintScoreAndLife(g);
        paintLevelStats(g);

        // 冲刺冷却UI
        paintDashCooldown(g);

        // Boss 血条盖在战斗画面上，暂停遮罩仍可覆盖它。
        paintBossHpBar(g);

        if (paused) paintPauseOverlay(g);

        // 暂停按钮始终在最顶层
        paintPauseButton(g);
    }

    private void paintPauseOverlay(Graphics g) {
        g.setColor(new Color(0, 0, 0, 140));
        g.fillRect(0, 0, Main.WINDOW_WIDTH, Main.WINDOW_HEIGHT);
        g.setColor(Color.WHITE);
        g.setFont(new Font("SansSerif", Font.BOLD, 48));
        String pausedText = "PAUSE";
        FontMetrics metrics = g.getFontMetrics();
        int textWidth = metrics.stringWidth(pausedText);
        g.drawString(pausedText, (Main.WINDOW_WIDTH - textWidth) / 2, Main.WINDOW_HEIGHT / 2);
        g.setFont(new Font("SansSerif", Font.PLAIN, 18));
        String hint = "The Game has been paused";
        metrics = g.getFontMetrics();
        textWidth = metrics.stringWidth(hint);
        g.drawString(hint, (Main.WINDOW_WIDTH - textWidth) / 2, Main.WINDOW_HEIGHT / 2 + 35);
    }

    private void paintCenteredSprites(Graphics g, List<? extends AbstractFlyingObject> objects) {
        if (objects.isEmpty()) return;
        for (AbstractFlyingObject object : objects) {
            BufferedImage image = object.getImage();
            assert image != null : objects.getClass().getName() + " has no image! ";
            g.drawImage(image, object.getLocationX() - image.getWidth() / 2,
                    object.getLocationY() - image.getHeight() / 2, null);
        }
    }

    private void paintBossHpBar(Graphics g) {
        if (activeBoss == null || activeBoss.notValid()) return;

        int barWidth = Main.WINDOW_WIDTH - 180;
        int barHeight = 22;
        int barX = (Main.WINDOW_WIDTH - barWidth) / 2;
        int barY = 40;

        int currentHp = activeBoss.getHp();
        int maxHp = activeBoss.getMaxHp();
        double hpRatio = Math.max(0.0, (double) currentHp / maxHp);

        // 背景阴影
        g.setColor(new Color(0, 0, 0, 120));
        g.fillRoundRect(barX + 2, barY + 2, barWidth, barHeight, 8, 8);

        // 血条底色
        g.setColor(new Color(30, 30, 30, 200));
        g.fillRoundRect(barX, barY, barWidth, barHeight, 8, 8);

        // 血量填充（绿→黄→红渐变）
        int fillWidth = (int) (barWidth * hpRatio);
        if (fillWidth > 0) {
            Color fillColor;
            if (hpRatio > 0.5) {
                int gv = (int) (255 * (hpRatio - 0.5) * 2);
                fillColor = new Color(255 - gv, 200, 40);
            } else {
                int rv = 255;
                int gv = (int) (200 * hpRatio * 2);
                fillColor = new Color(rv, gv, 20);
            }
            g.setColor(fillColor);
            g.fillRoundRect(barX, barY, fillWidth, barHeight, 8, 8);
        }

        // 高光效果
        g.setColor(new Color(255, 255, 255, 40));
        g.fillRoundRect(barX, barY, barWidth, barHeight / 2, 8, 8);

        // 边框
        g.setColor(new Color(180, 180, 180, 200));
        g.drawRoundRect(barX, barY, barWidth, barHeight, 8, 8);

        // 文字
        g.setColor(Color.WHITE);
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        String leftLabel = "BOSS";
        g.drawString(leftLabel, barX + 10, barY + 16);

        String hpText = currentHp + " / " + maxHp;
        FontMetrics fm = g.getFontMetrics();
        int textWidth = fm.stringWidth(hpText);
        g.drawString(hpText, barX + (barWidth - textWidth) / 2, barY + 16);
    }

    private void paintPauseButton(Graphics g) {
        // 按钮背景
        g.setColor(new Color(0, 0, 0, 150));
        g.fillRoundRect(PAUSE_BTN_X, PAUSE_BTN_Y, PAUSE_BTN_W, PAUSE_BTN_H, 6, 6);
        // 边框
        g.setColor(new Color(200, 200, 200, 180));
        g.drawRoundRect(PAUSE_BTN_X, PAUSE_BTN_Y, PAUSE_BTN_W, PAUSE_BTN_H, 6, 6);
        // 图标
        g.setColor(Color.WHITE);
        g.fillRect(PAUSE_BTN_X + 11, PAUSE_BTN_Y + 7, 4, 14);
        g.fillRect(PAUSE_BTN_X + 21, PAUSE_BTN_Y + 7, 4, 14);
    }

    private void paintScoreAndLife(Graphics g) {
        int x = 10;
        int y = 22;
        g.setColor(Color.RED);
        g.setFont(new Font("SansSerif", Font.BOLD, 16));
        g.drawString("SCORE: " + this.score, x, y);
        y = y + 18;
        g.drawString("LIFE: " + this.heroAircraft.getHp(), x, y);

        // 冰冻/减速状态提示
        boolean anyFrozen = false;
        boolean anySlowed = false;
        for (AbstractAircraft enemy : enemyAircrafts) {
            if (enemy.isFrozen()) { anyFrozen = true; break; }
        }
        if (!anyFrozen) {
            for (BaseBullet bullet : enemyBullets) {
                if (bullet.isFrozen()) { anyFrozen = true; break; }
            }
        }
        if (!anyFrozen) {
            for (AbstractAircraft enemy : enemyAircrafts) {
                if (enemy.isSlowed()) { anySlowed = true; break; }
            }
        }
        if (anyFrozen) {
            y = y + 20;
            g.setFont(new Font("SansSerif", Font.BOLD, 14));
            g.setColor(new Color(0, 200, 255));
            g.drawString("FROZEN", x, y);
        } else if (anySlowed) {
            y = y + 20;
            g.setFont(new Font("SansSerif", Font.BOLD, 14));
            g.setColor(new Color(255, 200, 0));
            g.drawString("SLOWED", x, y);
        }
    }

    private void paintLevelStats(Graphics g) {
        int x = 4;
        int y = Main.WINDOW_HEIGHT - 141;
        g.setFont(new Font("SansSerif", Font.BOLD, 16));
        g.setColor(new Color(255, 215, 0));
        g.drawString("等级 Lv." + heroAircraft.getLevel(), x, y);

        y += 20;
        int exp = heroAircraft.getExperience();
        int expMax = heroAircraft.getExperienceToNextLevel();
        g.setColor(Color.WHITE);
        g.drawString("经验 " + exp + "/" + expMax, x, y);

        // 经验条
        y += 8;
        int barW = 120;
        int barH = 8;
        g.setColor(new Color(60, 60, 60));
        g.fillRoundRect(x, y, barW, barH, 3, 3);
        if (expMax > 0) {
            int fillW = exp * barW / expMax;
            g.setColor(new Color(0, 180, 240));
            g.fillRoundRect(x, y, fillW, barH, 3, 3);
        }
        g.setColor(new Color(150, 150, 150));
        g.drawRoundRect(x, y, barW, barH, 3, 3);

        y += 28;
        g.setColor(new Color(255, 100, 100));
        g.drawString("血量 " + heroAircraft.getHp() + "/" + heroAircraft.getMaxHp(), x, y);

        y += 20;
        g.setColor(new Color(255, 180, 60));
        g.drawString("子弹伤害 " + heroAircraft.getPower(), x, y);

        y += 20;
        g.setColor(new Color(120, 220, 255));
        double cdSecs = heroAircraft.getCooldownDuration() * 0.04;
        g.drawString(String.format("技能冷却 %.1fs", cdSecs), x, y);
    }

    private void paintDashCooldown(Graphics g) {
        int barWidth = 220;
        int barHeight = 20;
        int barX = (Main.WINDOW_WIDTH - barWidth) / 2;
        int barY = Main.WINDOW_HEIGHT - 48;

        int cdTicks = heroAircraft.getCooldownTicks();
        int cdMax = heroAircraft.getCooldownDuration();
        boolean dashing = heroAircraft.isDashing();

        // 底色
        g.setColor(new Color(30, 30, 30, 200));
        g.fillRoundRect(barX, barY, barWidth, barHeight, 8, 8);

        if (dashing) {
            // 冲刺进度按剩余步数计算。
            int dashLeft = heroAircraft.getDashTicks();
            int dashMax = heroAircraft.getDashDuration();
            float ratio = 1.0f - (float) dashLeft / dashMax;
            int fillW = (int) (barWidth * ratio);
            g.setColor(new Color(255, 220, 0));
            g.fillRoundRect(barX, barY, fillW, barHeight, 8, 8);

            g.setFont(new Font("SansSerif", Font.BOLD, 15));
            g.setColor(new Color(255, 220, 0));
            FontMetrics fm = g.getFontMetrics();
            String text = "冲刺中";
            int tw = fm.stringWidth(text);
            g.drawString(text, barX + (barWidth - tw) / 2, barY - 6);
        } else if (cdTicks > 0) {
            // 冷却中：灰色进度条从左到右填充
            float ratio = 1.0f - (float) cdTicks / cdMax;
            int fillW = (int) (barWidth * ratio);
            g.setColor(new Color(100, 100, 100));
            g.fillRoundRect(barX, barY, fillW, barHeight, 8, 8);

            // 冷却文字
            g.setFont(new Font("SansSerif", Font.BOLD, 15));
            g.setColor(new Color(180, 180, 180));
            FontMetrics fm = g.getFontMetrics();
            double secs = cdTicks * 0.04;
            String text = String.format("冷却 %.1fs", secs);
            int tw = fm.stringWidth(text);
            g.drawString(text, barX + (barWidth - tw) / 2, barY - 6);
        } else {
            // 就绪：绿色满条
            g.setColor(new Color(0, 200, 80));
            g.fillRoundRect(barX, barY, barWidth, barHeight, 8, 8);

            g.setFont(new Font("SansSerif", Font.BOLD, 15));
            g.setColor(new Color(0, 255, 100));
            FontMetrics fm = g.getFontMetrics();
            String text = "冲刺就绪 [空格]";
            int tw = fm.stringWidth(text);
            g.drawString(text, barX + (barWidth - tw) / 2, barY - 6);
        }

        // 边框
        g.setColor(new Color(150, 150, 150, 180));
        g.drawRoundRect(barX, barY, barWidth, barHeight, 8, 8);
    }
}
