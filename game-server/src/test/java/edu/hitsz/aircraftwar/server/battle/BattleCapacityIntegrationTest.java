package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.auth.OnlineAuthorizationSupport;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.annotation.DirtiesContext;

import static edu.hitsz.aircraftwar.server.battle.BattleWire.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@DirtiesContext
class BattleCapacityIntegrationTest extends OnlineAuthorizationSupport {
    private record Game(Client host, Client guest, JsonNode login, String room) { }

    @Test @Timeout(180)
    void sixtyFourLiveRoomsAdvanceOnRealSocketsAndShutdownWithinOneSharedBudget() throws Exception {
        List<Game> games = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            var login = account("cap_host_" + i);
            Client host = connect(login, ""), guest = connect(account("cap_guest_" + i), "");
            String room = exchange(host, command("CREATE", null, 1, "{\"difficulty\":\"EASY\"}")).required("roomId").asText();
            assertRoom(exchange(guest, command("JOIN", room, 1, "{}")), "WAITING", 2);
            receive(host);
            assertRoom(exchange(host, command("READY", room, 2, "{\"ready\":true}")), "WAITING", 2);
            receive(guest);
            assertRoom(exchange(guest, command("READY", room, 2, "{\"ready\":true}")), "WAITING", 2);
            receive(host);
            games.add(new Game(host, guest, login, room));
        }
        for (Game game : games) game.host.socket().sendText(command("START", game.room, 3, "{}"), true).join();
        for (Game game : games) {
            JsonNode a = receive(game.host), b = receive(game.guest);
            assertThat(kind(a)).isEqualTo("RUNNING");
            assertThat(a.required("tick").asLong()).isZero();
            assertThat(a).isEqualTo(b);
        }
        assertThat(handler.writerCount()).isEqualTo(128);
        var first = games.getFirst();
        Client current = first.host;
        for (int i = 0; i < 4; i++) {
            current.socket().sendClose(1000, "reconnect").join();
            await().atMost(Duration.ofSeconds(5)).until(() -> handler.writerCount() == 127);
            current = openSocket(first.login, "");
            var recovery = receive(current);
            assertThat(kind(recovery)).isEqualTo("RUNNING");
            assertThat(recovery.required("roomId").asText()).isEqualTo(first.room);
        }
        List<Long> latencies = new ArrayList<>();
        for (Game game : games) {
            long begin = System.nanoTime();
            game.guest.socket().sendText(ping(3), true).join();
            JsonNode pong = throughRunning(game.guest, "PONG");
            latencies.add(TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - begin));
            assertPong(pong, 3);
        }
        latencies.sort(Long::compareTo);
        long heap = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        long begin = System.nanoTime();
        handler.close();
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin);
        for (Game game : games) {
            var a = throughRunning(game == first ? current : game.host, "ENDED");
            var b = throughRunning(game.guest, "ENDED");
            assertThat(a).isEqualTo(b);
            assertThat(a.required("finalTick").longValue()).isPositive();
            assertThat(a.required("reason").asText()).isEqualTo("SHUTDOWN");
        }
        assertThat(handler.writerCount()).isZero();
        assertThat(handler.peakWriters()).isEqualTo(128);
        assertThat(elapsed).isLessThan(6000);
        System.out.printf("R4 realCapacity rooms=64 sockets=128 reconnects=4 pingN=64 medianUs=%d p95Us=%d heapUsed=%d shutdownMs=%d writersAfter=%d%n",
                latencies.get(31), latencies.get(60), heap, elapsed, handler.writerCount());
    }

    private JsonNode throughRunning(Client client, String expected) throws Exception {
        for (int i = 0; i < 1000; i++) {
            JsonNode frame = receive(client);
            if (kind(frame).equals(expected)) return frame;
            assertThat(kind(frame)).isEqualTo("RUNNING");
        }
        throw new AssertionError("Missing " + expected);
    }
}
