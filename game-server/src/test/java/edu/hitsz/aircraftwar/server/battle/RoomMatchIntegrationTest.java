package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthFailure;
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import edu.hitsz.aircraftwar.server.auth.OnlineAuthorizationSupport;
import edu.hitsz.aircraftwar.server.battle.MatchEvent.EndReason;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

@Timeout(60)
class RoomMatchIntegrationTest extends OnlineAuthorizationSupport {
    private static final String START_THREAD = "r2-final-admission";
    private static final String READY = "{\"ready\":true}";
    // This suite owns the internal FIFO; the separate network suite runs the real Spring consumer.
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private MatchEventDispatcher internalConsumer;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean private RoomManager rooms;
    @Autowired private RoomMatchService matches;
    @Autowired private SessionRegistry auth;
    private String testRoom;

    @AfterEach
    void stopTestMatchAndDrainResults() {
        if (testRoom != null) {
            RoomMatch match = rooms.currentMatch(testRoom);
            if (match != null) matches.cancel(match);
        }
        while (MatchTestSupport.poll(rooms) != null) {
            // Every test has the same single internal consumer and no retained results.
        }
    }

    @Test
    void realHttpMySqlAndTwoWebSocketsReachActualScheduledWorldAndReclaimBothPlayers() throws Exception {
        var lobby = readyLobby(account("match_host"), account("match_guest"));
        RoomMatch match = matches.start(lobby.id(), lobby.host().socket());
        assertThat(rooms.currentMatch(lobby.id())).isSameAs(match);
        assertThat(nextEvent()).isEqualTo(new MatchEvent.Started(lobby.id(), match.loop.matchId, "HARD",
                List.of(lobby.host().id(), lobby.guest().id())));
        var first = (MatchEvent.Snapshot) nextEvent();
        assertThat(first.tick()).isOne();
        assertThat(first.world().getMatchId()).isEqualTo(match.loop.matchId);
        assertThat(first.world().getPlayers()).extracting(pilot -> pilot.getPlayerId())
                .containsExactly(lobby.host().id(), lobby.guest().id());
        assertThat(((MatchEvent.Snapshot) nextEvent()).tick()).isGreaterThan(first.tick());

        Client host = lobby.host().client();
        String id = lobby.id();
        var rejected = exchange(host, command("START_GAME", id, 3, "{}"));
        assertThat(rejected.path("payload").path("code").asText()).isEqualTo("INVALID_STATE");
        host.socket().sendText(command("MOVE_INPUT", id, 4,
                "{\"matchId\":\"" + match.loop.matchId + "\",\"axisX\":1,\"axisY\":0}"), true).get(5, TimeUnit.SECONDS);
        host.socket().sendText(command("ACTION_INPUT", id, 5,
                "{\"matchId\":\"" + match.loop.matchId + "\",\"action\":\"DASH\"}"), true).get(5, TimeUnit.SECONDS);
        assertThat(exchange(host, ping(6)).path("type").asText()).isEqualTo("PONG");

        assertThat(matches.finish(match)).isTrue();
        assertThat(matches.finish(match)).isFalse();
        assertThat(readThroughEnd(match).reason()).isEqualTo(EndReason.COMPLETED);
        assertThat(rooms.currentMatch(id)).isNull();
        assertThat(match.loop.isStopped()).isTrue();
        assertThat(MatchTestSupport.poll(rooms)).isNull();
        assertRoom(exchange(host, command("CREATE_ROOM", null, 7, "{\"difficulty\":\"EASY\"}")), "WAITING", 1);
        assertRoom(exchange(lobby.guest().client(), command("CREATE_ROOM", null, 3, "{\"difficulty\":\"EASY\"}")),
                "WAITING", 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void realSocketLossKeepsMatchUntilGraceExpiresAndOldCallbackCannotTouchNewConnection(boolean closeFirst)
            throws Exception {
        var lobby = readyLobby(account("match_host"), account("match_guest"));
        var match = matches.start(lobby.id(), lobby.host().socket());
        assertThat(nextEvent()).isInstanceOf(MatchEvent.Started.class);
        Client replacement;
        if (closeFirst) {
            lobby.guest().client().socket().sendClose(1000, "test disconnect").get(5, TimeUnit.SECONDS);
            await().atMost(Duration.ofSeconds(5)).until(() -> {
                synchronized (rooms) { return match.room.members.get(lobby.guest().id()).session == null; }
            });
            replacement = connect(lobby.guest().tokens(), "");
        } else {
            replacement = connect(lobby.guest().tokens(), "");
        }
        assertThat(rooms.currentMatch(lobby.id())).isSameAs(match);
        clock.advance(Duration.ofSeconds(29));
        assertThat(exchange(replacement, ping(1)).path("type").asText()).isEqualTo("PONG");
        clock.advance(Duration.ofSeconds(1));
        assertThat(readThroughEnd(match).reason()).isEqualTo(EndReason.RECONNECT_TIMEOUT);
        assertThat(rooms.currentMatch(lobby.id())).isNull();
        assertRoom(exchange(replacement, command("CREATE_ROOM", null, 2, "{\"difficulty\":\"EASY\"}")),
                "WAITING", 1);
        var current = registry.find(lobby.guest().id());
        handler.afterConnectionClosed(lobby.guest().socket(), CloseStatus.NORMAL);
        assertThat(registry.find(lobby.guest().id())).isSameAs(current);
        assertThat(exchange(replacement, ping(3)).path("type").asText()).isEqualTo("PONG");
    }

    @ParameterizedTest
    @ValueSource(strings = {"login", "host_logout", "guest_logout", "disable", "expiry"})
    void aCommittedAuthChangeWhileAWorldIsConstructingRejectsTheCapturedCandidate(String mutation) throws Exception {
        var hostTokens = account("match_host");
        if (mutation.equals("expiry")) clock.advance(Duration.ofMinutes(1));
        var guestTokens = account("match_guest");
        if (mutation.equals("expiry")) clock.set(Instant.parse(value(hostTokens, "expiresAt")).minusSeconds(1));
        var lobby = readyLobby(hostTokens, guestTokens);
        var gate = new Gate();
        TestService fixture = pausedService(gate);
        var start = startWorker(START_THREAD, () -> fixture.start(lobby));

        try {
            gate.awaitEntered();
            switch (mutation) {
                case "login" -> login("match_host");
                case "host_logout" -> assertThat(logout(value(hostTokens, "accessToken")).statusCode()).isEqualTo(204);
                case "guest_logout" -> assertThat(logout(value(guestTokens, "accessToken")).statusCode()).isEqualTo(204);
                case "expiry" -> {
                    clock.set(Instant.parse(value(hostTokens, "expiresAt")));
                    assertThat(me(value(guestTokens, "accessToken")).statusCode()).isEqualTo(200);
                    error(me(value(hostTokens, "accessToken")), 401, "UNAUTHENTICATED");
                }
                case "disable" -> sessions.disablePlayer(lobby.guest().id());
                default -> throw new AssertionError(mutation);
            }
        } finally {
            gate.open();
        }
        assertRejected(start, fixture, lobby, AuthFailure.class);
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void logoutQueuedDuringFinalPublicationEndsExactlyThePublishedMatch(boolean guest) throws Exception {
        var lobby = readyLobby(account("match_host"), account("match_guest"));
        Pilot changing = guest ? lobby.guest() : lobby.host();
        var principal = auth.authenticate(value(changing.tokens(), "accessToken"));
        var publishing = new Gate();
        var scheduler = new MatchTestSupport.ManualScheduler();
        var service = new RoomMatchService(registry, rooms, auth, scheduler, () -> {
            publishing.pause();
            return 0L;
        }, (id, players) -> SharedWorld.create(id, players, 900));
        var start = startWorker(START_THREAD, () -> service.start(lobby.id(), lobby.host().socket()));
        Work<Void> logout;
        try {
            publishing.awaitEntered();
            logout = startWorker("r2-logout", () -> { auth.logout(principal); return null; });
            await().atMost(Duration.ofSeconds(5)).until(() -> logout.thread().getState() == Thread.State.BLOCKED);
        } finally { publishing.open(); }
        RoomMatch published = start.result();
        logout.result();
        assertThat(nextEvent()).isInstanceOf(MatchEvent.Started.class);
        assertThat(readThroughEnd(published).reason()).isEqualTo(EndReason.PARTICIPANT_INELIGIBLE);
        assertThat(rooms.currentMatch(lobby.id())).isNull();
        assertThat(scheduler.registrations.getFirst().cancellations().get()).isOne();
    }

    @Test
    void logoutDuringResumeEndsTheRecoveredMatchAndFencesTheReplacement() throws Exception {
        var lobby = readyLobby(account("resume_host"), account("resume_guest"));
        var fixture = manualService((id, players) -> SharedWorld.create(id, players, 900));
        var match = fixture.start(lobby);
        assertThat(nextEvent()).isInstanceOf(MatchEvent.Started.class);
        connect(lobby.host().tokens(), "");
        var replacement = registry.find(lobby.host().id());
        var principal = auth.authenticate(value(lobby.host().tokens(), "accessToken"));
        var recovering = new Gate();
        org.mockito.Mockito.doAnswer(call -> {
            Object recovered = call.callRealMethod();
            recovering.pause(); // Same commit still owns connections through Flight/outbox installation.
            return recovered;
        }).when(rooms).resumeBattle(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(lobby.id()), org.mockito.ArgumentMatchers.same(registry));

        var resume = startWorker("r2-resume", () -> {
            handler.handleMessage(replacement, new org.springframework.web.socket.TextMessage(
                    command("RESUME", lobby.id(), 1, "{}")));
            return null;
        });
        Work<Void> logout;
        try {
            recovering.awaitEntered();
            logout = startWorker("r2-logout", () -> { auth.logout(principal); return null; });
            await().atMost(Duration.ofSeconds(5)).until(() -> logout.thread().getState() == Thread.State.BLOCKED);
        } finally { recovering.open(); }
        resume.result();
        logout.result();
        assertThat(readThroughEnd(match).reason()).isEqualTo(EndReason.PARTICIPANT_INELIGIBLE);
        assertThat(registry.battleAccess(lobby.host().id(), replacement, clock.instant())).isNull();
        assertThat(rooms.currentMatch(lobby.id())).isNull();
        assertThat(match.loop.pendingInputs()).isZero();
        assertThat(fixture.scheduler().registrations.getFirst().cancellations().get()).isOne();
    }

    private void assertRejected(Work<RoomMatch> work, TestService service, Lobby lobby,
            Class<? extends Throwable> cause) {
        Throwable rejected = catchThrowable(work::result);
        assertThat(rejected).isInstanceOf(ExecutionException.class);
        if (rejected.getCause() instanceof RoomManager.RoomException invalid) {
            assertThat(invalid.code).isEqualTo("INVALID_STATE");
            // A scanner can invalidate the candidate revision before its final in-memory check.
            assertThat(registry.battleAccess(lobby.host().id(), lobby.host().socket(), clock.instant()) == null
                    || registry.battleAccess(lobby.guest().id(), lobby.guest().socket(), clock.instant()) == null).isTrue();
        } else assertThat(rejected).hasCauseInstanceOf(cause);
        assertThat(service.scheduler().registrations).hasSize(1);
        assertThat(service.scheduler().registrations.getFirst().cancellations().get()).isOne();
        assertThat(MatchTestSupport.poll(rooms)).isNull();
        assertWaiting(lobby);
    }

    private void assertWaiting(Lobby lobby) {
        synchronized (registry) {
            synchronized (rooms) {
                assertThat(rooms.currentMatch(lobby.id())).isNull();
                var index = (java.util.Map<?, ?>) org.springframework.test.util.ReflectionTestUtils.getField(rooms, "rooms");
                GameRoom room = (GameRoom) index.get(lobby.id());
                assertThat(room.phase()).isEqualTo(RoomPhase.WAITING);
                assertThat(room.members).hasSize(2);
                assertThat(room.matchId()).isNull();
                for (Pilot pilot : List.of(lobby.host(), lobby.guest())) {
                    var member = room.members.get(pilot.id());
                    if (member.session != null) {
                        assertThat(member.session).isSameAs(pilot.socket());
                        assertThat(member.ready).isTrue();
                    } else {
                        assertThat(member.ready).isFalse();
                        assertThat(member.reconnectDeadline).isNotNull();
                        assertThat(registry.battleAccess(pilot.id(), pilot.socket(), clock.instant())).isNull();
                    }
                }
            }
        }
    }

    private Lobby readyLobby(JsonNode hostTokens, JsonNode guestTokens) throws Exception {
        Pilot host = pilot(hostTokens);
        Pilot guest = pilot(guestTokens);
        var created = exchange(host.client(), command("CREATE_ROOM", null, 1, "{\"difficulty\":\"HARD\"}"));
        assertRoom(created, "WAITING", 1);
        testRoom = created.path("roomId").asText();
        assertRoom(exchange(guest.client(), command("JOIN_ROOM", testRoom, 1, "{}")), "WAITING", 2);
        assertRoom(receive(host.client()), "WAITING", 2);
        assertRoom(exchange(host.client(), command("READY", testRoom, 2, READY)), "WAITING", 2);
        assertRoom(receive(guest.client()), "WAITING", 2);
        assertRoom(exchange(guest.client(), command("READY", testRoom, 2, READY)), "WAITING", 2);
        assertRoom(receive(host.client()), "WAITING", 2);
        return new Lobby(testRoom, host, guest);
    }

    private Pilot pilot(JsonNode tokens) throws Exception {
        var client = connect(tokens, "");
        UUID id = UUID.fromString(value(tokens, "playerId"));
        return new Pilot(tokens, client, id, registry.find(id));
    }

    private MatchEvent nextEvent() throws Exception {
        MatchEvent event = rooms.nextMatchEvent(5, TimeUnit.SECONDS);
        assertThat(event).isNotNull();
        return event;
    }

    private MatchEvent.Ended readThroughEnd(RoomMatch match) throws Exception {
        long latest = 0;
        for (int i = 0; i < RoomManager.MATCH_EVENT_CAPACITY; i++) {
            var event = nextEvent();
            assertThat(event.matchId()).isEqualTo(match.loop.matchId);
            if (event instanceof MatchEvent.Ended ended) {
                assertThat(ended.finalTick()).isGreaterThanOrEqualTo(latest);
                return ended;
            }
            assertThat(event).isInstanceOf(MatchEvent.Snapshot.class);
            long tick = ((MatchEvent.Snapshot) event).tick();
            assertThat(tick).isGreaterThan(latest);
            latest = tick;
        }
        throw new AssertionError("Missing terminal event");
    }

    private TestService pausedService(Gate gate) {
        return manualService((id, players) -> {
            gate.pause();
            return SharedWorld.create(id, players, 900);
        });
    }

    private TestService manualService(BiFunction<String, List<UUID>, SharedWorld> worlds) {
        var scheduler = new MatchTestSupport.ManualScheduler();
        return new TestService(new RoomMatchService(registry, rooms, auth, scheduler, () -> 0L, worlds), scheduler);
    }

    private static <T> Work<T> startWorker(String name, Callable<T> action) {
        var task = new FutureTask<>(action);
        var thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
        return new Work<>(thread, task);
    }

    private static class Gate {
        private final java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        private final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        void pause() { entered.countDown(); MatchTestSupport.await(release); }
        void awaitEntered() { MatchTestSupport.await(entered); }
        void open() { release.countDown(); }
    }

    private record Work<T>(Thread thread, FutureTask<T> future) {
        T result() throws Exception {
            return future.get(10, TimeUnit.SECONDS);
        }
    }

    private record Lobby(String id, Pilot host, Pilot guest) { }

    private record Pilot(JsonNode tokens, Client client, UUID id, WebSocketSession socket) {
        @Override
        public String toString() {
            return "Pilot[" + id + "]";
        }
    }

    private record TestService(RoomMatchService service, MatchTestSupport.ManualScheduler scheduler) {
        RoomMatch start(Lobby lobby) {
            return service.start(lobby.id(), lobby.host().socket());
        }
    }

}
