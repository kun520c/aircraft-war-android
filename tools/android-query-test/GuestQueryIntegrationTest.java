package edu.hitsz.aircraftwar.server;

import edu.hitsz.aircraftwar.android.network.GuestAccess;
import edu.hitsz.aircraftwar.android.network.PendingSolo;

import android.content.Context;
import edu.hitsz.aircraftwar.server.score.ScoreController;
import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GuestQueryIntegrationTest extends MySqlIntegrationTest {
    @TempDir Path privateFiles;
    @MockitoSpyBean ScoreController controller;

    @Test void invalidStoredCredentialsAndNonRootAddressesAreReportedBeforeCreatingAGuest() throws Exception {
        var context = mock(Context.class);
        when(context.getNoBackupFilesDir()).thenReturn(privateFiles.toFile());
        String base = "http://127.0.0.1:" + port;
        assertThatIllegalArgumentException().isThrownBy(() -> GuestAccess.open(context, base + "/wrong", "飞行员"));
        var pilot = GuestAccess.open(context, base, "飞行员");
        assertThat(GuestAccess.open(context, base + "/", "其他").me().getString("playerId")).isEqualTo(pilot.playerId);
        Path saved = privateFiles.resolve("aircraft-guest");
        try (var out = new java.io.DataOutputStream(Files.newOutputStream(saved))) {
            out.writeUTF(base + "/");
            out.writeUTF(pilot.playerId);
            out.writeUTF("");
        }
        assertThatIOException().isThrownBy(() -> GuestAccess.open(context, base, "飞行员"));
        assertThat(count("guest_player")).isOne();
    }

    @Test void anonymousBoardAndStoredGuestHistoryUseActualHttpAndMysql() throws Exception {
        String base = "http://127.0.0.1:" + port;
        AtomicInteger anonymousRequests = new AtomicInteger();
        doAnswer(call -> {
            var attributes = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
            var request = attributes.getRequest();
            if (request.getHeader("Authorization") == null) anonymousRequests.incrementAndGet();
            return call.callRealMethod();
        }).when(controller).leaderboard(any(), any(), anyInt(), anyInt());
        assertThat(GuestAccess.leaderboard(base, "SOLO", "HARD", 0, 20).length()).isZero();
        assertThat(count("guest_player")).isZero();

        var context = mock(Context.class);
        when(context.getNoBackupFilesDir()).thenReturn(privateFiles.toFile());
        GuestAccess pilot = GuestAccess.open(context, base, "同名");
        var pending = new PendingSolo("round2-android", "HARD", 75, clock.millis(), null).bind(pilot.playerId);
        long record = pilot.upload(pending);
        GuestAccess resumed = GuestAccess.open(context, base, "同名");
        assertThat(resumed.upload(pending)).isEqualTo(record);
        var history = resumed.history(null, null, 0, 1);
        assertThat(history.length()).isOne();
        assertThat(history.getJSONObject(0).getLong("id")).isEqualTo(record);
        assertThat(history.getJSONObject(0).getString("playerId")).isEqualTo(pilot.playerId);
        assertThat(resumed.history("SOLO", "EASY", 0, 1).length()).isZero();
        assertThat(resumed.history("SOLO", "HARD", 1, 1).length()).isZero();
        assertThat(GuestAccess.leaderboard(base, "SOLO", "HARD", 0, 1)
                .getJSONObject(0).getLong("id")).isEqualTo(record);
        assertThat(anonymousRequests.get()).isEqualTo(2);
        assertThatThrownBy(() -> resumed.history(null, null, -1, 20))
                .isInstanceOfSatisfying(GuestAccess.HttpFailure.class, e -> assertThat(e.status).isEqualTo(400));

        when(context.getNoBackupFilesDir()).thenReturn(Files.createDirectory(privateFiles.resolve("second")).toFile());
        var second = GuestAccess.open(context, base, "同名");
        assertThat(second.history(null, null, 0, 20).length()).isZero();
        assertThat(jdbc.update("UPDATE guest_player SET credential_hash=NULL WHERE player_id=?", pilot.playerId)).isOne();
        assertThatThrownBy(() -> resumed.history(null, null, 0, 20))
                .isInstanceOfSatisfying(GuestAccess.HttpFailure.class, e -> assertThat(e.status).isEqualTo(401));
    }
}
