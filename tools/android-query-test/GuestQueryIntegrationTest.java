package edu.hitsz.aircraftwar.server;

import edu.hitsz.aircraftwar.android.network.GuestAccess;
import edu.hitsz.aircraftwar.android.network.PendingSolo;
import edu.hitsz.aircraftwar.android.network.PendingSoloStore;

import android.content.Context;
import edu.hitsz.aircraftwar.server.score.ScoreController;
import edu.hitsz.aircraftwar.server.support.MySqlIntegrationTest;
import jakarta.servlet.http.HttpServletRequest;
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
            HttpServletRequest request = call.getArgument(0);
            if (request.getHeader("Authorization") == null) anonymousRequests.incrementAndGet();
            return call.callRealMethod();
        }).when(controller).leaderboard(any());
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

    @Test void pendingFileSurvivesReopenAndAndroidDeleteRefreshesWithoutResurrection() throws Exception {
        var context = mock(Context.class);
        when(context.getNoBackupFilesDir()).thenReturn(privateFiles.toFile());
        String base = "http://127.0.0.1:" + port;
        var store = new PendingSoloStore(context);
        var offline = new PendingSolo("offline-android", "MEDIUM", 95, clock.millis(), null);
        store.save(offline);
        assertThatIllegalArgumentException().isThrownBy(() -> store.remove("../aircraft-guest"));
        assertThat(count("guest_player")).isZero();

        var reopened = new PendingSoloStore(context);
        var pilot = GuestAccess.open(context, base, "飞行员");
        var bound = reopened.list().getFirst().bind(pilot.playerId);
        reopened.save(bound);
        var persisted = new PendingSoloStore(context).list().getFirst();
        assertThat(persisted.owner).isEqualTo(pilot.playerId);
        assertThat(persisted.matchId).isEqualTo(offline.matchId);
        assertThat(persisted.score).isEqualTo(offline.score);
        assertThat(persisted.finishedAtMs).isEqualTo(offline.finishedAtMs);
        assertThat(persisted.difficulty).isEqualTo(offline.difficulty);

        long recordId = pilot.upload(persisted);
        assertThat(GuestAccess.leaderboard(base, "SOLO", "MEDIUM", 0, 20)
                .getJSONObject(0).getLong("id")).isEqualTo(recordId);
        var secondContext = mock(Context.class);
        when(secondContext.getNoBackupFilesDir()).thenReturn(Files.createDirectory(privateFiles.resolve("other")).toFile());
        var other = GuestAccess.open(secondContext, base, "飞行员");
        assertThatThrownBy(() -> other.deleteSolo(recordId))
                .isInstanceOfSatisfying(GuestAccess.HttpFailure.class, e -> assertThat(e.status).isEqualTo(404));

        pilot.deleteSolo(recordId);
        assertThat(GuestAccess.leaderboard(base, "SOLO", "MEDIUM", 0, 20).length()).isZero();
        assertThat(pilot.history("SOLO", "MEDIUM", 0, 20).length()).isZero();
        // 模拟第一次上传的回执未被消费，文件随后补传并取得原记录 ID。
        assertThat(pilot.upload(new PendingSoloStore(context).list().getFirst())).isEqualTo(recordId);
        reopened.remove(bound.matchId);
        assertThat(new PendingSoloStore(context).list()).isEmpty();
        assertThat(GuestAccess.leaderboard(base, "SOLO", "MEDIUM", 0, 20).length()).isZero();
        assertThat(count("match_score")).isOne();
    }
}
