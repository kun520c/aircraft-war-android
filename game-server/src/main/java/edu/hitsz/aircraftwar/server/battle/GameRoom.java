package edu.hitsz.aircraftwar.server.battle;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.web.socket.WebSocketSession;

// 可变对象只由 RoomManager 在锁内访问；下行使用独立的不可变快照。
final class GameRoom {
    final String roomId;
    final UUID hostPlayerId;
    final String difficulty;
    final LinkedHashMap<UUID, Member> members = new LinkedHashMap<>();

    GameRoom(String roomId, UUID hostPlayerId, String difficulty) {
        this.roomId = roomId;
        this.hostPlayerId = hostPlayerId;
        this.difficulty = difficulty;
    }

    static final class Member {
        final UUID playerId;
        final String nickname;
        boolean ready;
        WebSocketSession session;
        Instant reconnectDeadline;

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
