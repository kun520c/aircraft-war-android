package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import edu.hitsz.aircraftwar.server.guest.Guest;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.adapter.standard.StandardWebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
class BattleWebSocketHandler extends TextWebSocketHandler {
    static final int MAX_PHYSICAL = 24;
    static final int MAX_BYTES = 4096;
    private final Semaphore writers = new Semaphore(MAX_PHYSICAL);
    private final RoomService rooms;
    private final ObjectMapper json;
    private final ObjectReader reader;

    BattleWebSocketHandler(RoomService rooms, ObjectMapper json) {
        this.rooms = rooms;
        this.json = json;
        this.reader = json.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    }

    @Override public void afterConnectionEstablished(WebSocketSession socket) throws IOException {
        socket.setTextMessageSizeLimit(MAX_BYTES);
        if (socket instanceof StandardWebSocketSession standard) {
            // 内嵌 Tomcat 对阻塞式 BasicRemote.sendText 的实际超时（毫秒）。
            standard.getNativeSession().getUserProperties().put("org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT", 3000L);
        }
        if (!writers.tryAcquire()) {
            socket.close(new CloseStatus(1013, "Connection limit"));
            return;
        }
        var c = new PlayerConnection((Guest) socket.getAttributes().get("guest"), socket);
        boolean writerStarted = false;
        try {
            socket.getAttributes().put("connection", c);
            Thread.ofPlatform().daemon().name("battle-writer-" + socket.getId()).start(() -> {
                try {
                    c.writeUntilClosed(json, rooms);
                } finally {
                    writers.release();
                }
            });
            writerStarted = true;
            rooms.open(c);
        } catch (RuntimeException | Error failure) {
            rooms.disconnect(c, CloseStatus.SERVER_ERROR);
            if (!writerStarted) {
                writers.release();
                socket.close(CloseStatus.SERVER_ERROR);
            }
            throw failure;
        }
    }

    @Override protected void handleTextMessage(WebSocketSession socket, TextMessage message) {
        var c = connection(socket);
        if (c == null) return;
        String payload = message.getPayload();
        if (payload.length() > MAX_BYTES || payload.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            rooms.disconnect(c, CloseStatus.TOO_BIG_TO_PROCESS);
            return;
        }
        JsonNode root = null;
        try {
            root = reader.readTree(payload);
        } catch (IOException invalid) {
            // Jackson 的异常可能携带原文。业务层返回固定错误。
        }
        rooms.command(c, new BattleCommand(root));
    }

    @Override public void handleTransportError(WebSocketSession socket, Throwable failure) {
        var c = connection(socket);
        if (c != null) rooms.disconnect(c, CloseStatus.SERVER_ERROR);
    }

    @Override public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        var c = connection(socket);
        if (c != null) rooms.disconnect(c, status);
    }

    @PreDestroy
    void shutdown() {
        rooms.close();
        try {
            if (writers.tryAcquire(MAX_PHYSICAL, 4, TimeUnit.SECONDS)) writers.release(MAX_PHYSICAL);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private PlayerConnection connection(WebSocketSession socket) {
        return (PlayerConnection) socket.getAttributes().get("connection");
    }
}
