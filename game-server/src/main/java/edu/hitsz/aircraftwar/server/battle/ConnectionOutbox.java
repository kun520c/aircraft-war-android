package edu.hitsz.aircraftwar.server.battle;

import java.util.ArrayDeque;
import java.util.Objects;
import org.springframework.web.socket.CloseStatus;

/** Producers and dequeue admission are ordered by ConnectionRegistry. Waiting holds only this monitor. */
final class ConnectionOutbox {
    static final int CAPACITY = 256;
    static final CloseStatus OVERLOADED = new CloseStatus(1013, "Send queue full");
    private final ArrayDeque<BattleFrame> pending = new ArrayDeque<>();
    private CloseStatus closeStatus;
    private long skipped;

    // Transactional append. A start that fails on the second socket can retract the first append.
    synchronized boolean stage(BattleFrame frame) {
        if (closed() || pending.size() >= CAPACITY - 1) return false;
        append(frame);
        return true;
    }

    synchronized void rollback(BattleFrame frame) {
        if (pending.getLast() != frame) throw new IllegalStateException("Start batch is no longer the tail");
        pending.removeLast();
    }

    synchronized void offer(BattleFrame frame) {
        if (closed()) return;
        if (frame instanceof BattleFrame.Snapshot next && !next.baseline()) {
            discardOrdinary(next.matchId());
            if (pending.size() >= CAPACITY - 1) {
                skipped++;
                return;
            }
        } else if (frame instanceof BattleFrame.Ended end) {
            discardOrdinary(end.matchId());
            if (pending.size() == CAPACITY) {
                close(OVERLOADED, false);
                return;
            }
        } else if (pending.size() >= CAPACITY - 1) {
            close(OVERLOADED, false);
            return;
        }
        append(frame);
    }

    private void discardOrdinary(String matchId) {
        if (pending.removeIf(item -> item instanceof BattleFrame.Snapshot old
                && !old.baseline() && old.matchId().equals(matchId))) skipped++;
    }

    private void append(BattleFrame frame) {
        pending.addLast(Objects.requireNonNull(frame));
        notifyAll();
    }

    synchronized void close(CloseStatus status, boolean keepLastError) {
        if (closed()) return;
        var last = pending.peekLast();
        pending.clear();
        if (keepLastError && last instanceof BattleFrame.Control control && control.type().equals("ERROR")) {
            pending.addLast(last);
        }
        closeStatus = status;
        notifyAll();
    }

    synchronized void awaitWork() throws InterruptedException {
        while (pending.isEmpty() && !closed()) wait();
    }

    synchronized BattleFrame poll() { return pending.pollFirst(); }
    synchronized int size() { return pending.size(); }
    synchronized long skipped() { return skipped; }
    synchronized CloseStatus closeStatus() { return closeStatus; }
    synchronized boolean closed() { return closeStatus != null; }
}
