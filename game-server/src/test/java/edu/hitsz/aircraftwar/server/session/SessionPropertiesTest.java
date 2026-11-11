package edu.hitsz.aircraftwar.server.session;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class SessionPropertiesTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(SessionConfiguration.class);

    @Test
    void bindsInitialDefaults() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(SessionProperties.class))
                    .isEqualTo(new SessionProperties(Duration.ofHours(2), 10000));
        });
    }

    @Test
    void acceptsExplicitPositiveOverrides() {
        runner.withPropertyValues("aircraft.sessions.ttl=30s", "aircraft.sessions.max-sessions=2")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(SessionProperties.class))
                            .isEqualTo(new SessionProperties(Duration.ofSeconds(30), 2));
                });
    }

    @Test
    void bindsDocumentedEnvironmentVariables() {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("session-systemEnvironment", Map.of(
                                "AIRCRAFT_SESSIONS_TTL", "PT30S", "AIRCRAFT_SESSIONS_MAXSESSIONS", "2"))))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(SessionProperties.class))
                            .isEqualTo(new SessionProperties(Duration.ofSeconds(30), 2));
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"aircraft.sessions.ttl=0s", "aircraft.sessions.ttl=-1s",
            "aircraft.sessions.max-sessions=0", "aircraft.sessions.max-sessions=-1",
            "aircraft.sessions.ttl=not-a-duration", "aircraft.sessions.max-sessions=not-a-number"})
    void rejectsInvalidConfigurationAtStartup(String property) {
        runner.withPropertyValues(property).run(context -> assertThat(context).hasFailed());
    }
}
