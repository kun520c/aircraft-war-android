package edu.hitsz.aircraftwar.server.auth;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.socket.TextMessage;
import edu.hitsz.aircraftwar.server.battle.ConnectionRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@Import(OnlineAuthorizationConcurrencyTest.GateConfiguration.class)
class OnlineAuthorizationConcurrencyTest extends OnlineAuthorizationSupport {
    @MockitoSpyBean private ConnectionRegistry observedRegistry;
    @Autowired private AuthTransactions transactions;
    @Autowired private TokenCodec codec;
    @Autowired private CommitGate commitGate;

    @Test
    void logoutCannotCommitBetweenAcceptedAuthorizationAndRoomMutation() throws Exception {
        var tokens = account("s1_check_race");
        Client client = connect(tokens, "");
        var session = registry.find(players.getFirst());
        Gate checked = new Gate();
        AtomicBoolean armed = new AtomicBoolean(true);
        doAnswer(call -> {
            Object current = call.callRealMethod();
            if (Thread.currentThread().getName().equals("s1-room-command") && armed.compareAndSet(true, false)) {
                checked.pause();
            }
            return current;
        }).when(observedRegistry).isCurrent(any(), any());
        Task command = start("s1-room-command", () -> handler.handleMessage(session,
                new TextMessage(command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))));
        Task logout = null;
        try {
            checked.awaitEntered();
            logout = start("s1-logout", () -> transactions.logout(codec.hash(value(tokens, "refreshToken"))));
            assertCoordinatedWait(logout);
        } finally {
            checked.release.countDown();
            command.finish();
            if (logout != null) logout.finish();
        }
        String room = receive(client).path("roomId").asText();
        denied(client, command("READY", room, 2, "{\"ready\":true}"), "UNAUTHENTICATED", 1008);
    }

    @Test
    void roomCommandWaitsForActualLogoutCommitThenRejects() throws Exception {
        var tokens = account("s1_commit_race");
        Client client = connect(tokens, "");
        var session = registry.find(players.getFirst());
        Gate gate = commitGate.arm();
        Task logout = start("s1-logout", () -> transactions.logout(codec.hash(value(tokens, "refreshToken"))));
        Task command = null;
        try {
            gate.awaitEntered();
            // Another connection still sees the uncommitted session as active.
            assertThat(jdbc.queryForObject("SELECT revoked_at IS NULL FROM auth_session", Boolean.class)).isTrue();
            command = start("s1-room-command", () -> handler.handleMessage(session,
                    new TextMessage(command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))));
            assertCoordinatedWait(command);
        } finally {
            gate.release.countDown();
            logout.finish();
            if (command != null) command.finish();
        }
        assertThat(receive(client).path("payload").path("code").asText()).isEqualTo("UNAUTHENTICATED");
        assertThat(client.listener().closed.get(5, TimeUnit.SECONDS)).isEqualTo(1008);
    }

    // Observe either completion (old baseline) or the actual coordinator wait; never infer ordering from sleep.
    private static void assertCoordinatedWait(Task task) {
        await().atMost(Duration.ofSeconds(5)).until(() -> task.future.isDone() ||
                java.util.Arrays.stream(task.thread.getStackTrace()).anyMatch(frame ->
                        frame.getClassName().endsWith("PlayerAuthorizationCoordinator"))
                        && task.thread.getState() == Thread.State.WAITING);
        assertThat(task.future.isDone()).as("operation must wait for the same player's authorization boundary").isFalse();
    }

    private static Task start(String name, ThrowingRunnable action) {
        FutureTask<Void> future = new FutureTask<>(() -> { action.run(); return null; });
        Thread thread = new Thread(future, name);
        thread.start();
        return new Task(thread, future);
    }
    private record Task(Thread thread, FutureTask<Void> future) {
        void finish() throws Exception { future.get(10, TimeUnit.SECONDS); }
    }
    private interface ThrowingRunnable { void run() throws Exception; }
    static final class Gate {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        void pause() {
            entered.countDown();
            try { assertThat(release.await(10, TimeUnit.SECONDS)).as("release controlled gate").isTrue(); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
        }
        void awaitEntered() throws Exception { assertThat(entered.await(5, TimeUnit.SECONDS)).as("enter controlled gate").isTrue(); }
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class GateConfiguration {
        @Bean CommitGate commitGate() { return new CommitGate(); }
    }
    @Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
    static class CommitGate implements Interceptor {
        private final java.util.concurrent.atomic.AtomicReference<Gate> next = new java.util.concurrent.atomic.AtomicReference<>();
        Gate arm() { Gate gate = new Gate(); next.set(gate); return gate; }
        @Override public Object intercept(Invocation invocation) throws Throwable {
            Object result = invocation.proceed();
            if (((MappedStatement) invocation.getArgs()[0]).getId().equals(AuthMapper.class.getName() + ".revoke")) {
                Gate gate = next.getAndSet(null);
                if (gate != null) TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void beforeCommit(boolean readOnly) { gate.pause(); }
                });
            }
            return result;
        }
    }
}
