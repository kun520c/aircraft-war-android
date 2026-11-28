package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.*;
import edu.hitsz.aircraftwar.server.guest.Guest;
import edu.hitsz.aircraftwar.server.score.CoopScoreWriter;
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
    final RoomService rooms = new RoomService(mock(CoopScoreWriter.class),Clock.systemUTC());
    final BattleWebSocketHandler handler = new BattleWebSocketHandler(rooms,json);
    final CountDownLatch release = new CountDownLatch(1);

    @AfterEach void stop() { release.countDown(); rooms.close(); }

    class Socket {
        final WebSocketSession session = mock(WebSocketSession.class);
        final BlockingQueue<JsonNode> sent = new LinkedBlockingQueue<>();
        final CountDownLatch entered = new CountDownLatch(1);
        Thread writer;
        long seq;
        Socket(Guest guest, boolean slow) throws Exception {
            Map<String,Object> attrs = new ConcurrentHashMap<>();
            attrs.put("guest", guest);
            when(session.getAttributes()).thenReturn(attrs);
            when(session.getId()).thenReturn(UUID.randomUUID().toString());
            when(session.isOpen()).thenReturn(true);
            doAnswer(call -> {
                writer = Thread.currentThread();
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
            var cmd = json.createObjectNode().put("type",type).put("seq",++seq);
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

    @Test void socketClosedBeforeBindingCannotReplaceHealthySocket() throws Exception {
        Guest id = guest();
        var healthy = new Socket(id, false);
        healthy.phase("IDLE");
        var closed = mock(WebSocketSession.class);
        Map<String, Object> attributes = new ConcurrentHashMap<>();
        attributes.put("guest", id);
        when(closed.getAttributes()).thenReturn(attributes);
        when(closed.getId()).thenReturn("closed-before-binding");
        when(closed.isOpen()).thenReturn(false);
        handler.afterConnectionClosed(closed, CloseStatus.NORMAL);
        handler.afterConnectionEstablished(closed);

        healthy.send("PING");
        var pong = healthy.sent.poll(2, TimeUnit.SECONDS);
        assertThat(pong).isNotNull();
        assertThat(pong.path("type").asText()).isEqualTo("PONG");
        verify(closed, timeout(2000)).close(any(CloseStatus.class));
        verify(closed, never()).sendMessage(any());
    }

    void start(Socket owner, Socket peer) throws Exception {
        owner.phase("IDLE");
        owner.send("CREATE","difficulty","MEDIUM");
        String room = owner.phase("WAITING").get("roomId").asText();
        peer.send("JOIN","roomId",room); owner.phase("WAITING");
        owner.send("READY","roomId",room,"ready",true); owner.phase("WAITING");
        peer.send("READY","roomId",room,"ready",true); owner.phase("WAITING");
        owner.send("START","roomId",room); owner.phase("RUNNING");
    }

    @Test void blockedSendDoesNotStopPeersOrTicksAndLateFailureCannotDetachNewSocket() throws Exception {
        Guest id = guest();
        var slow = new Socket(id,true);
        assertThat(slow.entered.await(2,TimeUnit.SECONDS)).isTrue();
        var healthy = new Socket(guest(),false);
        start(healthy,slow);
        var other = new Socket(guest(),false);
        start(other,new Socket(guest(),false));
        for (int i=1;i<=20;i++) {
            rooms.tick();
            assertThat(healthy.phase("RUNNING").get("tick").asInt()).isEqualTo(i);
            assertThat(other.phase("RUNNING").get("tick").asInt()).isEqualTo(i);
        }
        // 固定边界塞满原 socket，慢端下线，整局继续。
        for (int i=0;i<PlayerConnection.CAPACITY;i++) slow.send("PING");
        assertThat(healthy.phase("RUNNING").get("players").get(1).get("online").asBoolean()).isFalse();
        var replacement = new Socket(id,false);
        var baseline = replacement.phase("RUNNING");
        assertThat(healthy.phase("RUNNING")).isEqualTo(baseline);
        release.countDown();
        slow.writer.join(2000);
        assertThat(slow.writer.isAlive()).isFalse();
        handler.afterConnectionClosed(slow.session,CloseStatus.SERVER_ERROR);
        rooms.tick();
        var next = replacement.phase("RUNNING");
        assertThat(next.get("matchId")).isEqualTo(baseline.get("matchId"));
        assertThat(next.get("players").get(1).get("online").asBoolean()).isTrue();
        assertThat(healthy.phase("RUNNING")).isEqualTo(next);
    }

    @Test void replacementWhoseAcceptedFirstFrameFailsToSendBecomesOffline() throws Exception {
        Guest id = guest();
        Socket host = new Socket(guest(), false), original = new Socket(id, false);
        original.phase("IDLE");
        start(host, original);
        Socket replacement = new Socket(id, true);
        assertThat(replacement.entered.await(2, TimeUnit.SECONDS)).isTrue();
        JsonNode online = host.phase("RUNNING");
        assertThat(online.required("players").get(1).required("online").asBoolean()).isTrue();
        release.countDown();
        JsonNode offline = host.phase("RUNNING");
        assertThat(offline.required("players").get(1).required("online").asBoolean()).isFalse();
        original.send("PING");
        handler.afterConnectionClosed(original.session, CloseStatus.NORMAL);
        var fresh = new Socket(id, false);
        assertThat(fresh.phase("RUNNING").required("matchId")).isEqualTo(online.required("matchId"));
        fresh.send("PING");
        assertThat(fresh.sent.poll(2, TimeUnit.SECONDS).required("type").asText()).isEqualTo("PONG");
    }

    @Test void oldBlockedWritersOccupyPhysicalSlotsUntilTheyExit() throws Exception {
        Guest id = guest();
        List<Socket> blocked = new ArrayList<>();
        for (int i=0;i<BattleWebSocketHandler.MAX_PHYSICAL;i++) {
            var old = new Socket(id,true);
            assertThat(old.entered.await(2,TimeUnit.SECONDS)).isTrue();
            blocked.add(old);
        }
        var over = new Socket(id,false);
        verify(over.session).close(argThat(status -> status.getCode()==1013));
        release.countDown();
        for (var old : blocked) old.writer.join(2000);
        new Socket(id,false).phase("IDLE");
    }

    @Test void onlyAdjacentOrdinaryFramesOfTheSameMatchCanMerge() throws Exception {
        var c = new PlayerConnection(guest(),mock(WebSocketSession.class));
        assertThat(c.offer("baseline",null)).isTrue();
        c.offer("1","m"); c.offer("2","m");
        c.offer("pong",null);
        c.offer("3","m"); c.offer("4","m");
        c.offer("end",null); c.offer("new baseline",null); c.offer("next","n");
        for (var expected : List.of("baseline","2","pong","4","end","new baseline","next")) {
            assertThat(c.take().message()).isEqualTo(expected);
        }
    }
}
