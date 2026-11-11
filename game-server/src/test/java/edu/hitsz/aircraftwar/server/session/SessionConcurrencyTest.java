package edu.hitsz.aircraftwar.server.session;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SessionConcurrencyTest {
    private final MutableClock clock = new MutableClock();
    private final InMemorySessionStore store = new InMemorySessionStore(new SessionProperties(Duration.ofMinutes(2), 3), clock);
    private final SessionService service = new SessionService(store, new SecureRandom());

    @Test
    void simultaneousCreationsNeverExceedConfiguredCapacity() throws Exception {
        var results = race(16, this::createOrReject);
        assertSuccessfulCount(results, 3);
        assertThat(store.storedCount()).isEqualTo(3);
    }

    @Test
    void exactlyOneContenderWinsLastSlotWithoutEvictingValidPlayers() throws Exception {
        var first = service.create("first");
        var second = service.create("second");
        assertSuccessfulCount(race(12, this::createOrReject), 1);
        assertThat(store.storedCount()).isEqualTo(3);
        assertThat(service.validate(first.accessToken())).isPresent();
        assertThat(service.validate(second.accessToken())).isPresent();
    }

    @Test
    void expiredFullStoreCanBeFilledAgainUnderContention() throws Exception {
        var old = List.of(service.create("a"), service.create("b"), service.create("c"));
        clock.set(old.getFirst().expiresAt());
        assertSuccessfulCount(race(12, this::createOrReject), 3);
        assertThat(store.storedCount()).isEqualTo(3);
        old.forEach(session -> assertThat(service.validate(session.accessToken())).isEmpty());
    }

    @Test
    void validationCleanupAndCreationShareTheSameCapacityBoundary() throws Exception {
        var expired = List.of(service.create("a"), service.create("b"));
        clock.set(MutableClock.START.plusSeconds(60));
        var survivor = service.create("survivor");
        clock.set(expired.getFirst().expiresAt());
        var barrier = new CyclicBarrier(12);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = new ArrayList<Callable<Optional<IssuedSession>>>();
            for (int i = 0; i < 12; i++) {
                final int index = i;
                tasks.add(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    if (index < 4) {
                        assertThat(service.validate(expired.get(index % 2).accessToken())).isEmpty();
                        return Optional.empty();
                    }
                    return createOrReject();
                });
            }
            var futures = tasks.stream().map(executor::submit).toList();
            var created = new ArrayList<Optional<IssuedSession>>();
            for (var future : futures) {
                created.add(future.get(10, TimeUnit.SECONDS));
            }
            assertSuccessfulCount(created, 2);
        }
        assertThat(store.storedCount()).isEqualTo(3);
        assertThat(service.validate(survivor.accessToken())).contains(new PlayerIdentity(survivor.playerId(), "survivor"));
    }

    private Optional<IssuedSession> createOrReject() {
        try {
            return Optional.of(service.create("same_name"));
        } catch (SessionException error) {
            assertThat(error.error()).isEqualTo(SessionException.Error.SESSION_CAPACITY_EXCEEDED);
            return Optional.empty();
        }
    }

    private static List<Optional<IssuedSession>> race(int count, Callable<Optional<IssuedSession>> action) throws Exception {
        var barrier = new CyclicBarrier(count);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Optional<IssuedSession>> task = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return action.call();
            };
            var futures = java.util.stream.IntStream.range(0, count).mapToObj(i -> executor.submit(task)).toList();
            var results = new ArrayList<Optional<IssuedSession>>();
            for (var future : futures) {
                results.add(future.get(10, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private static void assertSuccessfulCount(List<Optional<IssuedSession>> results, int expected) {
        var sessions = results.stream().flatMap(Optional::stream).toList();
        assertThat(sessions).hasSize(expected);
        assertThat(sessions.stream().map(IssuedSession::playerId)).doesNotHaveDuplicates();
        assertThat(sessions.stream().map(IssuedSession::accessToken)).doesNotHaveDuplicates();
    }

}
