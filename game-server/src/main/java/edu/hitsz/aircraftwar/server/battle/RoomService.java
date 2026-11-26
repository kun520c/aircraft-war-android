package edu.hitsz.aircraftwar.server.battle;

import static edu.hitsz.aircraftwar.server.battle.BattleCommand.check;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.JoystickDirection;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import edu.hitsz.aircraftwar.server.battle.MatchResult.EndReason;
import edu.hitsz.aircraftwar.server.score.CoopScoreWriter;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.CloseStatus;

@Service
public class RoomService {
    static final int MAX_ROOMS = 4;
    static final int MAX_INPUTS = 32;
    static final long TIMEOUT_MS = 30_000;
    private static final int MAX_RESULTS = 32;
    private static final Logger log = LoggerFactory.getLogger(RoomService.class);
    private static final CloseStatus OVERLOAD = new CloseStatus(1013, "Send queue full");

    private final Map<String, GameRoom> rooms = new LinkedHashMap<>();
    private final Map<UUID, GameRoom> byPlayer = new HashMap<>();
    private final Map<UUID, PlayerConnection> current = new HashMap<>();
    private final LinkedHashMap<UUID, Retained> results = new LinkedHashMap<>();
    private final CoopScoreWriter scores;
    private final Clock wall;
    private final LongSupplier elapsed;
    private boolean stopping;

    private record Retained(BattleMessages.Ended message, long until) { }

    @Autowired
    RoomService(CoopScoreWriter scores, Clock wall) {
        this(scores, wall, () -> System.nanoTime() / 1_000_000);
    }

    RoomService(CoopScoreWriter scores, Clock wall, LongSupplier elapsed) {
        this.scores = scores;
        this.wall = wall;
        this.elapsed = elapsed;
    }

    synchronized void open(PlayerConnection c) {
        if (stopping) {
            c.stop(CloseStatus.GOING_AWAY);
            return;
        }
        long now = elapsed.getAsLong();
        expire(now);
        UUID id = c.id();
        GameRoom room = byPlayer.get(id);
        Object first;
        try {
            if (room != null) {
                var online = new HashSet<>(current.keySet());
                online.add(id);
                first = state(room, online, id);
            } else {
                Retained retained = results.get(id);
                first = retained == null ? BattleMessages.IDLE : retained.message();
            }
            if (!c.offerFirst(first)) {
                c.stop(new CloseStatus(1013, "First state unavailable"));
                return;
            }
        } catch (RuntimeException failure) {
            c.stop(CloseStatus.SERVER_ERROR);
            return;
        }

        // 首帧已入队。到这里才转移控制权，并提交首帧所描述的成员状态。
        var old = current.put(id, c);
        c.lastSeen = now;
        if (old != null) old.stop(new CloseStatus(1008, "Replaced"));
        if (room != null) {
            var member = room.members.get(id);
            member.ready = false;
            member.reconnectUntil = 0;
            room.inputs.removeIf(input -> input.connection().id().equals(id));
            broadcast(room, first, null, c);
        }
    }

    synchronized void disconnect(PlayerConnection c, CloseStatus status) {
        c.stop(status);
        if (!current.remove(c.id(), c)) return;
        GameRoom room = byPlayer.get(c.id());
        if (room == null) return;
        room.inputs.removeIf(input -> input.connection() == c);
        var member = room.members.get(c.id());
        member.ready = false;
        if (member.reconnectUntil == 0) member.reconnectUntil = elapsed.getAsLong() + TIMEOUT_MS;
        try {
            broadcast(room, state(room), null, null);
        } catch (RuntimeException failure) {
            log.warn("Presence snapshot failed room={}", room.id, failure);
        }
    }

    synchronized void command(PlayerConnection c, BattleCommand cmd) {
        long now = elapsed.getAsLong();
        expire(now);
        if (current.get(c.id()) != c) return;
        Long seq = null;
        try {
            seq = cmd.seq();
            check(seq > c.lastSeq, "STALE_SEQ");
            check(c.lastSeq != 0 || seq == 1, "INVALID_INPUT");
            c.lastSeq = seq;
            dispatch(c, cmd, now);
            c.lastSeen = now;
        } catch (BattleCommand.Rejected rejected) {
            send(c, new BattleMessages.Error("ERROR", rejected.getMessage(), rejected.description(), seq));
        }
    }

    private void dispatch(PlayerConnection c, BattleCommand cmd, long now) {
        String type = cmd.text("type");
        GameRoom room = byPlayer.get(c.id());
        switch (type) {
            case "PING" -> {
                cmd.fields();
                send(c, new BattleMessages.Pong("PONG", c.lastSeq, wall.millis()));
            }
            case "CREATE" -> {
                cmd.fields("difficulty");
                check(room == null, "ALREADY_IN_ROOM");
                check(rooms.size() < MAX_ROOMS, "ROOM_LIMIT");
                Difficulty difficulty;
                try {
                    difficulty = Difficulty.valueOf(cmd.text("difficulty"));
                } catch (IllegalArgumentException invalid) {
                    throw new BattleCommand.Rejected("INVALID_INPUT");
                }
                String id;
                do {
                    id = Integer.toString(ThreadLocalRandom.current().nextInt(100000, 1000000));
                } while (rooms.containsKey(id));
                room = new GameRoom(id, c.guest, difficulty);
                rooms.put(id, room);
                enter(c, room);
            }
            case "JOIN" -> {
                cmd.fields("roomId");
                check(room == null, "ALREADY_IN_ROOM");
                room = rooms.get(cmd.text("roomId"));
                check(room != null, "ROOM_NOT_FOUND");
                check(room.world == null && room.members.size() < 2, "ROOM_FULL");
                room.add(c.guest);
                enter(c, room);
            }
            case "READY", "START" -> {
                boolean ready = type.equals("READY");
                if (ready) cmd.fields("roomId", "ready");
                else cmd.fields("roomId");
                requireLobby(room, cmd);
                if (ready) {
                    check(cmd.json().get("ready").isBoolean(), "INVALID_INPUT");
                    room.members.get(c.id()).ready = cmd.json().get("ready").booleanValue();
                    broadcast(room, state(room), null, null);
                } else {
                    start(room, c);
                }
            }
            case "MOVE", "DASH" -> {
                boolean move = type.equals("MOVE");
                if (move) cmd.fields("matchId", "axisX", "axisY");
                else cmd.fields("matchId");
                requireMatch(room, cmd);
                JoystickDirection direction = move ? JoystickDirection.fromAxes(cmd.axis("axisX"), cmd.axis("axisY")) : null;
                check(room.inputs.size() < MAX_INPUTS, "INPUT_QUEUE_FULL");
                room.inputs.addLast(new PlayerInput(c, now, move ? PlayerInput.Type.MOVE : PlayerInput.Type.DASH, direction));
            }
            case "LEAVE" -> {
                if (cmd.json().has("matchId")) {
                    cmd.fields("matchId");
                    requireMatch(room, cmd);
                    finish(room, room.latest, EndReason.LEFT, now);
                } else {
                    cmd.fields("roomId");
                    requireLobby(room, cmd);
                    leaveLobby(room, c.id());
                }
            }
            default -> throw new BattleCommand.Rejected("INVALID_INPUT");
        }
    }

    private static void requireLobby(GameRoom room, BattleCommand cmd) {
        check(room != null && room.id.equals(cmd.text("roomId")) && room.world == null, "INVALID_STATE");
    }

    private static void requireMatch(GameRoom room, BattleCommand cmd) {
        check(room != null && room.world != null && room.latest.getMatchId().equals(cmd.text("matchId")), "INVALID_STATE");
    }

    private void enter(PlayerConnection c, GameRoom room) {
        byPlayer.put(c.id(), room);
        results.remove(c.id());
        broadcast(room, state(room), null, null);
    }

    private void start(GameRoom room, PlayerConnection c) {
        check(room.host.equals(c.id()) && room.members.size() == 2, "INVALID_STATE");
        for (var member : room.members.values()) {
            check(member.ready && current.containsKey(member.guest.playerId()), "INVALID_STATE");
        }
        SharedWorld world;
        SharedWorldView initial;
        BattleMessages.Running first;
        try {
            world = newWorld(room);
            initial = world.snapshot();
            first = BattleMessages.running(room.id, initial, current.keySet());
        } catch (RuntimeException failure) {
            log.error("World creation failed room={}", room.id, failure);
            throw new BattleCommand.Rejected("START_FAILED");
        }
        room.world = world;
        room.latest = initial;
        broadcast(room, first, null, null);
    }

    SharedWorld newWorld(GameRoom room) {
        return room.createWorld(ThreadLocalRandom.current().nextLong());
    }

    void tick() {
        List<MatchResult> settled = new ArrayList<>();
        synchronized (this) {
            advance(settled);
        }
        for (var result : settled) scores.submit(result);
    }

    private void advance(List<MatchResult> settled) {
        long now = elapsed.getAsLong();
        expire(now);
        for (GameRoom room : List.copyOf(rooms.values())) {
            if (room.world == null) continue;
            try {
                var next = room.step(current, now);
                if (next.getEndReason() != null) {
                    settled.add(finish(room, next, EndReason.valueOf(next.getEndReason().name()), now));
                } else {
                    var frame = BattleMessages.running(room.id, next, current.keySet());
                    room.latest = next;
                    broadcast(room, frame, next.getMatchId(), null);
                }
            } catch (RuntimeException failure) {
                abortBroken(room, now, failure);
            }
        }
    }

    private void expire(long now) {
        results.values().removeIf(result -> now >= result.until());
        for (var c : List.copyOf(current.values())) {
            if (now - c.lastSeen >= TIMEOUT_MS) disconnect(c, new CloseStatus(1008, "Heartbeat timeout"));
        }
        for (GameRoom room : List.copyOf(rooms.values())) {
            try {
                for (var member : List.copyOf(room.members.values())) {
                    if (member.reconnectUntil == 0 || now < member.reconnectUntil) continue;
                    if (room.world != null) finish(room, room.latest, EndReason.RECONNECT_TIMEOUT, now);
                    else leaveLobby(room, member.guest.playerId());
                    if (!rooms.containsKey(room.id)) break;
                }
            } catch (RuntimeException failure) {
                abortBroken(room, now, failure);
            }
        }
    }

    private void abortBroken(GameRoom room, long now, RuntimeException failure) {
        log.error("Room failed room={}", room.id, failure);
        if (!rooms.containsKey(room.id)) return;
        try {
            if (room.latest != null) finish(room, room.latest, EndReason.STEP_FAILED, now);
            else leaveLobby(room, room.host);
        } catch (RuntimeException cleanup) {
            remove(room);
            log.error("Room cleanup failed room={}", room.id, cleanup);
        }
    }

    private void leaveLobby(GameRoom room, UUID id) {
        if (room.host.equals(id)) {
            remove(room);
            broadcast(room, BattleMessages.IDLE, null, null);
        } else {
            byPlayer.remove(id);
            room.members.remove(id);
            room.members.get(room.host).ready = false;
            send(current.get(id), BattleMessages.IDLE);
            broadcast(room, state(room), null, null);
        }
    }

    private MatchResult finish(GameRoom room, SharedWorldView complete, EndReason reason, long now) {
        MatchResult result = MatchResult.freeze(complete, reason, wall.millis());
        var ended = BattleMessages.ended(room.id, result);
        remove(room);
        for (UUID id : room.members.keySet()) results.put(id, new Retained(ended, now + TIMEOUT_MS));
        while (results.size() > MAX_RESULTS) results.pollFirstEntry();
        broadcast(room, ended, null, null);
        return result;
    }

    private void remove(GameRoom room) {
        rooms.remove(room.id, room);
        for (var id : room.members.keySet()) byPlayer.remove(id, room);
        room.inputs.clear();
    }

    private Object state(GameRoom room) {
        return state(room, current.keySet(), null);
    }

    private Object state(GameRoom room, Set<UUID> online, UUID connecting) {
        if (room.world == null) return BattleMessages.waiting(room, online, connecting);
        return BattleMessages.running(room.id, room.latest, online);
    }

    private void broadcast(GameRoom room, Object message, String ordinaryMatch, PlayerConnection except) {
        // 先完成本次广播，再告知队友某个队列已满、对方已离线。
        List<PlayerConnection> failed = new ArrayList<>(2);
        for (UUID id : room.members.keySet()) {
            var c = current.get(id);
            if (c != null && c != except && !c.offer(message, ordinaryMatch)) failed.add(c);
        }
        for (var c : failed) disconnect(c, OVERLOAD);
    }

    private void send(PlayerConnection c, Object message) {
        if (c != null && !c.offer(message, null)) disconnect(c, OVERLOAD);
    }

    synchronized void close() {
        stopping = true;
        for (var room : List.copyOf(rooms.values())) {
            if (room.world != null) finish(room, room.latest, EndReason.SHUTDOWN, elapsed.getAsLong());
            else remove(room);
        }
        for (var c : current.values()) c.stop(CloseStatus.GOING_AWAY);
        current.clear();
        results.clear();
    }
}
