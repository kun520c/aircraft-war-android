package edu.hitsz.aircraftwar.server.battle;

import static edu.hitsz.aircraftwar.server.battle.BattleCommand.check;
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
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.CloseStatus;

/**
 * WebSocket 回调和定时推进共用这把锁。members 决定谁占席，current 决定哪条连接能操作。
 * 锁内只改变房间、推进战场和入队，发消息与写成绩各自在锁外完成。
 */
@Service
public class RoomService {
    static final int MAX_ROOMS = 4;
    static final long TIMEOUT_MS = 30_000;
    private static final int MAX_RESULTS = 32;
    private static final Logger log = LoggerFactory.getLogger(RoomService.class);
    private static final CloseStatus OVERLOAD = new CloseStatus(1013, "Send queue full");

    private final Map<String, GameRoom> rooms = new LinkedHashMap<>();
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

    /** 先构造并尝试入队新连接的首帧。失败时原连接的准备、输入或离线截止时间不变。 */
    synchronized void open(PlayerConnection c) {
        if (stopping) {
            c.stop(CloseStatus.GOING_AWAY);
            return;
        }
        long now = elapsed.getAsLong();
        expire(now);
        UUID id = c.id();
        GameRoom room = roomOf(id);
        Object first;
        try {
            if (room != null) {
                first = BattleMessages.state(room, current.keySet(), id);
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
            room.resetSeat(id, 0);
            broadcast(room, first, null, c);
        }
    }

    synchronized void disconnect(PlayerConnection c, CloseStatus status) {
        c.stop(status);
        // 同一条连接可能收到多个关闭回调。只有当前连接能注销一次并开始计时。
        if (!current.remove(c.id(), c)) return;
        GameRoom room = roomOf(c.id());
        if (room == null) return;
        room.resetSeat(c.id(), elapsed.getAsLong() + TIMEOUT_MS);
        try {
            broadcastState(room);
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
        GameRoom room = roomOf(c.id());
        switch (cmd.type()) {
            case "PING" -> {
                cmd.fields();
                send(c, new BattleMessages.Pong("PONG", c.lastSeq, wall.millis()));
            }
            case "CREATE" -> {
                cmd.fields("difficulty");
                check(room == null, "ALREADY_IN_ROOM");
                check(rooms.size() < MAX_ROOMS, "ROOM_LIMIT");
                var created = new GameRoom(nextRoomId(), c.guest, cmd.difficulty());
                rooms.put(created.id, created);
                enter(c, created);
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
            case "READY" -> {
                cmd.fields("roomId", "ready");
                requireLobby(room, cmd);
                room.members.get(c.id()).ready = cmd.ready();
                broadcastState(room);
            }
            case "START" -> {
                cmd.fields("roomId");
                requireLobby(room, cmd);
                start(room, c);
            }
            case "MOVE" -> {
                cmd.fields("matchId", "axisX", "axisY");
                requireMatch(room, cmd);
                room.enqueue(c, now, cmd.direction());
            }
            case "DASH" -> {
                cmd.fields("matchId");
                requireMatch(room, cmd);
                room.enqueue(c, now, null);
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

    private String nextRoomId() {
        String id;
        do {
            id = Integer.toString(ThreadLocalRandom.current().nextInt(100000, 1000000));
        } while (rooms.containsKey(id));
        return id;
    }

    /** 由持有房间锁的调用方查询。离线成员仍然占席。 */
    private GameRoom roomOf(UUID player) {
        for (GameRoom room : rooms.values()) {
            if (room.members.containsKey(player)) return room;
        }
        return null;
    }

    private static void requireLobby(GameRoom room, BattleCommand cmd) {
        check(room != null && room.id.equals(cmd.text("roomId")) && room.world == null, "INVALID_STATE");
    }

    private static void requireMatch(GameRoom room, BattleCommand cmd) {
        check(room != null && room.world != null && room.latest.getMatchId().equals(cmd.text("matchId")), "INVALID_STATE");
    }

    private void enter(PlayerConnection c, GameRoom room) {
        results.remove(c.id());
        broadcastState(room);
    }

    private void start(GameRoom room, PlayerConnection c) {
        check(room.hostId().equals(c.id()) && room.members.size() == 2, "INVALID_STATE");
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
        broadcast(room, first);
    }

    SharedWorld newWorld(GameRoom room) {
        return room.createWorld(ThreadLocalRandom.current().nextLong());
    }

    /** Spring 在上一轮完成 40 ms 后再调用。advanceRooms 返回时已经释放房间锁。 */
    @Scheduled(fixedDelay = SharedWorld.STEP_MILLIS)
    void tick() {
        for (var result : advanceRooms()) scores.submit(result);
    }

    private synchronized List<MatchResult> advanceRooms() {
        List<MatchResult> settled = new ArrayList<>();
        long now = elapsed.getAsLong();
        expire(now);
        // 结算会移除房间。遍历副本并逐房处理异常，避免一房失败影响其他对局。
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
        return settled;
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
            else leaveLobby(room, room.hostId());
        } catch (RuntimeException cleanup) {
            remove(room);
            log.error("Room cleanup failed room={}", room.id, cleanup);
        }
    }

    private void leaveLobby(GameRoom room, UUID id) {
        if (room.hostId().equals(id)) {
            remove(room);
            broadcast(room, BattleMessages.IDLE);
        } else {
            room.members.remove(id);
            room.members.get(room.hostId()).ready = false;
            send(current.get(id), BattleMessages.IDLE);
            broadcastState(room);
        }
    }

    /** 先移除活动房，队满掉线时就不会再次结算。自然终局由 tick 交给成绩线程。 */
    private MatchResult finish(GameRoom room, SharedWorldView complete, EndReason reason, long now) {
        MatchResult result = MatchResult.freeze(complete, reason, wall.millis());
        var ended = BattleMessages.ended(room.id, result);
        remove(room);
        for (UUID id : room.members.keySet()) results.put(id, new Retained(ended, now + TIMEOUT_MS));
        while (results.size() > MAX_RESULTS) results.pollFirstEntry();
        broadcast(room, ended);
        return result;
    }

    private void remove(GameRoom room) {
        rooms.remove(room.id, room);
        room.inputs.clear();
    }

    private void broadcastState(GameRoom room) {
        broadcast(room, BattleMessages.state(room, current.keySet(), null));
    }

    private void broadcast(GameRoom room, Object message) {
        broadcast(room, message, null, null);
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
