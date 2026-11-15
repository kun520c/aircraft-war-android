package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthFailure;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import edu.hitsz.aircraftwar.server.auth.AuthTransactions;
import edu.hitsz.aircraftwar.server.battle.MatchTestSupport.ManualScheduler;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static edu.hitsz.aircraftwar.server.battle.MatchTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Timeout(25)
class RoomMatchStartTest {
    private final MutableClock clock = new MutableClock();
    private final ConnectionRegistry connections = new ConnectionRegistry();
    private final RoomManager rooms = new RoomManager(clock);
    private final AuthTransactions auth = activeAuthorization();
    private final AtomicLong nanos = new AtomicLong();
    private final ManualScheduler scheduler = new ManualScheduler();

    @ParameterizedTest
    @ValueSource(strings = {"ready", "rejoin", "replace", "new binding", "close", "same ready"})
    void finalPublicationDistinguishesLobbyAndBindingChangesFromRepeatedReady(String change) throws Exception {
        Lobby lobby = readyRoom();
        CountDownLatch constructing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var service = service((id, players) -> {
            assertThat(Thread.holdsLock(rooms) || Thread.holdsLock(connections)).isFalse();
            constructing.countDown();
            await(release);
            return SharedWorld.create(id, players, 900);
        });

        try (var executor = Executors.newSingleThreadExecutor()) {
            var start = executor.submit(() -> service.start(lobby.id(), lobby.host().socket()));
            try {
                await(constructing);
                assertWaiting(lobby);
                // A separate room can publish a complete match while the first candidate is constructing.
                Lobby other = readyRoom();
                var otherMatch = manualService(connections, rooms).start(other.id(), other.host().socket());
                assertThat(rooms.currentMatch(other.id())).isSameAs(otherMatch);
                assertThat(poll(rooms)).isInstanceOf(MatchEvent.Started.class);
                switch (change) {
                    case "ready" -> {
                        ready(lobby, lobby.guest(), false);
                        ready(lobby, lobby.guest(), true);
                    }
                    case "same ready" -> ready(lobby, lobby.guest(), true);
                    case "rejoin" -> {
                        rooms.leave(lobby.guest().id(), lobby.guest().socket(), lobby.id());
                        rooms.join(lobby.guest().player(), lobby.guest().socket(), lobby.id());
                        ready(lobby, lobby.host(), true);
                        ready(lobby, lobby.guest(), true);
                    }
                    case "replace" -> {
                        var guest = lobby.guest();
                        var replacement = openSocket();
                        connections.replace(guest.player(), replacement, guest.player().accessExpiresAt());
                        rooms.disconnected(guest.id(), guest.socket());
                        rooms.resume(guest.id(), replacement, lobby.id());
                        rooms.ready(guest.id(), replacement, lobby.id(), true);
                    }
                    case "new binding" -> register(connections, lobby.guest().player(), lobby.guest().socket());
                    case "close" -> rooms.leave(lobby.host().id(), lobby.host().socket(), lobby.id());
                    default -> throw new AssertionError(change);
                }
                assertThat(rooms.currentMatch(lobby.id())).isNull();
                assertThat(scheduler.registrations).isEmpty();
            } finally {
                release.countDown();
            }

            if (change.equals("same ready")) {
                assertThat(start.get(5, TimeUnit.SECONDS)).isSameAs(rooms.currentMatch(lobby.id()));
                assertThat(scheduler.registrations.getFirst().cancellations().get()).isZero();
                assertThat(poll(rooms)).isInstanceOf(MatchEvent.Started.class);
            } else {
                assertThatThrownBy(() -> start.get(5, TimeUnit.SECONDS))
                        .isInstanceOfSatisfying(ExecutionException.class, rejected -> {
                            Throwable cause = rejected.getCause();
                            if (change.equals("new binding")) assertThat(cause).isInstanceOf(AuthFailure.class);
                            else if (change.equals("replace")) {
                                assertThat(cause).isInstanceOfAny(AuthFailure.class, RoomManager.RoomException.class);
                            } else assertThat(cause).isInstanceOf(RoomManager.RoomException.class);
                        });
                assertThat(rooms.currentMatch(lobby.id())).isNull();
                assertThat(scheduler.registrations.getFirst().cancellations().get()).isOne();
                assertThat(poll(rooms)).isNull();
                if (!change.equals("close")) assertWaiting(lobby);
            }
        }
    }

    @Test
    void twoCapturedCandidatesRaceAmongFullyConstructedWorldsAndLoserCancelsOnlyItsTask() throws Exception {
        Lobby lobby = readyRoom();
        CountDownLatch building = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        var service = service((id, players) -> {
            var world = SharedWorld.create(id, players, 900);
            building.countDown();
            await(release);
            return world;
        });

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> tryStart(service, lobby));
            var second = executor.submit(() -> tryStart(service, lobby));
            try {
                await(building);
                assertWaiting(lobby);
                // Simulate long construction without claiming any elapsed game steps.
                nanos.set(TimeUnit.SECONDS.toNanos(30));
            } finally {
                release.countDown();
            }
            RoomMatch one = first.get(5, TimeUnit.SECONDS);
            RoomMatch two = second.get(5, TimeUnit.SECONDS);
            RoomMatch winner = rooms.currentMatch(lobby.id());
            assertThat(winner).isNotNull();
            assertThat(new RoomMatch[] {one, two}).containsExactlyInAnyOrder(winner, null);
            synchronized (rooms) {
                assertThat(winner.room.phase()).isEqualTo(RoomPhase.RUNNING);
                assertThat(winner.room.matchId()).isEqualTo(winner.loop.matchId);
                assertThat(winner.state).isEqualTo(RoomMatch.State.ACTIVE);
                assertThat(winner.loop.isStopped()).isFalse();
            }
            assertThat(poll(rooms)).isEqualTo(new MatchEvent.Started(lobby.id(), winner.loop.matchId, "HARD",
                    List.of(lobby.host().id(), lobby.guest().id())));
            assertThat(scheduler.registrations).hasSize(2);
            var winnerTask = (MatchTestSupport.Registration) winner.task;
            var loser = scheduler.registrations.stream().filter(task -> task != winnerTask).findFirst().orElseThrow();
            assertThat(loser.cancellations().get()).isOne();
            loser.step().run();
            assertThat(winnerTask.cancellations().get()).isZero();
            winnerTask.step().run();
            assertThat(poll(rooms)).isNull();

            nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40));
            winnerTask.step().run();
            assertThat(poll(rooms)).isInstanceOfSatisfying(MatchEvent.Snapshot.class, event -> {
                assertThat(event.tick()).isOne();
                assertThat(event.world().getPlayers()).extracting(player -> player.getPlayerId())
                        .containsExactly(lobby.host().id(), lobby.guest().id());
            });
        }
    }

    @Test
    void constructionExceptionKeepsReadyPlayersAndNeverRegistersACallback() {
        Lobby lobby = readyRoom();
        var service = service((id, players) -> { throw new IllegalArgumentException("world assembly failed"); });
        assertThatThrownBy(() -> service.start(lobby.id(), lobby.host().socket()))
                .hasMessage("world assembly failed");
        assertWaiting(lobby);
        assertThat(poll(rooms)).isNull();
        assertThat(scheduler.registrations).isEmpty();
    }

    @Test
    void finalDeadlineIsSampledAfterTheLastBindingCheckAndPublicationPreparation() {
        Lobby lobby = readyRoom();
        var service = new RoomMatchService(connections, rooms, auth, scheduler, () -> {
            // This timestamp is taken after reading both bindings, just before publishing.
            clock.set(lobby.host().player().accessExpiresAt());
            return 0L;
        }, (id, ids) -> SharedWorld.create(id, ids, 900));

        assertThatThrownBy(() -> service.start(lobby.id(), lobby.host().socket()))
                .isInstanceOf(AuthFailure.class);
        assertWaiting(lobby);
        assertThat(poll(rooms)).isNull();
        assertThat(scheduler.registrations.getFirst().cancellations().get()).isOne();
    }

    @Test
    void shutdownDuringPreregistrationRejectsPublicationAndOnlyTheCandidateCancelsItsTask() throws Exception {
        Lobby lobby = readyRoom();
        CountDownLatch registered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var pausedScheduler = new ManualScheduler() {
            @Override
            Task register(Runnable step) {
                var task = super.register(step);
                registered.countDown();
                await(release);
                return () -> {
                    assertThat(Thread.holdsLock(rooms) || Thread.holdsLock(connections)).isFalse();
                    task.cancel();
                };
            }
        };
        var service = new RoomMatchService(connections, rooms, auth, pausedScheduler, nanos::get,
                (id, ids) -> SharedWorld.create(id, ids, 900));

        try (var executor = Executors.newSingleThreadExecutor()) {
            var start = executor.submit(() -> service.start(lobby.id(), lobby.host().socket()));
            try {
                await(registered);
                assertThat(poll(rooms)).isNull();
                service.close();
                assertThat(pausedScheduler.registrations.getFirst().cancellations().get()).isZero();
            } finally {
                release.countDown();
            }
            assertThatThrownBy(() -> start.get(5, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(RoomManager.RoomException.class);
        }
        assertWaiting(lobby);
        assertThat(pausedScheduler.registrations.getFirst().cancellations().get()).isOne();
        pausedScheduler.registrations.getFirst().step().run();
        assertThat(poll(rooms)).isNull();
        assertThatThrownBy(() -> service.start(lobby.id(), lobby.host().socket()))
                .isInstanceOf(RoomManager.RoomException.class);
    }

    private RoomMatchService service(BiFunction<String, List<UUID>, SharedWorld> worlds) {
        return new RoomMatchService(connections, rooms, auth, scheduler, nanos::get, worlds);
    }

    private RoomMatch tryStart(RoomMatchService service, Lobby lobby) {
        try {
            return service.start(lobby.id(), lobby.host().socket());
        } catch (RoomManager.RoomException lost) {
            assertThat(lost.code).isEqualTo("INVALID_STATE");
            return null;
        }
    }

    private void assertWaiting(Lobby lobby) {
        assertThat(rooms.currentMatch(lobby.id())).isNull();
        var snapshot = rooms.resume(lobby.host().id(), lobby.host().socket(), lobby.id()).state();
        assertThat(snapshot.state()).isEqualTo("WAITING");
        assertThat(snapshot.matchId()).isNull();
        assertThat(snapshot.members()).hasSize(2).allMatch(member -> member.ready() && member.connected());
    }

    private Lobby readyRoom() {
        return MatchTestSupport.readyRoom(rooms, connections, clock, "HARD");
    }

    private void ready(Lobby lobby, Pilot pilot, boolean ready) {
        rooms.ready(pilot.id(), pilot.socket(), lobby.id(), ready);
    }
}
