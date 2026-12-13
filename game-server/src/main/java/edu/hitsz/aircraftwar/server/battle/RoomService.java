package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.JoystickDirection;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import edu.hitsz.aircraftwar.server.battle.BattleMessages.Command;
import edu.hitsz.aircraftwar.server.score.ScoreService;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * WebSocket 回调和定时器共用一把锁，保证操作、推进和结算不会同时改同一间房。
 * 课堂演示最多四间房。锁内只处理游戏和提交任务，网络发送与写库由各自的线程执行。
 */
@Service
public class RoomService {
    private static final Logger log = LoggerFactory.getLogger(RoomService.class);
    private static final int MAX_ROOMS = 4;

    private final Map<UUID, PlayerConnection> online = new HashMap<>();
    private final Map<String, GameRoom> rooms = new HashMap<>();
    private final ScoreService scores;
    private final TaskExecutor executor;
    private final Clock clock;
    private final Random random;

    RoomService(ScoreService scores, @Qualifier("applicationTaskExecutor") TaskExecutor executor, Clock clock, Random random) {
        this.scores = scores;
        this.executor = executor;
        this.clock = clock;
        this.random = random;
    }

    /** 同一游客只保留一条连接。新连接总是从大厅开始。 */
    synchronized boolean open(PlayerConnection player) {
        if (online.putIfAbsent(player.id(), player) != null) return false;
        player.send(BattleMessages.IDLE);
        return true;
    }

    synchronized void disconnect(PlayerConnection player) {
        // 发送失败和容器关闭可能先后到达，只有第一次需要清理。
        if (player == null || !online.remove(player.id(), player)) return;
        player.stop();
        GameRoom room = roomOf(player);
        if (room != null) leave(room, "DISCONNECTED");
    }

    GameRoom roomOf(PlayerConnection player) {
        for (GameRoom room : rooms.values()) {
            if (room.players.contains(player)) return room;
        }
        return null;
    }

    /** 客户端只能操作自己。房间号和对局号分别挡住发给旧房间、旧对局的消息。 */
    synchronized void command(PlayerConnection player, Command cmd) {
        if (online.get(player.id()) != player) return;
        if (cmd == null || cmd.type() == null) {
            error(player, cmd, "INVALID_INPUT");
            return;
        }
        GameRoom room = roomOf(player);
        boolean waiting = room != null && room.world == null && room.id.equals(cmd.roomId());
        boolean playing = room != null && room.world != null && room.world.getMatchId().equals(cmd.matchId());
        switch (cmd.type()) {
            case "PING" -> player.send(new BattleMessages.Pong("PONG", cmd.seq(), clock.millis()));
            case "CREATE" -> {
                if (room != null) error(player, cmd, "ALREADY_IN_ROOM");
                else if (cmd.difficulty() == null) error(player, cmd, "INVALID_INPUT");
                else if (rooms.size() >= MAX_ROOMS) error(player, cmd, "ROOM_LIMIT");
                else {
                    GameRoom created = new GameRoom(nextRoomId(), player, cmd.difficulty());
                    rooms.put(created.id, created);
                    created.broadcast(BattleMessages.waiting(created));
                }
            }
            case "JOIN" -> {
                GameRoom target = rooms.get(cmd.roomId());
                if (room != null) error(player, cmd, "ALREADY_IN_ROOM");
                else if (target == null) error(player, cmd, "ROOM_NOT_FOUND");
                else if (target.players.size() == 2) error(player, cmd, "ROOM_FULL");
                else {
                    target.players.add(player);
                    target.broadcast(BattleMessages.waiting(target));
                }
            }
            case "READY" -> {
                if (!waiting) error(player, cmd, "INVALID_STATE");
                else if (cmd.ready() == null) error(player, cmd, "INVALID_INPUT");
                else room.setReady(player, cmd.ready());
            }
            case "START" -> {
                if (waiting && room.players.getFirst() == player && room.ready.size() == 2) {
                    room.start(random.nextLong());
                } else {
                    error(player, cmd, "INVALID_STATE");
                }
            }
            case "MOVE" -> {
                if (!playing) error(player, cmd, "INVALID_STATE");
                else if (cmd.axisX() == null || cmd.axisY() == null) error(player, cmd, "INVALID_INPUT");
                else {
                    try {
                        var direction = JoystickDirection.fromAxes(cmd.axisX(), cmd.axisY());
                        room.world.setDirection(player.id(), direction);
                    } catch (IllegalArgumentException invalidAxis) {
                        error(player, cmd, "INVALID_INPUT");
                    }
                }
            }
            case "DASH" -> {
                if (playing) room.world.dash(player.id());
                else error(player, cmd, "INVALID_STATE");
            }
            case "LEAVE" -> {
                if (waiting || playing) leave(room, "LEFT");
                else error(player, cmd, "INVALID_STATE");
            }
            default -> error(player, cmd, "INVALID_INPUT");
        }
    }

    private void error(PlayerConnection player, Command cmd, String code) {
        String message = switch (code) {
            case "INVALID_INPUT" -> "消息字段或数值无效";
            case "ALREADY_IN_ROOM" -> "已经在房间内";
            case "ROOM_LIMIT" -> "房间数量已达上限";
            case "ROOM_NOT_FOUND" -> "房间不存在";
            case "ROOM_FULL" -> "房间已满";
            default -> "当前状态不允许此操作";
        };
        player.send(new BattleMessages.Error("ERROR", code, message, cmd == null ? null : cmd.seq()));
    }

    private String nextRoomId() {
        String id;
        do {
            id = Integer.toString(100000 + random.nextInt(900000));
        } while (rooms.containsKey(id));
        return id;
    }

    /** Spring 每轮结束 40 ms 后调用。遍历副本，便于终局时直接移除房间。 */
    @Scheduled(fixedDelay = SharedWorld.STEP_MILLIS)
    synchronized void tick() {
        for (GameRoom room : List.copyOf(rooms.values())) {
            if (room.world == null) continue;
            try {
                room.world.step();
                SharedWorldView view = room.world.snapshot();
                if (view.getEndReason() == null) {
                    room.broadcast(BattleMessages.running(room.id, view));
                } else {
                    MatchResult result = finish(room, view, view.getEndReason().name());
                    executor.execute(() -> scores.saveCoop(result));
                }
            } catch (RuntimeException failure) {
                log.error("对局异常 room={}", room.id, failure);
                if (rooms.containsKey(room.id)) leave(room, "STEP_FAILED");
            }
        }
    }

    /** 候场时解散回大厅。对局中退出或掉线也通知队友，但不提交成绩。 */
    private void leave(GameRoom room, String reason) {
        if (room.world == null) {
            rooms.remove(room.id);
            room.broadcast(BattleMessages.IDLE);
        } else {
            finish(room, room.world.snapshot(), reason);
        }
    }

    private MatchResult finish(GameRoom room, SharedWorldView view, String reason) {
        var result = MatchResult.from(room.id, view, reason, clock.millis());
        rooms.remove(room.id);
        room.broadcast(result);
        return result;
    }

    @PreDestroy
    synchronized void close() {
        for (PlayerConnection player : online.values()) player.stop();
        online.clear();
        rooms.clear();
    }
}
