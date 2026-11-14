package edu.hitsz.aircraftwar.server.auth;

import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"spring.datasource.hikari.connection-timeout=1000", "spring.datasource.hikari.validation-timeout=500"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OnlineAuthorizationDatabaseFailureTest extends OnlineAuthorizationSupport {
    @Test
    void stoppedOwnedMySqlRejectsExistingConnectionRoomCommand() throws Exception {
        Client client = connect(account("s1_database"), "");
        database.stop();
        denied(client, command("CREATE_ROOM", null, 1, "{\"difficulty\":\"EASY\"}"), "AUTH_SERVICE_UNAVAILABLE", 1011);
    }
}
