package edu.hitsz.aircraftwar.server;

import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import java.net.http.HttpRequest.BodyPublishers;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class GameServerApplicationTest extends MySqlIntegrationTest {
    @Test void freshDatabaseMigratedAndHealthy() throws Exception {
        var health = send("/actuator/health", "GET", BodyPublishers.noBody());
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(json.readTree(health.body()).required("status").asText()).isEqualTo("UP");
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank",
                String.class)).containsExactly("1","2","3","4","5");
    }
}
