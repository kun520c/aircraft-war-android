package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** One logical FIFO consumer, with no second event buffer and no network I/O on this thread. */
@Component
final class MatchEventDispatcher implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(MatchEventDispatcher.class);
    private final RoomManager rooms;
    private final RoomMatchService matches;
    private final BattleWebSocketHandler handler;
    private final ObjectMapper json;
    private volatile boolean running;
    private volatile boolean stopped;
    private Thread worker;

    MatchEventDispatcher(RoomManager rooms, RoomMatchService matches, BattleWebSocketHandler handler, ObjectMapper json) {
        this.rooms = rooms;
        this.matches = matches;
        this.handler = handler;
        this.json = json;
    }

    @Override public synchronized void start() {
        if (running || stopped) return;
        running = true;
        worker = new Thread(this::consume, "battle-events");
        worker.setDaemon(true);
        worker.start();
    }

    private void consume() {
        try {
            while (true) {
                MatchEvent event = rooms.nextMatchEvent(running ? 100 : 0, TimeUnit.MILLISECONDS);
                if (event == null) {
                    if (!running) return;
                    continue;
                }
                dispatch(event);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            if (running) {
                log.error("Battle event consumer interrupted; shutting down battle transport");
                failClosed();
            }
        } catch (RuntimeException | Error failure) {
            log.error("Battle event consumer failed; shutting down battle transport ({})", failure.getClass().getSimpleName());
            failClosed();
        } finally {
            running = false;
        }
    }

    private void failClosed() {
        stopped = true;
        try {
            matches.close();
        } finally {
            handler.close();
            rooms.discardStoppedDeliveries();
        }
    }

    void dispatch(MatchEvent event) {
        RoomManager.MatchDelivery context = rooms.delivery(event.matchId());
        if (context == null) return;
        try {
            handler.deliver(context, event, BattleNetworkDto.from(event, json));
        } catch (RuntimeException failure) {
            // Never replay a partially delivered critical event. Fail this match closed, then continue FIFO.
            log.warn("Battle delivery failed ({})", failure.getClass().getSimpleName());
            handler.deliveryFailed(context);
            matches.deliveryFailed(context);
        } finally {
            if (event instanceof MatchEvent.Ended) rooms.releaseDelivery(event.matchId());
        }
    }

    @Override public void stop() {
        synchronized (this) {
            if (stopped) return;
            stopped = true;
        }
        matches.close(); // Prevent new publication, append all reserved terminal events, stop 40ms tasks.
        running = false;
        Thread current = worker;
        if (current != null && current != Thread.currentThread()) {
            try {
                current.join(5_000);
                if (current.isAlive()) {
                    current.interrupt();
                    log.warn("Battle event consumer did not stop within shutdown budget");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        handler.awaitDrained(2_500);
        handler.close(); // Close after the bounded terminal drain, then terminate send workers.
    }

    @Override public boolean isRunning() { return running; }
    @Override public int getPhase() { return Integer.MAX_VALUE; }
}
