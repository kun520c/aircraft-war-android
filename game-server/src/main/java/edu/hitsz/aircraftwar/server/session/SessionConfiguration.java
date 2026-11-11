package edu.hitsz.aircraftwar.server.session;

import java.security.SecureRandom;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SessionProperties.class)
class SessionConfiguration {
    @Bean
    Clock sessionClock() {
        return Clock.systemUTC();
    }

    @Bean
    SecureRandom sessionRandom() {
        return new SecureRandom();
    }
}
