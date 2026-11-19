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
 * 一个对局的唯一战场。所有修改和快照复制由 RoomGameLoop 的同一个 CAS 执行权保护。
 * 本类不持有连接、锁、调度器或网络引用；所有实体和 Random 都属于本局。
 */
public final class SharedWorld {
    public static final int STEP_MILLIS = 40;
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
    private final int bossDeadline;
    private final int easyDuration;
    private final List<TrackedEntity<AbstractAircraft>> enemies = new ArrayList<>();
    private final List<TrackedEntity<Bullet>> bullets = new ArrayList<>();
    private TrackedEntity<AbstractAircraft> boss;
    private long nextEntityId = 3;
    private long tick;
    private int spawnCounter;
    private int enemyShootCounter;
    private SharedWorldView.EndReason endReason;
    private UUID bossKillerPlayerId;

    private SharedWorld(String matchId, List<UUID> ids, int initialHp, SharedBattleRules rules,
            long seed, int bossDeadline, int easyDuration) {
        if (matchId == null || matchId.isBlank() || ids == null || initialHp <= 0
                || bossDeadline <= 0 || easyDuration <= 0) {
            throw new IllegalArgumentException("match, players, positive hp and durations required");
        }
        ids = new ArrayList<>(ids);
        if (ids.size() != 2 || ids.get(0) == null || ids.get(1) == null || ids.get(0).equals(ids.get(1))) {
            throw new IllegalArgumentException("exactly two distinct player ids required");
        }
        this.matchId = matchId;
        this.rules = rules;
        this.spawnProfile = rules.enemies();
        this.random = new Random(seed);
        this.bossDeadline = bossDeadline;
        this.easyDuration = easyDuration;
        this.players = new LinkedHashMap<>();
        int y = LogicField.HEIGHT - EntityKind.HERO_AIRCRAFT.height();
        players.put(ids.get(0), new PlayerAircraft(1, new HeroAircraft(LogicField.WIDTH / 3, y, initialHp)));
        players.put(ids.get(1), new PlayerAircraft(2, new HeroAircraft(LogicField.WIDTH * 2 / 3, y, initialHp)));
    }

    /** 兼容既有可信核心调用；显式 HP，其他战斗规则使用普通档，随机源仍每局独立。 */
    public static SharedWorld create(String matchId, List<UUID> playerIds, int initialHp) {
        return new SharedWorld(matchId, playerIds, initialHp, new SharedBattleRules(Difficulty.MEDIUM),
                new Random().nextLong(), BOSS_DEADLINE_TICKS, EASY_DURATION_TICKS);
    }

    public static SharedWorld create(String matchId, List<UUID> playerIds, Difficulty difficulty, long seed) {
        return create(matchId, playerIds, difficulty, seed, BOSS_DEADLINE_TICKS, EASY_DURATION_TICKS);
    }

    /** 可信构造参数：测试可以缩短出场/时限；不修改伤害、HP、碰撞或伪造结算。网络不开放此入口。 */
    public static SharedWorld create(String matchId, List<UUID> playerIds, Difficulty difficulty,
            long seed, int bossDeadline, int easyDuration) {
        SharedBattleRules rules = new SharedBattleRules(difficulty);
        return new SharedWorld(matchId, playerIds, rules.heroHp(), rules, seed, bossDeadline, easyDuration);
    }

    public String getMatchId() { return matchId; }
    public List<UUID> getPlayerIds() { return List.copyOf(players.keySet()); }

    /** 该玩家上一游戏步采纳的普通方向，供本步第一条操作就是 DASH 时使用。 */
    public JoystickDirection moveDirection(UUID playerId) {
        return requirePlayer(playerId).moveDirection;
    }

    /**
     * 一次固定步。moves 只含本步新采纳的方向，缺项沿用飞机原方向，CENTER 显式停车。
     * DASH 为动作 FIFO 位置的前序方向。
     * DASH 覆盖本步普通位移，6 步内方向固定；后续 MOVE 留待冲刺结束后生效。
     */
    public void step(Map<UUID, JoystickDirection> moves, Map<UUID, JoystickDirection> dashes) {
        step(moves, dashes, players.keySet());
    }

    /** 本步已获服务端控制资格的玩家；离线不改变伤害、在途子弹或已有冷却。 */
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
                if (dashes.containsKey(id)) startDash(player, dashes.get(id));
            }
            advancePlayer(id, player);
        }
        spawnEnemiesAndBoss();
        for (TrackedEntity<AbstractAircraft> enemy : enemies) enemy.entity.forward();
        if (boss != null) boss.entity.forward();
        shoot(connectedPlayers);
        for (TrackedEntity<Bullet> bullet : bullets) {
            bullet.entity.forward();
            if (tick - bullet.bornAt >= BULLET_LIFETIME) bullet.entity.vanish();
        }
        // 子弹 ID/生成顺序，敌机生成顺序，玩家成员顺序：每次回放的最后一击确定。
        resolvePlayerBullets();
        resolveEnemyBullets();
        resolveAircraftCollisions();
        enemies.removeIf(enemy -> enemy.entity.notValid());
        bullets.removeIf(bullet -> bullet.entity.notValid());
        // 同步击败 Boss 与阵亡时，已完成的击毁目标优先；结果只生成一次。
        if (bossKillerPlayerId != null) endReason = SharedWorldView.EndReason.BOSS_DEFEATED;
        else if (players.values().stream().allMatch(player -> player.hero.notValid())) {
            endReason = SharedWorldView.EndReason.ALL_PLAYERS_DOWN;
        } else if (!rules.hasBoss() && tick >= easyDuration) endReason = SharedWorldView.EndReason.TIME_LIMIT;
    }

    public void movePlayer(UUID playerId, JoystickDirection direction) {
        PlayerAircraft player = requirePlayer(playerId);
        Objects.requireNonNull(direction, "direction");
        if (endReason != null || direction.isCentered() || player.hero.notValid()) return;
        displace(player, direction, DISTANCE_PER_STEP);
    }

    private void startDash(PlayerAircraft player, JoystickDirection direction) {
        Objects.requireNonNull(direction, "dash direction");
        if (player.dashTicks > 0 || player.invincibleTicks > 0 || player.cooldownTicks > 0) return;
        player.dashDirection = direction.isCentered() ? UP : direction;
        player.dashTicks = DASH_DURATION;
    }

    private void advancePlayer(UUID id, PlayerAircraft player) {
        if (player.dashTicks > 0) {
            displace(player, player.dashDirection, DASH_DISTANCE);
            if (--player.dashTicks == 0) player.invincibleTicks = DASH_INVINCIBLE_TICKS;
            return;
        }
        movePlayer(id, player.moveDirection);
        if (player.invincibleTicks > 0) {
            if (--player.invincibleTicks == 0) player.cooldownTicks = DASH_COOLDOWN;
        } else if (player.cooldownTicks > 0) player.cooldownTicks--;
    }

    private static void displace(PlayerAircraft player, JoystickDirection direction, double distance) {
        double halfWidth = player.hero.getWidth() / 2.0;
        double halfHeight = player.hero.getHeight() / 2.0;
        player.x = clamp(player.x + direction.getX() * distance, halfWidth, LogicField.WIDTH - halfWidth);
        player.y = clamp(player.y + direction.getY() * distance, halfHeight, LogicField.HEIGHT - halfHeight);
        // 碰撞继续使用旧整数命中盒；积分永远从 double 中心继续，不从投影坐标倒算。
        player.hero.setLocation(projectCenter(player.x, halfWidth, LogicField.WIDTH),
                projectCenter(player.y, halfHeight, LogicField.HEIGHT));
    }

    private void spawnEnemiesAndBoss() {
        long teamScore = players.values().stream().mapToLong(player -> player.score).sum();
        if (rules.hasBoss() && boss == null && (tick >= bossDeadline || teamScore >= rules.bossScore())) {
            boss = track(new BossEnemyFactory(rules.bossHp(), random).createAircraft(LogicField.WIDTH / 2, 100), null);
        }
        // B07 只选普通/精英，保留旧总可攻击概率；不复制完整单机生成器。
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
        for (Map.Entry<UUID, PlayerAircraft> entry : players.entrySet()) {
            PlayerAircraft player = entry.getValue();
            if (connectedPlayers.contains(entry.getKey()) && !player.hero.notValid()
                    && ++player.shootCounter >= rules.heroShootCycle(tick)) {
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
        PlayerAircraft owner = requirePlayer(shot.owner);
        int effectiveDamage = Math.min(enemy.getHp(), shot.entity.getPower());
        enemy.decreaseHp(effectiveDamage);
        shot.entity.vanish();
        if (target == boss) owner.bossDamage += effectiveDamage;
        if (enemy.notValid()) awardKill(shot.owner, target);
        return true;
    }

    private void awardKill(UUID playerId, TrackedEntity<AbstractAircraft> target) {
        PlayerAircraft player = requirePlayer(playerId);
        player.score = (int) Math.min(Integer.MAX_VALUE, (long) player.score + (target == boss ? 100 : 10));
        if (target == boss) bossKillerPlayerId = playerId;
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
        for (Map.Entry<UUID, PlayerAircraft> entry : players.entrySet()) {
            PlayerAircraft player = entry.getValue();
            if (player.hero.notValid()) continue;
            for (TrackedEntity<AbstractAircraft> enemy : enemies) {
                if (enemy.entity.notValid() || !player.hero.crash(enemy.entity)) continue;
                if (player.dashTicks > 0 || player.invincibleTicks > 4) {
                    enemy.entity.decreaseHp(enemy.entity.getHp());
                    awardKill(entry.getKey(), enemy);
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

    public PlayerAircraftView playerView(UUID playerId) { return requirePlayer(playerId).view(playerId); }

    /** 全部数据为不可变值拷贝。死亡 Boss 保留终局 HP=0 的视图，不会再次射击或结算。 */
    public SharedWorldView snapshot() {
        List<PlayerAircraftView> views = new ArrayList<>();
        for (Map.Entry<UUID, PlayerAircraft> entry : players.entrySet()) views.add(entry.getValue().view(entry.getKey()));
        List<SharedEntityView> enemyViews = new ArrayList<>();
        for (TrackedEntity<AbstractAircraft> enemy : enemies) enemyViews.add(enemy.view());
        List<SharedEntityView> bulletViews = new ArrayList<>();
        for (TrackedEntity<Bullet> bullet : bullets) bulletViews.add(bullet.view());
        return new SharedWorldView(matchId, views, enemyViews, bulletViews, boss == null ? null : boss.view(),
                rules.difficulty(), tick, endReason, bossKillerPlayerId);
    }

    /** 仅可信领域调用者可用的既有扣血入口；网络层永不调用。结束后不再改变世界。 */
    public void applyDamage(UUID playerId, int damage) {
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

    private static final class PlayerAircraft {
        final long entityId;
        final HeroAircraft hero;
        double x;
        double y;
        int score;
        int shootCounter;
        int bossDamage;
        int dashTicks;
        int invincibleTicks;
        int cooldownTicks;
        JoystickDirection moveDirection = CENTER;
        JoystickDirection dashDirection = UP;
        PlayerAircraft(long entityId, HeroAircraft hero) {
            this.entityId = entityId; this.hero = hero; this.x = hero.getLocationX(); this.y = hero.getLocationY();
        }
        boolean invincible() { return dashTicks > 0 || invincibleTicks > 0; }
        PlayerAircraftView view(UUID playerId) {
            return new PlayerAircraftView(playerId, entityId, EntityView.of(hero), x, y,
                    score, bossDamage, dashTicks, invincibleTicks, cooldownTicks);
        }
    }
}
