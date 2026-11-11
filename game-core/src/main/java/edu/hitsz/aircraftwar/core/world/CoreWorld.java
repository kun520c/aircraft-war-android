package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.geometry.Geometry;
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
 * 一局的唯一可变状态所有者：英雄、全部敌机、子弹、道具、Random 与计时/计分。
 *
 * <p>对应桌面 {@code Game} 构造时取得英雄并创建 {@code enemyAircrafts}、
 * {@code heroBullets}、{@code enemyBullets}。桌面用 {@code HeroAircraft.getInstance()}
 * 取出类加载时就存在的唯一对象，后一个 {@code Game} 调用 {@code resetForGame} 会改掉前一局的血量、
 * 坐标和弹道。服务端一个进程里会同时有多局，所以英雄和列表都放在这个实例上，不再使用静态战场。
 *
 * <p>敌机和子弹只在本对象内部创建。调用方传入的是坐标、速度或工厂用的生命值，
 * 不是已经存在的可变实体，因此不能把同一个对象放进两个世界。
 * 这些入口不负责随机刷怪，也不返回内部实体。
 *
 * <p>{@link #step()} 在配置了英雄射击周期后先自动射击，再推进移动、基础碰撞、清理和对局结束。
 * 未配置周期时不生成子弹。精英、精锐、王牌和 Boss 可以通过本局工厂放入战场，
 * 它们和普通敌机使用同一条移动与碰撞循环。随机方向只读取本对象持有的 {@link Random}。
 * 已包含单机 Boss、道具、难度参数、计分和经验；不启动线程和计时器。
 * 读取状态使用 {@link #view()}。返回的是复制出来的 {@link WorldView}，不是内部实体。
 */
public final class CoreWorld {
    private final Random random;
    private final HeroAircraft hero;
    private final List<MobEnemy> mobEnemies = new ArrayList<>();
    /** 按加入顺序保存全部敌机，包含普通敌机。碰撞和移动只走这一条列表。 */
    private final List<AbstractAircraft> enemyAircrafts = new ArrayList<>();
    private final List<Bullet> heroBullets = new ArrayList<>();
    private final List<Bullet> enemyBullets = new ArrayList<>();
    private boolean paused;
    private boolean gameOver;
    /** 0 表示尚未配置，步进时不累计、不发射。正数才是英雄射击周期。 */
    private int heroShootCycle;
    /** 自上次发射以来已经累计的活跃逻辑步。暂停、结束和未配置期间不增加。 */
    private int heroShootCounter;
    /** 0 表示尚未配置。敌机动态射击公式还没有批准，这里只保存正数周期。 */
    private int enemyShootCycle;
    private int enemyShootCounter;
    /** 0 表示尚未按周期生成。难度曲线以后只替换这个正数，不在这里写缩短公式。 */
    private int enemySpawnCycle;
    private int enemySpawnCounter;
    private EnemySpawnProfile spawnProfile;
    private AircraftFactory mobFactory;
    private AircraftFactory eliteFactory;
    private AircraftFactory elitePlusFactory;
    private AircraftFactory superEliteFactory;
    private double enemyHpMultiplier = 1.0;
    private double enemySpeedMultiplier = 1.0;
    private boolean bossEnabled;
    private int bossScoreInterval = 100;
    private int bossHp = 180;
    private double bossHpMultiplier = 1.0;
    /** 旧 {@code Game.getEnemyMaxNumber} 的默认值。手动放入不受它限制。 */
    private int maxAircraft = 5;
    private int lastBossScore;
    private int bossSpawnCount;
    private boolean bossActive;
    private BossEnemy activeBoss;
    private int score;
    private int elapsedTicks;
    private int nextEventId = 1;
    private final List<AbstractProp> props = new ArrayList<>();
    private AbstractDifficultyRules difficulty;
    /** 未配置世界也使用同一骨架，但不安装任何难度参数；不与其他世界共享规则对象。 */
    private final AbstractDifficultyRules unconfiguredFlow = new UnconfiguredFlow();
    /** 旧 {@code Game.getPropProbability} 的默认掉率，由难度模板覆盖。 */
    private double propDropProbability = 0.9;
    /** 旧 {@code Game.FIRE_DURATION_NANOS}，8 秒。不用逻辑步代替。 */
    private final long fireDurationNanos = 8_000_000_000L;
    private LongSupplier clock = System::nanoTime;
    private long fireRemainingNanos;
    private long fireLastReadNanos;
    private boolean fireScheduled;

    /**
     * 单机方便入口。内部创建不带种子的 {@link Random}，不使用 {@code Math.random()}。
     * 英雄出生中心仍是 {@code (256, 685)}。
     */
    public CoreWorld() {
        this(new Random());
    }

    /**
     * 用同一个种子复现本局的随机方向和以后的随机生成。
     * 两个世界各自持有自己的 {@link Random}，抽数不会互相消耗。
     */
    public CoreWorld(long seed) {
        this(new Random(seed));
    }

    private CoreWorld(Random random) {
        if (random == null) {
            throw new IllegalArgumentException("random");
        }
        this.random = random;
        hero = new HeroAircraft(
                LogicField.WIDTH / 2,
                LogicField.HEIGHT - EntityKind.HERO_AIRCRAFT.height());
    }

    /**
     * 在本世界内创建一架普通敌机。
     * 四个整数是初始中心和每步速度，方法自己 {@code new MobEnemy}，不接收外部对象。
     * 血量使用敌机四参数构造的兼容初值，不代表某一档难度。
     */
    public void addMobEnemy(int locationX, int locationY, int speedX, int speedY) {
        requireOpenWorld();
        adoptMob(new MobEnemy(locationX, locationY, speedX, speedY));
    }

    /**
     * 创建一架带明确初始生命的普通敌机。
     * 当前生命和最大生命都等于这个正数，不套用简单、普通、困难的血量公式。
     * 0 或负数在对象进入列表前被拒绝。
     */
    public void addMobEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        requireOpenWorld();
        adoptMob(new MobEnemy(locationX, locationY, speedX, speedY, hp));
    }

    /**
     * 用普通敌机工厂在本世界创建一架敌机。
     *
     * <p>调用方给出出生中心和正数生命。工厂固定速度为 {@code (0, 10)}，
     * 这是旧 {@code MobEnemyFactory} 的创建参数，不是某一档难度的最终血量或速度。
     * 对象在方法内部创建后进入本局列表，不把引用交回调用方。
     * 生命不合法时工厂直接拒绝，列表保持调用前的内容。
     * 这里不随机选机型，也不按难度缩放。
     */
    public void addMobEnemyFromFactory(int locationX, int locationY, int hp) {
        requireOpenWorld();
        AircraftFactory factory = new MobEnemyFactory(hp);
        AbstractAircraft enemy = factory.createAircraft(locationX, locationY);
        adoptMob((MobEnemy) enemy);
    }

    /**
     * 用精英工厂放入一架敌机。速度固定为 {@code (0, 10)}。
     * 生命不合法时工厂拒绝，列表保持原样，也不消耗本局随机数。
     */
    public void placeEliteEnemy(int locationX, int locationY, int hp) {
        requireOpenWorld();
        enemyAircrafts.add(new EliteEnemyFactory(hp).createAircraft(locationX, locationY));
    }

    /** 用精锐工厂放入一架敌机。初始方向读取本局 {@link Random}。 */
    public void placeElitePlusEnemy(int locationX, int locationY, int hp) {
        requireOpenWorld();
        enemyAircrafts.add(new EliteEnemyPLUSFactory(hp, random).createAircraft(locationX, locationY));
    }

    /** 用王牌工厂放入一架敌机。初始方向读取本局 {@link Random}。 */
    public void placeSuperEliteEnemy(int locationX, int locationY, int hp) {
        requireOpenWorld();
        enemyAircrafts.add(new SuperEliteEnemyFactory(hp, random).createAircraft(locationX, locationY));
    }

    /** 放入一件由简单工厂创建的道具。调用方不传入道具对象。 */
    public void placeProp(PropSimpleFactory.Type type, int locationX, int locationY) {
        requireOpenWorld();
        props.add(PropSimpleFactory.createProp(type, locationX, locationY));
    }

    /**
     * 用 Boss 工厂放入一架敌机。速度 {@code (2, 0)}，方向读取本局随机数。
     * 这里只是按给定中心创建，不判断分数，也不宣告胜利。
     */
    public void placeBossEnemy(int locationX, int locationY, int hp) {
        requireOpenWorld();
        if (activeBoss != null) {
            throw new IllegalStateException("a boss is already active");
        }
        BossEnemy boss = (BossEnemy) new BossEnemyFactory(hp, random).createAircraft(locationX, locationY);
        enemyAircrafts.add(boss);
        if (activeBoss == null) {
            activeBoss = boss;
            bossActive = true;
        }
    }

    /**
     * 配置单机 Boss 规则。关闭时不会因为分数出场。
     * 血量倍率默认 1，困难模式以后再按召唤次数替换，不在这里写 30%。
     * 击败 Boss 只结算分数和掉落，不把对局标成多人胜利。
     */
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

    /**
     * 在第一步之前绑定一档难度。模板立刻写入英雄生命、生成参数和射击周期。
     * 同一局不能换规则，同一份规则也不能绑到第二个世界。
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
        rules.apply(this);
        this.difficulty = rules;
    }

    public void setPropDropProbability(double probability) {
        requireOpenWorld();
        if (!Double.isFinite(probability) || probability < 0 || probability > 1) {
            throw new IllegalArgumentException("prop probability must be finite and between 0 and 1");
        }
        this.propDropProbability = probability;
    }

    public double getPropDropProbability() {
        return propDropProbability;
    }

    public int getElapsedTicks() {
        return elapsedTicks;
    }

    public int getBossSpawnCount() {
        return bossSpawnCount;
    }

    public int getEnemySpawnCycle() {
        return enemySpawnCycle;
    }

    public int getHeroShootCycle() {
        return heroShootCycle;
    }

    public int getEnemyShootCycle() {
        return enemyShootCycle;
    }

    public double getEnemyHpMultiplier() {
        return enemyHpMultiplier;
    }

    public double getEnemySpeedMultiplier() {
        return enemySpeedMultiplier;
    }

    public double getBossHpMultiplier() {
        return bossHpMultiplier;
    }

    public boolean isBossEnabled() {
        return bossEnabled;
    }

    public int getBossScoreInterval() {
        return bossScoreInterval;
    }

    private void adoptMob(MobEnemy enemy) {
        mobEnemies.add(enemy);
        enemyAircrafts.add(enemy);
    }

    /** 在本世界内创建一发威力为 0 的英雄弹。尺寸来自 {@link EntityKind#HERO_BULLET}。 */
    public void addHeroBullet(int locationX, int locationY, int speedX, int speedY) {
        addHeroBullet(locationX, locationY, speedX, speedY, 0);
    }

    /** 创建一发保存实际威力的英雄弹。威力为 0 或正数；负数不会进入列表。 */
    public void addHeroBullet(int locationX, int locationY, int speedX, int speedY, int power) {
        requireOpenWorld();
        heroBullets.add(new Bullet(EntityKind.HERO_BULLET, locationX, locationY, speedX, speedY, power));
    }

    /** 在本世界内创建一发威力为 0 的敌弹。尺寸来自 {@link EntityKind#ENEMY_BULLET}。 */
    public void addEnemyBullet(int locationX, int locationY, int speedX, int speedY) {
        addEnemyBullet(locationX, locationY, speedX, speedY, 0);
    }

    /** 创建一发保存实际威力的敌弹。威力为 0 或正数；负数不会进入列表。 */
    public void addEnemyBullet(int locationX, int locationY, int speedX, int speedY, int power) {
        requireOpenWorld();
        enemyBullets.add(new Bullet(EntityKind.ENEMY_BULLET, locationX, locationY, speedX, speedY, power));
    }

    /**
     * 在战斗前配置本局英雄的初始生命。当前生命和最大生命都写成这个正数。
     *
     * <p>世界构造时英雄走两参数构造，那个数值只是旧静态对象在重置前的初值。
     * 难度模板或调用方仅能在第一步之前配置本局血量。
     * 这里只做开局配置：不补血，不重开一局，也不清除失效标记，因此不是回血或复活。
     * 非法数值抛出 {@link IllegalArgumentException}，英雄保持调用前的生命和有效状态。
     */
    public void setHeroHitPoints(int hp) {
        requireOpenWorld();
        if (elapsedTicks != 0) {
            throw new IllegalStateException("initial hit points must precede play");
        }
        hero.setHitPoints(hp);
    }

    /**
     * 把一次指针位置写入本局英雄的中心。
     *
     * <p>对应 {@code HeroController.mouseDragged} 里的坐标判断。桌面从 {@code MouseEvent}
     * 读取窗口像素；这里只接收调用方已经换成逻辑坐标的 {@code x, y}，不出现 AWT 或 Android 事件类型。
     * 暂停、结束或冲刺中直接返回。
     * 两个坐标都要是有限值，并且落在闭区间 {@code [0, 512] × [0, 768]}。
     * 越界或非有限值时整次忽略，不把坐标夹进场内。合法值交给已有的 {@code setLocation}，两个轴都向零截断。
     * 写入是同步的，发生在 {@link #step()} 之外，和旧鼠标事件位于两次 Timer 回调之间一致。
     */
    public void moveHero(double x, double y) {
        if (paused || gameOver || hero.isDashing() || !acceptsPointer(x, y)) {
            return;
        }
        hero.setLocation(x, y);
    }

    /** 暂停和结束后不能冲刺。冷却、冲刺中和无敌中由英雄自己拒绝。 */
    public void startDash() {
        if (paused || gameOver) {
            return;
        }
        hero.startDash();
    }

    /**
     * 配置本局英雄的自动射击周期，单位是逻辑步。
     *
     * <p>不调用时周期保持 0，{@link #step()} 维持原来的手动实体测试，不自动生成子弹。
     * 配置后的计数方式对应 {@code Game.shootAction}：先把计数加 1，达到周期就清零并射击。
     * 周期必须大于 0。合法修改只替换周期，已经累计的计数保留，方便以后的难度钩子接入。
     * 这里不复制 {@code HardGame.getShootCycle()}。困难模式要延长英雄周期，公式还没有批准。
     * 非法数值抛出 {@link IllegalArgumentException}，周期和计数都保持调用前的值。
     */
    public void setHeroShootCycle(int cycle) {
        requireOpenWorld();
        if (cycle <= 0) {
            throw new IllegalArgumentException("hero shoot cycle must be positive: " + cycle);
        }
        this.heroShootCycle = cycle;
    }

    /**
     * 配置敌机自动射击周期。语义与英雄周期相同：先加 1，达到周期后清零并发射。
     * 不读取 {@code HardGame.getShootCycle()}。难度模板可显式注入递减规则，
     * 最终递减数值尚未批准；本入口只保存周期并保留累计计数。
     */
    public void setEnemyShootCycle(int cycle) {
        requireOpenWorld();
        if (cycle <= 0) {
            throw new IllegalArgumentException("enemy shoot cycle must be positive: " + cycle);
        }
        this.enemyShootCycle = cycle;
    }

    /**
     * 配置敌机生成周期。计数在数量判断之前增加；数量已满时不重置。
     * 非法数值不改变已经保存的周期和计数。
     */
    public void setEnemySpawnCycle(int cycle) {
        requireOpenWorld();
        if (cycle <= 0) {
            throw new IllegalArgumentException("enemy spawn cycle must be positive: " + cycle);
        }
        this.enemySpawnCycle = cycle;
    }

    /**
     * 安装生成参数，并让四种工厂共用本局随机源。
     * 周期仍由 {@link #setEnemySpawnCycle(int)} 单独配置，方便以后的难度钩子只改周期。
     */
    public void setEnemySpawnProfile(EnemySpawnProfile profile) {
        requireOpenWorld();
        if (profile == null) {
            throw new IllegalArgumentException("profile");
        }
        profile.validateHpMultiplier(enemyHpMultiplier);
        this.spawnProfile = profile;
        this.maxAircraft = profile.getMaxAlive();
        this.mobFactory = new MobEnemyFactory(profile.getMobHp());
        this.eliteFactory = new EliteEnemyFactory(profile.getEliteHp());
        this.elitePlusFactory = new EliteEnemyPLUSFactory(profile.getElitePlusHp(), random);
        this.superEliteFactory = new SuperEliteEnemyFactory(profile.getSuperEliteHp(), random);
    }

    /**
     * 生成时缩放生命和速度。两个倍数都要是有限正数，否则保持原值。
     * 实际截断发生在敌机的 {@code scaleHp} 和 {@code scaleSpeed}。
     */
    public void setEnemySpawnMultipliers(double hpMultiplier, double speedMultiplier) {
        requireOpenWorld();
        validateEnemySpawnMultipliers(hpMultiplier, speedMultiplier);
        this.enemyHpMultiplier = hpMultiplier;
        this.enemySpeedMultiplier = speedMultiplier;
    }

    /** 难度模板提交前的纯校验，不改变任何世界状态。 */
    public void validateEnemySpawnMultipliers(double hpMultiplier, double speedMultiplier) {
        if (!isPositiveFinite(hpMultiplier) || !isPositiveFinite(speedMultiplier)) {
            throw new IllegalArgumentException("spawn multipliers must be positive and finite");
        }
        if (spawnProfile != null) {
            spawnProfile.validateHpMultiplier(hpMultiplier);
        }
    }

    public void validateBossHpMultiplier(double multiplier) {
        AbstractAircraft.scaledPositiveHitPoints(bossHp, multiplier);
    }

    private static boolean isPositiveFinite(double value) {
        return Double.isFinite(value) && value > 0;
    }

    /**
     * 切换本局是否暂停，并按旧 {@code Game.setPaused} 保存火力剩余时间。
     *
     * <p>这里不用 Swing {@code Timer}、音效或后台调度。暂停时用时钟记下剩余纳秒，
     * 恢复时从当前时钟重新起算。剩余已经到 0 就立刻回到直射，这和旧暂停分支一致。
     * 暂停后 {@link #step()} 不累计射击计数，不生成子弹，也不移动、碰撞或清理，
     * {@link #moveHero} 也不改坐标。恢复后下一次 {@code step()} 才继续推进。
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

    /**
     * 替换本局单调时钟。测试可以传入手动时钟。
     * 默认是 {@link System#nanoTime()}，只允许在第一步前替换。推进时钟本身不改弹道；
     * 活跃步或暂停读取时间差，忽略回拨读数，暂停后恢复从新基准继续。
     */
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

    public boolean isPaused() {
        return paused;
    }

    /** 英雄生命已经不大于 0 的那一步结束之后为 true。英雄对象仍留在世界里。 */
    public boolean isGameOver() {
        return gameOver;
    }

    /**
     * 对外唯一的正常推进入口，委托 {@link AbstractDifficultyRules#advanceFrame} 的完整 final 骨架。
     * 所有难度及未配置世界共享阶段顺序，结束时复制视图。
     *
     * <p>配置了生成周期和生成参数后，先按旧 {@code spawnEnemy} 尝试生成一架敌机。
     * 然后英雄射击、敌机射击，再移动子弹。因此本步新生成的子弹会立刻 {@code forward} 一次。
     * 随后是英雄和全部敌机，然后敌弹命中、英雄弹命中、机身碰撞，
     * 再移除失效子弹和敌机，最后在英雄生命不大于 0 时标记对局结束。
     * 调用一次只让每个实体 {@code forward} 一次，不在内部循环补步。
     * 未配置周期、暂停或已经结束时不累计射击和生成计数，也不生成子弹或敌机。
     * 暂停或结束时也不移动、不碰撞、不清理，坐标和生命都保持调用前的值。
     *
     * <p>敌弹先于英雄弹和机身。一发敌弹打死英雄后，本步不再结算后面两种碰撞，
     * 但清理和结束判断仍然执行。英雄弹按列表顺序，每发只伤害第一架仍有效且重叠的敌机。
     * 命中使用移动之后的中心，并调用已经验收的 {@code FlyingObject.crash}。
     * 冲刺和复位前无敌可撞毁非 Boss 敌机并获得分数、经验；其余机身碰撞沿用旧判定。
     * Boss 撞击即使处于无敌也致命。无敌计数在碰撞前递减，归零当步可以受到伤害。
     * Boss 被撞毁不记分、不掉道具。炸弹和冲刺击毁计分、给经验，但不掉落道具。
     * 绑定了难度模板时，活跃步加一后先刷新该档的周期和倍率，再生成 Boss 和敌机。
     * 模板不会套用尚未批准的射击周期公式。
     * 英雄速度为 0，因此不会改掉 {@link #moveHero} 写下的中心。
     * 英雄对象不会因为出界或死亡被移出世界。
     */
    public WorldView step() {
        AbstractDifficultyRules flow = difficulty == null ? unconfiguredFlow : difficulty;
        return flow.advanceFrame(new WorldFrame());
    }

    /**
     * 不向调用方暴露的单步执行能力。只保存当步事件，所有游戏状态仍读写外层世界。
     * 阶段为 protected，且没有任何方法返回此上下文；三档难度钩子也拿不到它。
     */
    private final class WorldFrame extends AbstractDifficultyRules.Frame {
        private final List<WorldEvent> events = new ArrayList<>();

        @Override
        protected boolean isActive() { return !paused && !gameOver; }

        @Override
        protected void beginTick() { elapsedTicks++; }

        @Override
        protected void rollbackTick() { elapsedTicks--; }

        @Override
        protected void updateDifficulty(AbstractDifficultyRules rules) {
            if (difficulty != null) {
                rules.apply(CoreWorld.this);
            }
        }

        @Override
        protected void expireFire() { expireFireIfDue(); }

        @Override
        protected void spawnBoss() { CoreWorld.this.spawnBoss(events); }

        @Override
        protected void spawnEnemies() { CoreWorld.this.spawnEnemies(); }

        @Override
        protected void shootHero() { CoreWorld.this.shootHero(); }

        @Override
        protected void shootEnemies() { CoreWorld.this.shootEnemies(); }

        @Override
        protected void moveHeroBullets() {
            for (Bullet bullet : heroBullets) {
                bullet.forward();
            }
        }

        @Override
        protected void moveEnemyBullets() {
            for (Bullet bullet : enemyBullets) {
                bullet.forward();
            }
        }

        @Override
        protected void moveHero() { hero.forward(); }

        @Override
        protected void moveEnemies() {
            for (AbstractAircraft enemy : enemyAircrafts) {
                enemy.forward();
            }
        }

        @Override
        protected void moveProps() {
            for (AbstractProp prop : props) {
                prop.forward();
            }
        }

        @Override
        protected boolean resolveEnemyBulletHits() { return CoreWorld.this.resolveEnemyBulletHits(); }

        @Override
        protected void resolveHeroBulletHits() { CoreWorld.this.resolveHeroBulletHits(events); }

        @Override
        protected boolean resolveAircraftCollisions() { return CoreWorld.this.resolveAircraftCollisions(events); }

        @Override
        protected void collectProps() { CoreWorld.this.collectProps(events); }

        @Override
        protected void cleanInvalidObjects() {
            enemyBullets.removeIf(FlyingObject::notValid);
            heroBullets.removeIf(FlyingObject::notValid);
            enemyAircrafts.removeIf(FlyingObject::notValid);
            mobEnemies.removeIf(FlyingObject::notValid);
            props.removeIf(FlyingObject::notValid);
            if (activeBoss != null && activeBoss.notValid()) {
                activeBoss = null;
                bossActive = false;
            }
        }

        @Override
        protected void checkGameOver() {
            if (hero.getHp() <= 0) {
                gameOver = true;
                events.add(event(WorldEventType.GAME_OVER));
            }
        }

        @Override
        protected WorldView snapshot() { return CoreWorld.this.snapshot(events); }
    }

    /**
     * 仅复用流程，不是第四档玩法。未配置时 WorldFrame 不调用 apply，以下参数钩子不可达。
     * 保留手工实体测试世界原有的零周期和初始生命，不偷偷套用简单模式。
     */
    private static final class UnconfiguredFlow extends AbstractDifficultyRules {
        @Override
        public Difficulty difficulty() { throw new UnsupportedOperationException("no difficulty configured"); }

        @Override
        protected int enemySpawnCycle(int step) { throw new UnsupportedOperationException("no difficulty configured"); }

        @Override
        protected int heroShootCycle(int step) { throw new UnsupportedOperationException("no difficulty configured"); }

        @Override
        protected boolean hasBoss() { throw new UnsupportedOperationException("no difficulty configured"); }

        @Override
        protected int bossScoreInterval() { throw new UnsupportedOperationException("no difficulty configured"); }
    }

    private void spawnBoss(List<WorldEvent> events) {
        if (!bossEnabled || bossActive || score - lastBossScore < bossScoreInterval
                || enemyAircrafts.size() >= maxAircraft) {
            return;
        }
        BossEnemy boss = (BossEnemy) new BossEnemyFactory(bossHp, random).createAircraft(
                LogicField.WIDTH / 2, 100);
        boss.scaleHp(bossHpMultiplier);
        enemyAircrafts.add(boss);
        activeBoss = boss;
        bossActive = true;
        bossSpawnCount++;
        events.add(event(WorldEventType.BOSS_SPAWN));
    }

    private WorldEvent event(WorldEventType type) {
        return new WorldEvent(nextEventId++, elapsedTicks, type);
    }

    /**
     * 对应 {@code Game.spawnEnemy}。类型骰子先于横坐标，横坐标先于纵坐标，
     * 精锐、王牌的初始方向在工厂创建时才读取下一枚随机数。
     * 出生坐标直接当作中心，不改成左上角。
     */
    private void spawnEnemies() {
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
        int locationX = Geometry.truncateTowardZero(
                random.nextDouble() * (LogicField.WIDTH - width));
        int locationY = Geometry.truncateTowardZero(
                random.nextDouble() * LogicField.HEIGHT * 0.05);
        AbstractAircraft enemy = factory.createAircraft(locationX, locationY);
        enemy.scaleHp(enemyHpMultiplier);
        enemy.scaleSpeed(enemySpeedMultiplier);
        if (enemy instanceof MobEnemy) {
            adoptMob((MobEnemy) enemy);
        } else {
            enemyAircrafts.add(enemy);
        }
    }

    /**
     * 对应 {@code Game.shootAction} 中英雄计数的那一段。
     * 先加计数，达到当前周期后清零，再把英雄策略产生的子弹放进本局列表。
     */
    private void shootHero() {
        if (heroShootCycle <= 0) {
            return;
        }
        if (++heroShootCounter >= heroShootCycle) {
            heroShootCounter = 0;
            heroBullets.addAll(hero.shoot());
        }
    }

    /**
     * 英雄射击之后才轮到敌机。冻结或已经失效的敌机不发射；普通敌机的策略为空，
     * 因此即使轮到它也只加入空列表。本步新子弹留在列表里，随后的移动循环会带走它们。
     */
    private void shootEnemies() {
        if (enemyShootCycle <= 0) {
            return;
        }
        if (++enemyShootCounter < enemyShootCycle) {
            return;
        }
        enemyShootCounter = 0;
        for (AbstractAircraft enemy : enemyAircrafts) {
            if (enemy.notValid() || enemy.isFrozen()) {
                continue;
            }
            enemyBullets.addAll(enemy.shoot());
        }
    }

    /**
     * 对应 {@code Game.resolveEnemyBulletHits}。
     * 已失效的敌弹跳过。命中后按威力扣血并让该弹失效；英雄死亡则不再看后续敌弹。
     */
    private boolean resolveEnemyBulletHits() {
        for (Bullet bullet : enemyBullets) {
            if (bullet.notValid() || !hero.crash(bullet)) {
                continue;
            }
            if (!hero.isInvincible()) {
                hero.decreaseHp(bullet.getPower());
            }
            bullet.vanish();
            if (hero.notValid()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 对应 {@code Game.resolveHeroBulletHits} 里普通敌机的那一层。
     * 一发有效英雄弹只结算列表中第一架仍有效且重叠的敌机，然后自己失效。
     */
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

    /**
     * 单机击毁结算。Boss 100 分，其他敌机 10 分，并加上升级奖励。
     * 只有英雄弹击毁才按类别掷掉落。冲刺和炸弹不掉落。
     * Boss 的三件道具由 {@link #defeatBoss} 生成，不走概率。
     */
    private void awardKill(AbstractAircraft enemy, List<WorldEvent> events, boolean drop) {
        addScore(enemy instanceof BossEnemy ? 100 : 10);
        int levelsGained = hero.addExperience(experienceOf(enemy));
        if (levelsGained > 0) {
            addScore((long) levelsGained * 200);
        }
        if (enemy instanceof BossEnemy) {
            defeatBoss((BossEnemy) enemy, events);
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

    /** int 快照的表示上限饱和，不能回绕成负数并让终局快照崩溃。 */
    private void addScore(long reward) {
        score = (int) Math.min((long) score + reward, Integer.MAX_VALUE);
    }

    private static int experienceOf(AbstractAircraft enemy) {
        if (enemy instanceof BossEnemy) {
            return 20;
        }
        if (enemy instanceof SuperEliteEnemy) {
            return 5;
        }
        if (enemy instanceof EliteEnemyPLUS) {
            return 4;
        }
        if (enemy instanceof EliteEnemy) {
            return 3;
        }
        if (enemy instanceof MobEnemy) {
            return 2;
        }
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

    /**
     * 对应 {@code Game.handleBossDefeat}。分数已经加上击毁奖励。
     * 先发炸弹爆炸事件，再发 Boss 击败事件。不把单机击败写成对局胜利。
     */
    private void defeatBoss(BossEnemy boss, List<WorldEvent> events) {
        if (boss != activeBoss) {
            return;
        }
        bossActive = false;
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

    /**
     * 拾取和英雄重叠的道具。炸弹、冰冻先订阅本步仍有效的敌机和敌弹，再由道具自己通知。
     * 通知是同步的，结束后订阅被清空。炸弹击毁只加单机分数，不掉落。
     * 致命机身碰撞不会进入这里，因此不能在死亡的同一步回血。
     */
    private void collectProps(List<WorldEvent> events) {
        for (AbstractProp prop : props) {
            if (prop.notValid() || !hero.crash(prop)) {
                continue;
            }
            applyProp(prop, events);
            events.add(event(WorldEventType.PROP_COLLECTED));
            prop.vanish();
        }
    }

    private void applyProp(AbstractProp prop, List<WorldEvent> events) {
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

    /** 再次拾取普通或超级火力都把剩余时间重新写成 8 秒。 */
    private void armFire() {
        fireRemainingNanos = fireDurationNanos;
        fireLastReadNanos = clock.getAsLong();
        fireScheduled = true;
    }

    private void expireFireIfDue() {
        if (!fireScheduled) {
            return;
        }
        long now = clock.getAsLong();
        // nanoTime 只比较差值，允许有符号 long 回绕。回拨读数忽略，不能增加剩余时间。
        // 与 nanoTime 契约一样，相邻有效采样的跨度必须小于 2^63 纳秒。
        long elapsed = now - fireLastReadNanos;
        if (elapsed < 0) {
            return;
        }
        fireLastReadNanos = now;
        if (elapsed >= fireRemainingNanos) {
            restoreStraightFire();
        } else {
            fireRemainingNanos -= elapsed;
        }
    }

    private void restoreStraightFire() {
        fireScheduled = false;
        fireRemainingNanos = 0L;
        fireLastReadNanos = 0L;
        hero.setShootStrategy(new StraightShootStrategy(true));
    }

    /**
     * 对应 {@code Game.resolveAircraftCollisions} 的冲刺、无敌及 Boss 分支。
     * 致命撞击立即停止本步后续机身与道具处理。
     */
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

    /**
     * 复制当前全部实体、英雄 HUD 和世界状态；不返回内部实体或策略。
     * 失效对象若还留在列表里会带着无效标记出现；{@link #step()} 会先把已经失效的敌机和子弹移除。
     */
    public WorldView view() {
        return snapshot(new ArrayList<WorldEvent>());
    }

    private WorldView snapshot(List<WorldEvent> events) {
        List<EntityView> mobViews = new ArrayList<>();
        for (MobEnemy enemy : mobEnemies) {
            mobViews.add(EntityView.of(enemy));
        }
        List<EntityView> heroBulletViews = new ArrayList<>();
        for (Bullet bullet : heroBullets) {
            heroBulletViews.add(EntityView.of(bullet));
        }
        List<EntityView> enemyBulletViews = new ArrayList<>();
        for (Bullet bullet : enemyBullets) {
            enemyBulletViews.add(EntityView.of(bullet));
        }
        List<EntityView> enemyViews = new ArrayList<>();
        for (AbstractAircraft enemy : enemyAircrafts) {
            enemyViews.add(EntityView.of(enemy));
        }
        List<EntityView> propViews = new ArrayList<>();
        for (AbstractProp prop : props) {
            propViews.add(EntityView.of(prop));
        }
        EntityView bossView = activeBoss == null ? null : EntityView.of(activeBoss);
        return new WorldView(
                EntityView.of(hero),
                mobViews,
                heroBulletViews,
                enemyBulletViews,
                gameOver,
                enemyViews,
                score,
                elapsedTicks,
                events,
                bossView,
                propViews,
                HeroStatusView.of(hero));
    }

    /** 终局只允许读取；实体创建和配置不能再改变结束快照。 */
    private void requireOpenWorld() {
        if (gameOver) {
            throw new IllegalStateException("world has ended");
        }
    }

    private static boolean acceptsPointer(double x, double y) {
        return Double.isFinite(x)
                && Double.isFinite(y)
                && x >= 0
                && x <= LogicField.WIDTH
                && y >= 0
                && y <= LogicField.HEIGHT;
    }

}
