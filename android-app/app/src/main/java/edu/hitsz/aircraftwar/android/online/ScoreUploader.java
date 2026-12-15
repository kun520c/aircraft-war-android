package edu.hitsz.aircraftwar.android.online;

import java.util.List;

import edu.hitsz.aircraftwar.android.network.GuestAccess;
import edu.hitsz.aircraftwar.android.network.PendingSolo;
import edu.hitsz.aircraftwar.android.score.ScoreRecord;
import edu.hitsz.aircraftwar.android.score.SqliteScoreDao;

/**
 * 离线单机成绩补传（实验五要求）。
 *
 * <p>流程（依据 docs/Android开发与接入指南.md 第 5 条）：
 * <ol>
 *   <li>查本地 {@code server_record_id IS NULL} 的成绩；</li>
 *   <li>未绑定游客的，先 {@code PendingSolo.bind(guest.playerId)} 并把 owner 落库，
 *       再发起上传 —— 这样超时/失败重试时仍然复用同一个游客、同一个 clientMatchId；</li>
 *   <li>上传成功后回写 {@code server_record_id}，之后不再重复上传。</li>
 * </ol>
 *
 * <p>幂等由服务端保证：同游客同 clientMatchId 同内容重放返回 200 + 同一个 recordId；
 * 内容不同返回 409。这里遇到任何失败只计数，不删本地记录，下次进联机大厅会再试。
 */
public final class ScoreUploader {

    private ScoreUploader() {
    }

    public static final class Result {
        public final int uploaded;
        public final int failed;

        Result(int uploaded, int failed) {
            this.uploaded = uploaded;
            this.failed = failed;
        }
    }

    /** 在后台线程调用（内部是阻塞 HTTP）。 */
    public static Result uploadPending(SqliteScoreDao dao, GuestAccess guest) {
        int uploaded = 0;
        int failed = 0;
        List<ScoreRecord> rows = dao.queryUnsynced();
        for (ScoreRecord row : rows) {
            if (row.owner != null && !row.owner.equals(guest.playerId)) {
                // 这条成绩属于另一个游客（换过账号/清过数据），不能替别人上传
                continue;
            }
            PendingSolo pending = new PendingSolo(row.clientMatchId, row.difficulty, row.score,
                    row.finishedAtMs, row.owner);
            try {
                PendingSolo bound = row.owner == null ? pending.bind(guest.playerId) : pending;
                if (row.owner == null) {
                    dao.updateOwner(row.clientMatchId, guest.playerId);   // 先落库，再上传
                }
                long recordId = guest.upload(bound);
                dao.markUploaded(row.clientMatchId, recordId);
                uploaded++;
            } catch (Exception failure) {
                // 网络失败、503、409 冲突都保留本地记录，下次再试
                failed++;
            }
        }
        return new Result(uploaded, failed);
    }
}
