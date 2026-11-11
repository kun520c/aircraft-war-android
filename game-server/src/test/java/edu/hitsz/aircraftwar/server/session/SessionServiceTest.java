package edu.hitsz.aircraftwar.server.session;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SessionServiceTest {
    private final MutableClock clock = new MutableClock();
    private final InMemorySessionStore store = new InMemorySessionStore(new SessionProperties(Duration.ofHours(2), 2), clock);
    private final SessionService service = new SessionService(store, new SecureRandom());

    @Test
    void createsIndependentIdentityAndCredentialsForSameNickname() {
        var first = service.create("  飞行员_A01  ");
        var second = service.create("飞行员_A01");
        assertThat(first.playerId()).isNotEqualTo(second.playerId());
        assertThat(first.accessToken()).isNotEqualTo(second.accessToken()).matches("[A-Za-z0-9_-]{43}");
        assertThat(Base64.getUrlDecoder().decode(first.accessToken())).hasSize(32);
        assertThat(first.expiresAt()).isEqualTo(clock.instant().plus(Duration.ofHours(2)));
        assertThat(service.validate(first.accessToken())).contains(new PlayerIdentity(first.playerId(), "飞行员_A01"));
        assertThat(service.validate(second.accessToken())).contains(new PlayerIdentity(second.playerId(), "飞行员_A01"));
        assertThat(first.toString()).doesNotContain(first.accessToken()).contains("<redacted>");
    }

    @Test
    void rejectsMissingUnknownOrIdentityInPlaceOfToken() {
        var session = service.create("pilot");
        for (String value : new String[] {null, "", "unknown", session.playerId(), "pilot", " " + session.accessToken()}) {
            assertThat(service.validate(value)).isEmpty();
        }
        var restarted = new SessionService(new InMemorySessionStore(new SessionProperties(Duration.ofHours(2), 2), clock), new SecureRandom());
        assertThat(restarted.validate(session.accessToken())).isEmpty();
        assertThat(store.storedCount()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void usesStrictExpiryBoundaryAndReclaimsExpiredEntry(long nanoseconds) {
        var session = service.create("pilot");
        clock.set(session.expiresAt().plusNanos(nanoseconds));
        assertThat(service.validate(session.accessToken()).isPresent()).isEqualTo(nanoseconds < 0);
        assertThat(store.storedCount()).isEqualTo(nanoseconds < 0 ? 1 : 0);
        assertThat(service.validate(session.accessToken()).isPresent()).isEqualTo(nanoseconds < 0);
    }

    @Test
    void validationDoesNotExtendExpiryOrMutateReturnedIdentity() {
        var session = service.create("pilot");
        var player = service.validate(session.accessToken()).orElseThrow();
        clock.set(session.expiresAt().minusSeconds(1));
        assertThat(service.validate(session.accessToken())).contains(player);
        clock.set(session.expiresAt());
        assertThat(service.validate(session.accessToken())).isEmpty();
        assertThat(player).isEqualTo(new PlayerIdentity(session.playerId(), "pilot"));
    }

    @Test
    void honorsConfiguredTtlAndReclaimsBeforeCapacityDecision() {
        var localStore = new InMemorySessionStore(new SessionProperties(Duration.ofSeconds(30), 1), clock);
        var local = new SessionService(localStore, new SecureRandom());
        var first = local.create("first");
        assertThat(first.expiresAt()).isEqualTo(clock.instant().plusSeconds(30));
        assertThatThrownBy(() -> local.create("second")).isInstanceOfSatisfying(SessionException.class,
                error -> assertThat(error.error()).isEqualTo(SessionException.Error.SESSION_CAPACITY_EXCEEDED));
        assertThat(localStore.storedCount()).isEqualTo(1);
        assertThat(local.validate(first.accessToken())).isPresent();
        clock.set(first.expiresAt());
        var second = local.create("second");
        assertThat(local.validate(first.accessToken())).isEmpty();
        assertThat(local.validate(second.accessToken())).isPresent();
        assertThat(localStore.storedCount()).isEqualTo(1);
    }

    @Test
    void collisionRetriesDoNotOverwriteExistingSession() {
        var first = store.create("A", () -> "player-a", () -> "token-a");
        var ids = new ArrayDeque<>(List.of("player-a", "player-b"));
        var tokens = new ArrayDeque<>(List.of("token-a", "token-b"));
        var second = store.create("B", ids::remove, tokens::remove);
        assertThat(second.playerId()).isEqualTo("player-b");
        assertThat(second.accessToken()).isEqualTo("token-b");
        assertThat(store.validate(first.accessToken())).contains(new PlayerIdentity("player-a", "A"));
        assertThat(store.storedCount()).isEqualTo(2);
    }

    @Test
    void invalidNicknameCannotEnterStoreThroughInternalService() {
        assertThatThrownBy(() -> service.create("\nsecret")).isInstanceOf(SessionException.class);
        assertThatThrownBy(() -> service.create(null)).isInstanceOf(SessionException.class);
        assertThat(store.storedCount()).isZero();
    }
}
