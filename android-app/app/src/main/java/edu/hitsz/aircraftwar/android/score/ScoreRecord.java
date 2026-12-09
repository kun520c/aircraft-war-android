package edu.hitsz.aircraftwar.android.score;

/**
 * 一条本地成绩记录。
 *
 * <p>字段对照桌面版的 {@code edu.hitsz.dao.ScoreRecord}（昵称、难度、分数、时间），
 * 并为实验五、六的「离线成绩补传」预留了三个字段：
 * <ul>
 *   <li>{@code clientMatchId}：本局的唯一键，由客户端生成；补传时复用它做幂等；</li>
 *   <li>{@code owner}：这条成绩归属的游客 playerId，离线时为空，联网后 bind 绑定；</li>
 *   <li>{@code serverRecordId}：服务端回执的记录 id，非空表示已经同步成功。</li>
 * </ul>
 *
 * <p>用不可变对象（final 字段）而不是可变实体，避免 Adapter 与数据库线程互相看到半成品状态。
 */
public final class ScoreRecord {

    /** 数据库自增主键；尚未入库时为 0。 */
    public final long id;
    public final String clientMatchId;
    public final String displayName;
    /** 难度枚举名：EASY / MEDIUM / HARD。存字符串而不是序号，避免枚举顺序变化后数据错位。 */
    public final String difficulty;
    public final int score;
    /** 完成时间，UTC 毫秒。 */
    public final long finishedAtMs;
    /** 服务端游客 id，未绑定时为 null。 */
    public final String owner;
    /** 服务端记录 id，未同步时为 null。 */
    public final Long serverRecordId;

    public ScoreRecord(long id, String clientMatchId, String displayName, String difficulty,
                       int score, long finishedAtMs, String owner, Long serverRecordId) {
        this.id = id;
        this.clientMatchId = clientMatchId;
        this.displayName = displayName;
        this.difficulty = difficulty;
        this.score = score;
        this.finishedAtMs = finishedAtMs;
        this.owner = owner;
        this.serverRecordId = serverRecordId;
    }

    /** 新成绩：还没有数据库主键，也还没同步。 */
    public static ScoreRecord create(String clientMatchId, String displayName, String difficulty,
                                     int score, long finishedAtMs, String owner) {
        return new ScoreRecord(0L, clientMatchId, displayName, difficulty, score, finishedAtMs, owner, null);
    }
}
