package edu.hitsz.aircraftwar.core.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import edu.hitsz.aircraftwar.core.Difficulty;

/** 同一次串行读取形成的整局不可变数据，不是网络协议或存档格式。 */
public final class SharedWorldView {
    private final String matchId;
    private final List<PlayerAircraftView> players;
    private final List<SharedEntityView> enemies;
    private final List<SharedEntityView> bullets;
    private final SharedEntityView boss;
    private final Difficulty difficulty;
    private final long tick;
    private final EndReason endReason;
    private final UUID bossKillerPlayerId;

    public enum EndReason { BOSS_DEFEATED, ALL_PLAYERS_DOWN, TIME_LIMIT }

    // 仅由世界快照路径构造；复制列表，元素及嵌套 EntityView 都是不可变值。
    SharedWorldView(String matchId, List<PlayerAircraftView> players, List<SharedEntityView> enemies,
            List<SharedEntityView> bullets, SharedEntityView boss, Difficulty difficulty, long tick,
            EndReason endReason, UUID bossKillerPlayerId) {
        this.matchId = matchId;
        this.players = Collections.unmodifiableList(new ArrayList<>(players));
        this.enemies = List.copyOf(enemies);
        this.bullets = List.copyOf(bullets);
        this.boss = boss;
        this.difficulty = difficulty;
        this.tick = tick;
        this.endReason = endReason;
        this.bossKillerPlayerId = bossKillerPlayerId;
    }

    public String getMatchId() {
        return matchId;
    }

    /** 顺序与初始化成员顺序一致，不受 UUID 大小或 HashMap 遍历影响。 */
    public List<PlayerAircraftView> getPlayers() {
        return players;
    }

    /** 普通敌机列表不重复包含 boss；bullets 同时包含双方玩家弹和敌弹。 */
    public List<SharedEntityView> getEnemies() { return enemies; }
    public List<SharedEntityView> getBullets() { return bullets; }
    public SharedEntityView getBoss() { return boss; }
    public Difficulty getDifficulty() { return difficulty; }
    public long getTick() { return tick; }
    public EndReason getEndReason() { return endReason; }
    public UUID getBossKillerPlayerId() { return bossKillerPlayerId; }
}
