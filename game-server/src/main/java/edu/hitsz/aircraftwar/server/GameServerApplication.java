package edu.hitsz.aircraftwar.server;

import java.time.Clock;
import java.util.Random;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class GameServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(GameServerApplication.class, args);
    }

    /** 房号和战场种子使用普通随机数，测试可以固定种子复现一局。 */
    @Bean
    Random gameRandom() {
        return new Random();
    }

    @Bean
    Clock gameClock() {
        return Clock.systemUTC();
    }
}
