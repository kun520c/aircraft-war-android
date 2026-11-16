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
import org.springframework.dao.DataAccessException;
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
    private final AuthTransactions authorization;
    private final RoomMatchService matches;
    private final ThreadPoolExecutor senders;
    // Includes retired connections until their last in-flight send has returned.
    private final Map<WebSocketSession, ConnectionState> sendingConnections = new IdentityHashMap<>();
    private boolean stopping;

    public BattleWebSocketHandler(ConnectionRegistry connections, ObjectMapper json, Clock clock, RoomManager rooms,
            AuthTransactions authorization, RoomMatchService matches) {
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
        ConnectionState state = new ConnectionState(player);
        session.getAttributes().put(STATE_KEY, state);
        boolean admitted;
        synchronized (connections) {
            admitted = !stopping && sendingConnections.size() < MAX_CONNECTIONS;
            if (admitted) sendingConnections.put(session, state);
            else {
                state.closing = true;
                state.transportClosed = true;
            }
        }
        if (!admitted) {
            ConnectionRegistry.close(session, SEND_QUEUE_FULL);
            return;
        }
        WebSocketSession[] previous = new WebSocketSession[1];
        try {
            // A handshake may have authenticated before logout/refresh/new login. Recheck before replacement.
            authorization.withActiveAccess(player, deadline -> {
                synchronized (connections) {
                    if (stopping || state.closing) throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
                    requireUnexpired(deadline);
                    expireRooms();
                    requireUnexpired(deadline);
                    previous[0] = connections.replace(player, session, deadline);
                    state.binding = connections.battleAccess(player.playerId(), session, clock.instant());
                    state.lastActivity = clock.instant();
                    if (previous[0] != null && previous[0] != session) {
                        broadcast(rooms.disconnected(player.playerId(), previous[0]));
                    }
                }
            });
        } catch (AuthFailure invalid) {
            requestClose(session, CloseStatus.POLICY_VIOLATION);
            return;
        } catch (DataAccessException unavailable) {
            requestClose(session, CloseStatus.SERVER_ERROR);
            return;
        }
        if (previous[0] != null && previous[0] != session) {
            requestClose(previous[0], ConnectionRegistry.REPLACED);
        }
        if (!session.isOpen()) {
            afterConnectionClosed(session, CloseStatus.NORMAL);
        }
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
            case "CREATE_ROOM", "JOIN_ROOM", "READY", "LEAVE_ROOM", "RESUME", "START_GAME" -> true;
            default -> false;
        };
        if (connections.find(state.player.playerId()) != session) {
            requestClose(session, ConnectionRegistry.REPLACED);
            return;
        }
        Deferred[] claimed = new Deferred[1];
        try {
            if (protectedCommand) {
                // Lock order: player stripe -> DB read completes -> registry -> room. No DB I/O in monitors.
                authorization.withActiveAccess(state.player,
                        deadline -> claimed[0] = processCurrent(session, state, parsed, oversized, deadline));
            } else {
                claimed[0] = processCurrent(session, state, parsed, oversized, null);
            }
            // A claimed command carries its original Binding and seq. The service revalidates atomically.
            if (claimed[0] != null) executeDeferred(session, state, claimed[0]);
        } catch (AuthFailure invalid) {
            rejectAuthorization(session, state, parsed, "UNAUTHENTICATED", CloseStatus.POLICY_VIOLATION);
        } catch (DataAccessException unavailable) {
            rejectAuthorization(session, state, parsed, "AUTH_SERVICE_UNAVAILABLE", CloseStatus.SERVER_ERROR);
        }
        if (!connections.isCurrent(state.player.playerId(), session)) {
            requestClose(session, ConnectionRegistry.REPLACED);
        }
    }

    private Deferred processCurrent(WebSocketSession session, ConnectionState state, JsonNode request,
            boolean oversized, java.time.Instant deadline) {
        synchronized (connections) {
            if (connections.isCurrent(state.player.playerId(), session) && session.isOpen() && !state.closing) {
                // Waiting for another player's short room operation must not extend this credential's lifetime.
                if (deadline != null) requireUnexpired(deadline);
                expireRooms();
                if (oversized) enqueueClose(session, state, CloseStatus.TOO_BIG_TO_PROCESS);
                else return processMessage(session, state, request, deadline);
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
            if (connections.isCurrent(state.player.playerId(), session) && !state.closing) {
                sendError(session, state, code, "请重新认证并建立连接", safeSequence(request));
                // Detach immediately, even if a slow transport delays the close frame. Keep WAITING grace rules.
                enqueueClose(session, state, closeStatus);
                broadcast(rooms.disconnected(state.player.playerId(), session));
            }
        }
    }

    private Deferred processMessage(WebSocketSession session, ConnectionState state, JsonNode request,
            java.time.Instant deadline) {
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
            Deferred deferred = processBusiness(session, state, request, requestSeq, deadline);
            // Only a valid, accepted application message with current memory authorization renews activity.
            // A PONG never substitutes for the DB proof used by handshake/RESUME.
            if (connections.battleAccess(state.player.playerId(), session, clock.instant()) == state.binding
                    && state.binding != null && !state.closing) state.lastActivity = clock.instant();
            return deferred;
        } catch (RoomManager.RoomException invalid) {
            sendError(session, state, invalid.code, invalid.getMessage(), requestSeq);
        }
        return null;
    }

    private Deferred processBusiness(WebSocketSession session, ConnectionState state, JsonNode request, long requestSeq,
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
            case "START_GAME" -> {
                requireRoomId(roomId);
                require(payload.isEmpty(), "START_GAME 的 payload 必须为空对象");
                requireUnexpired(deadline);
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
                    input = PlayerInput.move(roomId, matchId, playerId, session, requestSeq,
                            payload.path("axisX").doubleValue(), payload.path("axisY").doubleValue());
                } else {
                    require(payload.size() == 2 && payload.path("action").isTextual()
                            && payload.path("action").textValue().equals("DASH"), "ACTION_INPUT 只接受 matchId 和 DASH");
                    input = PlayerInput.dash(roomId, matchId, playerId, session, requestSeq);
                }
                RoomMatch match = rooms.currentMatch(roomId);
                if (match == null) throw RoomManager.error("INVALID_STATE", "没有运行中的对局");
                match.loop.submit(input);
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
                        case "LEAVE_ROOM" -> {
                            RoomMatch match = rooms.currentMatch(roomId);
                            if (match != null) {
                                var binding = connections.battleAccess(playerId, session, clock.instant());
                                rooms.requireParticipant(match, binding, connections);
                                return new Deferred(type, roomId, requestSeq, binding, match);
                            }
                            broadcast(rooms.leave(playerId, session, roomId));
                        }
                        case "RESUME" -> resume(session, state, roomId);
                        default -> throw new IllegalStateException("Unexpected room command");
                    }
                }
            }
            default -> throw RoomManager.error("INVALID_INPUT", "消息类型未知或尚未实现");
        }
        return null;
    }

    private void resume(WebSocketSession session, ConnectionState state, String roomId) {
        synchronized (rooms) {
            if (rooms.isWaiting(roomId)) {
                broadcast(rooms.resume(state.player.playerId(), session, roomId));
                return;
            }
            var binding = connections.battleAccess(state.player.playerId(), session, clock.instant());
            if (binding == null || binding != state.binding) throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
            if (rooms.currentMatch(roomId) == null) {
                MatchEvent.Ended ended = rooms.resumeResult(state.player, roomId);
                Flight flight = installFlight(state,
                        new RoomManager.MatchDelivery(roomId, ended.matchId(), List.of(binding)), binding);
                flight.ended = true;
                var frame = BattleNetworkDto.from(ended, json);
                offerCritical(session, state, new Outbound(frame.type(), roomId, frame.tick(), frame.payload(), null, flight));
                return;
            }
            if (state.outbox.remainingCapacity() < 3) {
                throw RoomManager.error("SERVER_BUSY", "发送队列暂满，请用下一序号重试恢复");
            }
            var recovery = rooms.resumeBattle(binding, roomId, connections);
            Flight flight = installFlight(state, recovery.context(), binding);
            flight.lastTick = recovery.snapshot().tick();
            // This small immutable projection/queue commit shares the room lifecycle boundary; no I/O or world read.
            broadcast(recovery.room(), session, flight);
            var started = BattleNetworkDto.from(recovery.started(), json);
            offerCritical(session, state, new Outbound(started.type(), roomId, started.tick(), started.payload(), null, flight));
            var snapshot = BattleNetworkDto.from(recovery.snapshot(), json);
            offerCritical(session, state, new Outbound(snapshot.type(), roomId, snapshot.tick(), snapshot.payload(), null, flight, true));
        }
    }

    private Flight installFlight(ConnectionState state, RoomManager.MatchDelivery context, ConnectionRegistry.Binding binding) {
        if (state.flight != null) {
            state.flight.ended = true;
            Flight previous = state.flight;
            state.outbox.removeIf(item -> item.flight() == previous);
        }
        Flight flight = new Flight(context, binding);
        state.flight = flight;
        return flight;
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
        } catch (RoomManager.RoomException invalid) {
            synchronized (connections) {
                if (connections.isCurrent(state.player.playerId(), session) && !state.closing)
                    sendError(session, state, invalid.code, invalid.getMessage(), command.seq());
            }
        } catch (RejectedExecutionException busy) {
            synchronized (connections) {
                if (connections.isCurrent(state.player.playerId(), session) && !state.closing)
                    sendError(session, state, "SERVER_BUSY", "战斗服务容量暂满", command.seq());
            }
        } catch (AuthFailure | DataAccessException authorizationFailure) {
            throw authorizationFailure;
        } catch (RuntimeException failure) {
            log.warn("Battle command failed ({})", failure.getClass().getSimpleName());
            synchronized (connections) {
                if (connections.isCurrent(state.player.playerId(), session) && !state.closing) {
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

    private void broadcast(RoomManager.Update update) {
        broadcast(update, null, null);
    }

    private void broadcast(RoomManager.Update update, WebSocketSession recovering, Flight recoveryFlight) {
        if (update == null) {
            return;
        }
        ObjectNode payload = json.valueToTree(update.state());
        for (WebSocketSession recipient : update.recipients()) {
            ConnectionState state = state(recipient);
            if (state != null && !state.closing) {
                if (recipient == recovering) {
                    offerCritical(recipient, state,
                            new Outbound("ROOM_STATE", update.roomId(), null, payload, null, recoveryFlight));
                } else {
                    enqueue(recipient, state, "ROOM_STATE", update.roomId(), payload);
                }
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
        return binding.session().isOpen() && connections.battleAccess(binding.player().playerId(),
                binding.session(), clock.instant()) == binding;
    }

    private void closeInvalidBinding(WebSocketSession session, ConnectionState state) {
        // Close a revoked/expired original connection; never close a newer valid Binding for an old event.
        if (connections.isCurrent(state.player.playerId(), session)
                && connections.battleAccess(state.player.playerId(), session, clock.instant()) == null) {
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
        connections.invalidateBattleAccess(state.player.playerId(), session);
        if (state.flight != null) state.flight.ended = true;
        state.outbox.removeIf(item -> item.flight() != null);
        Outbound close = new Outbound(null, null, null, null, status, null);
        if (!state.outbox.offer(close)) {
            state.outbox.clear();
            state.outbox.add(close);
        }
        // Revoke logical membership immediately, before a possibly blocked transport can complete.
        broadcast(rooms.disconnected(state.player.playerId(), session));
        wake(session, state);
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
                        if (state.transportClosed || !connections.isCurrent(state.player.playerId(), session)) continue;
                        if (!session.isOpen()) {
                            afterConnectionClosed(session, CloseStatus.NORMAL);
                            continue;
                        }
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
                if (state.closing || state.binding == null || !connections.isCurrent(state.player.playerId(), session)) continue;
                if (connections.battleAccess(state.player.playerId(), session, now) != state.binding) {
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
            if (state != null && connections.remove(state.player.playerId(), session)) {
                broadcast(rooms.disconnected(state.player.playerId(), session));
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
        private final AuthenticatedPlayer player;
        private final ArrayBlockingQueue<Outbound> outbox = new ArrayBlockingQueue<>(MAX_PENDING_MESSAGES);
        private final AtomicBoolean sending = new AtomicBoolean();
        private boolean closing;
        private boolean transportClosed;
        private Flight flight;
        private ConnectionRegistry.Binding binding;
        private Instant lastActivity;
        private long lastClientSeq;
        private long serverSeq;

        private ConnectionState(AuthenticatedPlayer player) {
            this.player = player;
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
