package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.JoystickDirection;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import edu.hitsz.aircraftwar.server.guest.Guest;
import java.util.*;

/** 只由持有 RoomService 锁的线程访问。world 为空时在大厅，终局后整间房移出索引。 */
final class GameRoom {
    final String id;
    final UUID host;
    final Difficulty difficulty;
    final Map<UUID, Member> members = new LinkedHashMap<>();
    final ArrayDeque<PlayerInput> inputs = new ArrayDeque<>();
    SharedWorld world;
    SharedWorldView latest;

    GameRoom(String id, Guest host, Difficulty difficulty) {
        this.id = id;
        this.host = host.playerId();
        this.difficulty = difficulty;
        add(host);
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

    SharedWorld createWorld(long seed) {
        return SharedWorld.create(UUID.randomUUID().toString(), List.copyOf(members.keySet()), difficulty, seed);
    }

    SharedWorldView step(Map<UUID, PlayerConnection> current, long now) {
        Map<UUID, JoystickDirection> moves = new HashMap<>();
        Map<UUID, JoystickDirection> dashes = new HashMap<>();
        while (!inputs.isEmpty()) {
            var input = inputs.removeFirst();
            UUID id = input.connection().id();
            if (current.get(id) != input.connection() || now - input.receivedAt() >= 1000) continue;
            if (input.type() == PlayerInput.Type.MOVE) {
                moves.put(id, input.direction());
            } else {
                dashes.putIfAbsent(id, moves.getOrDefault(id, world.moveDirection(id)));
            }
        }
        world.step(moves, dashes, current.keySet());
        return world.snapshot();
    }
}
