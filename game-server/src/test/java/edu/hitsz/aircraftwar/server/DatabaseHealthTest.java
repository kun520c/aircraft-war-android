package edu.hitsz.aircraftwar.server;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.support.*;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import static org.assertj.core.api.Assertions.*;

@TestPropertySource(properties = {"spring.datasource.hikari.connection-timeout=1200", "spring.datasource.hikari.validation-timeout=500"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DatabaseHealthTest extends MySqlIntegrationTest {
    @Test void databaseOutageRejectsNewIdentityWhileAConnectedBattleAdvances() throws Exception {
        String a = value(createGuest("甲"), "guestToken"), b = value(createGuest("乙"), "guestToken");
        try (var host = new BattlePeer(http,json,port,a); var peer = new BattlePeer(http,json,port,b)) {
            host.phase("IDLE"); peer.phase("IDLE");
            host.startWith(peer, "EASY");
            host.phase("RUNNING"); peer.phase("RUNNING");
            database.stop(); // 此类的专用 Testcontainer。
            host.send("PING");
            JsonNode barrier;
            do { barrier = host.next(); } while ("RUNNING".equals(barrier.path("phase").asText()));
            assertThat(barrier.required("type").asText()).isEqualTo("PONG");
            long before = host.phase("RUNNING").required("tick").asLong();
            var unavailable = CompletableFuture.supplyAsync(() -> {
                try { return me(a); } catch (Exception e) { throw new RuntimeException(e); }
            });
            for (int i = 0; i < 8; i++) host.phase("RUNNING");
            assertThat(host.phase("RUNNING").required("tick").asLong()).isGreaterThan(before + 7);
            error(unavailable.get(), 503, "SERVICE_UNAVAILABLE");
            assertThatThrownBy(() -> new BattlePeer(http,json,port,a)).cause()
                    .isInstanceOfSatisfying(java.net.http.WebSocketHandshakeException.class,
                            failure -> assertThat(failure.getResponse().statusCode()).isEqualTo(503));
            assertThat(send("/actuator/health","GET",BodyPublishers.noBody()).statusCode()).isEqualTo(503);
        }
    }
}
