package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 双玩家领域世界。拥有两架独立飞机，不持有连接，也不负责房间登记或调度。
 * 所有访问（包括复制快照）由外部串行执行；本类不是任意线程安全的容器。
 * 后续世界推进与快照必须在同房执行权内、共享业务锁外完成。
 */
public final class SharedWorld {
    private final String matchId;
    private final Map<UUID, PlayerAircraft> players;

    private SharedWorld(String matchId, Map<UUID, PlayerAircraft> players) {
        this.matchId = matchId;
        this.players = players;
    }

    /**
     * 输入顺序就是出生及快照顺序，由服务端提供稳定的成员顺序（例如房主在前）。
     * playerId 是已认证账号身份；entityId 从 1 起，只在本局内唯一。
     * initialHp 是明确的服务端初始化参数，不表示已安装三档难度或接受客户端血量。
     * 全部校验后才创建实体，完整构造后才返回；不修改入参或外部登记表。
     */
    public static SharedWorld create(String matchId, List<UUID> playerIds, int initialHp) {
        if (matchId == null || matchId.isBlank() || playerIds == null || initialHp <= 0) {
            throw new IllegalArgumentException("match, players and positive initial hp required");
        }
        List<UUID> ids = new ArrayList<>(playerIds);
        if (ids.size() != 2 || ids.get(0) == null || ids.get(1) == null
                || ids.get(0).equals(ids.get(1))) {
            throw new IllegalArgumentException("exactly two distinct player ids required");
        }

        int leftX = LogicField.WIDTH / 3;
        int rightX = LogicField.WIDTH * 2 / 3;
        int y = LogicField.HEIGHT - EntityKind.HERO_AIRCRAFT.height();
        validateSpawns(leftX, rightX, y);

        Map<UUID, PlayerAircraft> players = new LinkedHashMap<>();
        players.put(ids.get(0), new PlayerAircraft(1, new HeroAircraft(leftX, y, initialHp)));
        players.put(ids.get(1), new PlayerAircraft(2, new HeroAircraft(rightX, y, initialHp)));
        return new SharedWorld(matchId, players);
    }

    // 完整逻辑矩形在场内且两机留有间距；奇数高度使用 double 半尺寸，避免截断漏检。
    private static void validateSpawns(int leftX, int rightX, int y) {
        double halfWidth = EntityKind.HERO_AIRCRAFT.width() / 2.0;
        double halfHeight = EntityKind.HERO_AIRCRAFT.height() / 2.0;
        if (leftX - halfWidth < 0 || rightX + halfWidth > LogicField.WIDTH
                || leftX + halfWidth >= rightX - halfWidth
                || y - halfHeight < 0 || y + halfHeight > LogicField.HEIGHT) {
            throw new IllegalStateException("field cannot fit the two player spawns");
        }
    }

    /** 单人只读查询；缺失或未知身份抛 IllegalArgumentException，不登记新玩家。 */
    public PlayerAircraftView playerView(UUID playerId) {
        return requirePlayer(playerId).view(playerId);
    }

    /** 一次复制整个世界的两名玩家；调用期间不得与任何世界修改并发。 */
    public SharedWorldView snapshot() {
        List<PlayerAircraftView> views = new ArrayList<>();
        for (Map.Entry<UUID, PlayerAircraft> entry : players.entrySet()) {
            views.add(entry.getValue().view(entry.getKey()));
        }
        return new SharedWorldView(matchId, views);
    }

    /**
     * 应用服务端领域逻辑已经裁定的非负伤害，复用实体扣血/归零/失效规则。
     * 不是任意设置 HP，也不是网络攻击入口；命中、无敌判定和伤害归属尚未接入。
     * 只能由拥有世界执行权的可信领域调用者使用，Handler 不得直接调用。
     */
    public void applyDamage(UUID playerId, int damage) {
        requirePlayer(playerId).hero.decreaseHp(damage);
    }

    private PlayerAircraft requirePlayer(UUID playerId) {
        PlayerAircraft player = players.get(playerId);
        if (player == null) {
            throw new IllegalArgumentException("unknown player in this world");
        }
        return player;
    }

    // 只保存身份和实体；HP、坐标、有效性唯一存放在 hero 中，不建立第二套可变状态。
    private static final class PlayerAircraft {
        private final long entityId;
        private final HeroAircraft hero;

        private PlayerAircraft(long entityId, HeroAircraft hero) {
            this.entityId = entityId;
            this.hero = hero;
        }

        private PlayerAircraftView view(UUID playerId) {
            return new PlayerAircraftView(playerId, entityId, EntityView.of(hero));
        }
    }
}
