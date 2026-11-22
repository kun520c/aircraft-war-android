package edu.hitsz.aircraftwar.server.score;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 榜单和个人历史共用的公开投影，只选取展示成绩所需的字段。 */
public record ScoreView(long id, String playerId, String nickname, String matchId, String mode,
        String difficulty, int score, long finishedAtMs, boolean leaderboardEligible,
        String outcome, String reason, Long finalTick, Integer bossDamage, Boolean bossKiller) {

    @JsonProperty("source")
    public String source() {
        return mode.equals("SOLO") ? "CLIENT_SOLO" : "SERVER_COOP";
    }
}
