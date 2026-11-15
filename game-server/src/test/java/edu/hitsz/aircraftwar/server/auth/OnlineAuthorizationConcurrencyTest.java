package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.auth.AuthCommitTestConfiguration.CommitGate;
import edu.hitsz.aircraftwar.server.auth.AuthCommitTestConfiguration.Gate;
import java.time.Duration;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.socket.TextMessage;
import edu.hitsz.aircraftwar.server.battle.ConnectionRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@Import(AuthCommitTestConfiguration.class)
class OnlineAuthorizationConcurrencyTest extends OnlineAuthorizationSupport {
    @MockitoSpyBean private ConnectionRegistry observedRegistry;
    @Autowired private AuthTransactions transactions;
    @Autowired private TokenCodec codec;
    @Autowired private AuthMapper mapper;
    @Autowired private org.springframework.transaction.PlatformTransactionManager transactionManager;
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

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"refresh", "login", "replay", "disable"})
    void roomCommandWaitsForEveryAuthMutationCommit(String mutation) throws Exception {
        var original = account("s1_all_commits");
        var tokens = mutation.equals("replay")
                ? json.readTree(refresh(value(original, "refreshToken")).body()) : original;
        Client client = connect(tokens, "");
        var session = registry.find(players.getFirst());
        String statement = switch (mutation) {
            case "refresh" -> "rotateAccess";
            case "login" -> "advanceLogin";
            case "disable" -> "disablePlayer";
            default -> "revoke";
        };
        Gate gate = commitGate.arm(statement);
        Task change = start("s1-auth-change", () -> {
            switch (mutation) {
                case "refresh", "replay" -> transactions.refresh(codec.hash(value(original, "refreshToken")));
                case "disable" -> transactions.disablePlayer(players.getFirst());
                case "login" -> {
                    CredentialUser user = mapper.credentialsByUsername("s1_all_commits");
                    try { transactions.login(user); } finally { user.eraseCredentials(); }
                }
                default -> throw new AssertionError(mutation);
            }
        });
        Task command = null;
        try {
            gate.awaitEntered();
            command = start("s1-room-command", () -> handler.handleMessage(session,
                    new TextMessage(command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))));
            assertCoordinatedWait(command);
        } finally {
            gate.release.countDown(); change.finish();
            if (command != null) command.finish();
        }
        assertThat(receive(client).path("payload").path("code").asText()).isEqualTo("UNAUTHENTICATED");
        assertThat(client.listener().closed.get(5, TimeUnit.SECONDS)).isEqualTo(1008);
    }

    @Test
    void failedPhysicalCommitFinishesBeforeRoomRechecksRolledBackAccess() throws Exception {
        var tokens = account("s1_commit_failure");
        Client client = connect(tokens, "");
        var session = registry.find(players.getFirst());
        Gate gate = commitGate.arm("rotateAccess");
        commitGate.killConnection = true;
        Task refresh = start("s1-refresh", () -> transactions.refresh(codec.hash(value(tokens, "refreshToken"))));
        Task command = null;
        try {
            gate.awaitEntered();
            command = start("s1-room-command", () -> handler.handleMessage(session,
                    new TextMessage(command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))));
            assertCoordinatedWait(command);
        } finally {
            gate.release.countDown();
            org.assertj.core.api.Assertions.assertThatThrownBy(refresh::finish)
                    .isInstanceOf(java.util.concurrent.ExecutionException.class);
            if (command != null) command.finish();
        }
        assertThat(commitGate.killed).isTrue();
        assertRoom(receive(client), "WAITING", 1);
        assertThat(me(value(tokens, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(count("auth_refresh_token")).isOne();
    }

    @Test
    void ambientTransactionIsRejectedBeforeMemoryMutationOrAuthWrite() throws Exception {
        var tokens = account("s1_ambient");
        Client client = connect(tokens, "");
        var session = registry.find(players.getFirst());
        var outer = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> outer.executeWithoutResult(status -> {
            try { handler.handleMessage(session, new TextMessage(command("CREATE_ROOM", null, 1,
                    "{\"difficulty\":\"EASY\"}"))); }
            catch (Exception failure) { throw new IllegalStateException(failure); }
        })).isInstanceOf(IllegalStateException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> outer.executeWithoutResult(status ->
                transactions.logout(codec.hash(value(tokens, "refreshToken")))))
                .isInstanceOf(IllegalStateException.class);
        assertRoom(exchange(client, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}")), "WAITING", 1);
    }

    @Test
    void accessExpiryWhileWaitingForPlayerBoundaryIsRejected() throws Exception {
        var tokens = account("s1_wait_expiry");
        Client client = connect(tokens, "");
        var session = registry.find(players.getFirst());
        Gate gate = commitGate.arm();
        // Rollback leaves the credential valid in DB; only elapsed time must cause the rejection.
        commitGate.rollback = true;
        Task logout = start("s1-rollback", () -> transactions.logout(codec.hash(value(tokens, "refreshToken"))));
        Task command = null;
        try {
            gate.awaitEntered();
            command = start("s1-room-command", () -> handler.handleMessage(session,
                    new TextMessage(command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"))));
            assertCoordinatedWait(command);
            clock.set(java.time.Instant.parse(value(tokens, "expiresAt")));
        } finally {
            gate.release.countDown();
            org.assertj.core.api.Assertions.assertThatThrownBy(logout::finish)
                    .isInstanceOf(java.util.concurrent.ExecutionException.class);
            if (command != null) command.finish();
        }
        assertThat(jdbc.queryForObject("SELECT revoked_at IS NULL FROM auth_session", Boolean.class)).isTrue();
        assertThat(receive(client).path("payload").path("code").asText()).isEqualTo("UNAUTHENTICATED");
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
}
