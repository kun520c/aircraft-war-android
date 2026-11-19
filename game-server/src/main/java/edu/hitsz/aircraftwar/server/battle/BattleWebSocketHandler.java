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
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import org.springframework.context.SmartLifecycle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class BattleWebSocketHandler extends TextWebSocketHandler implements AutoCloseable, SmartLifecycle {

    public static final int MAX_TEXT_BYTES = 4096;
    static final int MAX_PENDING_MESSAGES = ConnectionOutbox.CAPACITY;
    static final int MAX_CONNECTIONS = 128;
    private static final Logger log = LoggerFactory.getLogger(BattleWebSocketHandler.class);
    private static final CloseStatus SEND_QUEUE_FULL = ConnectionOutbox.OVERLOADED;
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
    private final Thread.Builder.OfPlatform writers = Thread.ofPlatform().daemon(true)
            .name("battle-writer-", 1).stackSize(512 * 1024);
    private int peakWriters;
    // Includes retired connections until their last in-flight send has returned.
    private final Map<WebSocketSession, ConnectionState> sendingConnections = new IdentityHashMap<>();
    private volatile boolean stopping;

    public BattleWebSocketHandler(ConnectionRegistry connections, ObjectMapper json, Clock clock, RoomManager rooms,
            SessionRegistry authorization, RoomMatchService matches) {
        this.connections = connections;
        this.json = json;
        this.clock = clock;
        this.rooms = rooms;
        this.authorization = authorization;
        this.matches = matches;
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
        synchronized (connections) {
            if (state(session) != null) return; // Duplicate callback on the same physical transport.
            if (!stopping && sendingConnections.size() < MAX_CONNECTIONS) {
                state.writer = writers.unstarted(() -> drain(state));
                session.getAttributes().put(STATE_KEY, state);
                sendingConnections.put(session, state);
                peakWriters = Math.max(peakWriters, sendingConnections.size());
            }
        }
        if (state.writer == null) {
            ConnectionRegistry.close(session, SEND_QUEUE_FULL);
            return;
        }
        try {
            state.writer.start();
        } catch (RuntimeException | OutOfMemoryError failure) {
            synchronized (connections) {
                sendingConnections.remove(session);
                connections.notifyAll();
            }
            ConnectionRegistry.close(session, SEND_QUEUE_FULL);
            return;
        }
        WebSocketSession previous = null;
        CloseStatus refusal = null;
        Runnable afterCommit = null;
        synchronized (connections) {
            synchronized (rooms) {
                try {
                    expireRooms();
                    if (stopping || state.box().closed() || !session.isOpen()) {
                        refusal = CloseStatus.GOING_AWAY;
                    } else {
                        var now = clock.instant();
                        authorization.requireCurrent(player);
                        var activity = previousActivity(player, session, now);
                        state.lastActivity = activity == null ? now : activity;
                        afterCommit = rooms.prepareArrival(player, activity != null, now);
                        previous = connections.replace(binding);
                        initialState(state, rooms.connected(binding, activity != null));
                    }
                } catch (AuthFailure invalid) {
                    refusal = CloseStatus.POLICY_VIOLATION;
                } catch (RuntimeException failure) {
                    log.warn("Initial battle state failed ({})", failure.getClass().getSimpleName());
                    refusal = CloseStatus.SERVER_ERROR;
                }
                if (refusal != null) enqueueClose(state, refusal);
            }
        }
        if (afterCommit != null) afterCommit.run();
        if (previous != null && previous != session) requestClose(previous, ConnectionRegistry.REPLACED);
        if (refusal != null) disconnect(state, refusal);
        else if (!session.isOpen()) afterConnectionClosed(session, CloseStatus.NORMAL);
    }

    /** A live socket transfers its heartbeat as well as control. An already lost transport starts an outage. */
    private Instant previousActivity(AuthenticatedPlayer player, WebSocketSession incoming, Instant now) {
        var previous = connections.binding(player.playerId());
        if (previous == null || previous.player() != player || previous.session() == incoming) return null;
        var prior = state(previous.session());
        if (prior == null) return null;
        if (!previous.session().isOpen()) detach(prior);
        else if (!now.isBefore(prior.lastActivity.plusMillis(RoomManager.HEARTBEAT_TIMEOUT_MS))) {
            enqueueClose(prior, HEARTBEAT_TIMEOUT);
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
            if (connections.isCurrent(state.binding.player().playerId(), session) && !stopping && session.isOpen() && !state.box().closed()) {
                expireRooms();
                if (connections.battleAccess(state.binding.player().playerId(), session, clock.instant()) != state.binding) {
                    throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
                }
                if (oversized) enqueueClose(state, CloseStatus.TOO_BIG_TO_PROCESS);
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
            if (connections.isCurrent(state.binding.player().playerId(), session) && !state.box().closed()) {
                sendError(state, code, "请重新认证并建立连接", safeSequence(request));
                enqueueClose(state, closeStatus);
            }
        }
    }

    private Deferred processMessage(WebSocketSession session, ConnectionState state, JsonNode request) {
        Long requestSeq = safeSequence(request);
        if (!validEnvelope(request) || requestSeq == null) {
            sendError(state, "INVALID_INPUT", "消息信封或序号无效", requestSeq);
            return null;
        }
        if (!request.path("version").canConvertToInt() || request.path("version").intValue() != 1) {
            sendError(state, "UNSUPPORTED_VERSION", "仅支持协议版本 1", requestSeq);
            enqueueClose(state, CloseStatus.POLICY_VIOLATION);
            return null;
        }
        if (requestSeq <= state.lastClientSeq) {
            sendError(state, "STALE_SEQ", "消息序号已处理或过期", requestSeq);
            return null;
        }
        if (state.lastClientSeq == 0 && requestSeq != 1) {
            sendError(state, "INVALID_INPUT", "新连接的序号必须从 1 开始", requestSeq);
            return null;
        }

        // 合法信封占用序号，即使业务类型尚未支持，也不能反复重放同一请求。
        state.lastClientSeq = requestSeq;
        try {
            Deferred deferred = processBusiness(session, state, request, requestSeq);
            if (deferred == null) recordActivity(state);
            return deferred;
        } catch (RoomManager.RoomException invalid) {
            sendError(state, invalid.code, invalid.getMessage(), requestSeq);
        }
        return null;
    }

    // A deferred START/LEAVE counts only after its final admission, just like a synchronous command.
    private void recordActivity(ConnectionState state) {
        var binding = state.binding;
        Instant now = clock.instant();
        if (!state.box().closed() && connections.battleAccess(binding.player().playerId(), binding.session(), now) == binding) {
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
                enqueue(state, new BattleFrame.Control("PONG", null, Map.of("requestSeq", requestSeq, "serverTimeMs", clock.millis())));
            }
            case "CREATE_ROOM" -> {
                require(roomId == null && payload.size() == 1 && payload.path("difficulty").isTextual(),
                        "CREATE_ROOM 需要 null roomId 和 difficulty 字符串");
                // Final admission after cleanup and payload validation; expiry does not cancel an admitted call.
                requireUnexpired(state.binding.player().expiresAt());
                broadcast(rooms.create(state.binding.player(), payload.path("difficulty").asText()), session);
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
                    broadcast(rooms.ready(playerId, session, roomId, payload.path("ready").booleanValue()), session);
                } else {
                    require(payload.isEmpty(), "此消息的 payload 必须为空对象");
                    requireUnexpired(state.binding.player().expiresAt());
                    switch (type) {
                        case "JOIN_ROOM" -> broadcast(rooms.join(state.binding.player(), roomId), session);
                        case "LEAVE_ROOM" -> {
                            RoomMatch match = rooms.currentMatch(roomId);
                            if (match != null) {
                                var binding = connections.battleAccess(playerId, session, clock.instant());
                                rooms.requireParticipant(match, binding);
                                return new Deferred(type, roomId, requestSeq, binding, match);
                            }
                            broadcast(rooms.leave(playerId, session, roomId), session);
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
            enqueue(state, end == null ? new BattleFrame.Control("IDLE", null, Map.of()) : end);
            return;
        }
        broadcast(update, session);
        var match = rooms.currentMatch(update.roomId());
        if (match != null) {
            enqueue(state, new BattleFrame.Started(update.roomId(), match.loop.matchId));
            enqueue(state, new BattleFrame.Snapshot(update.roomId(), match.settledWorld, true));
        }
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
                if (connections.isCurrent(state.binding.player().playerId(), session) && !state.box().closed())
                    sendError(state, invalid.code, invalid.getMessage(), command.seq());
            }
        } catch (RejectedExecutionException busy) {
            synchronized (connections) {
                if (connections.isCurrent(state.binding.player().playerId(), session) && !state.box().closed())
                    sendError(state, "SERVER_BUSY", "战斗服务容量暂满", command.seq());
            }
        } catch (AuthFailure authorizationFailure) {
            throw authorizationFailure;
        } catch (RuntimeException failure) {
            log.warn("Battle command failed ({})", failure.getClass().getSimpleName());
            synchronized (connections) {
                if (connections.isCurrent(state.binding.player().playerId(), session) && !state.box().closed()) {
                    sendError(state, "INTERNAL_ERROR", "战斗服务执行失败", command.seq());
                    enqueueClose(state, CloseStatus.SERVER_ERROR);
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

    private void sendError(ConnectionState state, String code, String message,
            Long requestSeq) {
        enqueue(state, new BattleFrame.Control("ERROR", null, new ProtocolError(code, message, requestSeq)));
    }

    private record ProtocolError(String code, String message, Long requestSeq) { }

    private void send(ConnectionState state, BattleFrame item) throws IOException {
        BattleNetworkDto.Frame frame;
        try {
            frame = BattleNetworkDto.project(item);
        } catch (RuntimeException invalidWorld) {
            if (item instanceof BattleFrame.Snapshot snapshot) {
                log.warn("Cannot project accepted world for match {}", snapshot.matchId());
                matches.projectionFailed(state.binding, item.roomId(), snapshot.matchId());
                return;
            }
            throw invalidWorld;
        }
        if (state.serverSeq == MAX_SAFE_INTEGER) {
            disconnect(state, CloseStatus.POLICY_VIOLATION);
            return;
        }
        ObjectNode response = json.createObjectNode();
        response.put("version", 1);
        response.put("type", frame.type());
        response.put("roomId", item.roomId());
        response.putNull("playerId");
        response.put("seq", ++state.serverSeq);
        response.put("tick", frame.tick());
        response.set("payload", json.valueToTree(frame.payload()));
        state.binding.session().sendMessage(new TextMessage(json.writeValueAsString(response)));
    }

    @org.springframework.context.event.EventListener
    void broadcast(RoomManager.Update update) {
        broadcast(update, null);
    }

    private void broadcast(RoomManager.Update update, WebSocketSession admitted) {
        if (update == null) return;
        var frame = new BattleFrame.Control("ROOM_STATE", update.roomId(), update.state());
        for (var socket : update.recipients()) {
            var state = state(socket);
            if (state != null && connections.binding(state.binding.player().playerId()) == state.binding
                    && (socket == admitted || clock.instant().isBefore(state.binding.player().expiresAt()))) {
                enqueue(state, frame);
            }
        }
    }

    private void enqueue(ConnectionState state, BattleFrame frame) {
        state.box().offer(frame);
        if (state.box().closed()) detach(state);
    }

    private void enqueueClose(ConnectionState state, CloseStatus status) {
        state.box().close(status, status.equals(CloseStatus.POLICY_VIOLATION));
        detach(state);
    }

    private void detach(ConnectionState state) {
        var binding = state.binding;
        var id = binding.player().playerId();
        if (connections.binding(id) == binding && connections.invalidateBattleAccess(id, binding.session())) {
            broadcast(rooms.disconnected(id));
        }
    }

    private void requestClose(WebSocketSession session, CloseStatus status) {
        var state = state(session);
        if (state == null) ConnectionRegistry.close(session, status);
        else synchronized (connections) { enqueueClose(state, status); }
    }

    private void drain(ConnectionState state) {
        var binding = state.binding;
        var socket = binding.session();
        try {
            while (true) {
                state.box().awaitWork();
                BattleFrame item;
                synchronized (connections) {
                    item = state.box().poll();
                    if (item == null) {
                        if (state.box().closed()) break;
                        continue;
                    }
                    var current = connections.binding(binding.player().playerId());
                    if (current == null || current.session() != socket) continue;
                    boolean control = item instanceof BattleFrame.Control message
                            && (message.type().equals("ERROR") || message.type().equals("PONG"));
                    if (!control && current != binding) continue;
                    if (!socket.isOpen()) {
                        afterConnectionClosed(socket, CloseStatus.NORMAL);
                        continue;
                    }
                    if (!control && !(item instanceof BattleFrame.Control message && message.type().equals("ROOM_STATE"))
                            && !clock.instant().isBefore(binding.player().expiresAt())) {
                        enqueueClose(state, CloseStatus.POLICY_VIOLATION);
                        continue;
                    }
                    state.writing = true;
                }
                try {
                    send(state, item);
                } finally {
                    synchronized (connections) {
                        state.writing = false;
                        if (stopping) connections.notifyAll();
                    }
                }
            }
            if (!state.transportClosed) disconnect(state, state.box().closeStatus());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            disconnect(state, CloseStatus.GOING_AWAY);
        } catch (IOException | RuntimeException failure) {
            log.warn("WebSocket writer failed ({})", failure.getClass().getSimpleName());
            disconnect(state, CloseStatus.SERVER_ERROR);
        } finally {
            synchronized (connections) {
                sendingConnections.remove(socket, state);
                connections.notifyAll();
            }
        }
    }

    int writerCount() { synchronized (connections) { return sendingConnections.size(); } }
    int peakWriters() { synchronized (connections) { return peakWriters; } }
    int pendingMessages(WebSocketSession session) { return state(session).box().size(); }
    boolean senderIdle(WebSocketSession session) {
        synchronized (connections) {
            var state = state(session);
            return state == null || (!state.writing && state.box().size() == 0
                    && (!state.box().closed() || !sendingConnections.containsKey(session)));
        }
    }

    private void waitUntil(long deadline, boolean exiting) throws InterruptedException {
        synchronized (connections) {
            while (exiting ? !sendingConnections.isEmpty() : sendingConnections.values().stream()
                    .anyMatch(state -> state.writing || state.box().size() > 0)) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) return;
                TimeUnit.NANOSECONDS.timedWait(connections, remaining);
            }
        }
    }

    @Override public void start() { }
    @Override public boolean isRunning() { return !stopping; }
    @Override public int getPhase() { return Integer.MAX_VALUE; }
    @Override public void stop() { close(); }

    @PreDestroy
    @Override public void close() {
        long start = System.nanoTime();
        long deadline = start + TimeUnit.SECONDS.toNanos(5);
        synchronized (connections) {
            if (stopping) return;
            stopping = true;
            rooms.stopAdmission();
        }
        matches.close();
        try {
            waitUntil(start + TimeUnit.MILLISECONDS.toNanos(2500), false);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        List<ConnectionState> blocked = new ArrayList<>();
        synchronized (connections) {
            for (var state : sendingConnections.values()) {
                enqueueClose(state, CloseStatus.GOING_AWAY);
                if (state.writing) blocked.add(state);
            }
        }
        // At most one shutdown closer per admitted writer. A stalled close cannot consume the caller's budget.
        List<Thread> closers = new ArrayList<>(blocked.size());
        for (var state : blocked) {
            state.writer.interrupt();
            closers.add(Thread.ofVirtual().name("battle-shutdown-close").start(() -> disconnect(state, CloseStatus.GOING_AWAY)));
        }
        try {
            waitUntil(deadline, true);
            for (var closer : closers) {
                long left = deadline - System.nanoTime();
                if (left > 0) TimeUnit.NANOSECONDS.timedJoin(closer, left);
            }
            if (!matches.awaitStopped(deadline) || writerCount() > 0 || closers.stream().anyMatch(Thread::isAlive)) {
                log.warn("Battle shutdown deadline reached, {} writer slots still occupied", writerCount());
            }
        } catch (InterruptedException interrupted) {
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
                if (state.box().closed() || !connections.isCurrent(state.binding.player().playerId(), session)) continue;
                if (connections.battleAccess(state.binding.player().playerId(), session, now) != state.binding) {
                    enqueueClose(state, CloseStatus.POLICY_VIOLATION);
                } else if (!now.isBefore(state.lastActivity.plusMillis(RoomManager.HEARTBEAT_TIMEOUT_MS))) {
                    enqueueClose(state, HEARTBEAT_TIMEOUT);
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
        var state = state(session);
        if (state == null) return;
        synchronized (connections) {
            state.transportClosed = true;
            state.box().close(status, false);
            detach(state);
            var id = state.binding.player().playerId();
            var current = connections.binding(id);
            if (current != null && current.player() == null) connections.remove(id, session);
        }
    }

    @Override public void handleTransportError(WebSocketSession session, Throwable exception) {
        var state = state(session);
        if (state != null) disconnect(state, CloseStatus.SERVER_ERROR);
        else ConnectionRegistry.close(session, CloseStatus.SERVER_ERROR);
    }

    private void disconnect(ConnectionState state, CloseStatus status) {
        var binding = state.binding;
        synchronized (connections) {
            var current = connections.binding(binding.player().playerId());
            if (current != null && current.session() == binding.session() && current != binding && current.player() != null) return;
        }
        afterConnectionClosed(binding.session(), status);
        if (state.physicalClose.compareAndSet(false, true)) ConnectionRegistry.close(binding.session(), status);
    }

    private ConnectionState state(WebSocketSession session) {
        return (ConnectionState) session.getAttributes().get(STATE_KEY);
    }

    private static final class ConnectionState {
        final ConnectionRegistry.Binding binding;
        final AtomicBoolean physicalClose = new AtomicBoolean();
        Thread writer;
        boolean writing;
        volatile boolean transportClosed;
        Instant lastActivity;
        long lastClientSeq;
        long serverSeq;

        ConnectionState(ConnectionRegistry.Binding binding) { this.binding = binding; }
        ConnectionOutbox box() { return binding.outbox(); }
    }

    private record Deferred(String type, String roomId, long seq, ConnectionRegistry.Binding binding, RoomMatch match) { }
}
