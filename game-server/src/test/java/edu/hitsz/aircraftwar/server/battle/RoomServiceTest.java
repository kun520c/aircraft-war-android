package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.core.world.SharedWorld;
import edu.hitsz.aircraftwar.server.guest.Guest;
import edu.hitsz.aircraftwar.server.score.CoopScoreWriter;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.*;
import org.springframework.web.socket.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(10)
class RoomServiceTest {
    final AtomicLong time = new AtomicLong(1);
    final CoopScoreWriter writer = mock(CoopScoreWriter.class);
    final ObjectMapper json = new ObjectMapper();
    final Map<String, GameRoom> started = new HashMap<>();
    boolean failStart;
    final RoomService rooms = new RoomService(writer, Clock.systemUTC(), time::get) {
        @Override SharedWorld newWorld(GameRoom room) {
            if (failStart) throw new IllegalStateException("controlled start failure");
            started.put(room.id,room);
            return room.createWorld(11);
        }
    };

    @AfterEach void shutdown() { rooms.close(); }

    WebSocketSession openSocket() {
        var socket = mock(WebSocketSession.class);
        when(socket.isOpen()).thenReturn(true);
        return socket;
    }

    class Peer {
        final PlayerConnection c;
        long seq;
        Peer() { this(new Guest(UUID.randomUUID(),"玩家")); }
        Peer(Guest guest) {
            c = new PlayerConnection(guest, openSocket());
            rooms.open(c);
        }
        void send(String type, Object... fields) { command(c, ++seq, type, fields); }
        Object next() throws Exception { return c.take().message(); }
        void error(String code) throws Exception { assertThat(((BattleMessages.Error)next()).code()).isEqualTo(code); }
        void idle() throws Exception { assertThat(next()).isEqualTo(BattleMessages.IDLE); }
    }

    void command(PlayerConnection c, long seq, String type, Object... fields) {
        var node = json.createObjectNode().put("type",type).put("seq",seq);
        for (int i = 0; i < fields.length; i += 2) node.set((String)fields[i],json.valueToTree(fields[i+1]));
        rooms.command(c,new BattleCommand(node));
    }

    String lobby(Peer host, Peer peer) throws Exception {
        host.idle(); peer.idle();
        host.send("CREATE","difficulty","MEDIUM");
        String id = ((BattleMessages.Waiting)host.next()).roomId();
        peer.send("JOIN","roomId",id);
        host.next(); peer.next();
        return id;
    }

    void prepare(String id, Peer host, Peer peer) throws Exception {
        for (var p : List.of(host,peer)) {
            p.send("READY","roomId",id,"ready",true);
            host.next(); peer.next();
        }
    }

    GameRoom start(Peer host, Peer peer) throws Exception {
        String id = lobby(host,peer);
        prepare(id,host,peer);
        host.send("START","roomId",id);
        assertThat(host.next()).isEqualTo(peer.next()).isInstanceOf(BattleMessages.Running.class);
        return started.get(id);
    }

    @Test void twoSeatsOwnerReadinessAndOnlyOneConcurrentStart() throws Exception {
        Peer host = new Peer(), other = new Peer(), third = new Peer();
        host.idle(); other.idle(); third.idle();
        host.send("CREATE","difficulty","EASY");
        String id = ((BattleMessages.Waiting)host.next()).roomId();
        host.send("START","roomId",id); host.error("INVALID_STATE");
        other.send("JOIN","roomId",id); host.next(); other.next();
        third.send("JOIN","roomId",id); third.error("ROOM_FULL");
        host.send("READY","roomId","wrong","ready",true); host.error("INVALID_STATE");
        host.send("START","roomId",id); host.error("INVALID_STATE");
        prepare(id,host,other);
        other.send("START","roomId",id); other.error("INVALID_STATE");
        failStart = true;
        host.send("START","roomId",id); host.error("START_FAILED");
        assertThat(started).isEmpty();
        failStart = false;
        long next = host.seq + 1;
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<?>> attempts = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                long seq = next + i;
                attempts.add(pool.submit(() -> { gate.await(); command(host.c,seq,"START","roomId",id); return null; }));
            }
            gate.countDown();
            for (var attempt : attempts) attempt.get();
        }
        var first = (BattleMessages.Running)host.next();
        assertThat(other.next()).isEqualTo(first);
        assertThat(host.next()).isInstanceOf(BattleMessages.Error.class);
        assertThat(first.tick()).isZero();
        assertThat(started.get(id).latest.getMatchId()).isEqualTo(first.matchId());
    }

    @Test void waitingTakeoverClearsReadyAndHostLeaveFreesBothSeats() throws Exception {
        Peer host = new Peer(), peer = new Peer();
        String id = lobby(host,peer);
        prepare(id,host,peer);
        Peer replacement = new Peer(new Guest(peer.c.id(),"玩家"));
        var waiting = (BattleMessages.Waiting)replacement.next();
        assertThat(waiting.members().getLast().ready()).isFalse();
        assertThat(host.next()).isEqualTo(waiting);
        host.send("START","roomId",id); host.error("INVALID_STATE");
        host.send("LEAVE","roomId",id); host.idle(); replacement.idle();
        replacement.send("CREATE","difficulty","HARD");
        assertThat(replacement.next()).isInstanceOf(BattleMessages.Waiting.class);
    }

    @Test void overdueWaitingSeatIsFreedBeforeTheNextHandshake() throws Exception {
        Peer host = new Peer(), peer = new Peer();
        String id = lobby(host, peer);
        prepare(id, host, peer);
        rooms.disconnect(peer.c, CloseStatus.NORMAL);
        host.next();
        time.addAndGet(20_000);
        host.send("PING"); host.next();
        time.addAndGet(10_000);
        Peer returned = new Peer(peer.c.guest);
        returned.idle();
        var alone = (BattleMessages.Waiting) host.next();
        assertThat(alone.members()).hasSize(1);
        assertThat(alone.members().getFirst().ready()).isFalse();
        returned.send("JOIN", "roomId", id);
        assertThat(((BattleMessages.Waiting) returned.next()).members()).hasSize(2);
    }

    @Test void stoppedOrFullReplacementPreservesReadySeatAndControl() throws Exception {
        Peer host = new Peer(), peer = new Peer();
        String id = lobby(host, peer);
        prepare(id, host, peer);

        var stopped = new PlayerConnection(peer.c.guest, openSocket());
        rooms.disconnect(stopped, CloseStatus.NORMAL);
        rooms.open(stopped);
        assertThat(stopped.take()).isNull();

        var full = new PlayerConnection(peer.c.guest, openSocket());
        for (int i = 0; i < PlayerConnection.CAPACITY; i++) {
            assertThat(full.offer(BattleMessages.IDLE, null)).isTrue();
        }
        rooms.open(full);
        assertThat(full.take()).isNull();
        rooms.disconnect(full, CloseStatus.NORMAL);

        peer.send("PING");
        assertThat(peer.c.take()).isNotNull()
                .extracting(PlayerConnection.Outgoing::message).isInstanceOf(BattleMessages.Pong.class);
        host.send("START", "roomId", id);
        assertThat(host.next()).isInstanceOf(BattleMessages.Running.class).isEqualTo(peer.next());
    }

    @Test void failedSnapshotForLivePlayerPreservesPendingInputAndPresence() throws Exception {
        Peer host = new Peer(), peer = new Peer();
        GameRoom room = start(host, peer);
        String match = room.latest.getMatchId();
        double initialX = room.latest.getPlayers().getLast().getX();
        peer.send("MOVE", "matchId", match, "axisX", 1, "axisY", 0);
        peer.send("DASH", "matchId", match);
        room.latest = spy(room.latest);
        doThrow(new IllegalStateException("controlled snapshot copy failure")).doCallRealMethod()
                .when(room.latest).getPlayers();

        var rejected = new Peer(peer.c.guest);
        assertThat(rejected.c.take()).isNull();
        rooms.disconnect(rejected.c, CloseStatus.SERVER_ERROR);
        assertThat(room.members.get(peer.c.id()).reconnectUntil).isZero();
        rooms.tick();
        var frame = (BattleMessages.Running) host.next();
        assertThat(peer.next()).isEqualTo(frame);
        assertThat(frame.matchId()).isEqualTo(match);
        assertThat(frame.tick()).isEqualTo(1);
        assertThat(frame.players().getLast().online()).isTrue();
        assertThat(frame.players().getLast().x()).isGreaterThan(initialX);
        assertThat(frame.players().getLast().dashTicks()).isEqualTo(5);
    }

    @Test void pendingDashOldCallbacksAndStaleInputCannotControlReplacement() throws Exception {
        Peer host = new Peer(), old = new Peer();
        GameRoom room = start(host,old);
        String match = room.latest.getMatchId();
        old.send("DASH","matchId",match);
        Peer fresh = new Peer(new Guest(old.c.id(),"玩家"));
        var initial = (BattleMessages.Running)fresh.next();
        assertThat(host.next()).isEqualTo(initial);
        assertThat(room.inputs).isEmpty();
        rooms.disconnect(old.c, CloseStatus.SERVER_ERROR);
        old.send("DASH","matchId",match);
        fresh.send("MOVE","matchId",match,"axisX",1,"axisY",0);
        fresh.send("DASH","matchId",match);
        fresh.send("MOVE","matchId",match,"axisX",0,"axisY",0);
        rooms.tick();
        var next = (BattleMessages.Running)fresh.next();
        assertThat(next.players().getLast().x()).isGreaterThan(initial.players().getLast().x());
        assertThat(next.players().getLast().dashTicks()).isEqualTo(5);
        assertThat(next.players().getLast().online()).isTrue();
        for (int i = 0; i < 140; i++) rooms.tick();
        var centered = (BattleMessages.Running)fresh.next();
        rooms.tick();
        assertThat(((BattleMessages.Running)fresh.next()).players().getLast().x()).isEqualTo(centered.players().getLast().x());
        fresh.send("DASH","matchId",match);
        time.addAndGet(1001);
        rooms.tick();
        assertThat(((BattleMessages.Running)fresh.next()).players().getLast().dashTicks()).isZero();
    }

    @Test void dashUsesLastAcceptedDirectionAtItsQueuePositionAndDropsExpiredMoves() throws Exception {
        Peer host = new Peer(), peer = new Peer();
        GameRoom room = start(host, peer);
        String match = room.latest.getMatchId();
        host.send("MOVE", "matchId", match, "axisX", 1, "axisY", 0);
        rooms.tick();
        var previous = ((BattleMessages.Running) host.next()).players().getFirst();
        host.send("MOVE", "matchId", match, "axisX", -1, "axisY", 0);
        time.addAndGet(1000);
        host.send("DASH", "matchId", match);
        host.send("MOVE", "matchId", match, "axisX", 0, "axisY", 1);
        host.send("DASH", "matchId", match);
        rooms.tick();
        var dash = ((BattleMessages.Running) host.next()).players().getFirst();
        assertThat(dash.x()).isEqualTo(previous.x() + 25);
        assertThat(dash.y()).isEqualTo(previous.y());
        for (int i = 0; i < SharedWorld.DASH_DURATION; i++) rooms.tick();
        var after = ((BattleMessages.Running) host.next()).players().getFirst();
        assertThat(after.x()).isEqualTo(previous.x() + 25 * SharedWorld.DASH_DURATION);
        assertThat(after.y()).isEqualTo(previous.y() + 9.6);
    }

    @Test void heartbeatRecoveryFirstFrameResetsGraceAndExpiryPrecedesArrival() throws Exception {
        Peer host = new Peer(), peer = new Peer();
        GameRoom room = start(host,peer);
        time.addAndGet(29_000);
        host.send("PING"); host.next();
        time.addAndGet(1000);
        rooms.tick();
        assertThat(room.members.get(peer.c.id()).reconnectUntil).isEqualTo(time.get() + 30_000);
        time.addAndGet(20_000);
        Peer restored = new Peer(peer.c.guest);
        var baseline = (BattleMessages.Running)restored.next();
        assertThat(baseline.matchId()).isEqualTo(room.latest.getMatchId());
        assertThat(baseline.players().getLast().online()).isTrue();
        assertThat(room.members.get(peer.c.id()).reconnectUntil).isZero();
        rooms.disconnect(restored.c,CloseStatus.NORMAL);
        long secondDeadline = time.get()+30_000;
        assertThat(room.members.get(peer.c.id()).reconnectUntil).isEqualTo(secondDeadline);
        time.set(secondDeadline);
        Peer expired = new Peer(restored.c.guest);
        var ended = (BattleMessages.Ended)expired.next();
        assertThat(ended.reason()).isEqualTo("RECONNECT_TIMEOUT");
        assertThat(ended.leaderboardEligible()).isFalse();
        time.addAndGet(29_999);
        Peer shown = new Peer(restored.c.guest);
        assertThat(shown.next()).isEqualTo(ended);
        time.incrementAndGet();
        new Peer(restored.c.guest).idle();
        verifyNoInteractions(writer);
    }

    @Test void rejectedFirstFrameLeavesOriginalGraceIntact() throws Exception {
        Peer host = new Peer(), peer = new Peer();
        GameRoom room = start(host,peer);
        rooms.disconnect(peer.c,CloseStatus.NORMAL);
        long deadline = room.members.get(peer.c.id()).reconnectUntil;
        time.addAndGet(4000);
        var broken = new PlayerConnection(peer.c.guest, openSocket());
        broken.stop(CloseStatus.SERVER_ERROR);
        rooms.open(broken);
        assertThat(room.members.get(peer.c.id()).reconnectUntil).isEqualTo(deadline);
        assertThat(((BattleMessages.Running)new Peer(peer.c.guest).next()).matchId()).isEqualTo(room.latest.getMatchId());
    }

    @Test void firstSnapshotCopyFailureDisconnectsOnlyThisAttempt() throws Exception {
        Peer host = new Peer(), peer = new Peer();
        GameRoom room = start(host,peer);
        rooms.disconnect(peer.c,CloseStatus.NORMAL);
        host.next();
        long deadline = room.members.get(peer.c.id()).reconnectUntil;
        room.latest = spy(room.latest);
        doThrow(new IllegalStateException("controlled snapshot copy failure")).doCallRealMethod()
                .when(room.latest).getPlayers();
        Peer broken = new Peer(peer.c.guest);
        assertThat(broken.c.take()).isNull();
        assertThat(room.members.get(peer.c.id()).reconnectUntil).isEqualTo(deadline);
        var restored = new Peer(peer.c.guest);
        assertThat(((BattleMessages.Running)restored.next()).matchId()).isEqualTo(room.latest.getMatchId());
        rooms.tick();
        assertThat(room.latest.getTick()).isEqualTo(1);
    }

    @Test void failedStepUsesPreviousCompleteFrameAndAnotherRoomKeepsGoing() throws Exception {
        Peer a = new Peer(), b = new Peer(), c = new Peer(), d = new Peer();
        GameRoom broken = start(a,b), healthy = start(c,d);
        rooms.tick(); a.next(); b.next(); c.next(); d.next();
        broken.world = spy(broken.world);
        doAnswer(call -> { call.callRealMethod(); throw new IllegalStateException("controlled partial step"); })
                .when(broken.world).step(anyMap(),anyMap(),anySet());
        rooms.tick();
        var ended = (BattleMessages.Ended)a.next();
        assertThat(b.next()).isEqualTo(ended);
        assertThat(ended.finalTick()).isEqualTo(1);
        assertThat(ended.reason()).isEqualTo("STEP_FAILED");
        rooms.tick(); rooms.tick();
        assertThat(healthy.latest.getTick()).isEqualTo(4);
        assertThat(((BattleMessages.Running)c.next()).tick()).isEqualTo(4);
        verifyNoInteractions(writer);
    }

    @Test void boundsAndConsumedSequenceAreEnforced() throws Exception {
        Peer host = new Peer(), peer = new Peer();
        GameRoom room = start(host,peer);
        String match = room.latest.getMatchId();
        host.send("MOVE","matchId",match,"axisX",2,"axisY",0); host.error("INVALID_INPUT");
        host.send("MOVE","matchId",match,"axisX","0.8","axisY",0); host.error("INVALID_INPUT");
        host.send("MOVE","matchId",match,"axisX",0,"axisY",Double.POSITIVE_INFINITY); host.error("INVALID_INPUT");
        assertThat(room.inputs).isEmpty();
        command(host.c,host.seq,"PING"); host.error("STALE_SEQ");
        command(host.c,Long.MAX_VALUE,"PING"); host.error("INVALID_INPUT");
        for (int i=0;i<GameRoom.MAX_INPUTS;i++) host.send("DASH","matchId",match);
        host.send("DASH","matchId",match); host.error("INPUT_QUEUE_FULL");
        assertThat(room.inputs).hasSize(GameRoom.MAX_INPUTS);
    }

    @Test void membershipSurvivesDisconnectAndGuestCanLeaveForAnotherRoom() throws Exception {
        Peer host = new Peer(), peer = new Peer(), third = new Peer();
        String id = lobby(host, peer);
        third.idle();
        third.send("CREATE", "difficulty", "EASY");
        String second = ((BattleMessages.Waiting) third.next()).roomId();
        peer.send("JOIN", "roomId", second);
        peer.error("ALREADY_IN_ROOM");
        peer.send("CREATE", "difficulty", "MEDIUM");
        peer.error("ALREADY_IN_ROOM");
        prepare(id, host, peer);
        rooms.disconnect(peer.c, CloseStatus.NORMAL);
        var offline = (BattleMessages.Waiting) host.next();
        assertThat(offline.members()).hasSize(2);
        assertThat(offline.members().getLast().online()).isFalse();
        Peer visitor = new Peer();
        visitor.idle();
        visitor.send("JOIN", "roomId", id);
        visitor.error("ROOM_FULL");
        Peer restored = new Peer(peer.c.guest);
        assertThat(restored.next()).isEqualTo(host.next());
        restored.send("LEAVE", "roomId", id);
        restored.idle();
        var remaining = (BattleMessages.Waiting) host.next();
        assertThat(remaining.members()).hasSize(1);
        assertThat(remaining.members().getFirst().ready()).isFalse();
        restored.send("JOIN", "roomId", second);
        assertThat(restored.next()).isEqualTo(third.next());
    }

    @Test void lobbyFieldErrorsPrecedeRoomChecksAndRejectedCommandsConsumeSeq() throws Exception {
        Peer peer = new Peer();
        peer.idle();
        peer.send("CREATE", "difficulty", "medium");
        peer.error("INVALID_INPUT");
        peer.send("CREATE", "difficulty", 1);
        peer.error("INVALID_INPUT");
        peer.send("READY", "roomId", "missing");
        peer.error("INVALID_INPUT");
        command(peer.c, peer.seq, "PING");
        peer.error("STALE_SEQ");
        peer.send("READY", "roomId", "missing", "ready", "wrong type");
        peer.error("INVALID_STATE");
        peer.send("START", "roomId", "missing", "ready", true);
        peer.error("INVALID_INPUT");
        peer.send("START", "roomId", "missing");
        peer.error("INVALID_STATE");
        peer.send("CREATE", "difficulty", "EASY");
        String id = ((BattleMessages.Waiting) peer.next()).roomId();
        peer.send("READY", "roomId", id, "ready", "wrong type");
        peer.error("INVALID_INPUT");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void removalPrecedesBroadcastEvenWithAFullQueue(boolean running) throws Exception {
        Peer host = new Peer(), slow = new Peer();
        String roomId = lobby(host, slow);
        if (running) {
            prepare(roomId, host, slow);
            host.send("START", "roomId", roomId);
            assertThat(host.next()).isEqualTo(slow.next());
        }
        for (int i = 0; i < PlayerConnection.CAPACITY; i++) {
            assertThat(slow.c.offer(BattleMessages.IDLE, null)).isTrue();
        }
        if (running) {
            host.send("LEAVE", "matchId", started.get(roomId).latest.getMatchId());
            assertThat(((BattleMessages.Ended) host.next()).reason()).isEqualTo("LEFT");
        } else {
            host.send("LEAVE", "roomId", roomId);
            host.idle();
        }
        host.send("CREATE", "difficulty", "HARD");
        String nextRoom = ((BattleMessages.Waiting) host.next()).roomId();
        Peer replacement = new Peer(slow.c.guest);
        if (running) assertThat(replacement.next()).isInstanceOf(BattleMessages.Ended.class);
        else replacement.idle();
        replacement.send("JOIN", "roomId", nextRoom);
        assertThat(host.next()).isEqualTo(replacement.next());
        rooms.disconnect(slow.c, CloseStatus.SERVER_ERROR);
        replacement.send("PING");
        assertThat(replacement.next()).isInstanceOf(BattleMessages.Pong.class);
        host.send("PING");
        assertThat(host.next()).isInstanceOf(BattleMessages.Pong.class);
    }

    @Test void fourActiveWorldsAdvanceAtClassroomCapacity() throws Exception {
        List<GameRoom> active = new ArrayList<>();
        List<Peer> players = new ArrayList<>();
        for (int i=0;i<4;i++) {
            Peer a = new Peer(), b = new Peer();
            active.add(start(a,b)); players.add(a); players.add(b);
        }
        Peer fifth = new Peer(); fifth.idle();
        fifth.send("CREATE","difficulty","EASY"); fifth.error("ROOM_LIMIT");
        int rounds = 350;
        boolean measure = "1".equals(System.getenv("AIRCRAFT_MEASURE_FOUR_ROOMS"));
        long[] samples = new long[rounds];
        int busy = 0;
        for (int i = 0; i < rounds; i++) {
            long before = measure ? System.nanoTime() : 0;
            rooms.tick();
            if (measure) samples[i] = System.nanoTime() - before;
            boolean allBusy = true;
            for (GameRoom room : active) {
                allBusy &= room.latest.getBoss() != null && !room.latest.getBullets().isEmpty()
                        && !room.latest.getEnemies().isEmpty();
            }
            if (allBusy) busy++;
            for (int seat = 0; seat < players.size(); seat += 2) {
                var frame = (BattleMessages.Running) players.get(seat).next();
                assertThat(frame.tick()).isEqualTo(i + 1);
                assertThat(players.get(seat + 1).next()).isEqualTo(frame);
            }
        }
        // 固定 seed 11 在四个房间同时出现普通敌机、子弹和 Boss 的轮数。
        assertThat(busy).isEqualTo(66);
        if (measure) {
            Arrays.sort(samples);
            System.out.printf(Locale.ROOT, "4 rooms, %d steps, %d simultaneous enemy/bullet/Boss steps: "
                            + "p50 %.3f ms, p95 %.3f ms, max %.3f ms%n",
                    rounds, busy, samples[174] / 1e6, samples[332] / 1e6, samples[349] / 1e6);
        }
    }
}
