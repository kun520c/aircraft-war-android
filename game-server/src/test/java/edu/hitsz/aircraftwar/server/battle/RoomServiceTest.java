package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.server.guest.Guest;
import edu.hitsz.aircraftwar.server.score.ScoreService;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.socket.WebSocketSession;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(15)
class RoomServiceTest {
    final ScoreService scores = mock(ScoreService.class);
    final ObjectMapper json = new ObjectMapper();
    final Random random = spy(new Random());
    final RoomService rooms = new RoomService(scores, Runnable::run, Clock.systemUTC(), random);

    @BeforeEach void fixWorldSeed() { doReturn(11L).when(random).nextLong(); }
    @AfterEach void shutdown() { rooms.close(); }

    /** 只在发送边界收集对象。真实 WebSocket 和 MySQL 由网络集成测试覆盖。 */
    class Peer {
        final Guest guest = new Guest(UUID.randomUUID(), "玩家");
        final PlayerConnection player = spy(new PlayerConnection(guest, mock(WebSocketSession.class), json, rooms));
        final Queue<Object> messages = new ArrayDeque<>();

        Peer() {
            doAnswer(call -> messages.add(call.getArgument(0))).when(player).send(any());
            assertThat(rooms.open(player)).isTrue();
            assertThat(next()).isEqualTo(BattleMessages.IDLE);
        }

        void send(String type, Object... fields) {
            var node = json.createObjectNode().put("type", type);
            for (int i = 0; i < fields.length; i += 2) node.set((String) fields[i], json.valueToTree(fields[i + 1]));
            rooms.command(player, json.convertValue(node, BattleMessages.Command.class));
        }

        Object next() { return messages.remove(); }
        void error(String code) { assertThat(((BattleMessages.Error) next()).code()).isEqualTo(code); }
        BattleMessages.Running frame() { return (BattleMessages.Running) next(); }
    }

    String lobby(Peer host, Peer peer) {
        host.send("CREATE", "difficulty", "MEDIUM");
        var created = (BattleMessages.Waiting) host.next();
        assertThat(created.hostPlayerId()).isEqualTo(host.guest.playerId());
        String id = created.roomId();
        peer.send("JOIN", "roomId", id);
        assertThat(host.next()).isEqualTo(peer.next());
        return id;
    }

    void prepare(String room, Peer host, Peer peer) {
        for (var player : List.of(host, peer)) {
            player.send("READY", "roomId", room, "ready", true);
            assertThat(host.next()).isEqualTo(peer.next());
        }
    }

    GameRoom start(Peer host, Peer peer) {
        String room = lobby(host, peer);
        prepare(room, host, peer);
        host.send("START", "roomId", room);
        assertThat(host.frame()).isEqualTo(peer.frame());
        return rooms.roomOf(host.player);
    }

    @Test void twoSeatsOwnerReadinessAndOnlyOneConcurrentStart() throws Exception {
        Peer host = new Peer(), peer = new Peer(), third = new Peer();
        String room = lobby(host, peer);
        third.send("JOIN", "roomId", room);
        third.error("ROOM_FULL");
        third.send("CREATE", "difficulty", "EASY");
        String otherRoom = ((BattleMessages.Waiting) third.next()).roomId();
        peer.send("JOIN", "roomId", otherRoom);
        peer.error("ALREADY_IN_ROOM");
        host.send("CREATE", "difficulty", "EASY");
        host.error("ALREADY_IN_ROOM");
        host.send("READY", "roomId", room);
        host.error("INVALID_INPUT");
        host.send("READY", "roomId", "wrong", "ready", true);
        host.error("INVALID_STATE");
        host.send("START", "roomId", room);
        host.error("INVALID_STATE");
        prepare(room, host, peer);
        peer.send("START", "roomId", room);
        peer.error("INVALID_STATE");
        peer.send("READY", "roomId", room, "ready", false);
        assertThat(host.next()).isEqualTo(peer.next());
        host.send("START", "roomId", room);
        host.error("INVALID_STATE");
        peer.send("READY", "roomId", room, "ready", true);
        assertThat(host.next()).isEqualTo(peer.next());

        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<?>> attempts = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                attempts.add(pool.submit(() -> {
                    gate.await();
                    host.send("START", "roomId", room);
                    return null;
                }));
            }
            gate.countDown();
            for (var attempt : attempts) attempt.get();
        }
        var first = host.frame();
        assertThat(peer.frame()).isEqualTo(first);
        assertThat(first.tick()).isZero();
        assertThat(rooms.roomOf(host.player).world.getMatchId()).isEqualTo(first.matchId());
        host.error("INVALID_STATE");
    }

    @Test void leavingOrDisconnectingInLobbyFreesBothSeatsAndDiscardsReadiness() {
        Peer host = new Peer(), peer = new Peer();
        String id = lobby(host, peer);
        prepare(id, host, peer);
        host.send("LEAVE", "roomId", id);
        assertThat(host.next()).isEqualTo(BattleMessages.IDLE);
        assertThat(peer.next()).isEqualTo(BattleMessages.IDLE);
        String second = lobby(host, peer);
        host.send("START", "roomId", second);
        host.error("INVALID_STATE");
        rooms.disconnect(peer.player);
        assertThat(host.next()).isEqualTo(BattleMessages.IDLE);
        host.send("JOIN", "roomId", second);
        host.error("ROOM_NOT_FOUND");
        start(host, new Peer());
        verifyNoInteractions(scores);
    }

    @Test void inputOnlyControlsTheCurrentPlayersOwnMatchAndDashUsesDirectionAtPress() {
        Peer host = new Peer(), peer = new Peer(), outsider = new Peer();
        String match = start(host, peer).world.getMatchId();
        outsider.send("DASH", "matchId", match);
        outsider.error("INVALID_STATE");
        host.send("LEAVE", "matchId", "previous");
        host.error("INVALID_STATE");
        host.send("MOVE", "matchId", match, "axisX", 2, "axisY", 0);
        host.error("INVALID_INPUT");
        host.send("MOVE", "matchId", match, "axisX", 1);
        host.error("INVALID_INPUT");

        host.send("MOVE", "matchId", match, "axisX", 1, "axisY", 0);
        host.send("DASH", "matchId", match);
        host.send("MOVE", "matchId", match, "axisX", 0, "axisY", 1);
        host.send("DASH", "matchId", match);
        for (int tick = 1; tick <= 7; tick++) {
            rooms.tick();
            var frame = host.frame();
            assertThat(frame).isEqualTo(peer.frame());
            var pilot = frame.players().getFirst();
            assertThat(pilot.x()).isEqualTo(170 + 25 * Math.min(6, tick));
            assertThat(pilot.y()).isEqualTo(tick <= 6 ? 685 : 694.6);
            assertThat(frame.players().getLast().x()).isEqualTo(341);
        }
        peer.send("LEAVE", "matchId", match);
        var ended = (MatchResult) host.next();
        assertThat(peer.next()).isEqualTo(ended);
        assertThat(ended.reason()).isEqualTo("LEFT");
        assertThat(ended.isLeaderboardEligible()).isFalse();
        verifyNoInteractions(scores);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedStepOrSnapshotAbortsOnlyItsOwnRoom(boolean snapshotFails) {
        Peer a = new Peer(), b = new Peer(), c = new Peer(), d = new Peer();
        GameRoom broken = start(a, b);
        start(c, d);
        rooms.tick();
        for (Peer peer : List.of(a, b, c, d)) assertThat(peer.frame().tick()).isOne();
        broken.world = spy(broken.world);
        var failure = new IllegalStateException("controlled room failure");
        if (snapshotFails) doThrow(failure).when(broken.world).snapshot();
        else doThrow(failure).when(broken.world).step();
        rooms.tick();
        var ended = (MatchResult) a.next();
        assertThat(b.next()).isEqualTo(ended);
        assertThat(ended.reason()).isEqualTo("STEP_FAILED");
        assertThat(ended.finalTick()).isEqualTo(snapshotFails ? 2 : 1);
        assertThat(rooms.roomOf(a.player)).isNull();
        assertThat(ended.isLeaderboardEligible()).isFalse();
        assertThat(c.frame().tick()).isEqualTo(2);
        rooms.tick();
        assertThat(c.frame().tick()).isEqualTo(3);
        verifyNoInteractions(scores);
    }

    @Test void fourActiveWorldsAdvanceAtClassroomCapacity() {
        List<Peer> players = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Peer a = new Peer(), b = new Peer();
            start(a, b);
            players.add(a);
            players.add(b);
        }
        Peer fifth = new Peer();
        fifth.send("CREATE", "difficulty", "EASY");
        fifth.error("ROOM_LIMIT");
        int busy = 0;
        for (int i = 1; i <= 350; i++) {
            rooms.tick();
            boolean allBusy = true;
            Set<String> matches = new HashSet<>();
            for (int seat = 0; seat < players.size(); seat += 2) {
                var frame = players.get(seat).frame();
                assertThat(frame.tick()).isEqualTo(i);
                assertThat(frame.players().getFirst().playerId()).isEqualTo(players.get(seat).guest.playerId());
                assertThat(players.get(seat + 1).frame()).isEqualTo(frame);
                matches.add(frame.matchId());
                allBusy &= frame.boss() != null && !frame.bullets().isEmpty() && !frame.enemies().isEmpty();
            }
            assertThat(matches).hasSize(4);
            if (allBusy) busy++;
        }
        // 固定 seed 11 时四间房同时出现普通敌机、子弹和 Boss 的轮数。
        assertThat(busy).isEqualTo(66);
    }
}
