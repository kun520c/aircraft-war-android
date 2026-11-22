package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.world.JoystickDirection;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

final class MatchTestSupport {
    private MatchTestSupport() { }

    static SessionRegistry activeAuthorization() {
        return mock(SessionRegistry.class);
    }

    static RoomMatchService manualService(ConnectionRegistry connections, RoomManager rooms) {
        return new RoomMatchService(connections, rooms, activeAuthorization(), new ManualScheduler(),
                () -> 0L, (matchId, ids) -> SharedWorld.create(matchId, ids, 900));
    }

    static void register(ConnectionRegistry connections, AuthenticatedPlayer player, WebSocketSession session) {
        connections.replace(new ConnectionRegistry.Binding(session, player));
    }

    static RoomManager.Update disconnect(RoomManager rooms, ConnectionRegistry connections, UUID player, WebSocketSession socket) {
        synchronized (connections) {
            if (!connections.remove(player, socket)) return null;
            return rooms.disconnected(player);
        }
    }

    static SharedWorld aimedAtBoss(String id, List<UUID> ids, Difficulty difficulty) {
        SharedWorld world = SharedWorld.create(id, ids, difficulty, 2, 1, 1500);
        for (var player : ids) for (int i = 0; i < 45; i++) world.movePlayer(player, JoystickDirection.fromAxes(0, -1));
        for (int i = 0; i < 9; i++) {
            world.movePlayer(ids.get(0), JoystickDirection.fromAxes(1, 0));
            world.movePlayer(ids.get(1), JoystickDirection.fromAxes(-1, 0));
        }
        return world;
    }

    static Lobby readyRoom(RoomManager rooms, ConnectionRegistry connections, Clock clock, String difficulty) {
        Pilot host = newPilot(connections, clock);
        Pilot guest = newPilot(connections, clock);
        String id = rooms.create(host.player(), difficulty).roomId();
        rooms.join(guest.player(), id);
        rooms.ready(host.id(), host.socket(), id, true);
        rooms.ready(guest.id(), guest.socket(), id, true);
        return new Lobby(id, host, guest);
    }

    private static Pilot newPilot(ConnectionRegistry connections, Clock clock) {
        Instant now = clock.instant();
        var player = new AuthenticatedPlayer(UUID.randomUUID(), "pilot", "飞行员", UUID.randomUUID(),
                now.plusSeconds(900), now);
        var session = openSocket();
        register(connections, player, session);
        return new Pilot(player, session);
    }

    static WebSocketSession openSocket() {
        var session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        return session;
    }

    record Lobby(String id, Pilot host, Pilot guest) { }

    record Pilot(AuthenticatedPlayer player, WebSocketSession socket) {
        UUID id() {
            return player.playerId();
        }
    }

    static MatchEvent poll(RoomManager rooms) {
        try {
            return rooms.nextMatchEvent(0, TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    static void await(CountDownLatch gate) {
        try {
            assertThat(gate.await(10, TimeUnit.SECONDS)).as("controlled gate").isTrue();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    static class ManualScheduler extends MatchScheduler {
        final List<Registration> registrations = new CopyOnWriteArrayList<>();

        @Override
        Task register(Runnable step) {
            Registration task = new Registration(step);
            registrations.add(task);
            // Model an executor that invokes the callback even before returning the registration.
            step.run();
            return task;
        }
    }

    record Registration(Runnable step, AtomicInteger cancellations) implements MatchScheduler.Task {
        Registration(Runnable step) {
            this(step, new AtomicInteger());
        }

        @Override
        public void cancel() {
            cancellations.incrementAndGet();
        }
    }
}
