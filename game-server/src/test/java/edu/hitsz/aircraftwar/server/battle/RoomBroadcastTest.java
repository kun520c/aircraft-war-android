package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.hitsz.aircraftwar.server.auth.SessionRegistry;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthMySqlConfiguration.MutableClock;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoomBroadcastTest {
    private final ObjectMapper json = new ObjectMapper();
    private final MutableClock clock = new MutableClock();
    private final ConnectionRegistry registry = new ConnectionRegistry();
    private final RoomManager rooms = new RoomManager(clock, registry, event -> { });
    private final SessionRegistry auth = mock(SessionRegistry.class);
    private final RoomMatchService matches = new RoomMatchService(registry, rooms, auth);
    private final BattleWebSocketHandler handler = new BattleWebSocketHandler(registry, json, clock, rooms, auth, matches);

    @org.junit.jupiter.api.AfterEach
    void stopWorkers() { matches.close(); handler.close(); }

    private void idle(Client client) {
        org.awaitility.Awaitility.await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(1)).atMost(Duration.ofSeconds(10)).until(() -> handler.senderIdle(client.session));
    }

    @Test
    void lobbyUpdatesQueuedBeforeRevocationAndPublishedAfterItNeverReachTheOldBinding() throws Exception {
        Client host = client(UUID.randomUUID());
        Client guest = client(UUID.randomUUID());
        String room = joined(host, guest);
        idle(host);
        int hostCount = host.messages.size(), guestCount = guest.messages.size();
        synchronized (registry) {
            handle(guest, "READY", room, 2, "{\"ready\":true}");
            registry.invalidateBattleAccess(host.id);
            handle(guest, "READY", room, 3, "{\"ready\":false}");
        }
        idle(host);
        idle(guest);
        assertThat(host.messages).hasSize(hostCount);
        assertThat(guest.messages).hasSize(guestCount + 2);
    }

    @Test
    void lobbyUpdateAtPeersExactDeadlineOnlyReachesTheValidCaller() throws Exception {
        Instant deadline = clock.instant().plusSeconds(30);
        Client host = client(UUID.randomUUID(), deadline);
        Client guest = client(UUID.randomUUID());
        String room = joined(host, guest);
        idle(host);
        int hostCount = host.messages.size(), guestCount = guest.messages.size();
        clock.set(deadline);
        send(guest, "READY", room, 2, "{\"ready\":true}");
        idle(host);
        assertThat(host.messages).hasSize(hostCount);
        assertThat(guest.messages).hasSize(guestCount + 1);
    }

    @Test
    void blockedHostSendDoesNotBlockRoomMutationAndSnapshotsStayOrdered() throws Exception {
        Client host = client(UUID.randomUUID());
        Client guest = client(UUID.randomUUID());
        String id = joined(host, guest);
        CountDownLatch sending = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean once = new AtomicBoolean();
        doAnswer(invocation -> {
            assertNoBusinessLock();
            if (once.compareAndSet(false, true)) {
                sending.countDown();
                assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            }
            host.messages.add(json.readTree(((TextMessage) invocation.getArgument(0)).getPayload()));
            return null;
        }).when(host.session).sendMessage(any());

        try (var executor = Executors.newFixedThreadPool(2)) {
            var hostReady = executor.submit(() -> send(host, "READY", id, 2, "{\"ready\":true}"));
            try {
                assertThat(sending.await(5, TimeUnit.SECONDS)).isTrue();
                // A 的网络发送仍阻塞时，B 能完成状态更新和自己的发送。
                executor.submit(() -> send(guest, "READY", id, 2, "{\"ready\":true}")).get(5, TimeUnit.SECONDS);
                assertThat(guest.messages.getLast().path("payload").path("members"))
                        .allMatch(member -> member.path("ready").asBoolean());
            } finally {
                release.countDown();
            }
            hostReady.get(5, TimeUnit.SECONDS);
        }
        assertSequence(host, 5);
        assertSequence(guest, 4);
        assertThat(host.messages.get(3).path("payload").path("members").get(1).path("ready").asBoolean()).isFalse();
        assertThat(host.messages.get(4).path("payload").path("members").get(1).path("ready").asBoolean()).isTrue();
    }

    @Test
    void simultaneousBroadcastsAndPingsShareOneMonotonicSequencePerConnection() throws Exception {
        Client host = client(UUID.randomUUID());
        Client guest = client(UUID.randomUUID());
        String id = joined(host, guest);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> sendBatch(host, id, start));
            var second = executor.submit(() -> sendBatch(guest, id, start));
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertSequence(host, 153);
        assertSequence(guest, 152);
        assertThat(host.messages).noneMatch(message -> message.path("type").asText().equals("ERROR"));
        assertThat(guest.messages).noneMatch(message -> message.path("type").asText().equals("ERROR"));
    }

    @Test
    void failedRecipientIsDisconnectedWithoutClosingPeerOrHoldingLocks() throws Exception {
        Client host = client(UUID.randomUUID());
        Client guest = client(UUID.randomUUID());
        String id = joined(host, guest);
        doThrow(new IOException("transport down")).when(guest.session).sendMessage(any());
        send(host, "READY", id, 2, "{\"ready\":true}");
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(registry.find(guest.id)).isNull());
        idle(host);
        assertThat(registry.find(host.id)).isSameAs(host.session);
        assertThat(host.messages.getLast().path("payload").path("members").get(1).path("connected").asBoolean()).isFalse();
        verify(host.session, never()).close(any());
        send(host, "PING", null, 3, "{}");
        assertThat(host.messages.getLast().path("type").asText()).isEqualTo("PONG");
    }

    @Test
    void closedRecipientGetsNoSendAndDelayedOldCommandCannotCloseResumedRoom() throws Exception {
        Client host = client(UUID.randomUUID());
        Client oldGuest = client(UUID.randomUUID());
        String id = joined(host, oldGuest);
        Client guest = client(oldGuest.id);
        idle(guest);
        assertThat(guest.messages.getFirst().path("roomId").asText()).isEqualTo(id);
        int oldCount = oldGuest.messages.size();
        send(oldGuest, "LEAVE_ROOM", id, 2, "{}");
        handler.afterConnectionClosed(oldGuest.session, CloseStatus.NORMAL);
        send(guest, "READY", id, 1, "{\"ready\":true}");
        assertThat(oldGuest.messages).hasSize(oldCount);
        idle(host);
        assertThat(host.messages.getLast().path("payload").path("members").get(1).path("connected").asBoolean()).isTrue();
        int sent = guest.messages.size();
        when(guest.session.isOpen()).thenReturn(false);
        send(host, "READY", id, 2, "{\"ready\":true}");
        assertThat(guest.messages).hasSize(sent);
        handler.cleanExpiredRooms();
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(registry.find(guest.id)).isNull());
        idle(host);
    }

    @Test
    void repeatedHandshakeWithoutActivityCannotExtendFirstGrace() throws Exception {
        Client host = client(UUID.randomUUID());
        Client guest = client(UUID.randomUUID());
        String id = joined(host, guest);
        handler.afterConnectionClosed(guest.session, CloseStatus.NORMAL);
        clock.advance(Duration.ofSeconds(20));
        Client replacement = client(guest.id);
        handler.afterConnectionClosed(replacement.session, CloseStatus.NORMAL);
        clock.advance(Duration.ofSeconds(10));
        replacement = client(guest.id);
        idle(replacement); idle(host);
        assertThat(replacement.messages.getLast().path("type").asText()).isEqualTo("IDLE");
        assertThat(host.messages.getLast().path("payload").path("members")).hasSize(1);
        send(replacement, "JOIN_ROOM", id, 1, "{}");
        assertThat(replacement.messages.getLast().path("payload").path("members")).hasSize(2);
    }

    @Test
    void slowConnectionHasBoundedQueueAndClosesAfterBlockedSendReturns() throws Exception {
        Client host = client(UUID.randomUUID());
        Client guest = client(UUID.randomUUID());
        String id = joined(host, guest);
        CountDownLatch sending = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            assertNoBusinessLock();
            sending.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(host.session).sendMessage(any());
        try (var executor = Executors.newSingleThreadExecutor()) {
            var blocked = executor.submit(() -> send(host, "READY", id, 2, "{\"ready\":true}"));
            try {
                assertThat(sending.await(5, TimeUnit.SECONDS)).isTrue();
                for (int seq = 2; seq < BattleWebSocketHandler.MAX_PENDING_MESSAGES + 5; seq++) {
                    send(guest, "READY", id, seq, "{\"ready\":true}");
                }
            } finally {
                release.countDown();
            }
            blocked.get(5, TimeUnit.SECONDS);
        }
        verify(host.session).close(new CloseStatus(1013, "Send queue full"));
        assertThat(registry.find(host.id)).isNull();
        assertThat(registry.find(guest.id)).isSameAs(guest.session);
        assertThat(guest.messages.getLast().path("payload").path("members").get(0).path("connected").asBoolean()).isFalse();
    }

    private Void sendBatch(Client client, String roomId, CountDownLatch start) throws Exception {
        assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
        for (int seq = 2; seq <= 101; seq++) {
            if (seq % 2 == 0) {
                send(client, "READY", roomId, seq, "{\"ready\":true}");
            } else {
                send(client, "PING", null, seq, "{}");
            }
        }
        return null;
    }

    private void assertSequence(Client client, int count) {
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(client.messages).hasSize(count));
        for (int index = 0; index < count; index++) {
            assertThat(client.messages.get(index).path("seq").asLong()).isEqualTo(index + 1);
        }
    }

    private String joined(Client host, Client guest) {
        send(host, "CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}");
        String id = host.messages.getLast().path("roomId").asText();
        send(guest, "JOIN_ROOM", id, 1, "{}");
        return id;
    }

    private void send(Client client, String type, String roomId, long seq, String payload) {
        handle(client, type, roomId, seq, payload);
        idle(client);
    }

    private void handle(Client client, String type, String roomId, long seq, String payload) {
        String request = "{\"version\":1,\"type\":\"" + type + "\",\"roomId\":"
                + (roomId == null ? "null" : "\"" + roomId + "\"")
                + ",\"playerId\":null,\"seq\":" + seq + ",\"tick\":null,\"payload\":" + payload + "}";
        handler.handleTextMessage(client.session, new TextMessage(request));
    }

    private final java.util.Map<UUID, AuthenticatedPlayer> players = new HashMap<>();

    private Client client(UUID id) throws Exception {
        return client(id, clock.instant().plusSeconds(900));
    }

    private Client client(UUID id, Instant expiry) throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        when(session.getAttributes()).thenReturn(new HashMap<>());
        var player = players.computeIfAbsent(id, key -> new AuthenticatedPlayer(key, "pilot", "玩家", UUID.randomUUID(),
                expiry, clock.instant()));
        when(session.getPrincipal()).thenReturn(UsernamePasswordAuthenticationToken.authenticated(player, null, List.of()));
        Client client = new Client(id, session, new CopyOnWriteArrayList<>());
        AtomicBoolean sending = new AtomicBoolean();
        doAnswer(invocation -> {
            assertNoBusinessLock();
            assertThat(sending.compareAndSet(false, true)).as("single sender per connection").isTrue();
            try {
                client.messages.add(json.readTree(((TextMessage) invocation.getArgument(0)).getPayload()));
            } finally {
                sending.set(false);
            }
            return null;
        }).when(session).sendMessage(any());
        doAnswer(invocation -> {
            assertNoBusinessLock();
            return null;
        }).when(session).close(any());
        handler.afterConnectionEstablished(session);
        return client;
    }

    private void assertNoBusinessLock() {
        assertThat(Thread.holdsLock(registry)).isFalse();
        assertThat(Thread.holdsLock(rooms)).isFalse();
    }

    private record Client(UUID id, WebSocketSession session, List<JsonNode> messages) { }
}
