package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.server.guest.Guest;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.adapter.standard.StandardWebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/** 握手已经验证游客。这里把一条 WebSocket 绑定到一名玩家，把 JSON 指令交给房间服务。 */
@Component
class BattleWebSocketHandler extends TextWebSocketHandler {
    private final RoomService rooms;
    private final ObjectMapper json;

    BattleWebSocketHandler(RoomService rooms, ObjectMapper json) {
        this.rooms = rooms;
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) throws IOException {
        socket.setTextMessageSizeLimit(4096);
        if (socket instanceof StandardWebSocketSession standard) {
            // 给内嵌 Tomcat 的单次阻塞发送设 3 秒上限。
            standard.getNativeSession().getUserProperties().put("org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT", 3000L);
        }
        var guest = (Guest) socket.getAttributes().get("guest");
        var player = new PlayerConnection(guest, socket, json, rooms);
        socket.getAttributes().put("player", player);
        if (!rooms.open(player)) socket.close(new CloseStatus(1008, "Already connected"));
    }

    @Override
    protected void handleTextMessage(WebSocketSession socket, TextMessage message) {
        BattleMessages.Command command;
        try {
            command = json.readValue(message.getPayload(), BattleMessages.Command.class);
        } catch (IOException invalid) {
            command = null;
        }
        rooms.command(player(socket), command);
    }

    @Override
    public void handleTransportError(WebSocketSession socket, Throwable failure) throws IOException {
        rooms.disconnect(player(socket));
        socket.close(CloseStatus.SERVER_ERROR);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        rooms.disconnect(player(socket));
    }

    private PlayerConnection player(WebSocketSession socket) {
        return (PlayerConnection) socket.getAttributes().get("player");
    }
}
