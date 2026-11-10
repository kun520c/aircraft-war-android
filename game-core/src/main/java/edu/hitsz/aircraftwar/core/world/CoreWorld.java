package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.entity.MobEnemy;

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
 * <p>敌机和子弹只在本对象内部创建。调用方传入的是坐标和速度，不是已经存在的可变实体，
 * 因此不能把同一个对象放进两个世界。这些入口只接受已经确定的实体，不负责随机刷怪。
 *
 * <p>{@link #step()} 只推进现在能够迁移的移动和清理，不是完整的 {@code Game.step()}。
 * 没有输入队列、射击、碰撞、道具、Boss、难度参数或结算，也不启动线程和计时器。
 * 读取状态使用 {@link #view()}。返回的是复制出来的 {@link WorldView}，不是内部实体。
 */
public final class CoreWorld {
    private final HeroAircraft hero;
    private final List<MobEnemy> mobEnemies = new ArrayList<>();
    private final List<Bullet> heroBullets = new ArrayList<>();
    private final List<Bullet> enemyBullets = new ArrayList<>();
    private boolean paused;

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
     */
    public void addMobEnemy(int locationX, int locationY, int speedX, int speedY) {
        mobEnemies.add(new MobEnemy(locationX, locationY, speedX, speedY));
    }

    /** 在本世界内创建一发英雄弹。尺寸来自 {@link EntityKind#HERO_BULLET}。 */
    public void addHeroBullet(int locationX, int locationY, int speedX, int speedY) {
        heroBullets.add(new Bullet(EntityKind.HERO_BULLET, locationX, locationY, speedX, speedY));
    }

    /** 在本世界内创建一发敌弹。尺寸来自 {@link EntityKind#ENEMY_BULLET}。 */
    public void addEnemyBullet(int locationX, int locationY, int speedX, int speedY) {
        enemyBullets.add(new Bullet(EntityKind.ENEMY_BULLET, locationX, locationY, speedX, speedY));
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
        if (paused || !acceptsPointer(x, y)) {
            return;
        }
        hero.setLocation(x, y);
    }

    /**
     * 只切换本局是否暂停。
     *
     * <p>对应 {@code Game.setPaused} 中保存 {@code paused} 标志的部分。旧方法还会停止
     * Swing {@code Timer}、音效和火力倒计时；那些属于桌面调度，不放进核心。
     * 暂停后 {@link #step()} 不移动也不清理，{@link #moveHero} 也不改坐标。
     * 恢复后下一次 {@code step()} 才继续推进。
     */
    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    public boolean isPaused() {
        return paused;
    }

    /**
     * 让已有实体按旧顺序走一步，并清掉这一步里失效的普通敌机和子弹。
     *
     * <p>对应 {@code Game.bulletsMoveAction}、{@code Game.aircraftsMoveAction} 和
     * {@code Game.postProcessAction} 中现在已经有实体可以承接的部分，顺序是：
     * 英雄弹、敌弹、英雄、普通敌机，然后移除失效对象。
     * 调用一次只调用每个实体自己的 {@code forward} 一次，不在内部循环补步。
     * 暂停时跳过移动和清理，坐标、有效状态和列表成员都保持调用前的值。
     *
     * <p>这不是完整 {@code Game.step()}。旧 {@code step} 还要增加计数、生成、射击、碰撞、
     * 道具和结算；那些阶段这里没有空方法占位。
     * 旧 {@code HeroAircraft.forward} 只处理冲刺、无敌和冷却，不走基类位移。
     * 新英雄尚未覆盖 {@code forward}，当前速度为 0，因此这一次调用不改变 {@link #moveHero}
     * 写下的中心，也不实现冲刺。英雄对象本身不会因为出界被移除。
     * 移动和清理完成后再复制视图；暂停时不移动，返回的视图与调用前一致。
     */
    public WorldView step() {
        if (!paused) {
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
            enemyBullets.removeIf(FlyingObject::notValid);
            heroBullets.removeIf(FlyingObject::notValid);
            mobEnemies.removeIf(FlyingObject::notValid);
        }
        return view();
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
        return new WorldView(EntityView.of(hero), mobViews, heroBulletViews, enemyBulletViews);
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
