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
import edu.hitsz.aircraftwar.server.auth.AuthTransactions;
import edu.hitsz.aircraftwar.server.auth.AuthFailure;
import org.springframework.dao.DataAccessException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class BattleWebSocketHandler extends TextWebSocketHandler {

    public static final int MAX_TEXT_BYTES = 4096;
    static final int MAX_PENDING_MESSAGES = 256;
    private static final CloseStatus SEND_QUEUE_FULL = new CloseStatus(1013, "Send queue full");
    private static final long MAX_SAFE_INTEGER = 9_007_199_254_740_991L;
    private static final String STATE_KEY = BattleWebSocketHandler.class.getName() + ".state";
    private final ConnectionRegistry connections;
    private final ObjectMapper json;
    private final ObjectReader reader;
    private final Clock clock;
    private final RoomManager rooms;
    private final AuthTransactions authorization;
    private final ConcurrentLinkedQueue<WebSocketSession> pendingSends = new ConcurrentLinkedQueue<>();

    public BattleWebSocketHandler(ConnectionRegistry connections, ObjectMapper json, Clock clock, RoomManager rooms,
            AuthTransactions authorization) {
        this.connections = connections;
        this.json = json;
        this.clock = clock;
        this.rooms = rooms;
        this.authorization = authorization;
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
        session.getAttributes().put(STATE_KEY, new ConnectionState(player));
        WebSocketSession[] previous = new WebSocketSession[1];
        try {
            // A handshake may have authenticated before logout/refresh/new login. Recheck before replacement.
            authorization.withActiveAccess(player, deadline -> {
                synchronized (connections) {
                    requireUnexpired(deadline);
                    expireRooms();
                    requireUnexpired(deadline);
                    previous[0] = connections.replace(player.playerId(), session, deadline);
                    if (previous[0] != null && previous[0] != session) {
                        broadcast(rooms.disconnected(player.playerId(), previous[0]));
                    }
                }
            });
        } catch (AuthFailure invalid) {
            ConnectionRegistry.close(session, CloseStatus.POLICY_VIOLATION);
            flushPending();
            return;
        } catch (DataAccessException unavailable) {
            ConnectionRegistry.close(session, CloseStatus.SERVER_ERROR);
            flushPending();
            return;
        }
        if (previous[0] != null && previous[0] != session) {
            ConnectionRegistry.close(previous[0], ConnectionRegistry.REPLACED);
        }
        if (!session.isOpen()) {
            afterConnectionClosed(session, CloseStatus.NORMAL);
        }
        flushPending();
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        ConnectionState state = state(session);
        if (state == null) {
            ConnectionRegistry.close(session, CloseStatus.POLICY_VIOLATION);
            return;
        }

        JsonNode request = null;
        boolean oversized = message.getPayload().getBytes(StandardCharsets.UTF_8).length > MAX_TEXT_BYTES;
        if (!oversized) {
            try { request = reader.readTree(message.getPayload()); }
            catch (JsonProcessingException invalidJson) { /* handled as invalid envelope below */ }
        }
        JsonNode parsed = request;
        // Only low-frequency room commands query MySQL. PING/invalid input do not authorize room changes.
        boolean protectedCommand = parsed != null && switch (parsed.path("type").asText()) {
            case "CREATE_ROOM", "JOIN_ROOM", "READY", "LEAVE_ROOM", "RESUME" -> true;
            default -> false;
        };
        if (connections.find(state.player.playerId()) != session) {
            ConnectionRegistry.close(session, ConnectionRegistry.REPLACED);
            return;
        }
        try {
            if (protectedCommand) {
                // Lock order: player stripe -> DB read completes -> registry -> room. No DB I/O in monitors.
                authorization.withActiveAccess(state.player,
                        deadline -> processCurrent(session, state, parsed, oversized, deadline));
            } else {
                processCurrent(session, state, parsed, oversized, null);
            }
        } catch (AuthFailure invalid) {
            rejectAuthorization(session, state, parsed, "UNAUTHENTICATED", CloseStatus.POLICY_VIOLATION);
        } catch (DataAccessException unavailable) {
            rejectAuthorization(session, state, parsed, "AUTH_SERVICE_UNAVAILABLE", CloseStatus.SERVER_ERROR);
        }
        if (!connections.isCurrent(state.player.playerId(), session)) {
            ConnectionRegistry.close(session, ConnectionRegistry.REPLACED);
        }
        flushPending();
    }

    private void processCurrent(WebSocketSession session, ConnectionState state, JsonNode request,
            boolean oversized, java.time.Instant deadline) {
        synchronized (connections) {
            if (connections.isCurrent(state.player.playerId(), session) && session.isOpen() && !state.closing) {
                // Waiting for another player's short room operation must not extend this credential's lifetime.
                if (deadline != null) requireUnexpired(deadline);
                expireRooms();
                if (oversized) enqueueClose(session, state, CloseStatus.TOO_BIG_TO_PROCESS);
                else processMessage(session, state, request, deadline);
            }
        }
    }

    private void requireUnexpired(java.time.Instant deadline) {
        if (!clock.instant().isBefore(deadline)) throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
    }

    private void rejectAuthorization(WebSocketSession session, ConnectionState state, JsonNode request,
            String code, CloseStatus closeStatus) {
        synchronized (connections) {
            if (connections.isCurrent(state.player.playerId(), session) && !state.closing) {
                sendError(session, state, code, "请重新认证并建立连接", safeSequence(request));
                // Detach immediately, even if a slow transport delays the close frame. Keep WAITING grace rules.
                enqueueClose(session, state, closeStatus);
                broadcast(rooms.disconnected(state.player.playerId(), session));
            }
        }
    }

    private void processMessage(WebSocketSession session, ConnectionState state, JsonNode request,
            java.time.Instant deadline) {
        Long requestSeq = safeSequence(request);
        if (!validEnvelope(request) || requestSeq == null) {
            sendError(session, state, "INVALID_INPUT", "消息信封或序号无效", requestSeq);
            return;
        }
        if (!request.path("version").canConvertToInt() || request.path("version").intValue() != 1) {
            sendError(session, state, "UNSUPPORTED_VERSION", "仅支持协议版本 1", requestSeq);
            enqueueClose(session, state, CloseStatus.POLICY_VIOLATION);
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
        try {
            processBusiness(session, state, request, requestSeq, deadline);
        } catch (RoomManager.RoomException invalid) {
            sendError(session, state, invalid.code, invalid.getMessage(), requestSeq);
        }
    }

    private void processBusiness(WebSocketSession session, ConnectionState state, JsonNode request, long requestSeq,
            java.time.Instant deadline) {
        String type = request.path("type").asText();
        JsonNode payload = request.path("payload");
        String roomId = request.path("roomId").isNull() ? null : request.path("roomId").asText();
        UUID playerId = state.player.playerId();
        switch (type) {
            case "PING" -> {
                require(roomId == null && payload.isEmpty(), "PING 使用 null roomId 和空 payload");
                ObjectNode pong = json.createObjectNode();
                pong.put("requestSeq", requestSeq);
                pong.put("serverTimeMs", clock.millis());
                enqueue(session, state, "PONG", null, pong);
            }
            case "CREATE_ROOM" -> {
                require(roomId == null && payload.size() == 1 && payload.path("difficulty").isTextual(),
                        "CREATE_ROOM 需要 null roomId 和 difficulty 字符串");
                // Final admission after cleanup and payload validation; expiry does not cancel an admitted call.
                requireUnexpired(deadline);
                broadcast(rooms.create(state.player, session, payload.path("difficulty").asText()));
            }
            case "JOIN_ROOM", "LEAVE_ROOM", "RESUME", "READY" -> {
                require(roomId != null && roomId.matches("[A-Za-z0-9_-]{12}"), "需要有效的 12 位房间码");
                if (type.equals("READY")) {
                    require(payload.size() == 1 && payload.path("ready").isBoolean(), "ready 必须是布尔值");
                    requireUnexpired(deadline);
                    broadcast(rooms.ready(playerId, session, roomId, payload.path("ready").booleanValue()));
                } else {
                    require(payload.isEmpty(), "此消息的 payload 必须为空对象");
                    requireUnexpired(deadline);
                    switch (type) {
                        case "JOIN_ROOM" -> broadcast(rooms.join(state.player, session, roomId));
                        case "LEAVE_ROOM" -> broadcast(rooms.leave(playerId, session, roomId));
                        case "RESUME" -> broadcast(rooms.resume(playerId, session, roomId));
                        default -> throw new IllegalStateException("Unexpected room command");
                    }
                }
            }
            default -> throw RoomManager.error("INVALID_INPUT", "消息类型未知或尚未实现");
        }
    }

    private void require(boolean condition, String message) {
        if (!condition) {
            throw RoomManager.error("INVALID_INPUT", message);
        }
    }

    private boolean validEnvelope(JsonNode request) {
        if (request == null || !request.isObject() || request.size() != 7) {
            return false;
        }
        return request.path("version").isIntegralNumber()
                && request.path("type").isTextual()
                && (request.path("roomId").isNull() || request.path("roomId").isTextual())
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
            Long requestSeq) {
        ObjectNode payload = json.createObjectNode();
        payload.put("code", code);
        payload.put("message", message);
        if (requestSeq == null) {
            payload.putNull("requestSeq");
        } else {
            payload.put("requestSeq", requestSeq);
        }
        enqueue(session, state, "ERROR", null, payload);
    }

    private void send(WebSocketSession session, ConnectionState state, Outbound outbound) throws IOException {
        if (state.serverSeq == MAX_SAFE_INTEGER) {
            disconnect(session, CloseStatus.POLICY_VIOLATION);
            return;
        }
        ObjectNode response = json.createObjectNode();
        response.put("version", 1);
        response.put("type", outbound.type());
        response.put("roomId", outbound.roomId());
        response.putNull("playerId");
        response.put("seq", ++state.serverSeq);
        response.putNull("tick");
        response.set("payload", outbound.payload());
        session.sendMessage(new TextMessage(json.writeValueAsString(response)));
    }

    private void broadcast(RoomManager.Update update) {
        if (update == null) {
            return;
        }
        ObjectNode payload = json.valueToTree(update.state());
        for (WebSocketSession recipient : update.recipients()) {
            ConnectionState state = state(recipient);
            if (state != null && !state.closing) {
                enqueue(recipient, state, "ROOM_STATE", update.roomId(), payload);
            }
        }
    }

    private void enqueue(WebSocketSession session, ConnectionState state, String type, String roomId, ObjectNode payload) {
        if (!state.outbox.offer(new Outbound(type, roomId, payload, null))) {
            // 慢连接不能无限积压快照。当前发送结束后关闭，客户端再恢复获取最新状态。
            state.outbox.clear();
            enqueueClose(session, state, SEND_QUEUE_FULL);
            return;
        }
        pendingSends.add(session);
    }

    private void enqueueClose(WebSocketSession session, ConnectionState state, CloseStatus status) {
        state.closing = true;
        connections.invalidateBattleAccess(state.player.playerId(), session);
        Outbound close = new Outbound(null, null, null, status);
        if (!state.outbox.offer(close)) {
            state.outbox.clear();
            state.outbox.offer(close);
        }
        pendingSends.add(session);
    }

    private void flushPending() {
        WebSocketSession session;
        while ((session = pendingSends.poll()) != null) {
            flush(session, state(session));
        }
    }

    private void flush(WebSocketSession session, ConnectionState state) {
        // 每条连接最多一个发送者；遇到正在发送的连接直接返回，不等待、更不嵌套连接锁。
        do {
            if (!state.sending.compareAndSet(false, true)) {
                return;
            }
            try {
                Outbound outbound;
                while ((outbound = state.outbox.poll()) != null) {
                    if (!connections.isCurrent(state.player.playerId(), session)) {
                        state.outbox.clear();
                        break;
                    }
                    if (!session.isOpen()) {
                        afterConnectionClosed(session, CloseStatus.NORMAL);
                        state.outbox.clear();
                        break;
                    }
                    if (outbound.closeStatus() != null) {
                        disconnect(session, outbound.closeStatus());
                    } else {
                        send(session, state, outbound);
                    }
                }
            } catch (IOException | IllegalStateException failure) {
                disconnect(session, CloseStatus.SERVER_ERROR);
                state.outbox.clear();
            } finally {
                state.sending.set(false);
            }
            // 入队可能发生在最后一次 poll 和释放发送权之间，必须再次检查，不能漏掉通知。
        } while (!state.outbox.isEmpty());
    }

    @Scheduled(fixedDelay = 1000)
    public void cleanExpiredRooms() {
        synchronized (connections) {
            expireRooms();
        }
        flushPending();
    }

    private void expireRooms() {
        for (RoomManager.Update update : rooms.expireDisconnected()) {
            broadcast(update);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        ConnectionState state = state(session);
        synchronized (connections) {
            if (state != null && connections.remove(state.player.playerId(), session)) {
                broadcast(rooms.disconnected(state.player.playerId(), session));
            }
        }
        flushPending();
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
        private final AuthenticatedPlayer player;
        private final ArrayBlockingQueue<Outbound> outbox = new ArrayBlockingQueue<>(MAX_PENDING_MESSAGES);
        private final AtomicBoolean sending = new AtomicBoolean();
        private boolean closing;
        private long lastClientSeq;
        private long serverSeq;

        private ConnectionState(AuthenticatedPlayer player) {
            this.player = player;
        }
    }

    private record Outbound(String type, String roomId, ObjectNode payload, CloseStatus closeStatus) { }
}
