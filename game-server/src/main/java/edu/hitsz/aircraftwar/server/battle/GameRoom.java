package edu.hitsz.aircraftwar.server.battle;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.web.socket.WebSocketSession;

// 成员和生命周期统一由所属 RoomManager 的 Monitor 保护；不向 Handler 暴露可变对象。
final class GameRoom {
    private final RoomManager owner;
    final String roomId;
    final UUID hostPlayerId;
    final String difficulty;
    final LinkedHashMap<UUID, Member> members = new LinkedHashMap<>();
    private RoomPhase phase = RoomPhase.WAITING;
    private String matchId;
    RoomGameLoop loop;

    GameRoom(RoomManager owner, String roomId, UUID hostPlayerId, String difficulty) {
        this.owner = owner;
        this.roomId = roomId;
        this.hostPlayerId = hostPlayerId;
        this.difficulty = difficulty;
    }

    RoomPhase phase() {
        return phase;
    }

    String matchId() {
        return matchId;
    }

    // 只检查此刻的开局资格，不预占房间；真正提交转换时必须再检查。
    void checkStartConditions(UUID requesterId, WebSocketSession session) {
        requireOwnerLock();
        requireTransition(RoomPhase.RUNNING);
        Member requester = members.get(requesterId);
        if (requester == null) {
            throw RoomManager.error("NOT_IN_ROOM", "玩家不是该房间成员");
        }
        if (session == null || requester.session != session) {
            throw RoomManager.error("INVALID_STATE", "请先通过 RESUME 恢复房间身份");
        }
        if (!hostPlayerId.equals(requesterId)) {
            throw RoomManager.error("INVALID_STATE", "只有房主可以开始对局");
        }
        if (members.size() != 2) {
            throw RoomManager.error("INVALID_STATE", "开局需要恰好两名成员");
        }
        for (Member member : members.values()) {
            if (member.session == null || !member.session.isOpen()) {
                throw RoomManager.error("INVALID_STATE", "开局需要双方在线");
            }
            if (!member.ready) {
                throw RoomManager.error("INVALID_STATE", "开局需要双方准备");
            }
        }
    }

    // 只能由 Manager 的提交入口调用；初始化必须在业务锁外完成，matchId 本身不证明战场存在。
    void startAfterInitialization(UUID requesterId, WebSocketSession session,
            String initializedMatchId) {
        checkStartConditions(requesterId, session);
        if (initializedMatchId == null || initializedMatchId.isBlank()) {
            throw RoomManager.error("INVALID_INPUT", "已初始化对局的标识不能为空");
        }
        matchId = initializedMatchId;
        phase = RoomPhase.RUNNING;
        for (Member member : members.values()) {
            member.ready = false;
        }
    }

    // 仅供未来权威战场的结束事件调用，客户端没有此入口。
    void finish(String expectedMatchId) {
        requireOwnerLock();
        requireTransition(RoomPhase.FINISHED);
        if (!matchId.equals(expectedMatchId)) {
            throw RoomManager.error("INVALID_STATE", "结束事件不属于当前对局");
        }
        phase = RoomPhase.FINISHED;
    }

    void close() {
        requireOwnerLock();
        requireTransition(RoomPhase.CLOSED);
        phase = RoomPhase.CLOSED;
        members.clear();
    }

    private void requireTransition(RoomPhase next) {
        if (!phase.canTransitionTo(next)) {
            throw RoomManager.error("INVALID_STATE", "当前房间状态不允许此转换");
        }
    }

    private void requireOwnerLock() {
        // 只检查已持有的锁，不获取新锁；防止未来误以为锁住 GameRoom 就足够。
        if (!Thread.holdsLock(owner)) {
            throw new IllegalStateException("RoomManager monitor required");
        }
    }

    static final class Member {
        final UUID playerId;
        final String nickname;
        boolean ready;
        WebSocketSession session;
        Instant reconnectDeadline;
        boolean battleControlDetached;

        Member(UUID playerId, String nickname, WebSocketSession session) {
            this.playerId = playerId;
            this.nickname = nickname;
            this.session = session;
        }
    }

    record MemberView(UUID playerId, String nickname, boolean ready, boolean connected) { }

    record State(String state, String difficulty, UUID hostPlayerId, String matchId,
            List<MemberView> members, int heartbeatIntervalMs, Integer heartbeatTimeoutMs,
            long reconnectGraceMs) { }
}
