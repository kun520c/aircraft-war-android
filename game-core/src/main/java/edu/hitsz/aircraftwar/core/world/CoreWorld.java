package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.entity.MobEnemy;
import edu.hitsz.aircraftwar.core.factory.AircraftFactory;
import edu.hitsz.aircraftwar.core.factory.MobEnemyFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * 一局自己的英雄、普通敌机和两类子弹。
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
 * 未配置周期时不生成子弹。没有玩家手动射击指令、道具、Boss、难度公式、计分或经验，
 * 也不启动线程和计时器。读取状态使用 {@link #view()}。返回的是复制出来的 {@link WorldView}，
 * 不是内部实体。
 */
public final class CoreWorld {
    private final HeroAircraft hero;
    private final List<MobEnemy> mobEnemies = new ArrayList<>();
    private final List<Bullet> heroBullets = new ArrayList<>();
    private final List<Bullet> enemyBullets = new ArrayList<>();
    private boolean paused;
    private boolean gameOver;
    /** 第一次活跃步后不再允许写入开局生命。暂停步不结束初始化。 */
    private boolean started;
    /** 0 表示尚未配置，步进时不累计、不发射。正数才是英雄射击周期。 */
    private int heroShootCycle;
    /** 自上次发射以来已经累计的活跃逻辑步。暂停、结束和未配置期间不增加。 */
    private int heroShootCounter;

    /**
     * 创建本局英雄。出生中心沿用 {@code HeroAircraft.resetForGame}：
     * 横坐标是逻辑场宽度的一半，纵坐标是逻辑场高度减去英雄整图高度 83，得到 {@code (256, 685)}。
     * 83 不是半高，视觉底部因此离逻辑底边还有空隙。
     */
    public CoreWorld() {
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
        mobEnemies.add(new MobEnemy(locationX, locationY, speedX, speedY));
    }

    /**
     * 创建一架带明确初始生命的普通敌机。
     * 当前生命和最大生命都等于这个正数，不套用简单、普通、困难的血量公式。
     * 0 或负数在对象进入列表前被拒绝。
     */
    public void addMobEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        requireOpenWorld();
        mobEnemies.add(new MobEnemy(locationX, locationY, speedX, speedY, hp));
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
        mobEnemies.add((MobEnemy) enemy);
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
     * 难度钩子尚未迁移，所以本局血量由调用方传入。
     * 这里只做开局配置：不补血，不重开一局，也不清除失效标记，因此不是回血或复活。
     * 非法数值抛出 {@link IllegalArgumentException}，英雄保持调用前的生命和有效状态。
     */
    public void setHeroHitPoints(int hp) {
        requireOpenWorld();
        if (started) {
            throw new IllegalStateException("initial hit points must precede play");
        }
        hero.setHitPoints(hp);
    }

    /**
     * 把一次指针位置写入本局英雄的中心。
     *
     * <p>对应 {@code HeroController.mouseDragged} 里的坐标判断。桌面从 {@code MouseEvent}
     * 读取窗口像素；这里只接收调用方已经换成逻辑坐标的 {@code x, y}，不出现 AWT 或 Android 事件类型。
     * 旧监听器在暂停或冲刺中直接返回。冲刺尚未迁移，这里只保留暂停这一条。
     * 两个坐标都要是有限值，并且落在闭区间 {@code [0, 512] × [0, 768]}。
     * 越界或非有限值时整次忽略，不把坐标夹进场内。合法值交给已有的 {@code setLocation}，两个轴都向零截断。
     * 写入是同步的，发生在 {@link #step()} 之外，和旧鼠标事件位于两次 Timer 回调之间一致。
     */
    public void moveHero(double x, double y) {
        if (paused || gameOver || !acceptsPointer(x, y)) {
            return;
        }
        hero.setLocation(x, y);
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
     * 只切换本局是否暂停。
     *
     * <p>对应 {@code Game.setPaused} 中保存 {@code paused} 标志的部分。旧方法还会停止
     * Swing {@code Timer}、音效和火力倒计时；那些属于桌面调度，不放进核心。
     * 暂停后 {@link #step()} 不累计射击计数，不生成子弹，也不移动、碰撞或清理，
     * {@link #moveHero} 也不改坐标。恢复后下一次 {@code step()} 才继续推进。
     */
    public void setPaused(boolean paused) {
        if (gameOver) {
            return;
        }
        this.paused = paused;
    }

    public boolean isPaused() {
        return paused;
    }

    /** 英雄生命已经不大于 0 的那一步结束之后为 true。英雄对象仍留在世界里。 */
    public boolean isGameOver() {
        return gameOver;
    }

    /**
     * 按旧顺序推进已经迁移的阶段，并在结束时复制视图。
     *
     * <p>配置了正数射击周期时，先执行旧 {@code shootAction} 里英雄的那一段，
     * 再进入 {@code bulletsMoveAction}。因此本步新生成的子弹会立刻 {@code forward} 一次。
     * 随后仍是英雄弹、敌弹、英雄、普通敌机，然后敌弹命中、英雄弹命中、机身碰撞，
     * 再移除失效子弹和普通敌机，最后在英雄生命不大于 0 时标记对局结束。
     * 调用一次只让每个实体 {@code forward} 一次，不在内部循环补步。
     * 未配置周期、暂停或已经结束时不累计射击计数，也不生成子弹。
     * 暂停或结束时也不移动、不碰撞、不清理，坐标和生命都保持调用前的值。
     *
     * <p>敌弹先于英雄弹和机身。一发敌弹打死英雄后，本步不再结算后面两种碰撞，
     * 但清理和结束判断仍然执行。英雄弹按列表顺序，每发只伤害第一架仍有效且重叠的普通敌机。
     * 命中使用移动之后的中心，并调用已经验收的 {@code FlyingObject.crash}。
     * 当前没有冲刺和无敌，机身碰撞只走旧代码里英雄没有无敌时的那一支：敌机失效，
     * 英雄受到 {@code Integer.MAX_VALUE} 伤害。这里不增加恒为 false 的无敌判断。
     * 敌机射击、随机生成、道具、Boss、计分和经验仍不在这一步里，也没有这些阶段的空方法。
     * 英雄速度为 0，因此不会改掉 {@link #moveHero} 写下的中心。
     * 英雄对象不会因为出界或死亡被移出世界。
     */
    public WorldView step() {
        if (!paused && !gameOver) {
            started = true;
            shootHero();
            for (Bullet bullet : heroBullets) {
                bullet.forward();
            }
            for (Bullet bullet : enemyBullets) {
                bullet.forward();
            }
            hero.forward();
            for (MobEnemy enemy : mobEnemies) {
                enemy.forward();
            }
            if (!resolveEnemyBulletHits()) {
                resolveHeroBulletHits();
                resolveAircraftCollisions();
            }
            enemyBullets.removeIf(FlyingObject::notValid);
            heroBullets.removeIf(FlyingObject::notValid);
            mobEnemies.removeIf(FlyingObject::notValid);
            if (hero.getHp() <= 0) {
                gameOver = true;
            }
        }
        return view();
    }

    /**
     * 对应 {@code Game.shootAction} 中英雄计数的那一段。敌机射击留到其他机型迁移之后。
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
     * 对应 {@code Game.resolveEnemyBulletHits}。
     * 已失效的敌弹跳过。命中后按威力扣血并让该弹失效；英雄死亡则不再看后续敌弹。
     */
    private boolean resolveEnemyBulletHits() {
        for (Bullet bullet : enemyBullets) {
            if (bullet.notValid() || !hero.crash(bullet)) {
                continue;
            }
            hero.decreaseHp(bullet.getPower());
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
    private void resolveHeroBulletHits() {
        for (Bullet bullet : heroBullets) {
            if (bullet.notValid()) {
                continue;
            }
            for (MobEnemy enemy : mobEnemies) {
                if (enemy.notValid() || !enemy.crash(bullet)) {
                    continue;
                }
                enemy.decreaseHp(bullet.getPower());
                bullet.vanish();
                break;
            }
        }
    }

    /**
     * 对应 {@code Game.resolveAircraftCollisions} 在没有 Boss、冲刺和无敌时的结果。
     * 第一架重叠的有效普通敌机失效，英雄受到致命伤害，本步机身判断到此结束。
     */
    private boolean resolveAircraftCollisions() {
        for (MobEnemy enemy : mobEnemies) {
            if (enemy.notValid() || !hero.crash(enemy)) {
                continue;
            }
            enemy.vanish();
            hero.decreaseHp(Integer.MAX_VALUE);
            return true;
        }
        return false;
    }

    /**
     * 复制当前英雄、普通敌机和两类子弹。
     * 失效对象若还留在列表里会带着无效标记出现；{@link #step()} 会先把已经失效的敌机和子弹移除。
     */
    public WorldView view() {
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
        return new WorldView(EntityView.of(hero), mobViews, heroBulletViews, enemyBulletViews, gameOver);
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
