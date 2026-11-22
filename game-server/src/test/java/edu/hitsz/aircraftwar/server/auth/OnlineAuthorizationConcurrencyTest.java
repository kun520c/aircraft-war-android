package edu.hitsz.aircraftwar.server.auth;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/** Pause an actual HTTP login on either side of the final account check. */
class OnlineAuthorizationConcurrencyTest extends AuthHttpTestSupport {
    @MockitoSpyBean private PasswordEncoder encoder;
    @MockitoSpyBean private edu.hitsz.aircraftwar.server.battle.RoomManager rooms;

    @Test
    void disableWhilePasswordIsBeingVerifiedPreventsPublication() throws Exception {
        var id = UUID.fromString(value(register("race_disable"), "playerId"));
        var verified = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            Object matched = call.callRealMethod();
            verified.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return matched;
        }).when(encoder).matches(any(), any());

        try (var workers = Executors.newSingleThreadExecutor()) {
            var login = workers.submit(() -> post("/api/v1/auth/login", Map.of("username", "race_disable", "password", PASSWORD)));
            try {
                assertThat(verified.await(5, TimeUnit.SECONDS)).isTrue();
                sessions.disablePlayer(id);
            } finally { release.countDown(); }
            error(login.get(10, TimeUnit.SECONDS), 401, "INVALID_CREDENTIALS");
        }
    }

    @Test
    void disableQueuedAfterAccountCommitRevokesThePublishedSession() throws Exception {
        var id = UUID.fromString(value(register("race_publish"), "playerId"));
        var checked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            checked.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return call.callRealMethod();
        }).when(rooms).sessionRevoked(id);

        try (var workers = Executors.newFixedThreadPool(2)) {
            var login = workers.submit(() -> login("race_publish"));
            assertThat(checked.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(jdbc.queryForObject("SELECT last_login_at IS NOT NULL FROM player_account WHERE player_id=?",
                    Boolean.class, id.toString())).isTrue();
            var thread = new AtomicReference<Thread>();
            var disable = workers.submit(() -> {
                thread.set(Thread.currentThread());
                sessions.disablePlayer(id);
            });
            try {
                await().atMost(Duration.ofSeconds(5)).until(() -> thread.get() != null && thread.get().getState() == Thread.State.BLOCKED);
            } finally { release.countDown(); }
            var response = login.get(10, TimeUnit.SECONDS);
            disable.get(10, TimeUnit.SECONDS);
            error(me(value(response, "accessToken")), 401, "UNAUTHENTICATED");
            error(post("/api/v1/auth/login", Map.of("username", "race_publish", "password", PASSWORD)), 401, "INVALID_CREDENTIALS");
        }
    }

    @Test
    void alreadyAuthenticatedLogoutCannotRevokeASuccessorOrAnotherPlayer() throws Exception {
        register("late_logout");
        var old = sessions.authenticate(value(login("late_logout"), "accessToken"));
        register("other_pilot");
        var other = login("other_pilot");
        var current = login("late_logout");
        assertThatThrownBy(() -> sessions.logout(old)).isInstanceOfSatisfying(AuthFailure.class,
                e -> assertThat(e.code()).isEqualTo(AuthFailure.Code.UNAUTHENTICATED));
        assertThat(me(value(current, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(me(value(other, "accessToken")).statusCode()).isEqualTo(200);
    }
}
