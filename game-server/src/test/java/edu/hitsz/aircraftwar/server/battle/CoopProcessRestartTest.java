package edu.hitsz.aircraftwar.server.battle;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.GameServerApplication;
import java.io.File;
import java.net.URLClassLoader;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** 容器归测试所有。两个独立服务 JVM 先后连接同一 MySQL，进程间没有共享堆。 */
@TestPropertySource(properties = "test.owned-database=coop-process-restart")
class CoopProcessRestartTest extends RecoveryNetworkTestSupport {
    @TempDir Path temp;

    @Test @Timeout(120)
    void realOutageLeavesOtherRoomRunningAndKillBeforeCommitLosesOnlyPendingMatch() throws Exception {
        int parentPort = port;
        String boss, second, pending, oldToken;
        JsonNode beforeA, beforeB, board;
        Process first = startServer("first");
        try {
            JsonNode a = account("process_pilot_a"), b = account("process_pilot_b");
            oldToken = value(a, "accessToken");
            var solo = send("/api/v1/scores/solo", "POST", BodyPublishers.ofString("""
                    {"clientMatchId":"process-solo","difficulty":"MEDIUM","score":240,"finishedAtMs":1794224000123}
                    """), "Authorization", "Bearer " + oldToken, "Content-Type", "application/json");
            assertThat(solo.statusCode()).isEqualTo(201);
            Client host = openTransport(a, ""), guest = openTransport(b, "");
            assertRoom(receive(host), "IDLE", 0);
            assertRoom(receive(guest), "IDLE", 0);
            boss = startNetworkMatch(host, guest, "MEDIUM");
            JsonNode damaged = reachDamagedBoss(host, guest);
            var docker = database.getDockerClient();
            docker.pauseContainerCmd(database.getContainerId()).exec();
            long healthyTick;
            try {
                win(host, guest, damaged.required("tick").longValue());
                second = startNetworkMatch(host, guest, "EASY");
                await().atMost(Duration.ofSeconds(10)).until(() -> Files.readString(temp.resolve("first.log"))
                        .contains("COOP retry match=" + boss));
                do {
                    healthyTick = next(host, "RUNNING").required("tick").longValue();
                } while (healthyTick < 8);
            } finally {
                docker.unpauseContainerCmd(database.getContainerId()).exec();
            }
            assertThat(next(host, "ENDED")).isEqualTo(next(guest, "ENDED"));
            await().atMost(Duration.ofSeconds(12)).untilAsserted(() -> {
                assertThat(rowCount(boss)).isEqualTo(2);
                assertThat(rowCount(second)).isEqualTo(2);
            });
            beforeA = get(a, "/api/v1/me/matches");
            beforeB = get(b, "/api/v1/me/matches");
            board = get(a, "/api/v1/leaderboards?mode=COOP&difficulty=MEDIUM");
            assertThat(beforeA.findValuesAsText("matchId")).containsExactlyInAnyOrder("process-solo", boss, second);
            assertThat(beforeB.findValuesAsText("matchId")).containsExactlyInAnyOrder(boss, second);
            assertThat(board).hasSize(2);
            // 先锁测试库的成绩表，看到真实 INSERT 在等待后强杀本测试启动的第一个 JVM。
            try (var lock = jdbc.getDataSource().getConnection(); var statement = lock.createStatement()) {
                statement.execute("LOCK TABLES match_score WRITE");
                pending = startNetworkMatch(host, guest, "EASY");
                var end = next(host, "ENDED");
                assertThat(end).isEqualTo(next(guest, "ENDED"));
                assertThat(end.required("leaderboardEligible").booleanValue()).isTrue();
                await().atMost(Duration.ofSeconds(4)).until(() -> jdbc.queryForObject("""
                        SELECT COUNT(*) FROM information_schema.PROCESSLIST
                        WHERE INFO LIKE 'INSERT INTO match_score%' AND STATE LIKE 'Waiting%'
                        """, Integer.class) > 0);
                first.destroyForcibly();
                assertThat(first.waitFor(6, TimeUnit.SECONDS)).isTrue();
                statement.execute("UNLOCK TABLES");
            }
            System.out.printf("B10 outage match=%s retry committed=2 otherRoom=%s healthyTick=%d; killed JVM pid=%d pending=%s%n",
                    boss, second, healthyTick, first.pid(), pending);
        } finally {
            stop(first);
            port = parentPort;
        }

        Process restarted = startServer("restarted");
        try {
            error(me(oldToken), 401, "UNAUTHENTICATED");
            var a = login("process_pilot_a");
            var b = login("process_pilot_b");
            assertThat(get(a, "/api/v1/me/matches")).isEqualTo(beforeA);
            assertThat(get(b, "/api/v1/me/matches")).isEqualTo(beforeB);
            assertThat(get(b, "/api/v1/leaderboards?mode=COOP&difficulty=MEDIUM")).isEqualTo(board);
            assertThat(rowCount(pending)).isZero();
            System.out.printf("B10 restarted JVM pid=%d board and histories identical; SOLO=1 COOP=4 pendingRows=0%n",
                    restarted.pid());
        } finally {
            stop(restarted);
            port = parentPort;
        }
    }

    private int rowCount(String id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM match_score WHERE match_id=?", Integer.class, id);
    }

    private JsonNode get(JsonNode player, String path) throws Exception {
        var response = send(path, "GET", BodyPublishers.noBody(), "Authorization", "Bearer " + value(player, "accessToken"));
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private Process startServer(String label) throws Exception {
        var portFile = temp.resolve(label + ".port");
        var logFile = temp.resolve(label + ".log");
        var classpath = new LinkedHashSet<String>();
        for (ClassLoader loader = getClass().getClassLoader(); loader != null; loader = loader.getParent()) {
            if (loader instanceof URLClassLoader urls) {
                for (var url : urls.getURLs()) if ("file".equals(url.getProtocol())) classpath.add(Path.of(url.toURI()).toString());
            }
        }
        classpath.add(System.getProperty("java.class.path"));
        var command = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", String.join(File.pathSeparator, classpath), CoopProcessRestartTest.class.getName(), portFile.toString());
        var env = command.environment();
        env.put("ACCOUNT_DB_URL", database.getJdbcUrl());
        env.put("ACCOUNT_DB_USERNAME", database.getUsername());
        env.put("ACCOUNT_DB_PASSWORD", database.getPassword());
        env.put("ACCOUNT_DB_MIGRATION_USERNAME", database.getUsername());
        env.put("ACCOUNT_DB_MIGRATION_PASSWORD", database.getPassword());
        Process child = command.redirectErrorStream(true).redirectOutput(logFile.toFile()).start();
        try {
            await().atMost(Duration.ofSeconds(25)).until(() -> {
                if (!child.isAlive()) throw new AssertionError("Child JVM stopped: " + Files.readString(logFile));
                return Files.exists(portFile) && !Files.readString(portFile).isBlank();
            });
            port = Integer.parseInt(Files.readString(portFile));
            return child;
        } catch (Exception | AssertionError failure) {
            stop(child);
            throw failure;
        }
    }

    private static void stop(Process child) throws InterruptedException {
        if (!child.isAlive()) return;
        child.destroy();
        if (!child.waitFor(8, TimeUnit.SECONDS)) child.destroyForcibly().waitFor();
    }

    public static void main(String[] args) throws Exception {
        var app = (ServletWebServerApplicationContext) new SpringApplicationBuilder(GameServerApplication.class,
                CoopBattleNetworkIntegrationTest.BattleConfiguration.class)
                .run("--server.address=127.0.0.1", "--server.port=0", "--spring.main.banner-mode=off",
                        "--spring.datasource.hikari.data-source-properties.socketTimeout=900",
                        "--spring.datasource.hikari.connection-timeout=1200",
                        "--spring.datasource.hikari.validation-timeout=500");
        Files.writeString(Path.of(args[0]), Integer.toString(app.getWebServer().getPort()));
    }
}
