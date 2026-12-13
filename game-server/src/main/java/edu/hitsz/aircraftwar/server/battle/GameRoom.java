package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 一间房最多两人，第一人是房主。只有 RoomService 持锁时才会修改房间。 */
final class GameRoom {
    final String id;
    final Difficulty difficulty;
    final List<PlayerConnection> players = new ArrayList<>(2);
    final Set<PlayerConnection> ready = new HashSet<>();
    SharedWorld world; // 等待时为空，开始后两人共用这一局。

    GameRoom(String id, PlayerConnection host, Difficulty difficulty) {
        this.id = id;
        this.difficulty = difficulty;
        players.add(host);
    }

    void setReady(PlayerConnection player, boolean value) {
        if (value) ready.add(player);
        else ready.remove(player);
        broadcast(BattleMessages.waiting(this));
    }

    /** 房主和队友按加入顺序成为战场里的两名玩家，第一帧的 tick 为 0。 */
    void start(long seed) {
        List<UUID> ids = List.of(players.getFirst().id(), players.getLast().id());
        world = SharedWorld.create(UUID.randomUUID().toString(), ids, difficulty, seed);
        broadcast(BattleMessages.running(id, world.snapshot()));
    }

    /** 同一份快照按顺序交给两条连接，慢手机只影响它自己的发送。 */
    void broadcast(Object message) {
        for (PlayerConnection player : players) player.send(message);
    }
}
