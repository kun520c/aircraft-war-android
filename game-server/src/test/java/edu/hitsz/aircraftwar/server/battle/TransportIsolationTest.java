package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.*;
import edu.hitsz.aircraftwar.server.guest.Guest;
import edu.hitsz.aircraftwar.server.score.ScoreService;
import java.io.IOException;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.web.socket.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(15)
class TransportIsolationTest {
    final ObjectMapper json = new ObjectMapper();
    final RoomService rooms = new RoomService(mock(ScoreService.class), Runnable::run, Clock.systemUTC(), new Random());
    final BattleWebSocketHandler handler = new BattleWebSocketHandler(rooms,json);
    final CountDownLatch release = new CountDownLatch(1);

    @AfterEach void stop() { release.countDown(); rooms.close(); }

    class Socket {
        final WebSocketSession session = mock(WebSocketSession.class);
        final BlockingQueue<JsonNode> sent = new LinkedBlockingQueue<>();
        final CountDownLatch entered = new CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicInteger writes = new java.util.concurrent.atomic.AtomicInteger();
        Socket(Guest guest, boolean slow) throws Exception {
            Map<String,Object> attrs = new ConcurrentHashMap<>();
            attrs.put("guest", guest);
            when(session.getAttributes()).thenReturn(attrs);
            when(session.getId()).thenReturn(UUID.randomUUID().toString());
            when(session.isOpen()).thenReturn(true);
            doAnswer(call -> {
                writes.incrementAndGet();
                entered.countDown();
                if (slow) {
                    release.await();
                    throw new IOException("controlled send failure");
                }
                sent.add(json.readTree(call.<TextMessage>getArgument(0).getPayload()));
                return null;
            }).when(session).sendMessage(any());
            handler.afterConnectionEstablished(session);
        }
        void send(String type, Object... fields) {
            var cmd = json.createObjectNode().put("type",type);
            for (int i=0;i<fields.length;i+=2) cmd.set((String)fields[i],json.valueToTree(fields[i+1]));
            handler.handleTextMessage(session,new TextMessage(cmd.toString()));
        }
        JsonNode phase(String expected) throws Exception {
            JsonNode frame = sent.poll(2,TimeUnit.SECONDS);
            assertThat(frame).isNotNull();
            assertThat(frame.path("phase").asText()).isEqualTo(expected);
            return frame;
        }
    }

    Guest guest() { return new Guest(UUID.randomUUID(),"飞行员"); }

    JsonNode start(Socket owner, Socket peer) throws Exception {
        owner.phase("IDLE");
        owner.send("CREATE","difficulty","MEDIUM");
        String room = owner.phase("WAITING").get("roomId").asText();
        peer.send("JOIN","roomId",room); owner.phase("WAITING");
        owner.send("READY","roomId",room,"ready",true); owner.phase("WAITING");
        peer.send("READY","roomId",room,"ready",true); owner.phase("WAITING");
        owner.send("START", "roomId", room);
        return owner.phase("RUNNING");
    }

    @Test void leavingBeforeFirstStepDeliversAnAbortedResultAtTickZero() throws Exception {
        var host = new Socket(guest(), false);
        var start = start(host, new Socket(guest(), false));
        var client = new BattleStateClient();
        assertThat(client.accept(start)).isTrue();
        host.send("LEAVE", "matchId", start.required("matchId").asText());
        var end = host.phase("ENDED");
        assertThat(end.required("finalTick").asLong()).isZero();
        assertThat(end.required("outcome").asText()).isEqualTo("ABORTED");
        assertThat(end.required("leaderboardEligible").asBoolean()).isFalse();
        assertThat(client.accept(end)).isTrue();
    }

    @Test void blockedSendCannotBlockOtherPlayersOrStartASecondWrite() throws Exception {
        Guest id = guest();
        var slow = new Socket(id, true);
        assertThat(slow.entered.await(2, TimeUnit.SECONDS)).isTrue();
        var healthy = new Socket(guest(), false);
        start(healthy, slow);
        var other = new Socket(guest(), false);
        start(other, new Socket(guest(), false));
        for (int i = 1; i <= 20; i++) {
            rooms.tick();
            assertThat(healthy.phase("RUNNING").get("tick").asInt()).isEqualTo(i);
            assertThat(other.phase("RUNNING").get("tick").asInt()).isEqualTo(i);
        }
        assertThat(slow.writes.get()).isOne();
        release.countDown();
        var ended = healthy.phase("ENDED");
        assertThat(ended.get("reason").asText()).isEqualTo("DISCONNECTED");
        assertThat(ended.get("leaderboardEligible").asBoolean()).isFalse();
        var replacement = new Socket(id, false);
        replacement.phase("IDLE");
        handler.afterConnectionClosed(slow.session, CloseStatus.SERVER_ERROR);
        replacement.send("CREATE", "difficulty", "EASY");
        replacement.phase("WAITING");
        rooms.tick();
        assertThat(other.phase("RUNNING").get("tick").asInt()).isEqualTo(21);
    }

    @Test void slowSuccessfulWritesCannotBuildUpStaleFramesBeforeTheResult() throws Exception {
        var host = new Socket(guest(), false);
        var slow = new Socket(guest(), false);
        start(host, slow);
        slow.phase("IDLE");
        for (int i = 0; i < 3; i++) slow.phase("WAITING");
        var start = slow.phase("RUNNING");
        assertThat(start.required("tick").asInt()).isZero();

        CountDownLatch firstStep = new CountDownLatch(1);
        doAnswer(call -> {
            firstStep.countDown();
            release.await();
            slow.sent.add(json.readTree(call.<TextMessage>getArgument(0).getPayload()));
            return null;
        }).when(slow.session).sendMessage(any());

        rooms.tick();
        assertThat(firstStep.await(2, TimeUnit.SECONDS)).isTrue();
        for (int step = 2; step <= 40; step++) rooms.tick();
        slow.send("PING");
        host.send("LEAVE", "matchId", start.required("matchId").asText());
        release.countDown();
        // 一帧正在写，一帧等待。后续中间画面可跳过，控制消息和终局都必须交付。
        assertThat(slow.phase("RUNNING").required("tick").asInt()).isOne();
        assertThat(slow.phase("RUNNING").required("tick").asInt()).isEqualTo(2);
        assertThat(slow.sent.poll(2, TimeUnit.SECONDS).required("type").asText()).isEqualTo("PONG");
        var end = slow.phase("ENDED");
        assertThat(end.get("finalTick").asInt()).isEqualTo(40);
        assertThat(end.get("reason").asText()).isEqualTo("LEFT");
    }

    @Test void malformedMessagesDoNotBreakTheConnectionAndSequenceIsOptional() throws Exception {
        var player = new Socket(guest(), false);
        player.phase("IDLE");
        for (String bad : List.of("{", "{}", "null", "{\"type\":\"UNKNOWN\"}", "{\"type\":\"CREATE\",\"difficulty\":\"INVALID\"}")) {
            handler.handleTextMessage(player.session, new TextMessage(bad));
            assertThat(player.sent.poll(2, TimeUnit.SECONDS).required("code").asText()).isEqualTo("INVALID_INPUT");
        }
        player.send("PING", "seq", 19);
        assertThat(player.sent.poll(2, TimeUnit.SECONDS).get("requestSeq").asInt()).isEqualTo(19);
        player.send("PING");
        assertThat(player.sent.poll(2, TimeUnit.SECONDS).get("type").asText()).isEqualTo("PONG");
    }
}
