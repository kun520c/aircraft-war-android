package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

@Component
public class RoomManager {
    public static final long RECONNECT_GRACE_MS = 30_000;
    private final Map<String, GameRoom> rooms = new HashMap<>();
    private final Map<UUID, String> playerRooms = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;

    public RoomManager(Clock clock) {
        this.clock = clock;
    }

    public synchronized Update create(AuthenticatedPlayer player, WebSocketSession session, String difficulty) {
        if (!List.of("EASY", "MEDIUM", "HARD").contains(difficulty)) {
            throw error("INVALID_INPUT", "难度必须是 EASY、MEDIUM 或 HARD");
        }
        requireOutside(player.playerId());
        String roomId;
        do {
            byte[] bytes = new byte[9];
            random.nextBytes(bytes);
            roomId = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } while (rooms.containsKey(roomId));
        GameRoom room = new GameRoom(this, roomId, player.playerId(), difficulty);
        room.members.put(player.playerId(), new GameRoom.Member(player.playerId(), player.nickname(), session));
        rooms.put(roomId, room);
        playerRooms.put(player.playerId(), roomId);
        return snapshot(room, recipients(room));
    }

    public synchronized Update join(AuthenticatedPlayer player, WebSocketSession session, String roomId) {
        requireOutside(player.playerId());
        GameRoom room = requireRoom(roomId);
        requireWaiting(room);
        if (room.members.size() >= 2) {
            throw error("ROOM_FULL", "房间已满，断线保留成员仍占据位置");
        }
        room.members.put(player.playerId(), new GameRoom.Member(player.playerId(), player.nickname(), session));
        playerRooms.put(player.playerId(), roomId);
        return snapshot(room, recipients(room));
    }

    public synchronized Update ready(UUID playerId, WebSocketSession session, String roomId, boolean ready) {
        GameRoom room = requireMember(playerId, session, roomId);
        room.members.get(playerId).ready = ready;
        // 双方准备只改变大厅状态；本阶段没有战场，也不会自动开局。
        return snapshot(room, recipients(room));
    }

    public synchronized Update leave(UUID playerId, WebSocketSession session, String roomId) {
        return removeMember(requireMember(playerId, session, roomId), playerId);
    }

    // 未接通真实战场，也不接收客户端 START_GAME。这里只做最终复核和状态提交。
    // 未来耗时初始化在锁外完成，再按 connections → RoomManager 顺序复核当前连接并调用。
    // 提交失败时由未来调用方在锁外回收初始化资源，不能在此调用初始化器或网络发送。
    synchronized Update commitStart(UUID playerId, WebSocketSession session, String roomId,
            String initializedMatchId) {
        GameRoom room = requireMember(playerId, session, roomId);
        room.startAfterInitialization(playerId, session, initializedMatchId);
        return snapshot(room, recipients(room));
    }

    // 仅供未来权威结束事件；当前没有生产调用者，不创建结算或定义结果保留时长。
    synchronized Update finishMatch(String roomId, String expectedMatchId) {
        GameRoom room = requireRoom(roomId);
        room.finish(expectedMatchId);
        if (room.loop != null) {
            room.loop.stop();
        }
        return snapshot(room, recipients(room));
    }

    // B04/B05 internal fixture path. B06-C must publish RUNNING and its prepared loop in one commit.
    // On success, the caller transfers exclusive use of the prepared world to the returned loop.
    synchronized RoomGameLoop openLoop(String roomId, String expectedMatchId, ConnectionRegistry connections,
            LongSupplier nanoTime, SharedWorld world) {
        GameRoom room = requireRoom(roomId);
        if (room.phase() != RoomPhase.RUNNING || !room.matchId().equals(expectedMatchId) || room.loop != null) {
            throw error("INVALID_STATE", "只能为当前运行对局登记一次输入循环");
        }
        if (!expectedMatchId.equals(world.getMatchId())
                || !List.copyOf(room.members.keySet()).equals(world.getPlayerIds())) {
            throw error("INVALID_STATE", "战场与当前对局成员不一致");
        }
        room.loop = new RoomGameLoop(this, Objects.requireNonNull(connections), roomId,
                expectedMatchId, Objects.requireNonNull(nanoTime), world);
        return room.loop;
    }

    synchronized boolean isCurrentLoop(RoomGameLoop loop) {
        GameRoom room = rooms.get(loop.roomId);
        return room != null && room.phase() == RoomPhase.RUNNING && room.loop == loop
                && loop.matchId.equals(room.matchId());
    }

    synchronized boolean acceptsControl(RoomGameLoop loop, UUID playerId, WebSocketSession session) {
        if (!isCurrentLoop(loop) || !loop.roomId.equals(playerRooms.get(playerId))) {
            return false;
        }
        GameRoom.Member member = rooms.get(loop.roomId).members.get(playerId);
        return member != null && member.session == session && !member.battleControlDetached && session.isOpen();
    }

    Instant controlTime() {
        return clock.instant();
    }

    // B06 决定何时结束/保留后调用；这里只提供结束后的内部清理，不对客户端开放。
    synchronized Update closeFinishedRoom(String roomId, String expectedMatchId) {
        GameRoom room = requireRoom(roomId);
        if (room.phase() != RoomPhase.FINISHED || !room.matchId().equals(expectedMatchId)) {
            throw error("INVALID_STATE", "只能清理当前已结束对局");
        }
        return closeRoom(room, recipients(room));
    }

    public synchronized Update resume(UUID playerId, WebSocketSession session, String roomId) {
        if (!roomId.equals(playerRooms.get(playerId))) {
            throw error("RESUME_EXPIRED", "没有可恢复的房间成员身份");
        }
        GameRoom room = requireRoom(roomId);
        requireWaiting(room);
        GameRoom.Member member = room.members.get(playerId);
        if (member.session == session) {
            return snapshot(room, recipients(room));
        }
        if (member.session != null) {
            throw error("INVALID_STATE", "成员仍绑定其他连接");
        }
        if (!clock.instant().isBefore(member.reconnectDeadline)) {
            throw error("RESUME_EXPIRED", "房间恢复窗口已到期");
        }
        member.session = session;
        member.reconnectDeadline = null;
        return snapshot(room, recipients(room));
    }

    public synchronized Update disconnected(UUID playerId, WebSocketSession session) {
        GameRoom room = rooms.get(playerRooms.get(playerId));
        if (room == null || (room.phase() != RoomPhase.WAITING && room.phase() != RoomPhase.RUNNING)) {
            return null;
        }
        GameRoom.Member member = room.members.get(playerId);
        if (member.session != session || session == null) {
            return null;
        }
        if (room.phase() == RoomPhase.RUNNING) {
            // Revoke control only. RUNNING membership and recovery policy are a later integration.
            member.battleControlDetached = true;
            return null;
        }
        member.session = null;
        member.ready = false;
        member.reconnectDeadline = clock.instant().plusMillis(RECONNECT_GRACE_MS);
        return snapshot(room, recipients(room));
    }

    public synchronized List<Update> expireDisconnected() {
        List<Update> updates = new ArrayList<>();
        for (GameRoom room : new ArrayList<>(rooms.values())) {
            if (room.phase() != RoomPhase.WAITING) {
                continue;
            }
            for (GameRoom.Member member : new ArrayList<>(room.members.values())) {
                if (member.session == null && !clock.instant().isBefore(member.reconnectDeadline)) {
                    updates.add(removeMember(room, member.playerId));
                    if (!rooms.containsKey(room.roomId)) {
                        break;
                    }
                }
            }
        }
        return updates;
    }

    private Update removeMember(GameRoom room, UUID playerId) {
        requireWaiting(room);
        // 离开者也收到确认；房主离开时先保存收件人，再清空全部索引。
        List<WebSocketSession> recipients = recipients(room);
        if (room.hostPlayerId.equals(playerId)) {
            return closeRoom(room, recipients);
        }
        room.members.remove(playerId);
        playerRooms.remove(playerId);
        room.members.get(room.hostPlayerId).ready = false;
        return snapshot(room, recipients);
    }

    private Update closeRoom(GameRoom room, List<WebSocketSession> recipients) {
        List<UUID> memberIds = new ArrayList<>(room.members.keySet());
        room.close();
        if (room.loop != null) {
            room.loop.stop();
        }
        for (UUID memberId : memberIds) {
            playerRooms.remove(memberId);
        }
        rooms.remove(room.roomId);
        return snapshot(room, recipients);
    }

    private void requireOutside(UUID playerId) {
        if (playerRooms.containsKey(playerId)) {
            throw error("INVALID_STATE", "玩家已属于一个房间，请先离开或恢复");
        }
    }

    private GameRoom requireRoom(String roomId) {
        GameRoom room = rooms.get(roomId);
        if (room == null) {
            throw error("INVALID_STATE", "房间不存在或已关闭");
        }
        // 当前生产入口只创建 WAITING 房间，关闭后立即删除。
        return room;
    }

    private void requireWaiting(GameRoom room) {
        if (room.phase() != RoomPhase.WAITING) {
            throw error("INVALID_STATE", "此大厅操作只允许在等待状态执行");
        }
    }

    private GameRoom requireMember(UUID playerId, WebSocketSession session, String roomId) {
        if (!roomId.equals(playerRooms.get(playerId))) {
            throw error("NOT_IN_ROOM", "玩家不是该房间成员");
        }
        GameRoom room = requireRoom(roomId);
        requireWaiting(room);
        if (room.members.get(playerId).session != session) {
            throw error("INVALID_STATE", "请先通过 RESUME 恢复房间身份");
        }
        return room;
    }

    private List<WebSocketSession> recipients(GameRoom room) {
        List<WebSocketSession> result = new ArrayList<>();
        for (GameRoom.Member member : room.members.values()) {
            if (member.session != null) {
                result.add(member.session);
            }
        }
        return result;
    }

    private Update snapshot(GameRoom room, List<WebSocketSession> recipients) {
        List<GameRoom.MemberView> members = new ArrayList<>();
        for (GameRoom.Member member : room.members.values()) {
            members.add(new GameRoom.MemberView(member.playerId, member.nickname, member.ready, member.session != null));
        }
        GameRoom.State state = new GameRoom.State(room.phase().name(), room.difficulty,
                room.hostPlayerId, room.matchId(), List.copyOf(members), 10_000, null, RECONNECT_GRACE_MS);
        return new Update(room.roomId, state, List.copyOf(recipients));
    }

    record Update(String roomId, GameRoom.State state, List<WebSocketSession> recipients) { }

    static RoomException error(String code, String message) {
        return new RoomException(code, message);
    }

    static final class RoomException extends RuntimeException {
        final String code;

        RoomException(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}
