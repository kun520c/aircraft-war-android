package edu.hitsz.aircraftwar.server.battle;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import org.springframework.web.socket.WebSocketSession;

/**
 * B05 的内部输入消费器。没有定时线程、世界或网络输出；由调用者定时尝试 tickOnce。
 * MOVE_INPUT 是摇杆方向更新（含回中），不是路径点；本阶段原样 FIFO 消费，不维护持续方向。
 * B06 接入共享世界时，须在本房间执行权内、全局锁外推进世界，不能延后重放 TickResult。
 */
final class RoomGameLoop {
    static final int TICK_MILLIS = 40;
    static final int QUEUE_CAPACITY = 128;
    static final int MAX_INPUTS_PER_TICK = 32;
    static final int MAX_INPUTS_PER_SECOND = 100;
    static final long INPUT_TTL_MILLIS = 1_000;
    private static final long TICK_NANOS = TICK_MILLIS * 1_000_000L;
    private static final long SECOND_NANOS = 1_000_000_000L;

    final String roomId;
    final String matchId;
    private final RoomManager rooms;
    private final ConnectionRegistry connections;
    private final LongSupplier nanoTime;
    private final ArrayBlockingQueue<QueuedInput> inputs = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    // 只为通过成员校验的两名玩家保存状态，由 RoomManager Monitor 保护。
    private final Map<UUID, Admission> admissions = new HashMap<>();
    private final AtomicBoolean ticking = new AtomicBoolean();
    private volatile boolean stopped;
    private volatile long tick;
    private long lastTickNanos;

    // 只由 RoomManager 创建并登记，一房一局最多一个消费器。
    RoomGameLoop(RoomManager rooms, ConnectionRegistry connections, String roomId, String matchId,
            LongSupplier nanoTime) {
        this.rooms = rooms;
        this.connections = connections;
        this.roomId = roomId;
        this.matchId = matchId;
        this.nanoTime = nanoTime;
        lastTickNanos = nanoTime.getAsLong();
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
                if (!validOwner(input)) {
                    throw RoomManager.error("INVALID_STATE", "输入成员或连接已失效");
                }
                long now = nanoTime.getAsLong();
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
                if (!inputs.offer(new QueuedInput(input, now))) {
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
                    long delay = Math.max(0, now - lastTickNanos - TICK_NANOS);
                    List<PlayerInput> consumed = new ArrayList<>();
                    int discarded = 0;
                    for (int i = 0; i < MAX_INPUTS_PER_TICK; i++) {
                        QueuedInput queued = inputs.poll();
                        if (queued == null) {
                            break;
                        }
                        if (now - queued.enqueuedAtNanos >= INPUT_TTL_MILLIS * 1_000_000L
                                || !validOwner(queued.input)) {
                            discarded++;
                            continue;
                        }
                        consumed.add(queued.input);
                    }
                    // 这是 B05 “输入纳入当前逻辑步”的提交点，替换/断线/结束不能在复核间插入。
                    // 这里只做最多 32 项的身份检查和转移，绝不调用世界、网络或数据库。
                    tick++;
                    lastTickNanos = now;
                    return new TickResult(Status.ADVANCED, tick, List.copyOf(consumed), discarded, delay);
                }
            }
        } finally {
            ticking.set(false);
        }
    }

    void stop() {
        synchronized (rooms) {
            stopped = true;
            inputs.clear();
            admissions.clear();
            // 无定时任务或专属线程需要取消。已取得执行权但未提交的 tick 会看到 stopped。
        }
    }

    boolean isStopped() {
        return stopped;
    }

    int pendingInputs() {
        return inputs.size();
    }

    private boolean validOwner(PlayerInput input) {
        return rooms.acceptsInput(input) && connections.isCurrent(input.playerId(), input.session());
    }

    private TickResult skipped(Status status) {
        return new TickResult(status, tick, List.of(), 0, 0);
    }

    enum Status { ADVANCED, NOT_DUE, BUSY, STOPPED }

    // 仅供内部调用者观察已经消费的输入，不是战场快照，也不授权重新应用这些历史命令。
    record TickResult(Status status, long tick, List<PlayerInput> inputs, int discarded, long delayNanos) {
        long logicalTimeMillis() {
            return tick * TICK_MILLIS;
        }
    }

    private record QueuedInput(PlayerInput input, long enqueuedAtNanos) { }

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
