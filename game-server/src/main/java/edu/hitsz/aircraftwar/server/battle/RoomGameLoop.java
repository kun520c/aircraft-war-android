package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.JoystickDirection;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.world.SharedWorldView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import org.springframework.web.socket.WebSocketSession;

/**
 * Owns one match's world. Each due tick commits a bounded input batch, then moves and copies
 * the world under the same room execution right. The caller supplies scheduling.
 */
final class RoomGameLoop {
    static final int TICK_MILLIS = SharedWorld.STEP_MILLIS;
    static final int QUEUE_CAPACITY = 128;
    static final int MAX_INPUTS_PER_TICK = 32;
    static final int MAX_INPUTS_PER_SECOND = 100;
    static final long INPUT_TTL_MILLIS = 1_000;
    static final long CONTROL_TIMEOUT_MILLIS = 250;
    private static final long TICK_NANOS = TICK_MILLIS * 1_000_000L;
    private static final long INPUT_TTL_NANOS = INPUT_TTL_MILLIS * 1_000_000L;
    private static final long CONTROL_TIMEOUT_NANOS = CONTROL_TIMEOUT_MILLIS * 1_000_000L;
    private static final long SECOND_NANOS = 1_000_000_000L;

    final String roomId;
    final String matchId;
    private final RoomManager rooms;
    private final ConnectionRegistry connections;
    private final LongSupplier nanoTime;
    private final SharedWorld world;
    private final SharedWorldView initialWorld;
    private final List<UUID> playerIds;
    private final ArrayBlockingQueue<QueuedInput> inputs = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    // Matches have two members. Admission and adopted controls are protected by the RoomManager monitor.
    private final Map<UUID, Admission> admissions = new HashMap<>();
    private final Map<UUID, Control> controls = new HashMap<>();
    private final AtomicBoolean ticking = new AtomicBoolean();
    private volatile boolean stopped;
    private volatile long tick;
    private long lastTickNanos;

    // On publication the world is exclusively owned here. No scheduling or publication in this constructor.
    RoomGameLoop(RoomManager rooms, ConnectionRegistry connections, String roomId, String matchId,
            LongSupplier nanoTime, SharedWorld world) {
        this.rooms = rooms;
        this.connections = connections;
        this.roomId = roomId;
        this.matchId = matchId;
        this.nanoTime = nanoTime;
        this.world = world;
        this.initialWorld = world.snapshot();
        this.playerIds = world.getPlayerIds();
        if (!matchId.equals(world.getMatchId())) {
            throw new IllegalArgumentException("World belongs to a different match");
        }
    }

    boolean matches(String expectedRoomId, List<UUID> expectedPlayers) {
        return roomId.equals(expectedRoomId) && playerIds.equals(expectedPlayers);
    }

    SharedWorldView initialWorld() { return initialWorld; }

    // Non-blocking under business monitors: no lock inversion with a tick waiting for those monitors.
    boolean beginRecovery(long settledTick) {
        if (!ticking.compareAndSet(false, true)) return false;
        if (tick != settledTick) {
            ticking.set(false);
            return false;
        }
        return true;
    }

    void endRecovery() { ticking.set(false); }

    void detach(UUID playerId) {
        if (!Thread.holdsLock(rooms)) throw new IllegalStateException("RoomManager monitor required");
        inputs.removeIf(queued -> queued.input().playerId().equals(playerId));
        admissions.remove(playerId);
        controls.remove(playerId);
    }

    void startAt(long now) {
        lastTickNanos = now;
    }

    void submit(PlayerInput input) {
        // 顺序与 Handler 相同；不等待 tick 执行权，offer 也不等待队列腾出位置。
        synchronized (connections) {
            synchronized (rooms) {
                if (stopped || !rooms.isCurrentLoop(this)) {
                    throw RoomManager.error("INVALID_STATE", "房间输入循环已停止");
                }
                if (input == null) {
                    throw RoomManager.error("INVALID_INPUT", "输入不能为空");
                }
                if (!roomId.equals(input.roomId()) || !matchId.equals(input.matchId())) {
                    throw RoomManager.error("INVALID_STATE", "输入不属于当前房间或对局");
                }
                long now = nanoTime.getAsLong();
                Instant accessTime = rooms.controlTime();
                if (!rooms.participantsEligible(this, connections, accessTime)) {
                    throw RoomManager.error("INVALID_STATE", "对局参与资格已失效");
                }
                ConnectionRegistry.Binding binding = currentAccess(input.playerId(), input.session(), accessTime);
                if (binding == null) {
                    throw RoomManager.error("INVALID_STATE", "输入成员或连接已失效");
                }
                Admission admission = admissions.get(input.playerId());
                if (admission == null || admission.session != input.session()) {
                    admission = new Admission(input.session(), now);
                    admissions.put(input.playerId(), admission);
                }
                if (input.seq() <= admission.lastSeq) {
                    throw RoomManager.error("STALE_SEQ", "此连接的输入序号已处理或过期");
                }
                // 不是第二套网络序号：只防内部重复提交同一原始 seq；不要求连续或从 1 开始。
                // Handler 仍负责整个连接的首序号、PING/大厅等所有消息的统一规则。
                admission.lastSeq = input.seq();
                if (now - admission.windowStartNanos >= SECOND_NANOS) {
                    admission.windowStartNanos = now;
                    admission.attempts = 0;
                }
                if (admission.attempts >= MAX_INPUTS_PER_SECOND) {
                    throw RoomManager.error("RATE_LIMITED", "本连接的玩家输入过于频繁");
                }
                admission.attempts++;
                if (!inputs.offer(new QueuedInput(input, binding, now))) {
                    // 满时拒绝最新请求，保留原 FIFO；不合并 MOVE，不覆盖 DASH。
                    throw RoomManager.error("INPUT_QUEUE_FULL", "房间输入队列已满");
                }
            }
        }
    }

    TickResult tickOnce() {
        if (!ticking.compareAndSet(false, true)) {
            return skipped(Status.BUSY);
        }
        try {
            // 在全局锁外取得调度到达时间；即使调用者晚到，也只尝试一次固定步。
            long arrivedAt = nanoTime.getAsLong();
            if (stopped) {
                return skipped(Status.STOPPED);
            }
            if (arrivedAt - lastTickNanos < TICK_NANOS) {
                return skipped(Status.NOT_DUE);
            }
            List<PlayerInput> consumed = new ArrayList<>();
            int discarded = 0;
            long delay;
            Map<UUID, Control> stepControls;
            Set<UUID> connectedPlayers;
            Map<UUID, JoystickDirection> stepDashes = new HashMap<>();
            synchronized (connections) {
                synchronized (rooms) {
                    if (stopped || !rooms.isCurrentLoop(this)) {
                        stop();
                        return skipped(Status.STOPPED);
                    }
                    // 等锁也可能耗时，队列 TTL 必须以真正消费时刻为准；它不是 B06 方向状态的有效期。
                    long now = nanoTime.getAsLong();
                    if (now - lastTickNanos < TICK_NANOS) {
                        return skipped(Status.NOT_DUE);
                    }
                    delay = now - lastTickNanos - TICK_NANOS;
                    Instant accessTime = rooms.controlTime();
                    if (!rooms.participantsEligible(this, connections, accessTime)) {
                        return skipped(Status.INELIGIBLE);
                    }
                    controls.entrySet().removeIf(entry ->
                            now - entry.getValue().enqueuedAtNanos() >= CONTROL_TIMEOUT_NANOS
                            || !validAccess(entry.getKey(), entry.getValue().binding(), accessTime));
                    for (int i = 0; i < MAX_INPUTS_PER_TICK; i++) {
                        QueuedInput queued = inputs.poll();
                        if (queued == null) {
                            break;
                        }
                        PlayerInput input = queued.input();
                        long age = now - queued.enqueuedAtNanos();
                        if (age >= INPUT_TTL_NANOS
                                || (input.type() == PlayerInput.Type.MOVE_INPUT && age >= CONTROL_TIMEOUT_NANOS)
                                || !validAccess(input.playerId(), queued.binding(), accessTime)) {
                            discarded++;
                            continue;
                        }
                        consumed.add(input);
                        if (input.type() == PlayerInput.Type.MOVE_INPUT) {
                            JoystickDirection direction = JoystickDirection.fromAxes(input.axisX(), input.axisY());
                            if (direction.isCentered()) {
                                controls.remove(input.playerId());
                            } else {
                                controls.put(input.playerId(), new Control(queued.binding(), direction,
                                        queued.enqueuedAtNanos()));
                            }
                        } else {
                            // Capture direction at this action's FIFO position, not the final MOVE.
                            Control prior = controls.get(input.playerId());
                            stepDashes.putIfAbsent(input.playerId(), prior == null
                                    ? JoystickDirection.fromAxes(0, 0) : prior.direction());
                        }
                    }
                    // Step cutoff. A later invalidation takes effect at the next cutoff. Finish prevents
                    // later cutoffs, and a scheduler must fence publication of any in-flight result.
                    stepControls = Map.copyOf(controls);
                    connectedPlayers = rooms.connectedPlayers(this);
                    lastTickNanos = now;
                }
            }
            Map<UUID, JoystickDirection> moves = new HashMap<>();
            for (UUID playerId : playerIds) {
                Control control = stepControls.get(playerId);
                if (control != null) {
                    moves.put(playerId, control.direction());
                }
            }
            world.step(moves, stepDashes, connectedPlayers);
            SharedWorldView snapshot = world.snapshot();
            tick++;
            return new TickResult(Status.ADVANCED, tick, List.copyOf(consumed), discarded, delay, snapshot);
        } finally {
            ticking.set(false);
        }
    }

    void stop() {
        synchronized (rooms) {
            stopped = true;
            inputs.clear();
            admissions.clear();
            controls.clear();
            // 无定时任务或专属线程需要取消。已取得执行权但未提交的 tick 会看到 stopped。
        }
    }

    boolean isStopped() {
        return stopped;
    }

    int pendingInputs() {
        return inputs.size();
    }

    private ConnectionRegistry.Binding currentAccess(UUID playerId, WebSocketSession session, Instant now) {
        return rooms.acceptsControl(this, playerId, session) ? connections.battleAccess(playerId, session, now) : null;
    }

    private boolean validAccess(UUID playerId, ConnectionRegistry.Binding binding, Instant now) {
        return currentAccess(playerId, binding.session(), now) == binding;
    }

    private TickResult skipped(Status status) {
        return new TickResult(status, tick, List.of(), 0, 0, null);
    }

    enum Status { ADVANCED, NOT_DUE, BUSY, STOPPED, INELIGIBLE }

    // The immutable snapshot belongs to ADVANCED only. Inputs are diagnostics and may never be replayed.
    record TickResult(Status status, long tick, List<PlayerInput> inputs, int discarded, long delayNanos,
            SharedWorldView snapshot) {
        long logicalTimeMillis() {
            return tick * TICK_MILLIS;
        }
    }

    private record QueuedInput(PlayerInput input, ConnectionRegistry.Binding binding, long enqueuedAtNanos) { }

    private record Control(ConnectionRegistry.Binding binding, JoystickDirection direction, long enqueuedAtNanos) { }

    private static final class Admission {
        final WebSocketSession session;
        long lastSeq;
        long windowStartNanos;
        int attempts;

        Admission(WebSocketSession session, long now) {
            this.session = session;
            windowStartNanos = now;
        }
    }
}
