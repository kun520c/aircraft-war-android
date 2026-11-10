package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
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
 * 输入、暂停、位移、清理和只读视图由后续步骤补上。本类不包含射击、碰撞、道具、Boss 或结算。
 */
public final class CoreWorld {
    private final HeroAircraft hero;
    private final List<MobEnemy> mobEnemies = new ArrayList<>();
    private final List<Bullet> heroBullets = new ArrayList<>();
    private final List<Bullet> enemyBullets = new ArrayList<>();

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

    HeroAircraft heroForTest() {
        return hero;
    }

    List<MobEnemy> mobEnemiesForTest() {
        return mobEnemies;
    }

    List<Bullet> heroBulletsForTest() {
        return heroBullets;
    }

    List<Bullet> enemyBulletsForTest() {
        return enemyBullets;
    }
}
