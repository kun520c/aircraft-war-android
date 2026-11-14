package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.battle.RoomGameLoop.Status;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Timeout(20)
class RoomGameLoopTest {
    private static final String MATCH_ID = "test-match";
    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final ConnectionRegistry connections = new ConnectionRegistry();
    private final RoomManager rooms = new RoomManager(clock);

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
        PlayerInput turn = PlayerInput.move(room.id(), MATCH_ID, host.id(), host.session(), 3, -0.2, 0.7);
        PlayerInput stop = PlayerInput.move(room.id(), MATCH_ID, host.id(), host.session(), 4, 0, 0);
        room.loop().submit(initial);
        room.loop().submit(dash);
        room.loop().submit(turn);
        room.loop().submit(stop);

        assertThat(nextStep(room).inputs()).containsExactly(initial, dash, turn, stop);
        assertThat(nextStep(room).inputs()).isEmpty();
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
                PlayerInput.dash(first.id(), "previous-match", first.host().id(), first.host().session(), 1)));
        rejected("INVALID_STATE", () -> first.loop().submit(move(first, second.host(), 1)));
        rejected("INVALID_STATE", () -> first.loop().submit(
                PlayerInput.dash(first.id(), MATCH_ID, first.host().id(), first.guest().session(), 1)));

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
            assertThat(connections.replace(host.id(), replacement)).isSameAs(host.session());
            assertThat(host.session().isOpen()).isTrue();
            rejected("INVALID_STATE", () -> room.loop().submit(move(room, host, 2)));
            // 新连接尚未绑定 RUNNING 房间，仍然不能提交战斗输入。
            rejected("INVALID_STATE", () -> room.loop().submit(
                    PlayerInput.dash(room.id(), MATCH_ID, host.id(), replacement, 1)));
        });
        assertThat(result.discarded()).isEqualTo(1);
        assertThat(result.inputs()).containsExactly(valid);
    }

    @Test
    void disconnectedOrClosedTransportInputsAreDiscardedBeforeConsumption() {
        Battle room = runningRoom();
        Pilot host = room.host();
        Pilot guest = room.guest();
        room.loop().submit(move(room, host, 1));
        room.loop().submit(dash(room, guest, 1));

        assertThat(connections.remove(host.id(), host.session())).isTrue();
        rooms.disconnected(host.id(), host.session());
        // 容器已将连接标记为关闭，但关闭回调还未把它移出 Registry。
        when(guest.session().isOpen()).thenReturn(false);
        assertThat(connections.isCurrent(guest.id(), guest.session())).isTrue();
        rejected("INVALID_STATE", () -> room.loop().submit(move(room, host, 2)));
        rejected("INVALID_STATE", () -> room.loop().submit(dash(room, guest, 2)));

        var result = nextStep(room);
        assertThat(result.discarded()).isEqualTo(2);
        assertThat(result.inputs()).isEmpty();
    }

    @Test
    void loopCanOnlyOpenOnceForTheCurrentRunningMatch() {
        Pilot host = pilot("房主");
        Pilot guest = pilot("队友");
        String roomId = readyRoom(host, guest);
        TickClock time = new TickClock();
        rejected("INVALID_STATE", () -> rooms.openLoop(roomId, MATCH_ID, connections, time));
        rooms.commitStart(host.id(), host.session(), roomId, MATCH_ID);
        rejected("INVALID_STATE", () -> rooms.openLoop(roomId, "previous-match", connections, time));
        RoomGameLoop loop = rooms.openLoop(roomId, MATCH_ID, connections, time);
        rejected("INVALID_STATE", () -> rooms.openLoop(roomId, MATCH_ID, connections, time));
        assertThat(loop.isStopped()).isFalse();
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
        rejected("INVALID_STATE", () -> rooms.openLoop(room.id(), MATCH_ID, connections, room.time()));
    }

    @Test
    void finishAndCloseRejectFurtherInputsAndReleaseBothPlayerIndexes() {
        Battle room = runningRoom();
        room.loop().submit(move(room, room.host(), 1));
        rejected("INVALID_STATE", () -> rooms.closeFinishedRoom(room.id(), MATCH_ID));
        rejected("INVALID_STATE", () -> rooms.finishMatch(room.id(), "previous-match"));
        assertThat(room.loop().pendingInputs()).isEqualTo(1);

        assertThat(rooms.finishMatch(room.id(), MATCH_ID).state().state()).isEqualTo("FINISHED");
        assertThat(room.loop().isStopped()).isTrue();
        assertThat(room.loop().pendingInputs()).isZero();
        rejected("INVALID_STATE", () -> room.loop().submit(move(room, room.host(), 2)));
        assertThat(nextStep(room).status()).isEqualTo(Status.STOPPED);
        rejected("INVALID_STATE", () -> rooms.closeFinishedRoom(room.id(), "previous-match"));

        var closed = rooms.closeFinishedRoom(room.id(), MATCH_ID);
        assertThat(closed.state().state()).isEqualTo("CLOSED");
        assertThat(closed.state().members()).isEmpty();
        rejected("INVALID_STATE", () -> rooms.openLoop(room.id(), MATCH_ID, connections, room.time()));
        rejected("INVALID_STATE", () -> room.loop().submit(move(room, room.host(), 3)));
        assertThat(nextStep(room).tick()).isZero();
        assertThat(rooms.create(room.host().player(), room.host().session(), "EASY").state().hostPlayerId())
                .isEqualTo(room.host().id());
        assertThat(rooms.create(room.guest().player(), room.guest().session(), "EASY").state().hostPlayerId())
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
                var finish = executor.submit(() -> rooms.finishMatch(room.id(), MATCH_ID));
                assertThat(finish.get(5, TimeUnit.SECONDS).state().state()).isEqualTo("FINISHED");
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
    void battleCommandsRemainUnavailableOnWebSocket() throws Exception {
        ObjectMapper json = new ObjectMapper();
        var authorization = mock(edu.hitsz.aircraftwar.server.auth.AuthTransactions.class);
        org.mockito.Mockito.doAnswer(call -> {
            java.util.function.Consumer<Instant> admission = call.getArgument(1);
            admission.accept(Instant.MAX);
            return null;
        }).when(authorization).withActiveAccess(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        BattleWebSocketHandler handler = new BattleWebSocketHandler(connections, json, clock, rooms, authorization);
        Pilot pilot = pilot("房主");
        when(pilot.session().getAttributes()).thenReturn(new HashMap<>());
        when(pilot.session().getPrincipal()).thenReturn(
                UsernamePasswordAuthenticationToken.authenticated(pilot.player(), null, List.of()));
        handler.afterConnectionEstablished(pilot.session());
        String roomId = rooms.create(pilot.player(), pilot.session(), "EASY").roomId();

        handler.handleTextMessage(pilot.session(), command("START_GAME", roomId, 1, "{}"));
        handler.handleTextMessage(pilot.session(), command("MOVE_INPUT", roomId, 2,
                "{\"matchId\":\"test-match\",\"axisX\":0.6,\"axisY\":-0.8}"));
        handler.handleTextMessage(pilot.session(), command("ACTION_INPUT", roomId, 3,
                "{\"matchId\":\"test-match\",\"action\":\"DASH\"}"));

        var responses = ArgumentCaptor.forClass(TextMessage.class);
        verify(pilot.session(), times(3)).sendMessage(responses.capture());
        for (int index = 0; index < responses.getAllValues().size(); index++) {
            var response = json.readTree(responses.getAllValues().get(index).getPayload());
            assertThat(response.path("type").asText()).isEqualTo("ERROR");
            assertThat(response.path("payload").path("code").asText()).isEqualTo("INVALID_INPUT");
            assertThat(response.path("payload").path("requestSeq").longValue()).isEqualTo(index + 1L);
        }
        assertThat(rooms.resume(pilot.id(), pilot.session(), roomId).state().state()).isEqualTo("WAITING");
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
        // 仅构造内部 RUNNING 规则夹具，没有初始化战场或通过 WebSocket 开局。
        rooms.commitStart(host.id(), host.session(), roomId, MATCH_ID);
        TickClock time = new TickClock();
        return new Battle(roomId, host, guest, time, rooms.openLoop(roomId, MATCH_ID, connections, time));
    }

    private String readyRoom(Pilot host, Pilot guest) {
        connections.register(host.id(), host.session());
        connections.register(guest.id(), guest.session());
        String roomId = rooms.create(host.player(), host.session(), "EASY").roomId();
        rooms.join(guest.player(), guest.session(), roomId);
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
        return PlayerInput.move(room.id(), MATCH_ID, pilot.id(), pilot.session(), seq, 0.6, -0.8);
    }

    private PlayerInput dash(Battle room, Pilot pilot, long seq) {
        return PlayerInput.dash(room.id(), MATCH_ID, pilot.id(), pilot.session(), seq);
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
        var player = new AuthenticatedPlayer(UUID.randomUUID(), "pilot", nickname, UUID.randomUUID(), 1,
                clock.instant().plusSeconds(900), clock.instant(), new byte[32]);
        return new Pilot(player, openSession());
    }

    private WebSocketSession openSession() {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        return session;
    }

    private record Pilot(AuthenticatedPlayer player, WebSocketSession session) {
        UUID id() {
            return player.playerId();
        }
    }

    private record Battle(String id, Pilot host, Pilot guest, TickClock time, RoomGameLoop loop) { }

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
