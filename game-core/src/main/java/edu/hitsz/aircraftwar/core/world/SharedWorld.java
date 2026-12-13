package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.difficulty.SharedBattleRules;
import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.Bullet;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;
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
import java.util.Set;
import java.util.UUID;

/**
 * 每局只有一个战场。GameRoom 持房间锁调用 step 和 snapshot，双方看到同一批敌机、子弹和 Boss。
 * 这里只处理玩家操作和战斗规则，所有实体和随机数都属于这一局。
 */
public final class SharedWorld {
    public static final int STEP_MILLIS = LogicField.STEP_MILLIS;
    public static final double BASE_SPEED_PER_SECOND = 240.0;
    public static final int BOSS_DEADLINE_TICKS = 500; // 20 秒兜底，不会因未得分而永不出场。
    public static final int EASY_DURATION_TICKS = 1500; // 60 个逻辑秒。
    public static final int DASH_DURATION = 6;
    public static final int DASH_INVINCIBLE_TICKS = 6;
    public static final int DASH_COOLDOWN = 125;
    public static final int MAX_BULLETS = 512;
    public static final int BULLET_LIFETIME = 500;
    private static final double DISTANCE_PER_STEP = BASE_SPEED_PER_SECOND * STEP_MILLIS / 1_000.0;
    private static final double DASH_DISTANCE = 25;
    private static final JoystickDirection CENTER = JoystickDirection.fromAxes(0, 0);
    private static final JoystickDirection UP = JoystickDirection.fromAxes(0, -1);

    private final String matchId;
    private final Map<UUID, PlayerAircraft> players;
    private final SharedBattleRules rules;
    private final EnemySpawnProfile spawnProfile;
    private final Random random;
    private final List<TrackedEntity<AbstractAircraft>> enemies = new ArrayList<>();
    private final List<TrackedEntity<Bullet>> bullets = new ArrayList<>();
    private TrackedEntity<AbstractAircraft> boss;
    private long nextEntityId = 3;
    private long tick;
    private int spawnCounter;
    private int enemyShootCounter;
    private SharedWorldView.EndReason endReason;

    private SharedWorld(String matchId, List<UUID> ids, int initialHp, SharedBattleRules rules, long seed) {
        if (matchId == null || matchId.codePoints().allMatch(Character::isWhitespace) || initialHp <= 0) {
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
        this.players = new LinkedHashMap<>();
        int y = LogicField.HEIGHT - EntityKind.HERO_AIRCRAFT.height();
        players.put(first, new PlayerAircraft(1, new HeroAircraft(LogicField.WIDTH / 3, y, initialHp)));
        players.put(second, new PlayerAircraft(2, new HeroAircraft(LogicField.WIDTH * 2 / 3, y, initialHp)));
    }

    /** 包内测试固定种子并指定初始生命，其他规则沿用普通档。 */
    static SharedWorld create(String matchId, List<UUID> playerIds, int initialHp) {
        return new SharedWorld(matchId, playerIds, initialHp, new SharedBattleRules(Difficulty.MEDIUM), 0L);
    }

    public static SharedWorld create(String matchId, List<UUID> playerIds, Difficulty difficulty, long seed) {
        SharedBattleRules rules = new SharedBattleRules(difficulty);
        return new SharedWorld(matchId, playerIds, rules.heroHp(), rules, seed);
    }

    /** 该玩家上一游戏步采纳的普通方向，供本步第一条操作就是 DASH 时使用。 */
    public JoystickDirection moveDirection(UUID playerId) {
        return requirePlayer(playerId).moveDirection;
    }

    void step(Map<UUID, JoystickDirection> moves, Map<UUID, JoystickDirection> dashes) {
        step(moves, dashes, players.keySet());
    }

    /**
     * 每次只推进 40 ms。moves 缺项时沿用上一方向，回中才停车。dashes 是冲刺按下时的方向。
     * 离线停止接收新操作和自动射击，已有移动、冲刺、冷却和在途子弹继续推进。
     */
    public void step(Map<UUID, JoystickDirection> moves, Map<UUID, JoystickDirection> dashes,
            Set<UUID> connectedPlayers) {
        Objects.requireNonNull(moves, "moves");
        Objects.requireNonNull(dashes, "dashes");
        Objects.requireNonNull(connectedPlayers, "connected players");
        if (endReason != null) return;
        tick++;
        for (Map.Entry<UUID, PlayerAircraft> entry : players.entrySet()) {
            UUID id = entry.getKey();
            PlayerAircraft player = entry.getValue();
            if (player.hero.notValid()) continue;
            if (connectedPlayers.contains(id)) {
                player.moveDirection = moves.getOrDefault(id, player.moveDirection);
                if (dashes.containsKey(id)) player.startDash(dashes.get(id));
            }
            player.advance();
        }
        spawnEnemiesAndBoss();
        for (TrackedEntity<AbstractAircraft> enemy : enemies) enemy.entity.forward();
        if (boss != null) boss.entity.forward();
        shoot(connectedPlayers);
        for (TrackedEntity<Bullet> bullet : bullets) {
            bullet.entity.forward();
            if (tick - bullet.bornAt >= BULLET_LIFETIME) bullet.entity.vanish();
        }
        // 玩家弹按发射顺序结算最后一击，然后处理敌弹和机身碰撞。
        resolvePlayerBullets();
        resolveEnemyBullets();
        resolveAircraftCollisions();
        enemies.removeIf(enemy -> enemy.entity.notValid());
        bullets.removeIf(bullet -> bullet.entity.notValid());
        // 一人阵亡时队友继续。同一步击败 Boss 并全灭，仍按协作胜利结算。
        if (boss != null && boss.entity.getHp() == 0) {
            endReason = SharedWorldView.EndReason.BOSS_DEFEATED;
        } else if (players.values().stream().allMatch(player -> player.hero.notValid())) {
            endReason = SharedWorldView.EndReason.ALL_PLAYERS_DOWN;
        } else if (!rules.hasBoss() && tick >= EASY_DURATION_TICKS) {
            endReason = SharedWorldView.EndReason.TIME_LIMIT;
        }
    }

    /** 包内测试可单独移动一席，沿用正式战斗的位移与边界计算。 */
    void movePlayer(UUID playerId, JoystickDirection direction) {
        PlayerAircraft player = requirePlayer(playerId);
        Objects.requireNonNull(direction, "direction");
        if (endReason == null && !player.hero.notValid()) player.move(direction, DISTANCE_PER_STEP);
    }

    private void spawnEnemiesAndBoss() {
        if (rules.hasBoss() && boss == null) {
            long teamScore = players.values().stream().mapToLong(player -> player.score).sum();
            if (tick >= BOSS_DEADLINE_TICKS || teamScore >= rules.bossScore()) {
                boss = track(new BossEnemyFactory(rules.bossHp(), random).createAircraft(LogicField.WIDTH / 2, 100), null);
            }
        }
        // 联机只生成普通、精英两种小怪，数量上限不包含 Boss。
        if (++spawnCounter < rules.spawnCycle(tick) || enemies.size() >= spawnProfile.getMaxAlive()) return;
        spawnCounter = 0;
        boolean elite = random.nextDouble() < spawnProfile.getEliteThreshold();
        EntityKind kind = elite ? EntityKind.ELITE_ENEMY : EntityKind.MOB_ENEMY;
        int x = kind.width() / 2 + random.nextInt(LogicField.WIDTH - kind.width() + 1);
        int y = random.nextInt(39);
        AbstractAircraft enemy = elite
                ? new EliteEnemyFactory(spawnProfile.getEliteHp()).createAircraft(x, y)
                : new MobEnemyFactory(spawnProfile.getMobHp()).createAircraft(x, y);
        enemy.scaleHp(rules.enemyHpMultiplier(tick));
        enemy.scaleSpeed(rules.enemySpeedMultiplier(tick));
        enemies.add(track(enemy, null));
    }

    private void shoot(Set<UUID> connectedPlayers) {
        // 射击周期相同，累计步数各自独立。一方掉线，不影响另一方开火。
        int heroCycle = rules.heroShootCycle(tick);
        for (Map.Entry<UUID, PlayerAircraft> entry : players.entrySet()) {
            PlayerAircraft player = entry.getValue();
            if (!connectedPlayers.contains(entry.getKey()) || player.hero.notValid()) continue;
            if (++player.shootCounter >= heroCycle) {
                player.shootCounter = 0;
                addBullets(player.hero.shoot(), entry.getKey());
            }
        }
        if (++enemyShootCounter >= rules.enemyShootCycle(tick)) {
            enemyShootCounter = 0;
            for (TrackedEntity<AbstractAircraft> enemy : enemies) {
                if (!enemy.entity.notValid()) addBullets(enemy.entity.shoot(), null);
            }
            if (boss != null && !boss.entity.notValid()) addBullets(boss.entity.shoot(), null);
        }
    }

    private void addBullets(List<Bullet> shots, UUID owner) {
        for (Bullet shot : shots) {
            if (bullets.size() >= MAX_BULLETS) break;
            bullets.add(track(shot, owner));
        }
    }

    private void resolvePlayerBullets() {
        for (TrackedEntity<Bullet> shot : bullets) {
            if (shot.owner == null || shot.entity.notValid()) continue;
            for (TrackedEntity<AbstractAircraft> enemy : enemies) {
                if (hit(shot, enemy)) break;
            }
            if (!shot.entity.notValid() && boss != null) hit(shot, boss);
        }
    }

    private boolean hit(TrackedEntity<Bullet> shot, TrackedEntity<AbstractAircraft> target) {
        AbstractAircraft enemy = target.entity;
        if (enemy.notValid() || !enemy.crash(shot.entity)) return false;
        // decreaseHp 已保证血量最低为零。击杀记给子弹发射者，即使该玩家此时已掉线。
        enemy.decreaseHp(shot.entity.getPower());
        shot.entity.vanish();
        if (enemy.notValid()) awardKill(requirePlayer(shot.owner), target);
        return true;
    }

    private void awardKill(PlayerAircraft player, TrackedEntity<AbstractAircraft> target) {
        player.score = (int) Math.min(Integer.MAX_VALUE, (long) player.score + (target == boss ? 100 : 10));
    }

    private void resolveEnemyBullets() {
        for (TrackedEntity<Bullet> shot : bullets) {
            if (shot.owner != null || shot.entity.notValid()) continue;
            for (PlayerAircraft player : players.values()) {
                if (player.hero.notValid() || !player.hero.crash(shot.entity)) continue;
                if (!player.invincible()) player.hero.decreaseHp(shot.entity.getPower());
                shot.entity.vanish();
                break; // 一发敌弹只能命中一个玩家，重叠时成员顺序优先。
            }
        }
    }

    private void resolveAircraftCollisions() {
        for (PlayerAircraft player : players.values()) {
            if (player.hero.notValid()) continue;
            for (TrackedEntity<AbstractAircraft> enemy : enemies) {
                if (enemy.entity.notValid() || !player.hero.crash(enemy.entity)) continue;
                // 先移动再碰撞。最后一次冲刺位移时无敌计数已是 6，下一步是 5，降至 4 后只免伤。
                if (player.dashTicks > 0 || player.invincibleTicks > 4) {
                    enemy.entity.decreaseHp(enemy.entity.getHp());
                    awardKill(player, enemy);
                } else if (!player.invincible()) {
                    enemy.entity.vanish(); // 普通撞毁不算击杀奖励。
                    player.hero.decreaseHp(player.hero.getHp());
                    break;
                }
            }
            // 旧规则：Boss 机身碰撞致命；多人不能撞掉整个 Boss、剥夺队友继续作战机会。
            if (!player.hero.notValid() && boss != null && !boss.entity.notValid()
                    && player.hero.crash(boss.entity)) player.hero.decreaseHp(player.hero.getHp());
        }
    }

    private <T extends FlyingObject> TrackedEntity<T> track(T entity, UUID owner) {
        return new TrackedEntity<>(nextEntityId++, entity, owner, tick);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double projectCenter(double center, double halfSize, int fieldSize) {
        return clamp(Math.round(center), Math.ceil(halfSize), Math.floor(fieldSize - halfSize));
    }

    PlayerAircraftView playerView(UUID playerId) { return requirePlayer(playerId).view(playerId); }

    /** 全部数据为不可变值拷贝。死亡 Boss 保留终局 HP=0 的视图，不会再次射击或结算。 */
    public SharedWorldView snapshot() {
        List<PlayerAircraftView> views = new ArrayList<>();
        for (Map.Entry<UUID, PlayerAircraft> entry : players.entrySet()) views.add(entry.getValue().view(entry.getKey()));
        List<SharedEntityView> enemyViews = new ArrayList<>();
        for (TrackedEntity<AbstractAircraft> enemy : enemies) enemyViews.add(enemy.view());
        List<SharedEntityView> bulletViews = new ArrayList<>();
        for (TrackedEntity<Bullet> bullet : bullets) bulletViews.add(bullet.view());
        return new SharedWorldView(matchId, views, enemyViews, bulletViews, boss == null ? null : boss.view(),
                rules.difficulty(), tick, endReason);
    }

    /** 领域测试可单独布置一名玩家的生命；终局后的世界保持冻结。 */
    void applyDamage(UUID playerId, int damage) {
        PlayerAircraft player = requirePlayer(playerId);
        if (damage < 0) throw new IllegalArgumentException("negative damage");
        if (endReason == null && !player.hero.notValid() && !player.invincible()) player.hero.decreaseHp(damage);
    }

    private PlayerAircraft requirePlayer(UUID playerId) {
        PlayerAircraft player = players.get(playerId);
        if (player == null) throw new IllegalArgumentException("unknown player in this world");
        return player;
    }

    private static final class TrackedEntity<T extends FlyingObject> {
        final long id;
        final T entity;
        final UUID owner;
        final long bornAt;
        TrackedEntity(long id, T entity, UUID owner, long bornAt) {
            this.id = id; this.entity = entity; this.owner = owner; this.bornAt = bornAt;
        }
        SharedEntityView view() { return new SharedEntityView(id, owner, EntityView.of(entity)); }
    }

    /** 一席的飞机和计时。联机沿摇杆方向冲刺，结束后停在新位置，不能调用单机的回位逻辑。 */
    private static final class PlayerAircraft {
        final long entityId;
        final HeroAircraft hero;
        double x;
        double y;
        int score;
        int shootCounter;
        int dashTicks;
        int invincibleTicks;
        int cooldownTicks;
        JoystickDirection moveDirection = CENTER;
        JoystickDirection dashDirection = UP;

        PlayerAircraft(long entityId, HeroAircraft hero) {
            this.entityId = entityId;
            this.hero = hero;
            this.x = hero.getLocationX();
            this.y = hero.getLocationY();
        }

        boolean invincible() { return dashTicks > 0 || invincibleTicks > 0; }

        void startDash(JoystickDirection direction) {
            Objects.requireNonNull(direction, "dash direction");
            if (invincible() || cooldownTicks > 0) return;
            dashDirection = direction.isCentered() ? UP : direction;
            dashTicks = DASH_DURATION;
        }

        /** 冲刺代替普通移动。冲刺结束后进入无敌期，无敌期结束才开始冷却。 */
        void advance() {
            if (dashTicks > 0) {
                move(dashDirection, DASH_DISTANCE);
                if (--dashTicks == 0) invincibleTicks = DASH_INVINCIBLE_TICKS;
                return;
            }
            move(moveDirection, DISTANCE_PER_STEP);
            if (invincibleTicks > 0) {
                if (--invincibleTicks == 0) cooldownTicks = DASH_COOLDOWN;
            } else if (cooldownTicks > 0) {
                cooldownTicks--;
            }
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

        PlayerAircraftView view(UUID playerId) {
            return new PlayerAircraftView(playerId, entityId, EntityView.of(hero), x, y,
                    score, dashTicks, invincibleTicks, cooldownTicks);
        }
    }
}
