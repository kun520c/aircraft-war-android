package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.difficulty.SharedBattleRules;
import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.factory.BossEnemyFactory;
import edu.hitsz.aircraftwar.core.factory.EliteEnemyFactory;
import edu.hitsz.aircraftwar.core.factory.MobEnemyFactory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;

/**
 * 每局只有一个战场。RoomService 收到操作就修改方向或开始冲刺，定时调用 step 推进双方。
 * 这里只处理玩家操作和战斗规则，所有实体和随机数都属于这一局。
 */
public final class SharedWorld {
    public static final int STEP_MILLIS = LogicField.STEP_MILLIS;
    public static final double BASE_SPEED_PER_SECOND = 240.0;
    public static final int BOSS_DEADLINE_TICKS = 500; // 20 秒兜底，不会因未得分而永不出场。
    public static final int EASY_DURATION_TICKS = 1500; // 60 个逻辑秒。
    public static final int DASH_DURATION = 6;
    public static final int DASH_INVINCIBLE_TICKS = 6;
    public static final int DASH_COOLDOWN = 125; // 125 步 × 40 ms = 5 秒。
    /** 与单机 HeroAircraft 一致：无敌计数减到这个值时弹回冲刺前的位置。 */
    public static final int DASH_RESTORE_AT_INVINCIBLE = 4;
    public static final int MAX_BULLETS = 512;
    private static final int DASH_PROTECTION_ONLY_TICKS = 4; // 无敌计数为 4～1 时，碰到小怪只免伤，不再撞毁它。
    private static final double DISTANCE_PER_STEP = BASE_SPEED_PER_SECOND * STEP_MILLIS / 1_000.0;
    private static final double DASH_DISTANCE_PER_STEP = 25;
    private static final JoystickDirection CENTER = JoystickDirection.fromAxes(0, 0);
    private static final JoystickDirection UP = JoystickDirection.fromAxes(0, -1);

    private final String matchId;
    private final List<PlayerAircraft> players = new ArrayList<>(2);
    private final SharedBattleRules rules;
    private final EnemySpawnProfile spawnProfile;
    private final Random random;
    // 按生成次序处理碰撞。编号在本局内固定，手机可据此识别相邻两帧中的同一架敌机。
    private final Map<Long, AbstractAircraft> enemies = new LinkedHashMap<>();
    private final List<Shot> bullets = new ArrayList<>();
    private AbstractAircraft boss;
    private long bossId;
    private long nextEntityId = 3; // 1、2 已分给两名玩家的飞机。
    private long tick;
    private int spawnCounter;
    private int heroShootCounter;
    private int enemyShootCounter;
    private SharedWorldView.EndReason endReason;

    private SharedWorld(String matchId, List<UUID> ids, int initialHp, SharedBattleRules rules, long seed) {
        if (matchId == null || matchId.trim().isEmpty() || initialHp <= 0) {
            throw new IllegalArgumentException("match and positive hp required");
        }
        if (ids == null || ids.size() != 2) throw new IllegalArgumentException("two players required");
        UUID first = ids.get(0);
        UUID second = ids.get(1);
        if (first == null || second == null || first.equals(second)) {
            throw new IllegalArgumentException("exactly two distinct player ids required");
        }
        this.matchId = matchId;
        this.rules = rules;
        this.spawnProfile = rules.enemies();
        this.random = new Random(seed);
        players.add(new PlayerAircraft(first, 1, LogicField.WIDTH / 3, initialHp));
        players.add(new PlayerAircraft(second, 2, LogicField.WIDTH * 2 / 3, initialHp));
    }

    /** 包内测试固定种子并指定初始生命，其他规则沿用普通档。 */
    static SharedWorld create(String matchId, List<UUID> playerIds, int initialHp) {
        return new SharedWorld(matchId, playerIds, initialHp, new SharedBattleRules(Difficulty.MEDIUM), 0L);
    }

    public static SharedWorld create(String matchId, List<UUID> playerIds, Difficulty difficulty, long seed) {
        SharedBattleRules rules = new SharedBattleRules(difficulty);
        return new SharedWorld(matchId, playerIds, rules.heroHp(), rules, seed);
    }

    public String getMatchId() {
        return matchId;
    }

    public long getTick() {
        return tick;
    }

    public int getScore(UUID playerId) {
        return requirePlayer(playerId).score;
    }

    /** MOVE 只记录方向，松手时传 (0, 0)。实际位移由 step 统一计算。 */
    public void setDirection(UUID playerId, JoystickDirection direction) {
        PlayerAircraft player = requirePlayer(playerId);
        if (endReason == null && player.isAlive()) {
            player.moveDirection = Objects.requireNonNull(direction, "direction");
        }
    }

    /** DASH 记住按下瞬间的方向。随后的 MOVE 只改变冲刺结束后的普通移动。 */
    public void dash(UUID playerId) {
        PlayerAircraft player = requirePlayer(playerId);
        if (endReason != null || !player.isAlive() || player.isInvincible() || player.cooldownTicks > 0) return;
        player.dashDirection = player.moveDirection.isCentered() ? UP : player.moveDirection;
        // 记下冲刺前的中心：和单机一样，无敌倒计时剩 4 时弹回这里（冲刺是一次性位移，不会把人留在终点）。
        player.preDashX = player.x;
        player.preDashY = player.y;
        player.dashTicks = DASH_DURATION;
    }

    /** 每次推进 40 ms。返回 null 表示继续，否则房间按返回的原因结算。 */
    public SharedWorldView.EndReason step() {
        if (endReason != null) return endReason;
        tick++;

        // 先移动玩家，再生成和移动敌机。
        for (PlayerAircraft player : players) {
            if (player.isAlive()) player.advance();
        }
        spawnEnemiesAndBoss();
        for (AbstractAircraft enemy : enemies.values()) enemy.forward();
        if (boss != null) boss.forward();

        // 新发射的子弹本步就移动，Bullet.forward 同时判断是否出界。
        shoot();
        for (Shot shot : bullets) shot.bullet.forward();

        // 按玩家子弹、敌机子弹、机身的顺序处理碰撞，最后统一清理。
        resolvePlayerBullets();
        resolveEnemyBullets();
        resolveAircraftCollisions();
        enemies.values().removeIf(AbstractAircraft::notValid);
        bullets.removeIf(shot -> shot.bullet.notValid());

        // 一人阵亡时队友继续。同一步击败 Boss 并全灭，仍按协作胜利结算。
        if (boss != null && boss.getHp() == 0) {
            endReason = SharedWorldView.EndReason.BOSS_DEFEATED;
        } else if (!players.get(0).isAlive() && !players.get(1).isAlive()) {
            endReason = SharedWorldView.EndReason.ALL_PLAYERS_DOWN;
        } else if (!rules.hasBoss() && tick >= EASY_DURATION_TICKS) {
            endReason = SharedWorldView.EndReason.TIME_LIMIT;
        }
        return endReason;
    }

    /** 包内测试可单独移动一席，沿用正式战斗的位移与边界计算。 */
    void movePlayer(UUID playerId, JoystickDirection direction) {
        PlayerAircraft player = requirePlayer(playerId);
        Objects.requireNonNull(direction, "direction");
        if (endReason == null && player.isAlive()) player.move(direction, DISTANCE_PER_STEP);
    }

    private void spawnEnemiesAndBoss() {
        if (rules.hasBoss() && boss == null) {
            long teamScore = (long) players.get(0).score + players.get(1).score;
            if (tick >= BOSS_DEADLINE_TICKS || teamScore >= rules.bossScore()) {
                addEnemy(new BossEnemyFactory(rules.bossHp(), random).createAircraft(LogicField.WIDTH / 2, 100));
            }
        }
        // 联机只生成普通、精英两种小怪，数量上限不包含 Boss。
        spawnCounter++;
        if (spawnCounter < rules.spawnCycle(tick) || enemies.size() >= spawnProfile.getMaxAlive()) return;
        spawnCounter = 0;
        boolean elite = random.nextDouble() < spawnProfile.getEliteThreshold();
        EntityKind kind = elite ? EntityKind.ELITE_ENEMY : EntityKind.MOB_ENEMY;
        int x = kind.width() / 2 + random.nextInt(LogicField.WIDTH - kind.width() + 1);
        int y = random.nextInt(39); // 小怪从战场顶部约 5% 的区域出现，纵坐标为 0～38。
        AbstractAircraft enemy = elite
                ? new EliteEnemyFactory(spawnProfile.getEliteHp()).createAircraft(x, y)
                : new MobEnemyFactory(spawnProfile.getMobHp()).createAircraft(x, y);
        enemy.scaleHp(rules.enemyHpMultiplier(tick));
        enemy.scaleSpeed(rules.enemySpeedMultiplier(tick));
        addEnemy(enemy);
    }

    void addEnemy(AbstractAircraft enemy) {
        if (enemy.getKind() == EntityKind.BOSS_ENEMY) {
            boss = enemy;
            bossId = nextEntityId++;
        } else {
            enemies.put(nextEntityId++, enemy);
        }
    }

    /** 两人同时开局，使用同一射击周期。阵亡者停止发射，在途子弹仍归原玩家。 */
    private void shoot() {
        heroShootCounter++;
        if (heroShootCounter >= rules.heroShootCycle(tick)) {
            heroShootCounter = 0;
            for (PlayerAircraft player : players) {
                if (player.isAlive()) addBullets(player.hero.shoot(), player.id);
            }
        }

        enemyShootCounter++;
        if (enemyShootCounter >= rules.enemyShootCycle(tick)) {
            enemyShootCounter = 0;
            for (AbstractAircraft enemy : enemies.values()) {
                if (!enemy.notValid()) addBullets(enemy.shoot(), null);
            }
            if (boss != null) addBullets(boss.shoot(), null);
        }
    }

    void addBullets(List<Bullet> shots, UUID owner) {
        for (Bullet bullet : shots) {
            if (bullets.size() >= MAX_BULLETS) break;
            bullets.add(new Shot(nextEntityId++, bullet, owner));
        }
    }

    private void resolvePlayerBullets() {
        for (Shot shot : bullets) {
            if (shot.owner == null || shot.bullet.notValid()) continue;
            for (AbstractAircraft enemy : enemies.values()) {
                if (hit(shot, enemy)) break;
            }
            if (!shot.bullet.notValid() && boss != null) hit(shot, boss);
        }
    }

    /** 命中后消耗子弹。只有最后一击能得分，下一发会跳过已经被击毁的敌机。 */
    private boolean hit(Shot shot, AbstractAircraft enemy) {
        if (enemy.notValid() || !enemy.crash(shot.bullet)) return false;
        damageEnemy(enemy, shot.bullet.getPower(), shot.owner);
        shot.bullet.vanish();
        return true;
    }

    /** 玩家弹和冲刺撞击都从这里扣血并给击毁者计分。 */
    private void damageEnemy(AbstractAircraft enemy, int damage, UUID attacker) {
        enemy.decreaseHp(damage);
        if (enemy.notValid()) {
            PlayerAircraft killer = requirePlayer(attacker);
            killer.score += enemy == boss ? 100 : 10;
        }
    }

    private void resolveEnemyBullets() {
        for (Shot shot : bullets) {
            if (shot.owner != null || shot.bullet.notValid()) continue;
            for (PlayerAircraft player : players) {
                if (!player.isAlive() || !player.hero.crash(shot.bullet)) continue;
                if (!player.isInvincible()) player.hero.decreaseHp(shot.bullet.getPower());
                shot.bullet.vanish();
                break; // 一发敌弹只能命中一个玩家，重叠时成员顺序优先。
            }
        }
    }

    private void resolveAircraftCollisions() {
        for (PlayerAircraft player : players) {
            if (!player.isAlive()) continue;
            // 先移动再碰撞。冲刺最后一步和紧接的下一步，无敌计数为 6、5，仍能撞毁小怪。
            boolean canRam = player.dashTicks > 0 || player.invincibleTicks > DASH_PROTECTION_ONLY_TICKS;
            for (AbstractAircraft enemy : enemies.values()) {
                if (enemy.notValid() || !player.hero.crash(enemy)) continue;
                if (canRam) {
                    damageEnemy(enemy, enemy.getHp(), player.id);
                } else if (!player.isInvincible()) {
                    enemy.vanish(); // 普通撞毁不算击杀奖励。
                    player.hero.decreaseHp(player.hero.getHp());
                    break;
                }
            }
            // 撞到 Boss 只会让当前玩家阵亡，队友仍能继续攻击。
            if (player.isAlive() && boss != null && !boss.notValid() && player.hero.crash(boss)) {
                player.hero.decreaseHp(player.hero.getHp());
            }
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double projectCenter(double center, double halfSize, int fieldSize) {
        return clamp(Math.round(center), Math.ceil(halfSize), Math.floor(fieldSize - halfSize));
    }

    PlayerAircraftView playerView(UUID playerId) { return requirePlayer(playerId).view(); }

    /** 全部数据为不可变值拷贝。死亡 Boss 保留终局 HP=0 的视图，不会再次射击或结算。 */
    public SharedWorldView snapshot() {
        List<PlayerAircraftView> views = new ArrayList<>(2);
        for (PlayerAircraft player : players) views.add(player.view());
        List<SharedEntityView> enemyViews = new ArrayList<>();
        for (Map.Entry<Long, AbstractAircraft> enemy : enemies.entrySet()) {
            enemyViews.add(new SharedEntityView(enemy.getKey(), null, enemy.getValue()));
        }
        List<SharedEntityView> bulletViews = new ArrayList<>();
        for (Shot shot : bullets) {
            bulletViews.add(new SharedEntityView(shot.id, shot.owner, shot.bullet));
        }
        SharedEntityView bossView = boss == null ? null : new SharedEntityView(bossId, null, boss);
        return new SharedWorldView(matchId, views, enemyViews, bulletViews, bossView, rules.difficulty(), tick, endReason);
    }

    /** 领域测试可单独布置一名玩家的生命；终局后的世界保持冻结。 */
    void applyDamage(UUID playerId, int damage) {
        PlayerAircraft player = requirePlayer(playerId);
        if (damage < 0) throw new IllegalArgumentException("negative damage");
        if (endReason == null && player.isAlive() && !player.isInvincible()) player.hero.decreaseHp(damage);
    }

    private PlayerAircraft requirePlayer(UUID playerId) {
        for (PlayerAircraft player : players) {
            if (player.id.equals(playerId)) return player;
        }
        throw new IllegalArgumentException("unknown player in this world");
    }

    /** 保留每一发的局内编号和归属。敌弹的 owner 为空。 */
    private static final class Shot {
        final long id;
        final Bullet bullet;
        final UUID owner;

        Shot(long id, Bullet bullet, UUID owner) {
            this.id = id;
            this.bullet = bullet;
            this.owner = owner;
        }
    }

    /** 一席的飞机和计时。沿摇杆方向冲刺，无敌倒计时剩 4 步时回到冲刺前的位置（与单机一致）。 */
    private static final class PlayerAircraft {
        final UUID id;
        final long entityId;
        final HeroAircraft hero;
        double x;
        double y;
        int score;
        int dashTicks;
        int invincibleTicks;
        int cooldownTicks;
        double preDashX;
        double preDashY;
        JoystickDirection moveDirection = CENTER;
        JoystickDirection dashDirection = UP;

        PlayerAircraft(UUID id, long entityId, int startX, int hp) {
            this.id = id;
            this.entityId = entityId;
            int startY = LogicField.HEIGHT - EntityKind.HERO_AIRCRAFT.height();
            this.hero = new HeroAircraft(startX, startY, hp);
            this.x = hero.getLocationX();
            this.y = hero.getLocationY();
        }

        boolean isAlive() { return !hero.notValid(); }
        boolean isInvincible() { return dashTicks > 0 || invincibleTicks > 0; }

        /** 冲刺代替普通移动。冲刺结束后进入无敌期，无敌期结束才开始冷却。
         *  无敌倒计时减到 {@link #DASH_RESTORE_AT_INVINCIBLE} 时回到冲刺前的位置（同单机 HeroAircraft）。 */
        void advance() {
            if (dashTicks > 0) {
                move(dashDirection, DASH_DISTANCE_PER_STEP);
                dashTicks--;
                if (dashTicks == 0) invincibleTicks = DASH_INVINCIBLE_TICKS;
                return;
            }
            move(moveDirection, DISTANCE_PER_STEP);
            if (invincibleTicks > 0) {
                invincibleTicks--;
                if (invincibleTicks == DASH_RESTORE_AT_INVINCIBLE) {
                    restoreDashOrigin();
                }
                if (invincibleTicks == 0) cooldownTicks = DASH_COOLDOWN;
            } else if (cooldownTicks > 0) {
                cooldownTicks--;
            }
        }

        /** 回到按下 DASH 那一刻的位置（小数坐标也要还原），碰撞中心与 move() 用同一套投影取整。 */
        void restoreDashOrigin() {
            x = preDashX;
            y = preDashY;
            double halfWidth = hero.getWidth() / 2.0;
            double halfHeight = hero.getHeight() / 2.0;
            hero.setLocation(projectCenter(x, halfWidth, LogicField.WIDTH),
                    projectCenter(y, halfHeight, LogicField.HEIGHT));
        }

        void move(JoystickDirection direction, double distance) {
            if (direction.isCentered()) return;
            double halfWidth = hero.getWidth() / 2.0;
            double halfHeight = hero.getHeight() / 2.0;
            x = clamp(x + direction.getX() * distance, halfWidth, LogicField.WIDTH - halfWidth);
            y = clamp(y + direction.getY() * distance, halfHeight, LogicField.HEIGHT - halfHeight);
            // 碰撞用整数中心，下一步移动要保留小数，避免每帧取整造成漂移。
            hero.setLocation(projectCenter(x, halfWidth, LogicField.WIDTH),
                    projectCenter(y, halfHeight, LogicField.HEIGHT));
        }

        PlayerAircraftView view() {
            return new PlayerAircraftView(id, entityId, EntityView.of(hero), x, y,
                    score, dashTicks, invincibleTicks, cooldownTicks);
        }
    }
}
