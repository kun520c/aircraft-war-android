package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthCommitTestConfiguration.Gate;
import edu.hitsz.aircraftwar.server.auth.AuthMapper;
import edu.hitsz.aircraftwar.server.auth.AuthTransactions;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static edu.hitsz.aircraftwar.server.battle.MatchTestSupport.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Real HTTP/MySQL/WS transactions; controlled scheduler and latches isolate the commit races. */
@Import(RecoveryTransactionIntegrationTest.Configuration.class)
@Timeout(40)
class RecoveryTransactionIntegrationTest extends RecoveryNetworkTestSupport {
    @Autowired private AtomicLong recoveryNanos;
    @Autowired private TransactionFault fault;
    @MockitoSpyBean private ConnectionRegistry observedRegistry;
    @MockitoSpyBean private AuthTransactions observedAuth;
    @MockitoSpyBean(name = "transactionMatches") private RoomMatchService observedMatches;

    @TestConfiguration(proxyBeanMethods = false)
    static class Configuration {
        @Bean AtomicLong recoveryNanos() { return new AtomicLong(); }
        @Bean TransactionFault transactionFault(DataSource dataSource, ConnectionRegistry registry, RoomManager rooms) {
            return new TransactionFault(dataSource, registry, rooms);
        }
        @Bean @Primary RoomMatchService transactionMatches(ConnectionRegistry registry, RoomManager rooms,
                AuthTransactions auth, AtomicLong recoveryNanos) {
            return new RoomMatchService(registry, rooms, auth, new ManualScheduler(), recoveryNanos::get,
                    (id, ids, difficulty) -> SharedWorld.create(id, ids, difficulty, 2, 60, 1500));
        }
    }

    @ParameterizedTest @ValueSource(strings = {"before_fence", "after_fence", "commit_killed"})
    void failedRealRefreshNeverDestroysLegalMatchAndRequiresVerifiedCredentials(String failure) throws Exception {
        Battle battle = startBattle(failure);
        var old = battle.runtime().participants.getFirst();
        if (failure.equals("after_fence")) {
            AtomicBoolean once = new AtomicBoolean();
            doAnswer(call -> {
                call.callRealMethod();
                if (once.compareAndSet(false, true)) throw new IllegalStateException("controlled rollback after fence");
                return null;
            }).when(observedRegistry).invalidateBattleAccess(old.player().playerId());
        } else fault.arm(failure);
        var response = refresh(value(battle.a(), "refreshToken"));
        error(response, failure.equals("commit_killed") ? 503 : 500,
                failure.equals("commit_killed") ? "AUTH_SERVICE_UNAVAILABLE" : "INTERNAL_ERROR");
        assertThat(rooms.currentMatch(room)).isSameAs(battle.runtime());
        assertThat(battle.runtime().result).isNull();
        assertThat(me(value(battle.a(), "accessToken")).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT used_at IS NULL FROM auth_refresh_token r JOIN auth_session s "
                + "ON s.session_id=r.session_id WHERE s.player_id=?", Boolean.class, old.player().playerId().toString())).isTrue();
        if (failure.equals("before_fence")) {
            assertThat(registry.battleAccess(old.player().playerId(), old.session(), clock.instant())).isSameAs(old);
            move(battle.host(), 1, 0); sendWs(battle.host(), "PING", null, "{}"); next(battle.host(), "PONG"); step(battle.runtime());
            assertThat(next(battle.host(), "SNAPSHOT").path("payload").path("players").get(0).path("x").asDouble())
                    .isCloseTo(179.6, within(1e-8));
        } else {
            assertThat(registry.battleAccess(old.player().playerId(), old.session(), clock.instant())).isNull();
            if (failure.equals("commit_killed")) assertThat(fault.killed).isTrue();
        }
        Client recovered = connect(battle.a(), "");
        JsonNode snapshot = resume(recovered, battle.guest());
        assertThat(snapshot.path("payload").path("matchId").asText()).isEqualTo(matchId);
        move(recovered, 1, 0); sendWs(recovered, "PING", null, "{}"); next(recovered, "PONG"); step(battle.runtime());
        assertThat(next(recovered, "SNAPSHOT").path("tick").asLong()).isGreaterThan(snapshot.path("tick").asLong());
        sendWs(recovered, "LEAVE_ROOM", room, "{}");
        assertThat(next(battle.guest(), "GAME_ENDED").path("payload").path("reason").asText()).isEqualTo("CANCELLED");
    }

    @Test void pendingCommitFencesOldControlWhileWorldAdvancesAndResumeWaitsForDatabaseOutcome() throws Exception {
        Battle battle = startBattle("pending");
        var original = battle.runtime().participants.getFirst();
        move(battle.host(), 1, 0); move(battle.guest(), -1, 0);
        sendWs(battle.host(), "PING", null, "{}"); next(battle.host(), "PONG");
        sendWs(battle.guest(), "PING", null, "{}"); next(battle.guest(), "PONG");
        Gate gate = fault.arm("pending");
        AtomicReference<Thread> resumeThread = new AtomicReference<>();
        CountDownLatch attempted = new CountDownLatch(1);
        Gate resumeClaimed = new Gate();
        AtomicBoolean capture = new AtomicBoolean();
        doAnswer(call -> {
            if (capture.compareAndSet(true, false)) {
                resumeThread.set(Thread.currentThread()); attempted.countDown(); resumeClaimed.pause();
            }
            return call.callRealMethod();
        }).when(observedAuth).withActiveAccess(any(), any());
        capture.set(true); sendWs(battle.host(), "RESUME", room, "{}");
        resumeClaimed.awaitEntered();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var changing = executor.submit(() -> refresh(value(battle.a(), "refreshToken")));
            JsonNode tokens;
            try {
                gate.awaitEntered();
                assertThat(registry.battleAccess(original.player().playerId(), original.session(), clock.instant())).isNull();
                synchronized (rooms) {
                    var member = battle.runtime().room.members.get(original.player().playerId());
                    assertThat(member.authorizationPending).isTrue(); assertThat(member.session).isNull();
                }
                step(battle.runtime());
                JsonNode continued = next(battle.guest(), "SNAPSHOT");
                assertThat(continued.path("payload").path("players").get(0).path("x").asDouble()).isEqualTo(170);
                assertThat(continued.path("payload").path("players").get(1).path("x").asDouble()).isCloseTo(331.4, within(1e-8));
                assertThat(attempted.await(5, TimeUnit.SECONDS)).isTrue();
                resumeClaimed.open();
                await().atMost(Duration.ofSeconds(2)).until(() -> resumeThread.get().getState() == Thread.State.WAITING);
                assertThat(changing.isDone()).isFalse();
                assertThat(rooms.currentMatch(room)).isSameAs(battle.runtime());
            } finally { resumeClaimed.open(); gate.open(); }
            var response = changing.get(5, TimeUnit.SECONDS);
            assertThat(response.statusCode()).isEqualTo(200); tokens = json.readTree(response.body());
            error(me(value(battle.a(), "accessToken")), 401, "UNAUTHENTICATED");
            Client recovered = connect(tokens, "");
            JsonNode resumed = resume(recovered, battle.guest());
            assertThat(resumed.path("tick").asLong()).isOne();
            move(recovered, 1, 0); sendWs(recovered, "PING", null, "{}"); next(recovered, "PONG");
            step(battle.runtime());
            assertThat(next(recovered, "SNAPSHOT").path("payload").path("players").get(0).path("x").asDouble())
                    .isCloseTo(179.6, within(1e-8));
            sendWs(recovered, "LEAVE_ROOM", room, "{}"); next(battle.guest(), "GAME_ENDED");
        }
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void refreshAndClaimedLeaveHaveOneConsistentLifecycleWinner(boolean leaveFirst) throws Exception {
        Battle battle = startBattle("leave_" + leaveFirst);
        if (leaveFirst) {
            sendWs(battle.host(), "LEAVE_ROOM", room, "{}"); next(battle.guest(), "GAME_ENDED");
            var response = refresh(value(battle.a(), "refreshToken")); assertThat(response.statusCode()).isEqualTo(200);
            Client next = connect(json.readTree(response.body()), ""); sendWs(next, "RESUME", room, "{}");
            assertThat(receive(next).path("payload").path("code").asText()).isEqualTo("RESUME_EXPIRED");
        } else {
            Gate claimed = new Gate();
            doAnswer(call -> { claimed.pause(); return call.callRealMethod(); }).when(observedMatches).cancelParticipant(any(), any());
            sendWs(battle.host(), "LEAVE_ROOM", room, "{}");
            JsonNode tokens;
            try {
                claimed.awaitEntered();
                var response = refresh(value(battle.a(), "refreshToken")); assertThat(response.statusCode()).isEqualTo(200);
                tokens = json.readTree(response.body());
            } finally { claimed.open(); }
            assertThat(rooms.currentMatch(room)).isSameAs(battle.runtime());
            assertThat(((Registration) battle.runtime().task).cancellations().get()).isZero();
            Client recovered = connect(tokens, ""); resume(recovered, battle.guest());
            sendWs(recovered, "LEAVE_ROOM", room, "{}"); next(battle.guest(), "GAME_ENDED");
        }
        assertThat(battle.runtime().result.reason()).isEqualTo(MatchEvent.EndReason.CANCELLED);
        assertThat(((Registration) battle.runtime().task).cancellations().get()).isOne();
        assertThat(matches.cancel(battle.runtime())).isFalse();
        pingBarrier(battle.guest());
    }

    private void step(RoomMatch match) { recoveryNanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(40)); ((Registration) match.task).step().run(); }

    @Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
    static final class TransactionFault implements Interceptor {
        private final DataSource dataSource;
        private final ConnectionRegistry registry;
        private final RoomManager rooms;
        private final AtomicReference<String> next = new AtomicReference<>();
        private volatile Gate gate;
        volatile boolean killed;
        TransactionFault(DataSource dataSource, ConnectionRegistry registry, RoomManager rooms) {
            this.dataSource = dataSource; this.registry = registry; this.rooms = rooms;
        }
        Gate arm(String mode) { killed = false; gate = new Gate(); next.set(mode); return gate; }
        @Override public Object intercept(Invocation invocation) throws Throwable {
            Object result = invocation.proceed();
            if (!((MappedStatement) invocation.getArgs()[0]).getId().equals(AuthMapper.class.getName() + ".rotateAccess")) return result;
            String mode = next.getAndSet(null);
            if (mode == null) return result;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void beforeCommit(boolean readOnly) {
                    if (mode.equals("before_fence")) throw new IllegalStateException("controlled rollback before fence");
                }
                @Override public void beforeCompletion() {
                    assertThat(Thread.holdsLock(registry) || Thread.holdsLock(rooms)).isFalse();
                    if (mode.equals("pending")) gate.pause();
                    if (mode.equals("commit_killed")) {
                        var current = DataSourceUtils.getConnection(dataSource);
                        try (var query = current.createStatement(); var rows = query.executeQuery("SELECT CONNECTION_ID()")) {
                            rows.next();
                            try (var independent = dataSource.getConnection(); var kill = independent.createStatement()) {
                                kill.execute("KILL CONNECTION " + rows.getLong(1)); killed = true;
                            }
                        } catch (java.sql.SQLException failure) { throw new AssertionError("Fault injection failed", failure); }
                    }
                }
            });
            return result;
        }
    }
}
