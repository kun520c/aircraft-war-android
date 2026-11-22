package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.server.auth.AuthTransactions;
import edu.hitsz.aircraftwar.server.battle.MatchEvent.EndReason;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.WebSocketSession;

/** Internal start and finish entry. Call outside the authorization and business monitors. */
@Service
final class RoomMatchService implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(RoomMatchService.class);
    private final ConnectionRegistry connections;
    private final RoomManager rooms;
    private final AuthTransactions authorization;
    private final MatchScheduler scheduler;
    private final LongSupplier nanoTime;
    private final WorldFactory worlds;

    @Autowired
    RoomMatchService(ConnectionRegistry connections, RoomManager rooms, AuthTransactions authorization) {
        this(connections, rooms, authorization, new MatchScheduler(), System::nanoTime,
                (matchId, players, difficulty) -> SharedWorld.create(matchId, players, difficulty,
                        java.util.concurrent.ThreadLocalRandom.current().nextLong()));
    }

    RoomMatchService(ConnectionRegistry connections, RoomManager rooms, AuthTransactions authorization,
            MatchScheduler scheduler, LongSupplier nanoTime, BiFunction<String, List<UUID>, SharedWorld> worlds) {
        this(connections, rooms, authorization, scheduler, nanoTime,
                (matchId, players, difficulty) -> worlds.apply(matchId, players));
    }

    RoomMatchService(ConnectionRegistry connections, RoomManager rooms, AuthTransactions authorization,
            MatchScheduler scheduler, LongSupplier nanoTime, WorldFactory worlds) {
        this.connections = connections;
        this.rooms = rooms;
        this.authorization = authorization;
        this.scheduler = scheduler;
        this.nanoTime = nanoTime;
        this.worlds = worlds;
    }

    RoomMatch start(String roomId, WebSocketSession requester) {
        return start(roomId, requester, null);
    }

    RoomMatch start(String roomId, WebSocketSession requester, ConnectionRegistry.Binding claimed) {
        requireOutsideMonitors();
        authorization.requireOutsideAuthorizationBoundary();
        RoomManager.StartCandidate candidate;
        synchronized (connections) {
            if (claimed != null && connections.battleAccess(claimed.player().playerId(), requester,
                    rooms.controlTime()) != claimed) {
                throw new edu.hitsz.aircraftwar.server.auth.AuthFailure(
                        edu.hitsz.aircraftwar.server.auth.AuthFailure.Code.UNAUTHENTICATED);
            }
            candidate = rooms.captureStart(roomId, requester, connections);
        }

        String matchId = UUID.randomUUID().toString();
        SharedWorld world = worlds.create(matchId, candidate.playerIds(), Difficulty.valueOf(candidate.room().difficulty));
        RoomGameLoop loop = new RoomGameLoop(rooms, connections, roomId, matchId, nanoTime, world);
        RoomMatch match = new RoomMatch(candidate.room(), loop, candidate.participants());

        try {
            match.task = Objects.requireNonNull(scheduler.register(() -> step(match)));
            var players = candidate.participants();
            authorization.withActiveMatchAccess(players.get(0).player(), players.get(1).player(), deadline -> {
                synchronized (connections) {
                    rooms.publishMatch(candidate, match, connections, nanoTime, deadline);
                }
            });
            return match;
        } finally {
            // An ended match has already transferred its task to the terminator.
            if (match.state == RoomMatch.State.PREPARED) {
                loop.stop();
                if (match.task != null) {
                    match.task.cancel();
                }
            }
        }
    }

    boolean finish(RoomMatch match) {
        return end(match, EndReason.COMPLETED);
    }

    boolean cancel(RoomMatch match) {
        return end(match, EndReason.CANCELLED);
    }

    void deliveryFailed(RoomManager.MatchDelivery context) {
        RoomMatch match = rooms.currentMatch(context.roomId());
        if (match != null && match.loop.matchId.equals(context.matchId())) end(match, EndReason.RESULT_FAILED);
    }

    void cancelParticipant(RoomMatch match, ConnectionRegistry.Binding requester) {
        requireOutsideMonitors();
        authorization.requireOutsideAuthorizationBoundary();
        MatchScheduler.Task task;
        synchronized (connections) {
            synchronized (rooms) {
                rooms.requireParticipant(match, requester, connections);
                task = rooms.endMatch(match, EndReason.CANCELLED);
            }
        }
        task.cancel();
    }

    private boolean end(RoomMatch match, EndReason reason) {
        requireOutsideMonitors();
        MatchScheduler.Task task = rooms.endMatch(match, reason);
        if (task == null) {
            return false;
        }
        task.cancel();
        return true;
    }

    private void step(RoomMatch match) {
        if (match.state != RoomMatch.State.ACTIVE) {
            return;
        }
        RoomGameLoop.TickResult result;
        try {
            result = match.loop.tickOnce();
        } catch (RuntimeException | Error failure) {
            fail(match, EndReason.STEP_FAILED, failure);
            return;
        }

        try {
            switch (result.status()) {
                case ADVANCED -> {
                    MatchScheduler.Task completed = rooms.completeStep(match, result);
                    if (completed != null) completed.cancel();
                }
                case INELIGIBLE -> end(match, EndReason.PARTICIPANT_INELIGIBLE);
                case STOPPED -> end(match, EndReason.SCHEDULER_FAILED);
                case BUSY, NOT_DUE -> { }
            }
        } catch (RuntimeException | Error failure) {
            fail(match, EndReason.RESULT_FAILED, failure);
        }
    }

    private void fail(RoomMatch match, EndReason reason, Throwable failure) {
        if (end(match, reason)) {
            log.warn("Battle {} ended with {} ({})", match.loop.matchId, reason, failure.getClass().getSimpleName());
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    @PreDestroy
    @Override
    public void close() {
        requireOutsideMonitors();
        try {
            for (MatchScheduler.Task task : rooms.endMatchesForShutdown()) {
                task.cancel();
            }
        } finally {
            scheduler.close();
        }
    }

    private void requireOutsideMonitors() {
        if (Thread.holdsLock(connections) || Thread.holdsLock(rooms)) {
            throw new IllegalStateException("Match service requires the caller to release business monitors");
        }
    }

    @FunctionalInterface
    interface WorldFactory {
        SharedWorld create(String matchId, List<UUID> players, Difficulty difficulty);
    }
}
