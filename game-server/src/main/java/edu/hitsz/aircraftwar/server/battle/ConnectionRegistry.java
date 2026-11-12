package edu.hitsz.aircraftwar.server.battle;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

@Component
public class ConnectionRegistry {

    public static final CloseStatus REPLACED = new CloseStatus(1008, "Connection replaced");
    private static final Logger log = LoggerFactory.getLogger(ConnectionRegistry.class);
    private final ConcurrentHashMap<UUID, WebSocketSession> connections = new ConcurrentHashMap<>();

    public void register(UUID playerId, WebSocketSession session) {
        WebSocketSession previous = connections.put(playerId, session);
        // Map 替换是原子的；网络关闭放在 Map 操作之后，不占用它的内部锁。
        if (previous != null && previous != session) {
            close(previous, REPLACED);
        }
        if (!session.isOpen()) {
            remove(playerId, session);
        }
    }

    public WebSocketSession find(UUID playerId) {
        return connections.get(playerId);
    }

    public boolean isCurrent(UUID playerId, WebSocketSession session) {
        return connections.get(playerId) == session;
    }

    public void remove(UUID playerId, WebSocketSession session) {
        // 旧连接迟到的关闭/错误回调，不能删除已经登记的新连接。
        connections.remove(playerId, session);
    }

    static void close(WebSocketSession session, CloseStatus status) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
        } catch (IOException | IllegalStateException failure) {
            // 关闭失败不回滚新的映射，也不记录请求 URI、报文或凭据。
            log.warn("WebSocket transport close failed");
        }
    }
}
