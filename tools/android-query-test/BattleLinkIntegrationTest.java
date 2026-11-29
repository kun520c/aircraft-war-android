package edu.hitsz.aircraftwar.server;

import android.content.Context;
import edu.hitsz.aircraftwar.android.network.BattleLink;
import edu.hitsz.aircraftwar.android.network.GuestAccess;
import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(30)
class BattleLinkIntegrationTest extends MySqlIntegrationTest {
    @TempDir Path files;

    private GuestAccess pilot(String name) throws Exception {
        var context = mock(Context.class);
        when(context.getNoBackupFilesDir()).thenReturn(Files.createDirectory(files.resolve(name)).toFile());
        return GuestAccess.open(context, "http://127.0.0.1:" + port, name);
    }

    private record Frame(JSONObject message, boolean first) { }

    private static class Screen implements BattleLink.Listener {
        final BlockingQueue<Frame> frames = new LinkedBlockingQueue<>();
        final CompletableFuture<Integer> failedStatus = new CompletableFuture<>();

        @Override public void state(JSONObject message, boolean first) { frames.add(new Frame(message, first)); }
        @Override public void error(JSONObject message) { frames.add(new Frame(message, false)); }
        @Override public void disconnected() { failedStatus.complete(0); }
        @Override public void disconnected(int status, int code) { failedStatus.complete(status); }

        Frame await(String phase) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            Frame frame;
            do {
                frame = frames.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                assertThat(frame).as("waiting for %s", phase).isNotNull();
                assertThat(frame.message().getString("type")).isEqualTo("STATE");
            } while (!phase.equals(frame.message().getString("phase")));
            return frame;
        }
    }

    @Test void twoAndroidLinksPlayResumeAndReceiveTheSameEnd() throws Exception {
        var a = new Screen();
        var b = new Screen();
        var firstGuest = pilot("房主");
        var host = new BattleLink(firstGuest, a);
        var peer = new BattleLink(pilot("队友"), b);
        try {
            host.reconnect();
            peer.reconnect();
            assertThat(a.await("IDLE").first()).isTrue();
            assertThat(b.await("IDLE").first()).isTrue();
            assertThat(host.send("CREATE", new JSONObject().put("difficulty", "MEDIUM"))).isTrue();
            String room = a.await("WAITING").message().getString("roomId");
            peer.send("JOIN", new JSONObject().put("roomId", room));
            b.await("WAITING");
            host.send("READY", new JSONObject().put("roomId", room).put("ready", true));
            peer.send("READY", new JSONObject().put("roomId", room).put("ready", true));
            for (;;) {
                var members = a.await("WAITING").message().getJSONArray("members");
                if (members.length() == 2 && members.getJSONObject(0).getBoolean("ready")
                        && members.getJSONObject(1).getBoolean("ready")) break;
            }
            host.send("START", new JSONObject().put("roomId", room));
            String match = a.await("RUNNING").message().getString("matchId");
            assertThat(b.await("RUNNING").message().getString("matchId")).isEqualTo(match);
            peer.reconnect();
            Frame resumed;
            do { resumed = b.await("RUNNING"); } while (!resumed.first());
            assertThat(resumed.message().getString("matchId")).isEqualTo(match);
            assertThat(peer.move(0.6, -0.2)).isTrue();
            assertThat(peer.dash()).isTrue();
            assertThat(peer.move(0, 0)).isTrue();
            peer.send("LEAVE", new JSONObject().put("matchId", match));
            JSONObject end = b.await("ENDED").message();
            assertThat(end.getString("reason")).isEqualTo("LEFT");
            assertThat(end.getBoolean("leaderboardEligible")).isFalse();
            assertThat(a.await("ENDED").message().getString("matchId")).isEqualTo(match);
            assertThat(peer.dash()).isFalse();
            assertThat(firstGuest.history("COOP", null, 0, 20).length()).isZero();
            peer.reconnect();
            Frame retained = b.await("ENDED");
            assertThat(retained.first()).isTrue();
            assertThat(retained.message().getString("matchId")).isEqualTo(match);
        } finally {
            host.close();
            peer.close();
        }
    }

    @Test void queuedOldFrameIsIgnoredAndHandshakeFailureReportsStatus() throws Exception {
        GuestAccess guest = pilot("重连");
        var screen = new Screen();
        var deliveries = new LinkedBlockingQueue<Runnable>();
        var link = new BattleLink(guest, screen, deliveries::add);
        try {
            link.reconnect();
            Runnable oldBaseline = deliveries.poll(5, TimeUnit.SECONDS);
            assertThat(oldBaseline).isNotNull();
            link.reconnect();
            oldBaseline.run();
            assertThat(screen.frames).isEmpty();
            while (screen.frames.isEmpty()) {
                Runnable next = deliveries.poll(5, TimeUnit.SECONDS);
                assertThat(next).isNotNull();
                next.run();
            }
            assertThat(screen.await("IDLE").first()).isTrue();
            assertThat(jdbc.update("UPDATE guest_player SET credential_hash=NULL WHERE player_id=?", guest.playerId)).isOne();
            link.reconnect();
            while (!screen.failedStatus.isDone()) {
                Runnable next = deliveries.poll(5, TimeUnit.SECONDS);
                assertThat(next).isNotNull();
                next.run();
            }
            assertThat(screen.failedStatus.get()).isEqualTo(401);
        } finally {
            link.close();
        }
    }
}
