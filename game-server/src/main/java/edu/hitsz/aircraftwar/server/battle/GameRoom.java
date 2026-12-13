package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.JoystickDirection;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import edu.hitsz.aircraftwar.server.guest.Guest;
import java.util.*;

/** RoomService 持锁访问一间房的席位和输入。world 为空时在大厅，终局后移除整间房。 */
final class GameRoom {
    static final int MAX_INPUTS = 32;
    private static final long INPUT_LIFETIME_MS = 1_000;

    final String id;
    final Difficulty difficulty;
    final LinkedHashMap<UUID, Member> members = new LinkedHashMap<>();
    final ArrayDeque<Input> inputs = new ArrayDeque<>();
    SharedWorld world;
    // 重连和异常结算只读最近一个完整快照，不能从推进到一半的 world 重新取值。
    SharedWorldView latest;

    GameRoom(String id, Guest host, Difficulty difficulty) {
        this.id = id;
        this.difficulty = difficulty;
        add(host);
    }

    /** 首席永远是建房者。重连不重新入席，房主离开则解散整间房。 */
    UUID hostId() {
        return members.firstEntry().getKey();
    }

    void add(Guest guest) {
        members.put(guest.playerId(), new Member(guest));
    }

    static final class Member {
        final Guest guest;
        boolean ready;
        long reconnectUntil;

        Member(Guest guest) {
            this.guest = guest;
        }
    }

    /** 掉线或成功接管后，旧连接的准备和未消费输入一并失效，已经执行的操作保留。 */
    void resetSeat(UUID id, long reconnectUntil) {
        var member = members.get(id);
        member.ready = false;
        member.reconnectUntil = reconnectUntil;
        inputs.removeIf(input -> input.connection().id().equals(id));
    }

    SharedWorld createWorld(long seed) {
        return SharedWorld.create(UUID.randomUUID().toString(), List.copyOf(members.keySet()), difficulty, seed);
    }

    // MOVE 一定携带方向（松手也有回中方向），只有 DASH 不携带方向。
    private record Input(PlayerConnection connection, long receivedAt, JoystickDirection move) { }

    void enqueue(PlayerConnection connection, long now, JoystickDirection move) {
        BattleCommand.check(inputs.size() < MAX_INPUTS, "INPUT_QUEUE_FULL");
        inputs.addLast(new Input(connection, now, move));
    }

    /** 按接收顺序消费当前连接的有效操作，再让 Core 推进一步。 */
    SharedWorldView step(Map<UUID, PlayerConnection> current, long now) {
        Map<UUID, JoystickDirection> moves = new HashMap<>();
        Map<UUID, JoystickDirection> dashes = new HashMap<>();
        while (!inputs.isEmpty()) {
            var input = inputs.removeFirst();
            UUID id = input.connection().id();
            if (current.get(id) != input.connection() || now - input.receivedAt() >= INPUT_LIFETIME_MS) continue;
            if (input.move() != null) {
                moves.put(id, input.move());
            } else if (!dashes.containsKey(id)) {
                // 首次 DASH 锁定当时的方向。之后的 MOVE 只决定冲刺结束后怎么走。
                dashes.put(id, moves.getOrDefault(id, world.moveDirection(id)));
            }
        }
        world.step(moves, dashes, current.keySet());
        return world.snapshot();
    }
}
