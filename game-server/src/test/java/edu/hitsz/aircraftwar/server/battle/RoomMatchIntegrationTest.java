package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthCommitTestConfiguration;
import edu.hitsz.aircraftwar.server.auth.AuthCommitTestConfiguration.CommitGate;
import edu.hitsz.aircraftwar.server.auth.AuthCommitTestConfiguration.Gate;
import edu.hitsz.aircraftwar.server.auth.AuthFailure;
import edu.hitsz.aircraftwar.server.auth.AuthTransactions;
import edu.hitsz.aircraftwar.server.auth.OnlineAuthorizationSupport;
import edu.hitsz.aircraftwar.server.auth.TokenCodec;
import edu.hitsz.aircraftwar.server.battle.MatchEvent.EndReason;
import java.sql.SQLTransientConnectionException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doAnswer;

@Import({AuthCommitTestConfiguration.class, RoomMatchIntegrationTest.QueryConfiguration.class})
@Timeout(60)
class RoomMatchIntegrationTest extends OnlineAuthorizationSupport {
    private static final String START_THREAD = "b06-c-final-authorization";
    private static final String READY = "{\"ready\":true}";
    // This suite owns the internal FIFO; the separate network suite runs the real Spring consumer.
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private MatchEventDispatcher internalConsumer;
    @Autowired private RoomManager rooms;
    @Autowired private RoomMatchService matches;
    @Autowired private AuthTransactions auth;
    @Autowired private TokenCodec codec;
    @Autowired private CommitGate commitGate;
    @Autowired private SecondAccessQuery queryGate;
    @MockitoSpyBean private ConnectionRegistry observedRegistry;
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
    @ValueSource(strings = {"login", "refresh", "logout", "replay", "disable"})
    void aCommittedAuthChangeWhileAWorldIsConstructingRejectsTheCapturedCandidate(String mutation) throws Exception {
        var hostTokens = account("match_host");
        var guestTokens = account("match_guest");
        String oldRefresh = value(guestTokens, "refreshToken");
        if (mutation.equals("replay")) {
            guestTokens = json.readTree(refresh(oldRefresh).body());
        }
        var lobby = readyLobby(hostTokens, guestTokens);
        var oldGuest = auth.authenticateAccess(value(guestTokens, "accessToken"));
        var gate = new Gate();
        TestService fixture = pausedService(gate);
        var start = startWorker(START_THREAD, () -> fixture.start(lobby));

        try {
            gate.awaitEntered();
            switch (mutation) {
                case "login" -> login("match_host");
                case "refresh" -> {
                    var response = refresh(oldRefresh);
                    assertThat(response.statusCode()).isEqualTo(200);
                    var fresh = auth.authenticateAccess(value(json.readTree(response.body()), "accessToken"));
                    assertThat(fresh.sessionId()).isEqualTo(oldGuest.sessionId());
                    assertThat(fresh.authVersion()).isEqualTo(oldGuest.authVersion());
                    assertThatThrownBy(() -> auth.withActiveMatchAccess(
                            auth.authenticateAccess(value(hostTokens, "accessToken")), oldGuest,
                            ignored -> { throw new AssertionError("stale hash reached admission"); }))
                            .isInstanceOf(AuthFailure.class);
                }
                case "logout" -> assertThat(logout(value(hostTokens, "refreshToken")).statusCode()).isEqualTo(204);
                case "replay" -> error(refresh(oldRefresh), 401, "INVALID_REFRESH_TOKEN");
                case "disable" -> auth.disablePlayer(lobby.guest().id());
                default -> throw new AssertionError(mutation);
            }
        } finally {
            gate.open();
        }
        assertRejected(start, fixture, lobby, AuthFailure.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void startWaitsForEitherPlayersActualLogoutCommitAndDoesNotPublish(boolean guestChanges) throws Exception {
        var lobby = readyLobby(account("match_host"), account("match_guest"));
        var building = new Gate();
        TestService fixture = pausedService(building);
        var start = startWorker(START_THREAD, () -> fixture.start(lobby));
        Pilot changing = guestChanges ? lobby.guest() : lobby.host();
        var committing = commitGate.arm();
        Work<Void> change = null;
        try {
            building.awaitEntered();
            change = startWorker("b06-c-logout", () -> {
                auth.logout(codec.hash(value(changing.tokens(), "refreshToken")));
                return null;
            });
            committing.awaitEntered();
            assertThat(jdbc.queryForObject("SELECT revoked_at IS NULL FROM auth_session WHERE player_id = ?",
                    Boolean.class, changing.id().toString())).isTrue();
            building.open();
            assertWaitingOnAuthorization(start);
            assertWaiting(lobby);
        } finally {
            building.open();
            committing.open();
        }
        change.result();
        assertThat(jdbc.queryForObject("SELECT revoked_at IS NOT NULL FROM auth_session WHERE player_id = ?",
                Boolean.class, changing.id().toString())).isTrue();
        assertRejected(start, fixture, lobby, AuthFailure.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void bothPlayerStripesStayHeldFromTheSecondReadThroughPublication(boolean guestChanges) throws Exception {
        Lobby lobby = readyLobby(account("match_host"), account("match_guest"));
        var gate = queryGate.arm(false);
        TestService fixture = manualService();
        var start = startWorker(START_THREAD, () -> fixture.start(lobby));
        Pilot changing = guestChanges ? lobby.guest() : lobby.host();
        Work<Void> change = null;
        try {
            gate.awaitEntered();
            assertThat(queryGate.reads.get()).isEqualTo(2);
            change = startWorker("b06-c-logout", () -> {
                auth.logout(codec.hash(value(changing.tokens(), "refreshToken")));
                return null;
            });
            assertWaitingOnAuthorization(change);
            // Neither query ties up connection or room admission, and PING cannot invalidate the candidate.
            assertThat(exchange(lobby.host().client(), ping(3)).path("type").asText()).isEqualTo("PONG");
            assertWaiting(lobby);
        } finally {
            gate.open();
        }
        var match = start.result();
        change.result();
        // Publication wins first; committed logout then ends that exact match without waiting for a tick.
        assertThat(rooms.currentMatch(lobby.id())).isNull();
        assertThat(nextEvent()).isInstanceOf(MatchEvent.Started.class);
        assertThat(matches.cancel(match)).isFalse();
        assertThat(nextEvent()).isInstanceOfSatisfying(MatchEvent.Ended.class, ended -> {
            assertThat(ended.matchId()).isEqualTo(match.loop.matchId);
            assertThat(ended.reason()).isEqualTo(EndReason.PARTICIPANT_INELIGIBLE);
        });
    }

    @Test
    void aSecondAccessQueryFailureCancelsRegistrationWithoutChangingTheWaitingRoom() throws Exception {
        var lobby = readyLobby(account("match_host"), account("match_guest"));
        var gate = queryGate.arm(true);
        TestService fixture = manualService();
        var start = startWorker(START_THREAD, () -> fixture.start(lobby));
        try {
            gate.awaitEntered();
            assertThat(queryGate.reads.get()).isEqualTo(2);
        } finally {
            gate.open();
        }
        assertRejected(start, fixture, lobby, DataAccessException.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void earliestDeadlineAtSecondReadOrWhileWaitingForConnectionMonitorRejectsPublication(boolean waitForMonitor)
            throws Exception {
        var host = account("match_host");
        clock.advance(Duration.ofSeconds(1));
        var lobby = readyLobby(host, account("match_guest"));
        var gate = queryGate.arm(false);
        TestService fixture = manualService();
        var start = startWorker(START_THREAD, () -> fixture.start(lobby));
        Instant deadline = Instant.parse(value(host, "expiresAt"));
        try {
            gate.awaitEntered();
            if (waitForMonitor) {
                synchronized (registry) {
                    gate.open();
                    await().atMost(Duration.ofSeconds(5)).until(() -> start.thread().getState() == Thread.State.BLOCKED);
                    clock.set(deadline);
                }
            } else {
                clock.set(deadline);
            }
        } finally {
            gate.open();
        }
        assertRejected(start, fixture, lobby, AuthFailure.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rollbackPreservesDatabaseAccessAndOnlyPreInvalidationFailurePreservesTheOldBinding(boolean afterInvalidation)
            throws Exception {
        var lobby = readyLobby(account("match_host"), account("match_guest"));
        var guest = lobby.guest();
        var building = new Gate();
        TestService fixture = pausedService(building);
        var start = startWorker(START_THREAD, () -> fixture.start(lobby));

        try {
            building.awaitEntered();
            if (afterInvalidation) {
                doAnswer(call -> {
                    call.callRealMethod();
                    throw new IllegalStateException("rollback after binding invalidation");
                }).when(observedRegistry).invalidateBattleAccess(guest.id());
            } else {
                var beforeInvalidation = commitGate.arm("rotateAccess");
                commitGate.forceRollback();
                beforeInvalidation.open();
            }
            assertThatThrownBy(() -> auth.refresh(codec.hash(value(guest.tokens(), "refreshToken"))))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(me(value(guest.tokens(), "accessToken")).statusCode()).isEqualTo(200);
            if (afterInvalidation) {
                assertThat(registry.battleAccess(guest.id(), guest.socket(), clock.instant())).isNull();
                handler.cleanExpiredRooms(); // Make the new scan/cleanup branch deterministic before publication.
            } else {
                assertThat(registry.find(guest.id())).isSameAs(guest.socket());
            }
        } finally {
            building.open();
        }

        if (afterInvalidation) {
            assertRejected(start, fixture, lobby, RoomManager.RoomException.class);
            assertThatThrownBy(() -> matches.start(lobby.id(), lobby.host().socket()))
                    .isInstanceOfSatisfying(RoomManager.RoomException.class,
                            failure -> assertThat(failure.code).isEqualTo("INVALID_STATE"));
            var replacement = connect(guest.tokens(), "");
            receive(lobby.host().client());
            assertRoom(exchange(replacement, command("RESUME", lobby.id(), 1, "{}")), "WAITING", 2);
            receive(lobby.host().client());
            assertRoom(exchange(replacement, command("READY", lobby.id(), 2, READY)), "WAITING", 2);
            receive(lobby.host().client());
            assertThat(matches.start(lobby.id(), lobby.host().socket())).isNotNull();
        } else {
            assertThat(start.result()).isSameAs(rooms.currentMatch(lobby.id()));
        }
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

    private TestService manualService() {
        return manualService((id, players) -> SharedWorld.create(id, players, 900));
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

    private static void assertWaitingOnAuthorization(Work<?> work) {
        await().atMost(Duration.ofSeconds(5)).until(() -> work.future().isDone()
                || work.thread().getState() == Thread.State.WAITING
                && java.util.Arrays.stream(work.thread().getStackTrace()).anyMatch(frame ->
                        frame.getClassName().endsWith("PlayerAuthorizationCoordinator")));
        assertThat(work.future().isDone()).as("actual wait inside the shared player authorization boundary").isFalse();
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

    @TestConfiguration(proxyBeanMethods = false)
    static class QueryConfiguration {
        @Bean
        SecondAccessQuery secondAccessQuery(ConnectionRegistry registry, RoomManager rooms) {
            return new SecondAccessQuery(registry, rooms);
        }
    }

    @Intercepts({
        @Signature(type = Executor.class, method = "query",
                args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}),
        @Signature(type = Executor.class, method = "query",
                args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class,
                        CacheKey.class, BoundSql.class})
    })
    static class SecondAccessQuery implements Interceptor {
        private final ConnectionRegistry registry;
        private final RoomManager rooms;
        private final AtomicInteger reads = new AtomicInteger();
        private volatile Gate gate;
        private boolean fail;

        SecondAccessQuery(ConnectionRegistry registry, RoomManager rooms) {
            this.registry = registry;
            this.rooms = rooms;
        }

        Gate arm(boolean fail) {
            reads.set(0);
            this.fail = fail;
            gate = new Gate();
            return gate;
        }

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            Object result = invocation.proceed();
            Gate current = gate;
            if (current != null && Thread.currentThread().getName().equals(START_THREAD)
                    && ((MappedStatement) invocation.getArgs()[0]).getId().endsWith(".access")) {
                assertThat(Thread.holdsLock(registry) || Thread.holdsLock(rooms)).isFalse();
                if (reads.incrementAndGet() == 2) {
                    gate = null;
                    current.pause();
                    if (fail) throw new SQLTransientConnectionException("controlled second Access read failure");
                }
            }
            return result;
        }
    }
}
