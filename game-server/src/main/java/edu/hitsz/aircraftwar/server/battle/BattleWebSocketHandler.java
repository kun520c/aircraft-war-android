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
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import edu.hitsz.aircraftwar.server.auth.AuthFailure;
import jakarta.annotation.PreDestroy;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class BattleWebSocketHandler extends TextWebSocketHandler implements AutoCloseable {

    public static final int MAX_TEXT_BYTES = 4096;
    static final int MAX_PENDING_MESSAGES = 256;
    static final int MAX_CONNECTIONS = 128;
    static final int SEND_WORKERS = 8;
    private static final Logger log = LoggerFactory.getLogger(BattleWebSocketHandler.class);
    private static final CloseStatus SEND_QUEUE_FULL = new CloseStatus(1013, "Send queue full");
    private static final CloseStatus HEARTBEAT_TIMEOUT = new CloseStatus(1008, "Heartbeat timeout");
    private static final long MAX_SAFE_INTEGER = 9_007_199_254_740_991L;
    private static final String STATE_KEY = BattleWebSocketHandler.class.getName() + ".state";
    private final ConnectionRegistry connections;
    private final ObjectMapper json;
    private final ObjectReader reader;
    private final Clock clock;
    private final RoomManager rooms;
    private final SessionRegistry authorization;
    private final RoomMatchService matches;
    private final ThreadPoolExecutor senders;
    // Includes retired connections until their last in-flight send has returned.
    private final Map<WebSocketSession, ConnectionState> sendingConnections = new IdentityHashMap<>();
    private boolean stopping;

    public BattleWebSocketHandler(ConnectionRegistry connections, ObjectMapper json, Clock clock, RoomManager rooms,
            SessionRegistry authorization, RoomMatchService matches) {
        this.connections = connections;
        this.json = json;
        this.clock = clock;
        this.rooms = rooms;
        this.authorization = authorization;
        this.matches = matches;
        AtomicInteger ids = new AtomicInteger();
        senders = new ThreadPoolExecutor(SEND_WORKERS, SEND_WORKERS, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(MAX_CONNECTIONS), runnable -> {
                    Thread thread = new Thread(runnable, "battle-send-" + ids.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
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
        // Bound transport writes independently of the application heartbeat/recovery deadlines.
        if (session instanceof org.springframework.web.socket.adapter.standard.StandardWebSocketSession standard) {
            standard.getNativeSession().getUserProperties()
                    .put("org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT", 2_000L);
        }
        var binding = new ConnectionRegistry.Binding(session, player);
        var state = new ConnectionState(binding);
        session.getAttributes().put(STATE_KEY, state);
        WebSocketSession previous = null;
        CloseStatus refusal = null;
        synchronized (connections) {
            if (stopping || sendingConnections.size() >= MAX_CONNECTIONS) {
                refusal = SEND_QUEUE_FULL;
            } else {
                synchronized (rooms) {
                    expireRooms();
                    if (state.transportClosed || !session.isOpen()) return;
                    try {
                        Instant now = clock.instant();
                        authorization.requireCurrent(player);
                        Instant previousActivity = previousActivity(player, session, now);
                        state.lastActivity = previousActivity == null ? now : previousActivity;
                        previous = connections.replace(binding);
                        sendingConnections.put(session, state);
                        initialState(state, rooms.connected(binding, previousActivity != null, now));
                    } catch (AuthFailure invalid) {
                        refusal = CloseStatus.POLICY_VIOLATION;
                    } catch (RuntimeException failure) {
                        log.warn("Initial battle state failed ({})", failure.getClass().getSimpleName());
                        detach(session, state);
                        refusal = CloseStatus.SERVER_ERROR;
                    }
                }
            }
        }
        if (previous != null && previous != session) requestClose(previous, ConnectionRegistry.REPLACED);
        if (refusal != null) disconnect(session, refusal);
        else if (!session.isOpen()) afterConnectionClosed(session, CloseStatus.NORMAL);
    }

    /** A live socket transfers its heartbeat as well as control. An already lost transport starts an outage. */
    private Instant previousActivity(AuthenticatedPlayer player, WebSocketSession incoming, Instant now) {
        var previous = connections.binding(player.playerId());
        if (previous == null || previous.player() != player || previous.session() == incoming) return null;
        var prior = state(previous.session());
        if (prior == null) return null;
        if (!previous.session().isOpen()) detach(previous.session(), prior);
        else if (!now.isBefore(prior.lastActivity.plusMillis(RoomManager.HEARTBEAT_TIMEOUT_MS))) {
            enqueueClose(previous.session(), prior, HEARTBEAT_TIMEOUT);
        } else return prior.lastActivity;
        return null;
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
        if (connections.find(state.binding.player().playerId()) != session) {
            requestClose(session, ConnectionRegistry.REPLACED);
            return;
        }
        try {
            Deferred claimed = processCurrent(session, state, parsed, oversized);
            if (claimed != null) executeDeferred(session, state, claimed);
        } catch (AuthFailure invalid) {
            rejectAuthorization(session, state, parsed, "UNAUTHENTICATED", CloseStatus.POLICY_VIOLATION);
        }
        if (!connections.isCurrent(state.binding.player().playerId(), session)) {
            requestClose(session, ConnectionRegistry.REPLACED);
        }
    }

    private Deferred processCurrent(WebSocketSession session, ConnectionState state, JsonNode request,
            boolean oversized) {
        synchronized (connections) {
            if (connections.isCurrent(state.binding.player().playerId(), session) && session.isOpen() && !state.closing) {
                expireRooms();
                if (connections.battleAccess(state.binding.player().playerId(), session, clock.instant()) != state.binding) {
                    throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
                }
                if (oversized) enqueueClose(session, state, CloseStatus.TOO_BIG_TO_PROCESS);
                else return processMessage(session, state, request);
            }
        }
        return null;
    }

    private void requireUnexpired(java.time.Instant deadline) {
        if (!clock.instant().isBefore(deadline)) throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
    }

    private void rejectAuthorization(WebSocketSession session, ConnectionState state, JsonNode request,
            String code, CloseStatus closeStatus) {
        synchronized (connections) {
            if (connections.isCurrent(state.binding.player().playerId(), session) && !state.closing) {
                sendError(session, state, code, "请重新认证并建立连接", safeSequence(request));
                enqueueClose(session, state, closeStatus);
            }
        }
    }

    private Deferred processMessage(WebSocketSession session, ConnectionState state, JsonNode request) {
        Long requestSeq = safeSequence(request);
        if (!validEnvelope(request) || requestSeq == null) {
            sendError(session, state, "INVALID_INPUT", "消息信封或序号无效", requestSeq);
            return null;
        }
        if (!request.path("version").canConvertToInt() || request.path("version").intValue() != 1) {
            sendError(session, state, "UNSUPPORTED_VERSION", "仅支持协议版本 1", requestSeq);
            enqueueClose(session, state, CloseStatus.POLICY_VIOLATION);
            return null;
        }
        if (requestSeq <= state.lastClientSeq) {
            sendError(session, state, "STALE_SEQ", "消息序号已处理或过期", requestSeq);
            return null;
        }
        if (state.lastClientSeq == 0 && requestSeq != 1) {
            sendError(session, state, "INVALID_INPUT", "新连接的序号必须从 1 开始", requestSeq);
            return null;
        }

        // 合法信封占用序号，即使业务类型尚未支持，也不能反复重放同一请求。
        state.lastClientSeq = requestSeq;
        try {
            Deferred deferred = processBusiness(session, state, request, requestSeq);
            if (deferred == null) recordActivity(state);
            return deferred;
        } catch (RoomManager.RoomException invalid) {
            sendError(session, state, invalid.code, invalid.getMessage(), requestSeq);
        }
        return null;
    }

    // A deferred START/LEAVE counts only after its final admission, just like a synchronous command.
    private void recordActivity(ConnectionState state) {
        var binding = state.binding;
        Instant now = clock.instant();
        if (!state.closing && connections.battleAccess(binding.player().playerId(), binding.session(), now) == binding) {
            state.lastActivity = now;
            rooms.activity(binding.player().playerId());
        }
    }

    private Deferred processBusiness(WebSocketSession session, ConnectionState state, JsonNode request, long requestSeq) {
        String type = request.path("type").asText();
        JsonNode payload = request.path("payload");
        String roomId = request.path("roomId").isNull() ? null : request.path("roomId").asText();
        UUID playerId = state.binding.player().playerId();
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
                requireUnexpired(state.binding.player().expiresAt());
                broadcast(rooms.create(state.binding.player(), payload.path("difficulty").asText()), session, null);
            }
            case "START_GAME" -> {
                requireRoomId(roomId);
                require(payload.isEmpty(), "START_GAME 的 payload 必须为空对象");
                requireUnexpired(state.binding.player().expiresAt());
                var binding = connections.battleAccess(playerId, session, clock.instant());
                if (binding == null) throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
                return new Deferred(type, roomId, requestSeq, binding, null);
            }
            case "MOVE_INPUT", "ACTION_INPUT" -> {
                requireRoomId(roomId);
                require(payload.path("matchId").isTextual() && !payload.path("matchId").textValue().isBlank(),
                        "需要非空 matchId 字符串");
                String matchId = payload.path("matchId").textValue();
                PlayerInput input;
                if (type.equals("MOVE_INPUT")) {
                    require(payload.size() == 3 && payload.path("axisX").isNumber()
                            && payload.path("axisY").isNumber(), "MOVE_INPUT 只接受 matchId 与数值 axisX/axisY");
                    input = PlayerInput.move(roomId, matchId, state.binding, requestSeq,
                            payload.path("axisX").doubleValue(), payload.path("axisY").doubleValue());
                } else {
                    require(payload.size() == 2 && payload.path("action").isTextual()
                            && payload.path("action").textValue().equals("DASH"), "ACTION_INPUT 只接受 matchId 和 DASH");
                    input = PlayerInput.dash(roomId, matchId, state.binding, requestSeq);
                }
                RoomMatch match = rooms.currentMatch(roomId);
                if (match == null) throw RoomManager.error("INVALID_STATE", "没有运行中的对局");
                match.loop.submit(input);
            }
            case "JOIN_ROOM", "LEAVE_ROOM", "READY" -> {
                requireRoomId(roomId);
                if (type.equals("READY")) {
                    require(payload.size() == 1 && payload.path("ready").isBoolean(), "ready 必须是布尔值");
                    requireUnexpired(state.binding.player().expiresAt());
                    broadcast(rooms.ready(playerId, session, roomId, payload.path("ready").booleanValue()), session, null);
                } else {
                    require(payload.isEmpty(), "此消息的 payload 必须为空对象");
                    requireUnexpired(state.binding.player().expiresAt());
                    switch (type) {
                        case "JOIN_ROOM" -> broadcast(rooms.join(state.binding.player(), roomId), session, null);
                        case "LEAVE_ROOM" -> {
                            RoomMatch match = rooms.currentMatch(roomId);
                            if (match != null) {
                                var binding = connections.battleAccess(playerId, session, clock.instant());
                                rooms.requireParticipant(match, binding);
                                return new Deferred(type, roomId, requestSeq, binding, match);
                            }
                            broadcast(rooms.leave(playerId, session, roomId), session, null);
                        }
                        default -> throw new IllegalStateException("Unexpected room command");
                    }
                }
            }
            default -> throw RoomManager.error("INVALID_INPUT", "消息类型未知或尚未实现");
        }
        return null;
    }

    /** A fresh outbox and the room lifecycle share one admission point. Only project accepted, immutable state. */
    private void initialState(ConnectionState state, RoomManager.Update update) {
        var binding = state.binding;
        var session = binding.session();
        if (update == null) {
            var end = rooms.retainedEnd(binding.player());
            if (end == null) enqueue(session, state, "IDLE", null, json.createObjectNode());
            else offerFrame(state, end, null, false);
            return;
        }
        var match = rooms.currentMatch(update.roomId());
        if (match == null) {
            broadcast(update, session, null);
            return;
        }
        var roomId = update.roomId();
        var matchId = match.loop.matchId;
        var world = match.settledWorld;
        var flight = new Flight(rooms.delivery(matchId), binding);
        flight.lastTick = world.getTick();
        state.flight = flight;
        broadcast(update, session, flight);
        offerFrame(state, new MatchEvent.Started(roomId, matchId, match.room.difficulty,
                List.copyOf(match.room.members.keySet())), flight, false);
        offerFrame(state, new MatchEvent.Snapshot(roomId, matchId, world.getTick(), world), flight, true);
    }

    private void offerFrame(ConnectionState state, MatchEvent event, Flight flight, boolean baseline) {
        var frame = BattleNetworkDto.from(event, json);
        offerCritical(state.binding.session(), state, new Outbound(frame.type(), event.roomId(), frame.tick(),
                frame.payload(), null, flight, baseline));
    }

    private void requireRoomId(String roomId) {
        require(roomId != null && roomId.matches("[A-Za-z0-9_-]{12}"), "需要有效的 12 位房间码");
    }

    private void executeDeferred(WebSocketSession session, ConnectionState state, Deferred command) {
        try {
            if (command.type().equals("START_GAME")) {
                matches.start(command.roomId(), session, command.binding());
            } else {
                matches.cancelParticipant(command.match(), command.binding());
            }
            synchronized (connections) { recordActivity(state); }
        } catch (RoomManager.RoomException invalid) {
            synchronized (connections) {
                if (connections.isCurrent(state.binding.player().playerId(), session) && !state.closing)
                    sendError(session, state, invalid.code, invalid.getMessage(), command.seq());
            }
        } catch (RejectedExecutionException busy) {
            synchronized (connections) {
                if (connections.isCurrent(state.binding.player().playerId(), session) && !state.closing)
                    sendError(session, state, "SERVER_BUSY", "战斗服务容量暂满", command.seq());
            }
        } catch (AuthFailure authorizationFailure) {
            throw authorizationFailure;
        } catch (RuntimeException failure) {
            log.warn("Battle command failed ({})", failure.getClass().getSimpleName());
            synchronized (connections) {
                if (connections.isCurrent(state.binding.player().playerId(), session) && !state.closing) {
                    sendError(session, state, "INTERNAL_ERROR", "战斗服务执行失败", command.seq());
                    enqueueClose(session, state, CloseStatus.SERVER_ERROR);
                }
            }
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
        if (outbound.tick() == null) response.putNull("tick");
        else response.put("tick", outbound.tick());
        response.set("payload", outbound.payload());
        session.sendMessage(new TextMessage(json.writeValueAsString(response)));
    }

    // SessionRegistry revocation publishes a WAITING update synchronously under the connection monitor.
    @org.springframework.context.event.EventListener
    void broadcast(RoomManager.Update update) {
        broadcast(update, null, null);
    }

    private void broadcast(RoomManager.Update update, WebSocketSession admitted, Flight recoveryFlight) {
        if (update == null) {
            return;
        }
        ObjectNode payload = json.valueToTree(update.state());
        for (WebSocketSession recipient : update.recipients()) {
            ConnectionState state = state(recipient);
            if (state == null || state.closing) continue;
            // The caller's command was admitted under this lock. Check every other recipient independently.
            if (connections.binding(state.binding.player().playerId()) != state.binding) continue;
            if (recipient != admitted && !clock.instant().isBefore(state.binding.player().expiresAt())) continue;
            // The sender detects a physically closed transport and removes its room membership.
            if (recipient == admitted && recoveryFlight != null) {
                offerCritical(recipient, state,
                        new Outbound("ROOM_STATE", update.roomId(), null, payload, null, recoveryFlight));
            } else {
                enqueue(recipient, state, "ROOM_STATE", update.roomId(), payload);
            }
        }
    }

    private void enqueue(WebSocketSession session, ConnectionState state, String type, String roomId, ObjectNode payload) {
        if (state.closing || stopping) return;
        offerCritical(session, state, new Outbound(type, roomId, null, payload, null, null));
    }

    // Called only by the single event consumer; DTO conversion has already completed outside both monitors.
    void deliver(RoomManager.MatchDelivery context, MatchEvent event, BattleNetworkDto.Frame frame) {
        synchronized (connections) {
            if (stopping || rooms.delivery(event.matchId()) != context) return;
            if (event instanceof MatchEvent.Snapshot && context.ended) return;
            for (var binding : context.recipients()) {
                WebSocketSession session = binding.session();
                ConnectionState state = state(session);
                if (state == null || state.closing) continue;
                if (!validBinding(binding)) {
                    closeInvalidBinding(session, state);
                    continue;
                }
                Flight flight = state.flight;
                if (event instanceof MatchEvent.Started) {
                    if (flight != null && flight.context == context) continue;
                    if (flight != null && !flight.ended) {
                        enqueueClose(session, state, CloseStatus.SERVER_ERROR);
                        continue;
                    }
                    flight = new Flight(context, binding);
                    state.flight = flight;
                } else if (flight == null || flight.context != context || flight.binding != binding || flight.ended) {
                    continue;
                }
                if (event instanceof MatchEvent.Snapshot snapshot) {
                    if (snapshot.tick() <= flight.lastTick) continue;
                    // Leave room for control traffic; snapshot loss does not stop the world or another recipient.
                    if (state.outbox.remainingCapacity() < 2) continue;
                    flight.lastTick = snapshot.tick();
                    state.outbox.add(new Outbound(frame.type(), event.roomId(), frame.tick(), frame.payload(), null, flight));
                    wake(session, state);
                } else {
                    if (event instanceof MatchEvent.Ended) {
                        flight.ended = true;
                        Flight ended = flight;
                        state.outbox.removeIf(item -> item.flight() == ended && item.type().equals("SNAPSHOT") && !item.baseline());
                    }
                    offerCritical(session, state,
                            new Outbound(frame.type(), event.roomId(), frame.tick(), frame.payload(), null, flight));
                }
            }
        }
    }

    void deliveryFailed(RoomManager.MatchDelivery context) {
        synchronized (connections) {
            for (var binding : context.recipients()) {
                var state = state(binding.session());
                if (state != null && !state.closing && validBinding(binding))
                    enqueueClose(binding.session(), state, CloseStatus.SERVER_ERROR);
            }
        }
    }

    private boolean validBinding(ConnectionRegistry.Binding binding) {
        return connections.battleAccess(binding.player().playerId(),
                binding.session(), clock.instant()) == binding;
    }

    private void closeInvalidBinding(WebSocketSession session, ConnectionState state) {
        // Close a revoked/expired original connection; never close a newer valid Binding for an old event.
        if (connections.isCurrent(state.binding.player().playerId(), session)
                && connections.battleAccess(state.binding.player().playerId(), session, clock.instant()) == null) {
            enqueueClose(session, state, CloseStatus.POLICY_VIOLATION);
        }
    }

    private void offerCritical(WebSocketSession session, ConnectionState state, Outbound outbound) {
        if (!state.outbox.offer(outbound)) {
            log.warn("WebSocket outbox capacity exhausted; closing recipient");
            state.outbox.clear();
            enqueueClose(session, state, SEND_QUEUE_FULL);
        } else {
            wake(session, state);
        }
    }

    private void enqueueClose(WebSocketSession session, ConnectionState state, CloseStatus status) {
        if (state.closing) return;
        state.closing = true;
        detach(session, state);
        if (state.flight != null) state.flight.ended = true;
        state.outbox.removeIf(item -> item.flight() != null);
        Outbound close = new Outbound(null, null, null, null, status, null);
        if (!state.outbox.offer(close)) {
            state.outbox.clear();
            state.outbox.add(close);
        }
        wake(session, state);
    }

    private void detach(WebSocketSession session, ConnectionState state) {
        if (state != null && connections.invalidateBattleAccess(state.binding.player().playerId(), session)) {
            broadcast(rooms.disconnected(state.binding.player().playerId()));
        }
    }

    private void requestClose(WebSocketSession session, CloseStatus status) {
        ConnectionState state = state(session);
        if (state == null) {
            ConnectionRegistry.close(session, status);
            return;
        }
        synchronized (connections) {
            enqueueClose(session, state, status);
        }
    }

    // Enqueue and sender release share connections, so the final empty poll cannot lose a wakeup.
    private void wake(WebSocketSession session, ConnectionState state) {
        if (!state.sending.compareAndSet(false, true)) return;
        try {
            senders.execute(() -> drain(session, state));
        } catch (RejectedExecutionException rejected) {
            state.sending.set(false);
            afterConnectionClosed(session, CloseStatus.SERVER_ERROR);
            log.warn("WebSocket sender unavailable; recipient detached");
        }
    }

    private void drain(WebSocketSession session, ConnectionState state) {
        boolean ownsSending = true;
        try {
            while (true) {
                Outbound outbound;
                synchronized (connections) {
                    outbound = state.outbox.poll();
                    if (outbound == null) {
                        // Release with the empty check. No resubmission gap, including executor shutdown.
                        state.sending.set(false);
                        ownsSending = false;
                        if (state.transportClosed) sendingConnections.remove(session);
                        connections.notifyAll();
                        return;
                    }
                    if (outbound.closeStatus() == null) {
                        if (state.transportClosed || !connections.isCurrent(state.binding.player().playerId(), session)) continue;
                        if (!session.isOpen()) {
                            afterConnectionClosed(session, CloseStatus.NORMAL);
                            continue;
                        }
                        // A logout may have revoked this binding while a lobby update was in the outbox.
                        if (outbound.type().equals("ROOM_STATE") && connections.binding(state.binding.player().playerId()) != state.binding) continue;
                        if ((outbound.type().equals("IDLE") || outbound.type().equals("GAME_ENDED"))
                                && !validBinding(state.binding)) continue;
                        Flight flight = outbound.flight();
                        if (flight != null) {
                            if (state.flight != flight && !outbound.type().equals("GAME_ENDED")) continue;
                            if (!validBinding(flight.binding)) {
                                closeInvalidBinding(session, state);
                                continue;
                            }
                            if ((flight.ended || flight.context.ended) && outbound.type().equals("SNAPSHOT")
                                    && !outbound.baseline()) continue;
                        }
                    }
                    // Send admission cutoff. Revocation after here cannot retract an in-flight frame.
                }
                if (outbound.closeStatus() != null) {
                    disconnect(session, outbound.closeStatus());
                } else {
                    send(session, state, outbound);
                    if (outbound.type().equals("GAME_ENDED")) {
                        synchronized (connections) {
                            if (state.flight == outbound.flight()) state.flight = null;
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException failure) {
            log.warn("WebSocket send failed ({})", failure.getClass().getSimpleName());
            disconnect(session, CloseStatus.SERVER_ERROR);
        } finally {
            if (ownsSending) {
                synchronized (connections) {
                    state.sending.set(false);
                    if (!state.outbox.isEmpty()) wake(session, state);
                    else if (state.transportClosed) sendingConnections.remove(session);
                    connections.notifyAll();
                }
            }
        }
    }

    int pendingSendTasks() { return senders.getQueue().size(); }
    int activeSendTasks() { return senders.getActiveCount(); }
    int pendingMessages(WebSocketSession session) { return state(session).outbox.size(); }
    boolean sendersTerminated() { return senders.isTerminated(); }
    boolean senderIdle(WebSocketSession session) {
        synchronized (connections) {
            return state(session).outbox.isEmpty() && !state(session).sending.get();
        }
    }

    void awaitDrained(long timeoutMillis) {
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        synchronized (connections) {
            while (sendingConnections.values().stream().anyMatch(state -> state.sending.get() || !state.outbox.isEmpty())) {
                long remaining = until - System.nanoTime();
                if (remaining <= 0) return;
                try {
                    TimeUnit.NANOSECONDS.timedWait(connections, remaining);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    @PreDestroy
    @Override
    public void close() {
        synchronized (connections) {
            if (stopping) return;
            stopping = true;
            for (var entry : List.copyOf(sendingConnections.entrySet())) {
                enqueueClose(entry.getKey(), entry.getValue(), CloseStatus.GOING_AWAY);
            }
        }
        senders.shutdown();
        try {
            if (!senders.awaitTermination(5, TimeUnit.SECONDS)) {
                senders.shutdownNow();
                if (!senders.awaitTermination(1, TimeUnit.SECONDS))
                    log.warn("WebSocket sender shutdown timed out; transport did not return");
            }
        } catch (InterruptedException interrupted) {
            senders.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @Scheduled(fixedDelay = 1000)
    public void cleanExpiredRooms() {
        synchronized (connections) {
            Instant now = clock.instant();
            for (var entry : List.copyOf(sendingConnections.entrySet())) {
                var session = entry.getKey();
                var state = entry.getValue();
                if (state.closing || !connections.isCurrent(state.binding.player().playerId(), session)) continue;
                if (connections.battleAccess(state.binding.player().playerId(), session, now) != state.binding) {
                    enqueueClose(session, state, CloseStatus.POLICY_VIOLATION);
                } else if (!now.isBefore(state.lastActivity.plusMillis(RoomManager.HEARTBEAT_TIMEOUT_MS))) {
                    enqueueClose(session, state, HEARTBEAT_TIMEOUT);
                }
            }
            expireRooms();
        }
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
            if (state != null) {
                state.closing = true;
                state.transportClosed = true;
                state.outbox.clear();
                if (state.flight != null) state.flight.ended = true;
                if (!state.sending.get()) sendingConnections.remove(session);
            }
            if (state != null) {
                detach(session, state);
                connections.remove(state.binding.player().playerId(), session);
            }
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
        private final ArrayBlockingQueue<Outbound> outbox = new ArrayBlockingQueue<>(MAX_PENDING_MESSAGES);
        private final AtomicBoolean sending = new AtomicBoolean();
        private boolean closing;
        private boolean transportClosed;
        private Flight flight;
        private final ConnectionRegistry.Binding binding;
        private Instant lastActivity;
        private long lastClientSeq;
        private long serverSeq;

        private ConnectionState(ConnectionRegistry.Binding binding) {
            this.binding = binding;
        }
    }

    private static final class Flight {
        final RoomManager.MatchDelivery context;
        final ConnectionRegistry.Binding binding;
        long lastTick;
        boolean ended;

        Flight(RoomManager.MatchDelivery context, ConnectionRegistry.Binding binding) {
            this.context = context;
            this.binding = binding;
        }
    }

    private record Deferred(String type, String roomId, long seq, ConnectionRegistry.Binding binding, RoomMatch match) { }
    private record Outbound(String type, String roomId, Long tick, ObjectNode payload,
            CloseStatus closeStatus, Flight flight, boolean baseline) {
        Outbound(String type, String roomId, Long tick, ObjectNode payload, CloseStatus closeStatus, Flight flight) {
            this(type, roomId, tick, payload, closeStatus, flight, false);
        }
    }
}
