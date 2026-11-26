package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.server.guest.Guest;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.UUID;
import org.springframework.web.socket.*;

/** 每条物理连接有一个串行 writer。队列锁只保护出队、入队和停止标记。 */
final class PlayerConnection {
    static final int CAPACITY = 16;
    final Guest guest;
    private final WebSocketSession socket;
    private final ArrayDeque<Outgoing> pending = new ArrayDeque<>();
    private CloseStatus closing;
    long lastSeq;     // 下面两个字段只在 RoomService 锁内访问
    long lastSeen;

    record Outgoing(Object message, String ordinaryMatch) { }

    PlayerConnection(Guest guest, WebSocketSession socket) {
        this.guest = guest;
        this.socket = socket;
    }

    UUID id() { return guest.playerId(); }

    synchronized boolean offerFirst(Object state) {
        return socket.isOpen() && offer(state, null);
    }

    synchronized boolean offer(Object message, String ordinaryMatch) {
        if (closing != null) return false;
        var tail = pending.peekLast();
        if (ordinaryMatch != null && tail != null && ordinaryMatch.equals(tail.ordinaryMatch())) {
            pending.removeLast();
        }
        if (pending.size() >= CAPACITY) return false;
        pending.addLast(new Outgoing(message, ordinaryMatch));
        notifyAll();
        return true;
    }

    synchronized void stop(CloseStatus status) {
        if (closing == null) closing = status;
        pending.clear();
        notifyAll();
    }

    synchronized Outgoing take() throws InterruptedException {
        while (closing == null && pending.isEmpty()) wait();
        return pending.pollFirst();
    }

    void writeUntilClosed(ObjectMapper json, RoomService rooms) {
        CloseStatus status = CloseStatus.NORMAL;
        try {
            Outgoing item;
            while ((item = take()) != null) {
                socket.sendMessage(new TextMessage(json.writeValueAsString(item.message())));
            }
        } catch (IOException | RuntimeException failure) {
            status = CloseStatus.SERVER_ERROR;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            status = CloseStatus.GOING_AWAY;
        } finally {
            try {
                rooms.disconnect(this, status);
            } finally {
                try {
                    socket.close(closing);
                } catch (IOException | RuntimeException alreadyClosed) {
                    // 容器也可能先关闭这条固定 socket。
                }
            }
        }
    }
}
