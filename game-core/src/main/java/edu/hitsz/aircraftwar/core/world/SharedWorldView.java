package edu.hitsz.aircraftwar.core.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 同一次串行读取形成的整局不可变数据，不是网络协议或存档格式。 */
public final class SharedWorldView {
    private final String matchId;
    private final List<PlayerAircraftView> players;

    // 仅由世界快照路径构造；复制列表，元素及嵌套 EntityView 都是不可变值。
    SharedWorldView(String matchId, List<PlayerAircraftView> players) {
        this.matchId = matchId;
        this.players = Collections.unmodifiableList(new ArrayList<>(players));
    }

    public String getMatchId() {
        return matchId;
    }

    /** 顺序与初始化成员顺序一致，不受 UUID 大小或 HashMap 遍历影响。 */
    public List<PlayerAircraftView> getPlayers() {
        return players;
    }
}
