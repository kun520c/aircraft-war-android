package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.core.world.PlayerAircraftView;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.battle.RoomGameLoop.Status;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Timeout(20)
class RoomGameLoopTest {
    private final Clock clock = mock(Clock.class);
    private final ConnectionRegistry connections = new ConnectionRegistry();
    private final RoomManager rooms = new RoomManager(clock, connections, event -> { });

    @BeforeEach
    void setAccessClock() {
        when(clock.instant()).thenReturn(Instant.EPOCH);
    }

    @Test
    void mixedInputsAreConsumedOnceInAdmissionOrder() {
        Battle room = runningRoom();
        PlayerInput first = move(room, room.host(), 3);
        PlayerInput second = dash(room, room.guest(), 1);
        PlayerInput third = move(room, room.host(), 8);
        room.loop().submit(first);
        room.loop().submit(second);
        room.loop().submit(third);
        rejected("STALE_SEQ", () -> room.loop().submit(third));
        rejected("STALE_SEQ", () -> room.loop().submit(move(room, room.host(), 7)));

        var firstStep = nextStep(room);
        assertThat(firstStep.status()).isEqualTo(Status.ADVANCED);
        assertThat(firstStep.inputs()).containsExactly(first, second, third);
        assertThat(firstStep.discarded()).isZero();
        assertThat(firstStep.tick()).isEqualTo(1);
        assertThat(room.loop().pendingInputs()).isZero();
        var secondStep = nextStep(room);
        assertThat(secondStep.status()).isEqualTo(Status.ADVANCED);
        assertThat(secondStep.inputs()).isEmpty();
        assertThat(secondStep.tick()).isEqualTo(2);
        rejected("STALE_SEQ", () -> room.loop().submit(first));
    }

    @Test
    void directionChangesDashAndCenteringRemainInOrderWithinOneStep() {
        Battle room = runningRoom();
        Pilot host = room.host();
        PlayerInput initial = move(room, host, 1);
        PlayerInput dash = dash(room, host, 2);
        PlayerInput turn = PlayerInput.move(room.id(), room.loop().matchId, host.binding(), 3, -0.2, 0.7);
        PlayerInput stop = PlayerInput.move(room.id(), room.loop().matchId, host.binding(), 4, 0, 0);
        room.loop().submit(initial);
        room.loop().submit(dash);
        room.loop().submit(turn);
        room.loop().submit(stop);

        var result = nextStep(room);
        assertThat(result.inputs()).containsExactly(initial, dash, turn, stop);
        assertAt(view(result, host), 185, 665);
        assertAt(view(nextStep(room), host), 200, 645);
    }

    @Test
    void integratesOneStepPerPlayerUsingLastMoveAndKeepsHistoricalSnapshots() {
        Battle room = runningRoom();
        Pilot host = room.host();
        Pilot guest = room.guest();
        room.loop().submit(axes(room, host, 1, -1, 0));
        room.loop().submit(dash(room, host, 2));
        room.loop().submit(axes(room, guest, 1, 0, -0.2));
        room.loop().submit(axes(room, host, 3, 1, 0));
        room.loop().submit(dash(room, host, 4));
        var first = nextStep(room);
        assertThat(first.inputs()).extracting(PlayerInput::seq).containsExactly(1L, 2L, 1L, 3L, 4L);
        assertThat(first.snapshot().getMatchId()).isEqualTo(room.loop().matchId);
        assertAt(view(first, host), 145, 685);
        assertAt(view(first, guest), 341, 675.4);

        var second = nextStep(room);
        assertAt(view(second, host), 120, 685);
        assertAt(view(second, guest), 341, 665.8);
        room.loop().submit(axes(room, host, 5, 0.1, 0));
        var third = nextStep(room);
        assertAt(view(third, host), 95, 685);
        assertAt(view(third, guest), 341, 656.2);
        assertAt(view(first, host), 145, 685);
        assertAt(view(first, guest), 341, 675.4);
    }

    @Test
    void moveAndDashShareTheQueueDeadlineButAdoptedMovementOutlivesIt() {
        Battle room = runningRoom();
        Pilot host = room.host();
        Pilot guest = room.guest();
        PlayerInput right = axes(room, host, 1, 1, 0);
        PlayerInput dash = dash(room, guest, 1);
        room.loop().submit(right);
        room.loop().submit(dash);
        room.time().advanceMillis(RoomGameLoop.INPUT_TTL_MILLIS - 1);

        var fresh = room.loop().tickOnce();
        assertThat(fresh.inputs()).containsExactly(right, dash);
        assertAt(view(fresh, host), 179.6, 685);
        assertAt(view(fresh, guest), 341, 660);

        room.loop().submit(axes(room, host, 2, 0, 0));
        room.loop().submit(dash(room, host, 3));
        room.time().advanceMillis(RoomGameLoop.INPUT_TTL_MILLIS);
        var expired = room.loop().tickOnce();
        assertThat(expired.inputs()).isEmpty();
        assertThat(expired.discarded()).isEqualTo(2);
        assertAt(view(expired, host), 189.2, 685);
        assertAt(view(expired, guest), 341, 635);
        assertThat(expired.logicalTimeMillis()).isEqualTo(80);
    }

    @Test
    void oneMoveKeepsAdvancingUntilCenterIsAdopted() {
        Battle room = runningRoom();
        Pilot host = room.host();
        room.loop().submit(axes(room, host, 1, 1, 0));
        for (int step = 1; step <= 10; step++) {
            assertAt(view(nextStep(room), host), 170 + step * 9.6, 685);
        }
        PlayerInput center = axes(room, host, 2, 0, 0);
        room.loop().submit(center);
        var stopped = nextStep(room);
        assertThat(stopped.inputs()).containsExactly(center);
        assertAt(view(stopped, host), 266, 685);
        assertAt(view(nextStep(room), host), 266, 685);
    }

    @Test
    void disconnectDuringDashFinishesItThenUsesTheMoveAfterItInTheFifo() {
        Battle room = runningRoom();
        Pilot host = room.host();
        room.loop().submit(axes(room, host, 1, 1, 0));
        assertAt(view(nextStep(room), host), 179.6, 685);
        room.loop().submit(dash(room, host, 2));
        room.loop().submit(axes(room, host, 3, 0, -1));
        assertAt(view(nextStep(room), host), 204.6, 685);
        room.loop().submit(axes(room, host, 4, -1, 0));
        MatchTestSupport.disconnect(rooms, connections, host.id(), host.session());

        for (int step = 1; step <= 5; step++) {
            var pilot = view(nextStep(room), host);
            assertAt(pilot, 204.6 + step * 25, 685);
            assertThat(pilot.getDashTicks()).isEqualTo(5 - step);
            assertThat(pilot.isInvincible()).isTrue();
        }
        var afterDash = view(nextStep(room), host);
        assertAt(afterDash, 329.6, 675.4);
        assertThat(afterDash.getInvincibleTicks()).isEqualTo(5);
    }

    @ParameterizedTest
    @ValueSource(strings = {"replace", "remove", "closed", "detach", "revoke", "lease generation"})
    void invalidationKeepsAdoptedDirectionAndRejectsTheOldBatch(String invalidation) {
        Battle room = runningRoom();
        Pilot host = room.host();
        room.loop().submit(axes(room, host, 1, 1, 0));
        room.loop().submit(axes(room, room.guest(), 1, 0, -1));
        assertAt(view(nextStep(room), host), 179.6, 685);
        room.loop().submit(axes(room, host, 2, 0, -1));
        room.loop().submit(dash(room, host, 3));
        switch (invalidation) {
            case "replace" -> connections.replace(new ConnectionRegistry.Binding(openSession(), host.player()));
            case "remove" -> connections.remove(host.id(), host.session());
            case "closed" -> when(host.session().isOpen()).thenReturn(false);
            case "detach" -> MatchTestSupport.disconnect(rooms, connections, host.id(), host.session());
            case "revoke" -> connections.invalidateBattleAccess(host.id());
            case "lease generation" -> connections.replace(new ConnectionRegistry.Binding(host.session(), host.player()));
            default -> throw new AssertionError(invalidation);
        }

        rejected("INVALID_STATE", () -> room.loop().submit(axes(room, host, 4, 0, -1)));
        rejected("INVALID_STATE", () -> room.loop().submit(dash(room, host, 5)));
        var offline = nextStep(room);
        assertThat(offline.inputs()).isEmpty();
        assertAt(view(offline, host), 189.2, 685);
        assertAt(view(offline, room.guest()), 341, 665.8);
        if (invalidation.equals("replace") || invalidation.equals("lease generation")) {
            assertThat(rooms.currentMatch(room.id())).isSameAs(room.match());
            MatchTestSupport.disconnect(rooms, connections, host.id(), connections.find(host.id()));
        }
        assertOfflineThenTimeout(room, 2);
    }

    @Test
    void sessionExpiryStopsBeforeQueuedTurnCanAdvanceTheWorld() {
        Battle room = runningRoom();
        Pilot host = room.host();
        room.loop().submit(axes(room, host, 1, 1, 0));
        assertAt(view(nextStep(room), host), 179.6, 685);
        room.loop().submit(axes(room, host, 2, 0, -1));
        when(clock.instant()).thenReturn(host.player().expiresAt());
        rejected("INVALID_STATE", () -> room.loop().submit(axes(room, host, 3, 0, -1)));
        var result = nextStep(room);
        assertThat(result.status()).isEqualTo(Status.INELIGIBLE);
        assertThat(result.inputs()).isEmpty();
        assertThat(result.tick()).isOne();
    }

    @Test
    void snapshotCopyHoldsRoomExecutionRightWhileFinishAndOtherRoomsCanProgress() throws Exception {
        Pilot host = pilot("房主");
        Pilot guest = pilot("队友");
        Gate gate = new Gate(new CountDownLatch(1), new CountDownLatch(1));
        Battle room = startFixture(readyRoom(host, guest), host, guest, (matchId, ids) -> {
            SharedWorld world = spy(SharedWorld.create(matchId, ids, 900));
            doAnswer(call -> {
                var snapshot = (edu.hitsz.aircraftwar.core.world.SharedWorldView) call.callRealMethod();
                if (snapshot.getTick() > 0) {
                    gate.entered().countDown();
                    await(gate.release());
                }
                return snapshot;
            }).when(world).snapshot();
            return world;
        });
        Battle other = runningRoom();
        room.loop().submit(axes(room, host, 1, 1, 0));

        try (var executor = Executors.newFixedThreadPool(2)) {
            var active = executor.submit(() -> nextStep(room));
            try {
                await(gate.entered());
                assertThat(executor.submit(room.loop()::tickOnce).get(5, TimeUnit.SECONDS).status())
                        .isEqualTo(Status.BUSY);
                assertThat(executor.submit(() -> nextStep(other)).get(5, TimeUnit.SECONDS).status())
                        .isEqualTo(Status.ADVANCED);
                assertThat(executor.submit(() -> room.service().finish(room.match()))
                        .get(5, TimeUnit.SECONDS)).isTrue();
            } finally {
                gate.release().countDown();
            }
            assertAt(view(active.get(5, TimeUnit.SECONDS), host), 179.6, 685);
            var stopped = nextStep(room);
            assertThat(stopped.status()).isEqualTo(Status.STOPPED);
            assertThat(stopped.snapshot()).isNull();
            assertThat(stopped.tick()).isOne();
        }
    }

    private static PlayerAircraftView view(RoomGameLoop.TickResult result, Pilot pilot) {
        return result.snapshot().getPlayers().stream().filter(player -> player.getPlayerId().equals(pilot.id()))
                .findFirst().orElseThrow();
    }

    private static void assertAt(PlayerAircraftView view, double x, double y) {
        assertThat(view.getX()).isCloseTo(x, within(1e-9));
        assertThat(view.getY()).isCloseTo(y, within(1e-9));
    }

    private PlayerInput axes(Battle room, Pilot pilot, long seq, double x, double y) {
        return PlayerInput.move(room.id(), room.loop().matchId, pilot.binding(), seq, x, y);
    }

    @Test
    void fullQueueRejectsNewestAndEachStepConsumesABoundedPrefix() {
        Battle room = runningRoom();
        List<PlayerInput> accepted = new ArrayList<>();
        for (int i = 0; i < RoomGameLoop.QUEUE_CAPACITY; i++) {
            PlayerInput input = i % 2 == 0 ? move(room, room.host(), i / 2 + 1L)
                    : dash(room, room.guest(), i / 2 + 1L);
            room.loop().submit(input);
            accepted.add(input);
        }
        PlayerInput overflow = dash(room, room.guest(), RoomGameLoop.QUEUE_CAPACITY / 2L + 1);
        rejected("INPUT_QUEUE_FULL", () -> room.loop().submit(overflow));
        assertThat(room.loop().pendingInputs()).isEqualTo(RoomGameLoop.QUEUE_CAPACITY);

        for (int start = 0; start < accepted.size(); start += RoomGameLoop.MAX_INPUTS_PER_TICK) {
            int end = Math.min(accepted.size(), start + RoomGameLoop.MAX_INPUTS_PER_TICK);
            var step = nextStep(room);
            assertThat(step.inputs()).containsExactlyElementsOf(accepted.subList(start, end));
            assertThat(step.discarded()).isZero();
            assertThat(room.loop().pendingInputs()).isEqualTo(accepted.size() - end);
        }
        rejected("STALE_SEQ", () -> room.loop().submit(overflow));
        PlayerInput retryWithNewSequence = dash(room, room.guest(), overflow.seq() + 1);
        room.loop().submit(retryWithNewSequence);
        assertThat(nextStep(room).inputs()).containsExactly(retryWithNewSequence);
    }

    @Test
    void rateLimitAppliesPerPlayerAndResetsAtTheNextWindow() {
        Battle room = runningRoom();
        for (int i = 1; i <= RoomGameLoop.MAX_INPUTS_PER_SECOND; i++) {
            room.loop().submit(move(room, room.host(), i));
        }
        int firstOverLimit = RoomGameLoop.MAX_INPUTS_PER_SECOND + 1;
        rejected("RATE_LIMITED", () -> room.loop().submit(move(room, room.host(), firstOverLimit)));
        room.loop().submit(dash(room, room.guest(), 1));
        room.time().advanceMillis(999);
        rejected("RATE_LIMITED", () -> room.loop().submit(move(room, room.host(), firstOverLimit + 1)));
        assertThat(room.loop().pendingInputs()).isEqualTo(RoomGameLoop.MAX_INPUTS_PER_SECOND + 1);

        room.time().advanceMillis(1);
        room.loop().submit(move(room, room.host(), firstOverLimit + 2));
        assertThat(room.loop().pendingInputs()).isEqualTo(RoomGameLoop.MAX_INPUTS_PER_SECOND + 2);
    }

    @Test
    void onlyTheCurrentRoomMatchMemberAndSessionCanSubmit() {
        Battle first = runningRoom();
        Battle second = runningRoom();
        rejected("INVALID_STATE", () -> first.loop().submit(move(second, second.host(), 1)));
        rejected("INVALID_STATE", () -> first.loop().submit(
                PlayerInput.dash(first.id(), "previous-match", first.host().binding(), 1)));
        rejected("INVALID_STATE", () -> first.loop().submit(move(first, second.host(), 1)));
        rejected("INVALID_STATE", () -> first.loop().submit(
                PlayerInput.dash(first.id(), first.loop().matchId, new ConnectionRegistry.Binding(first.guest().session(), first.host().player()), 1)));

        PlayerInput firstInput = move(first, first.host(), 1);
        PlayerInput secondInput = dash(second, second.host(), 1);
        first.loop().submit(firstInput);
        second.loop().submit(secondInput);
        assertThat(nextStep(first).inputs()).containsExactly(firstInput);
        assertThat(second.loop().pendingInputs()).isEqualTo(1);
        assertThat(second.loop().tickOnce().status()).isEqualTo(Status.NOT_DUE);
        assertThat(nextStep(second).inputs()).containsExactly(secondInput);
    }

    @Test
    void tickUsesFortyMillisecondsAndLateCallDoesNotCatchUp() {
        Battle room = runningRoom();
        room.time().advanceMillis(39);
        var early = room.loop().tickOnce();
        assertThat(early.status()).isEqualTo(Status.NOT_DUE);
        assertThat(early.tick()).isZero();

        room.time().advanceMillis(1);
        var first = room.loop().tickOnce();
        assertThat(first.status()).isEqualTo(Status.ADVANCED);
        assertThat(first.logicalTimeMillis()).isEqualTo(40);
        assertThat(first.delayNanos()).isZero();

        room.time().advanceMillis(240);
        var late = room.loop().tickOnce();
        assertThat(late.status()).isEqualTo(Status.ADVANCED);
        assertThat(late.tick()).isEqualTo(2);
        assertThat(late.logicalTimeMillis()).isEqualTo(80);
        assertThat(late.delayNanos()).isEqualTo(TimeUnit.MILLISECONDS.toNanos(200));
        assertThat(room.loop().tickOnce().status()).isEqualTo(Status.NOT_DUE);
        assertThat(nextStep(room).tick()).isEqualTo(3);
    }

    @Test
    void inputsExpireAtConsumptionTimeEvenIfTheyWereFreshWhenTickArrived() throws Exception {
        Battle room = runningRoom();
        room.loop().submit(move(room, room.host(), 1));
        room.time().advanceMillis(1);
        PlayerInput fresh = dash(room, room.host(), 2);
        room.loop().submit(fresh);
        room.time().advanceMillis(RoomGameLoop.INPUT_TTL_MILLIS - 2);

        var result = tickPausedBeforeCutoff(room, () -> room.time().advanceMillis(1));
        assertThat(result.status()).isEqualTo(Status.ADVANCED);
        assertThat(result.discarded()).isEqualTo(1);
        assertThat(result.inputs()).containsExactly(fresh);
        assertThat(result.delayNanos()).isEqualTo(TimeUnit.MILLISECONDS.toNanos(
                RoomGameLoop.INPUT_TTL_MILLIS - RoomGameLoop.TICK_MILLIS));
        assertThat(room.loop().pendingInputs()).isZero();
    }

    @Test
    void replacedConnectionCannotContributeEvenBeforeItsTransportCloses() throws Exception {
        Battle room = runningRoom();
        Pilot host = room.host();
        room.loop().submit(move(room, host, 1));
        PlayerInput valid = dash(room, room.guest(), 1);
        room.loop().submit(valid);

        room.time().advanceMillis(RoomGameLoop.TICK_MILLIS);
        var result = tickPausedBeforeCutoff(room, () -> {
            WebSocketSession replacement = openSession();
            assertThat(connections.replace(new ConnectionRegistry.Binding(replacement, host.player()))).isSameAs(host.session());
            assertThat(host.session().isOpen()).isTrue();
            rejected("INVALID_STATE", () -> room.loop().submit(move(room, host, 2)));
            var binding = connections.binding(host.id());
            rooms.connected(binding, true, clock.instant());
            room.loop().submit(PlayerInput.move(room.id(), room.loop().matchId, binding, 1, 0, -1));
        });
        assertThat(result.status()).isEqualTo(Status.ADVANCED);
        assertThat(result.inputs()).hasSize(2).startsWith(valid);
        assertThat(result.inputs().getLast().binding()).isSameAs(connections.binding(host.id()));
        assertAt(view(result, host), 170, 675.4);
        MatchTestSupport.disconnect(rooms, connections, host.id(), connections.find(host.id()));
        assertOfflineThenTimeout(room, 1);
    }

    @Test
    void disconnectedOrClosedTransportClearsBothInputsAndKeepsWorldUntilTimeout() {
        Battle room = runningRoom();
        Pilot host = room.host();
        Pilot guest = room.guest();
        room.loop().submit(move(room, host, 1));
        room.loop().submit(dash(room, guest, 1));

        assertThat(connections.remove(host.id(), host.session())).isTrue();
        MatchTestSupport.disconnect(rooms, connections, host.id(), host.session());
        // 容器已将连接标记为关闭，但关闭回调还未把它移出 Registry。
        when(guest.session().isOpen()).thenReturn(false);
        assertThat(connections.isCurrent(guest.id(), guest.session())).isTrue();
        rejected("INVALID_STATE", () -> room.loop().submit(move(room, host, 2)));
        rejected("INVALID_STATE", () -> room.loop().submit(dash(room, guest, 2)));

        assertOfflineThenTimeout(room, 0);
    }

    @Test
    void onlyAMatchingWorldCanBePublishedAndOnlyOnce() {
        Pilot host = pilot("房主");
        Pilot guest = pilot("队友");
        String roomId = readyRoom(host, guest);
        assertThat(rooms.currentMatch(roomId)).isNull();
        rejected("INVALID_STATE", () -> startFixture(roomId, host, guest,
                (id, ids) -> SharedWorld.create(id, List.of(guest.id(), host.id()), 900)));
        assertThatThrownBy(() -> startFixture(roomId, host, guest,
                (id, ids) -> SharedWorld.create("other", ids, 900))).isInstanceOf(IllegalArgumentException.class);
        assertThat(rooms.currentMatch(roomId)).isNull();

        Battle room = startFixture(roomId, host, guest, (id, ids) -> SharedWorld.create(id, ids, 900));
        assertThat(rooms.currentMatch(roomId)).isSameAs(room.match());
        rejected("INVALID_STATE", () -> room.service().start(roomId, host.session()));
        assertThat(room.loop().isStopped()).isFalse();
    }

    @Test
    void stoppingClearsPendingInputsAndPreventsFurtherProgress() {
        Battle room = runningRoom();
        room.loop().submit(move(room, room.host(), 1));
        assertThat(nextStep(room).tick()).isEqualTo(1);
        room.loop().submit(dash(room, room.host(), 2));

        room.loop().stop();
        room.loop().stop();
        assertThat(room.loop().isStopped()).isTrue();
        assertThat(room.loop().pendingInputs()).isZero();
        var stopped = nextStep(room);
        assertThat(stopped.status()).isEqualTo(Status.STOPPED);
        assertThat(stopped.tick()).isEqualTo(1);
        assertThat(stopped.inputs()).isEmpty();
        rejected("INVALID_STATE", () -> room.loop().submit(move(room, room.host(), 3)));
        room.step().run();
        assertThat(rooms.currentMatch(room.id())).isNull();
        assertThat(room.match().room.phase()).isEqualTo(RoomPhase.CLOSED);
    }

    @Test
    void finishAndCloseRejectFurtherInputsAndReleaseBothPlayerIndexes() {
        Battle room = runningRoom();
        room.loop().submit(move(room, room.host(), 1));
        assertThat(room.service().finish(null)).isFalse();
        assertThat(room.loop().pendingInputs()).isOne();

        assertThat(room.service().finish(room.match())).isTrue();
        assertThat(room.loop().isStopped()).isTrue();
        assertThat(room.loop().pendingInputs()).isZero();
        rejected("INVALID_STATE", () -> room.loop().submit(move(room, room.host(), 2)));
        assertThat(nextStep(room).status()).isEqualTo(Status.STOPPED);
        assertThat(room.service().finish(room.match())).isFalse();
        assertThat(room.service().cancel(room.match())).isFalse();

        assertThat(room.match().room.phase()).isEqualTo(RoomPhase.CLOSED);
        assertThat(room.match().room.members).isEmpty();
        assertThat(rooms.currentMatch(room.id())).isNull();
        rejected("INVALID_STATE", () -> room.service().start(room.id(), room.host().session()));
        rejected("INVALID_STATE", () -> room.loop().submit(move(room, room.host(), 3)));
        assertThat(nextStep(room).tick()).isZero();
        assertThat(rooms.create(room.host().player(), "EASY").state().hostPlayerId())
                .isEqualTo(room.host().id());
        assertThat(rooms.create(room.guest().player(), "EASY").state().hostPlayerId())
                .isEqualTo(room.guest().id());
    }

    @Test
    void activeTickDoesNotAllowSameRoomReentryAndDoesNotBlockAnotherRoom() throws Exception {
        Battle first = runningRoom();
        Battle second = runningRoom();
        PlayerInput firstInput = move(first, first.host(), 1);
        PlayerInput secondInput = dash(second, second.host(), 1);
        first.loop().submit(firstInput);
        second.loop().submit(secondInput);
        first.time().advanceMillis(40);
        second.time().advanceMillis(40);
        Gate gate = first.time().pauseNextRead();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var active = executor.submit(first.loop()::tickOnce);
            try {
                await(gate.entered());
                var competing = executor.submit(first.loop()::tickOnce).get(5, TimeUnit.SECONDS);
                assertThat(competing.status()).isEqualTo(Status.BUSY);
                assertThat(competing.tick()).isZero();
                assertThat(competing.inputs()).isEmpty();
                var other = executor.submit(second.loop()::tickOnce).get(5, TimeUnit.SECONDS);
                assertThat(other.status()).isEqualTo(Status.ADVANCED);
                assertThat(other.inputs()).containsExactly(secondInput);
            } finally {
                gate.release().countDown();
            }
            var committed = active.get(5, TimeUnit.SECONDS);
            assertThat(committed.status()).isEqualTo(Status.ADVANCED);
            assertThat(committed.tick()).isEqualTo(1);
            assertThat(committed.inputs()).containsExactly(firstInput);
            assertThat(first.loop().tickOnce().status()).isEqualTo(Status.NOT_DUE);
        }
    }

    @Test
    void finishingWhileTickOwnsExecutionButBeforeCommitCancelsThatStep() throws Exception {
        Battle room = runningRoom();
        room.loop().submit(move(room, room.host(), 1));
        room.time().advanceMillis(40);
        Gate gate = room.time().pauseNextRead();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var tick = executor.submit(room.loop()::tickOnce);
            try {
                await(gate.entered());
                var finish = executor.submit(() -> room.service().finish(room.match()));
                assertThat(finish.get(5, TimeUnit.SECONDS)).isTrue();
                assertThat(room.loop().pendingInputs()).isZero();
            } finally {
                gate.release().countDown();
            }
            var result = tick.get(5, TimeUnit.SECONDS);
            assertThat(result.status()).isEqualTo(Status.STOPPED);
            assertThat(result.tick()).isZero();
            assertThat(result.inputs()).isEmpty();
        }
    }

    @Test
    void battleCommandsRequireAReadyPairAndRunningMatchOnWebSocket() throws Exception {
        ObjectMapper json = new ObjectMapper();
        var authorization = mock(edu.hitsz.aircraftwar.server.auth.SessionRegistry.class);
        BattleWebSocketHandler handler = new BattleWebSocketHandler(connections, json, clock, rooms, authorization,
                new RoomMatchService(connections, rooms, authorization));
        Pilot pilot = pilot("房主");
        when(pilot.session().getAttributes()).thenReturn(new HashMap<>());
        when(pilot.session().getPrincipal()).thenReturn(
                UsernamePasswordAuthenticationToken.authenticated(pilot.player(), null, List.of()));
        handler.afterConnectionEstablished(pilot.session());
        String roomId = rooms.create(pilot.player(), "EASY").roomId();

        handler.handleTextMessage(pilot.session(), command("START_GAME", roomId, 1, "{}"));
        handler.handleTextMessage(pilot.session(), command("MOVE_INPUT", roomId, 2,
                "{\"matchId\":\"test-match\",\"axisX\":0.6,\"axisY\":-0.8}"));
        handler.handleTextMessage(pilot.session(), command("ACTION_INPUT", roomId, 3,
                "{\"matchId\":\"test-match\",\"action\":\"DASH\"}"));

        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5))
                .until(() -> handler.senderIdle(pilot.session()));
        var responses = ArgumentCaptor.forClass(TextMessage.class);
        verify(pilot.session(), times(4)).sendMessage(responses.capture());
        assertThat(json.readTree(responses.getAllValues().getFirst().getPayload()).path("type").asText()).isEqualTo("IDLE");
        for (int index = 1; index < responses.getAllValues().size(); index++) {
            var response = json.readTree(responses.getAllValues().get(index).getPayload());
            assertThat(response.path("type").asText()).isEqualTo("ERROR");
            assertThat(response.path("payload").path("code").asText()).isEqualTo("INVALID_STATE");
            assertThat(response.path("payload").path("requestSeq").longValue()).isEqualTo((long) index);
        }
        assertThat(rooms.ready(pilot.id(), pilot.session(), roomId, false).state().state()).isEqualTo("WAITING");
        handler.close();
    }

    private TextMessage command(String type, String roomId, long seq, String payload) {
        return new TextMessage("""
                {"version":1,"type":"%s","roomId":"%s","playerId":null,"seq":%d,"tick":null,"payload":%s}
                """.formatted(type, roomId, seq, payload));
    }

    private Battle runningRoom() {
        Pilot host = pilot("房主");
        Pilot guest = pilot("队友");
        String roomId = readyRoom(host, guest);
        return startFixture(roomId, host, guest, (id, ids) -> SharedWorld.create(id, ids, 900));
    }

    private Battle startFixture(String roomId, Pilot host, Pilot guest,
            BiFunction<String, List<UUID>, SharedWorld> worlds) {
        TickClock time = new TickClock();
        var scheduler = new MatchTestSupport.ManualScheduler();
        var service = new RoomMatchService(connections, rooms, MatchTestSupport.activeAuthorization(),
                scheduler, time, worlds);
        RoomMatch match = service.start(roomId, host.session());
        return new Battle(roomId, host, guest, time, match, service, scheduler.registrations.getFirst().step());
    }

    private void assertOfflineThenTimeout(Battle room, long expectedTick) {
        room.time().advanceMillis(RoomGameLoop.TICK_MILLIS);
        room.step().run();
        assertThat(rooms.currentMatch(room.id())).isSameAs(room.match());
        assertThat(room.match().settledWorld.getTick()).isEqualTo(expectedTick + 1);
        assertThat(room.loop().pendingInputs()).isZero();
        Instant cutoff = clock.instant().plusMillis(RoomManager.RECONNECT_GRACE_MS);
        when(clock.instant()).thenReturn(cutoff);
        room.time().advanceMillis(RoomGameLoop.TICK_MILLIS);
        room.step().run();
        assertThat(rooms.currentMatch(room.id())).isNull();
        assertThat(room.loop().pendingInputs()).isZero();
        var stopped = room.loop().tickOnce();
        assertThat(stopped.status()).isEqualTo(Status.STOPPED);
        assertThat(stopped.tick()).isEqualTo(expectedTick + 1);
        assertThat(stopped.snapshot()).isNull();
        assertThat(MatchTestSupport.poll(rooms)).isInstanceOf(MatchEvent.Started.class);
        assertThat(MatchTestSupport.poll(rooms)).isInstanceOf(MatchEvent.Snapshot.class);
        assertThat(MatchTestSupport.poll(rooms)).isInstanceOfSatisfying(MatchEvent.Ended.class, event -> {
            assertThat(event.reason()).isEqualTo(MatchEvent.EndReason.RECONNECT_TIMEOUT);
            assertThat(event.result().leaderboardEligible()).isFalse();
        });
    }

    private String readyRoom(Pilot host, Pilot guest) {
        connections.replace(host.binding());
        connections.replace(guest.binding());
        String roomId = rooms.create(host.player(), "EASY").roomId();
        rooms.join(guest.player(), roomId);
        rooms.ready(host.id(), host.session(), roomId, true);
        rooms.ready(guest.id(), guest.session(), roomId, true);
        return roomId;
    }

    private RoomGameLoop.TickResult nextStep(Battle room) {
        room.time().advanceMillis(RoomGameLoop.TICK_MILLIS);
        return room.loop().tickOnce();
    }

    private RoomGameLoop.TickResult tickPausedBeforeCutoff(Battle room, Runnable whilePaused) throws Exception {
        Gate gate = room.time().pauseNextRead();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var tick = executor.submit(room.loop()::tickOnce);
            try {
                await(gate.entered());
                whilePaused.run();
            } finally {
                gate.release().countDown();
            }
            return tick.get(5, TimeUnit.SECONDS);
        }
    }

    private PlayerInput move(Battle room, Pilot pilot, long seq) {
        return PlayerInput.move(room.id(), room.loop().matchId, pilot.binding(), seq, 0.6, -0.8);
    }

    private PlayerInput dash(Battle room, Pilot pilot, long seq) {
        return PlayerInput.dash(room.id(), room.loop().matchId, pilot.binding(), seq);
    }

    private void rejected(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(RoomManager.RoomException.class,
                failure -> assertThat(failure.code).isEqualTo(code));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    private Pilot pilot(String nickname) {
        var player = new AuthenticatedPlayer(UUID.randomUUID(), "pilot", nickname, UUID.randomUUID(),
                clock.instant().plusSeconds(900), clock.instant());
        return new Pilot(new ConnectionRegistry.Binding(openSession(), player));
    }

    private WebSocketSession openSession() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        return session;
    }

    private record Pilot(ConnectionRegistry.Binding binding) {
        AuthenticatedPlayer player() { return binding.player(); }
        WebSocketSession session() { return binding.session(); }
        UUID id() {
            return player().playerId();
        }
    }

    private record Battle(String id, Pilot host, Pilot guest, TickClock time, RoomMatch match,
            RoomMatchService service, Runnable step) {
        RoomGameLoop loop() {
            return match.loop;
        }
    }

    private record Gate(CountDownLatch entered, CountDownLatch release) { }

    private static final class TickClock implements LongSupplier {
        private final AtomicLong nanos = new AtomicLong();
        private final AtomicReference<Gate> pause = new AtomicReference<>();

        @Override
        public long getAsLong() {
            long now = nanos.get();
            Gate gate = pause.getAndSet(null);
            if (gate != null) {
                gate.entered().countDown();
                await(gate.release());
            }
            return now;
        }

        void advanceMillis(long millis) {
            nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(millis));
        }

        Gate pauseNextRead() {
            Gate gate = new Gate(new CountDownLatch(1), new CountDownLatch(1));
            assertThat(pause.compareAndSet(null, gate)).isTrue();
            return gate;
        }
    }
}
