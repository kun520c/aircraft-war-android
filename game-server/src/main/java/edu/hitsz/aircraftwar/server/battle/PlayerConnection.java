package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.server.guest.Guest;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/** 一条连接一个串行发送器，避免定时器和请求线程同时写同一个 socket。 */
final class PlayerConnection {
    final Guest guest;
    private final WebSocketSession socket;
    private final ObjectMapper json;
    private final RoomService rooms;
    private final ExecutorService sender = Executors.newSingleThreadExecutor();

    PlayerConnection(Guest guest, WebSocketSession socket, ObjectMapper json, RoomService rooms) {
        this.guest = guest;
        this.socket = socket;
        this.json = json;
        this.rooms = rooms;
    }

    UUID id() { return guest.playerId(); }

    /** 房间只提交发送任务。编码、网络等待和关闭连接都在发送线程中完成。 */
    void send(Object message) {
        if (sender.isShutdown()) return;
        sender.execute(() -> {
            try {
                socket.sendMessage(new TextMessage(json.writeValueAsString(message)));
            } catch (IOException | RuntimeException failure) {
                rooms.disconnect(this);
                try {
                    socket.close(CloseStatus.SERVER_ERROR);
                } catch (IOException alreadyClosed) {
                    // 连接已不可用，房间已清理。
                }
            }
        });
    }

    void stop() {
        sender.shutdownNow();
    }
}
