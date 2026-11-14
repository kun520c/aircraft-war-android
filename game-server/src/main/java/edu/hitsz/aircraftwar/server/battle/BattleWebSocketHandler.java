package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class BattleWebSocketHandler extends TextWebSocketHandler {

    public static final int MAX_TEXT_BYTES = 4096;
    private static final long MAX_SAFE_INTEGER = 9_007_199_254_740_991L;
    private static final String STATE_KEY = BattleWebSocketHandler.class.getName() + ".state";
    private final ConnectionRegistry connections;
    private final ObjectMapper json;
    private final ObjectReader reader;
    private final Clock clock;

    public BattleWebSocketHandler(ConnectionRegistry connections, ObjectMapper json, Clock clock) {
        this.connections = connections;
        this.json = json;
        this.clock = clock;
        // 只收紧 WS 解析器，不改变已有 HTTP 认证的 ObjectMapper。
        ObjectMapper strictJson = json.copy();
        strictJson.getFactory().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
        strictJson.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(4).maxStringLength(MAX_TEXT_BYTES).maxNumberLength(32).build());
        this.reader = strictJson.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        // Spring 默认握手传入的是 Authentication，它再包着 AuthenticatedPlayer。
        if (!(session.getPrincipal() instanceof Authentication authentication)
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AuthenticatedPlayer player)) {
            ConnectionRegistry.close(session, CloseStatus.POLICY_VIOLATION);
            return;
        }

        session.setTextMessageSizeLimit(MAX_TEXT_BYTES);
        session.getAttributes().put(STATE_KEY, new ConnectionState(player.playerId()));
        connections.register(player.playerId(), session);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        ConnectionState state = state(session);
        if (state == null) {
            ConnectionRegistry.close(session, CloseStatus.POLICY_VIOLATION);
            return;
        }

        // 单条连接内顺序校验、分配下行序号和发送必须串行；不同玩家互不阻塞。
        synchronized (state) {
            if (!connections.isCurrent(state.playerId, session)) {
                ConnectionRegistry.close(session, ConnectionRegistry.REPLACED);
                return;
            }
            if (message.getPayload().getBytes(StandardCharsets.UTF_8).length > MAX_TEXT_BYTES) {
                disconnect(session, CloseStatus.TOO_BIG_TO_PROCESS);
                return;
            }
            try {
                processMessage(session, state, message.getPayload());
            } catch (IOException | IllegalStateException failure) {
                disconnect(session, CloseStatus.SERVER_ERROR);
            }
        }
    }

    private void processMessage(WebSocketSession session, ConnectionState state, String text) throws IOException {
        JsonNode request;
        try {
            request = reader.readTree(text);
        } catch (JsonProcessingException invalidJson) {
            sendError(session, state, "INVALID_INPUT", "消息必须是有效的 JSON 信封", null);
            return;
        }

        Long requestSeq = safeSequence(request);
        if (!validEnvelope(request) || requestSeq == null) {
            sendError(session, state, "INVALID_INPUT", "消息信封或序号无效", requestSeq);
            return;
        }
        if (!request.path("version").canConvertToInt() || request.path("version").intValue() != 1) {
            sendError(session, state, "UNSUPPORTED_VERSION", "仅支持协议版本 1", requestSeq);
            disconnect(session, CloseStatus.POLICY_VIOLATION);
            return;
        }
        if (requestSeq <= state.lastClientSeq) {
            sendError(session, state, "STALE_SEQ", "消息序号已处理或过期", requestSeq);
            return;
        }
        if (state.lastClientSeq == 0 && requestSeq != 1) {
            sendError(session, state, "INVALID_INPUT", "新连接的序号必须从 1 开始", requestSeq);
            return;
        }

        // 合法信封占用序号，即使业务类型尚未支持，也不能反复重放同一请求。
        state.lastClientSeq = requestSeq;
        if (!request.path("type").asText().equals("PING") || !request.path("payload").isEmpty()) {
            sendError(session, state, "INVALID_INPUT", "本阶段仅支持空 payload 的 PING", requestSeq);
            return;
        }

        ObjectNode payload = json.createObjectNode();
        payload.put("requestSeq", requestSeq);
        payload.put("serverTimeMs", clock.millis());
        send(session, state, "PONG", payload);
    }

    private boolean validEnvelope(JsonNode request) {
        if (request == null || !request.isObject() || request.size() != 7) {
            return false;
        }
        return request.path("version").isIntegralNumber()
                && request.path("type").isTextual()
                && request.path("roomId").isNull()
                && request.path("playerId").isNull()
                && request.path("tick").isNull()
                && request.path("payload").isObject();
    }

    private Long safeSequence(JsonNode request) {
        if (request == null) {
            return null;
        }
        JsonNode seq = request.path("seq");
        if (!seq.isIntegralNumber() || !seq.canConvertToLong()) {
            return null;
        }
        long value = seq.longValue();
        return value > 0 && value <= MAX_SAFE_INTEGER ? value : null;
    }

    private void sendError(WebSocketSession session, ConnectionState state, String code, String message,
            Long requestSeq) throws IOException {
        ObjectNode payload = json.createObjectNode();
        payload.put("code", code);
        payload.put("message", message);
        if (requestSeq == null) {
            payload.putNull("requestSeq");
        } else {
            payload.put("requestSeq", requestSeq);
        }
        send(session, state, "ERROR", payload);
    }

    private void send(WebSocketSession session, ConnectionState state, String type, ObjectNode payload)
            throws IOException {
        if (state.serverSeq == MAX_SAFE_INTEGER) {
            disconnect(session, CloseStatus.POLICY_VIOLATION);
            return;
        }
        ObjectNode response = json.createObjectNode();
        response.put("version", 1);
        response.put("type", type);
        response.putNull("roomId");
        response.putNull("playerId");
        response.put("seq", ++state.serverSeq);
        response.putNull("tick");
        response.set("payload", payload);
        session.sendMessage(new TextMessage(json.writeValueAsString(response)));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        ConnectionState state = state(session);
        if (state != null) {
            connections.remove(state.playerId, session);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        disconnect(session, CloseStatus.SERVER_ERROR);
    }

    private void disconnect(WebSocketSession session, CloseStatus status) {
        // 先条件删除，再关闭底层连接；不能依赖失败的网络连接一定回调。
        afterConnectionClosed(session, status);
        ConnectionRegistry.close(session, status);
    }

    private ConnectionState state(WebSocketSession session) {
        return (ConnectionState) session.getAttributes().get(STATE_KEY);
    }

    private static final class ConnectionState {
        private final UUID playerId;
        private long lastClientSeq;
        private long serverSeq;

        private ConnectionState(UUID playerId) {
            this.playerId = playerId;
        }
    }
}
