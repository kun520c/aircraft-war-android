package edu.hitsz.aircraftwar.android.network;

/** 对应一条本地待传记录。matchId 在完成单机时创建一次，重试沿用原值。 */
public final class PendingSolo {
    public final String matchId, difficulty, owner;
    public final int score;
    public final long finishedAtMs;

    public PendingSolo(String matchId, String difficulty, int score, long finishedAtMs, String owner) {
        this.matchId = matchId;
        this.difficulty = difficulty;
        this.score = score;
        this.finishedAtMs = finishedAtMs;
        this.owner = owner;
    }

    /** 调用方在本地事务中保存返回值，然后才能上传。 */
    public PendingSolo bind(String playerId) {
        if (playerId == null || playerId.isEmpty()) throw new IllegalArgumentException("需要已保存的游客 ID");
        if (owner == null) return new PendingSolo(matchId, difficulty, score, finishedAtMs, playerId);
        if (!owner.equals(playerId)) throw new IllegalStateException("成绩已绑定原游客");
        return this;
    }
}
