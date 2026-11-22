package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import java.io.IOException;
import java.time.Instant;
import java.util.Objects;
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
    private final ConcurrentHashMap<UUID, Binding> connections = new ConcurrentHashMap<>();

    // Only the handshake installs a new controller. Closing the old transport is the caller's job.
    synchronized WebSocketSession replace(Binding binding) {
        Objects.requireNonNull(binding.session());
        Binding previous = connections.put(binding.player().playerId(), binding);
        return previous == null ? null : previous.session();
    }

    public WebSocketSession find(UUID playerId) {
        Binding binding = connections.get(playerId);
        return binding == null ? null : binding.session();
    }

    Binding binding(UUID playerId) { return connections.get(playerId); }

    public boolean isCurrent(UUID playerId, WebSocketSession session) {
        return find(playerId) == session;
    }

    public synchronized boolean remove(UUID playerId, WebSocketSession session) {
        // 旧连接迟到的关闭/错误回调，不能删除已经登记的新连接。
        return session != null && isCurrent(playerId, session) && connections.remove(playerId) != null;
    }

    /** Invalidates control without losing the transport identity needed by late close callbacks. */
    public synchronized void invalidateBattleAccess(UUID playerId) {
        invalidateBattleAccess(playerId, find(playerId));
    }

    synchronized boolean invalidateBattleAccess(UUID playerId, WebSocketSession session) {
        Binding current = binding(playerId);
        if (current == null || current.session() != session || current.player() == null) return false;
        connections.put(playerId, new Binding(session, null, null));
        return true;
    }

    // Read-only lookup also used under the room lock. Never acquire the connection monitor here.
    WebSocketSession transport(AuthenticatedPlayer owner) {
        Binding current = binding(owner.playerId());
        return current != null && current.player() == owner && !current.outbox().closed() && current.session().isOpen() ? current.session() : null;
    }

    Binding battleAccess(UUID playerId, WebSocketSession session, Instant now) {
        Binding binding = connections.get(playerId);
        if (binding == null || binding.session() != session || binding.player() == null || binding.outbox().closed() || !session.isOpen()) return null;
        return now.isBefore(binding.player().expiresAt()) ? binding : null;
    }

    // Queued inputs compare binding identity, even if a session object is registered again.
    record Binding(WebSocketSession session, AuthenticatedPlayer player, ConnectionOutbox outbox) {
        Binding(WebSocketSession session, AuthenticatedPlayer player) {
            this(session, player, player == null ? null : new ConnectionOutbox());
        }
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
