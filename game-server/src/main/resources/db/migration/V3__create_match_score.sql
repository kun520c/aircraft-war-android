CREATE TABLE match_score (
    id BIGINT NOT NULL AUTO_INCREMENT,
    player_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    mode VARCHAR(4) NOT NULL,
    match_id VARCHAR(64) NOT NULL,
    difficulty VARCHAR(6) NOT NULL,
    score INT NOT NULL,
    -- UTC Unix 毫秒，与 Android finishedAtMs 和 v2 endedAtMs 逐值对应。
    finished_at BIGINT NOT NULL,
    leaderboard_eligible BOOLEAN NOT NULL,
    coop_slot TINYINT NULL,
    outcome VARCHAR(12) NULL,
    reason VARCHAR(20) NULL,
    final_tick BIGINT NULL,
    boss_damage INT NULL,
    boss_killer BOOLEAN NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_score_player_match (mode, match_id, player_id),
    -- SOLO 的 NULL 不占席。两把固定席位也防止换一组玩家重放同一服务端对局。
    UNIQUE KEY uk_score_coop_slot (mode, match_id, coop_slot),
    KEY ix_score_board (mode, difficulty, leaderboard_eligible, score DESC, finished_at, id),
    KEY ix_score_history (player_id, finished_at DESC, id DESC),
    CONSTRAINT fk_score_player FOREIGN KEY (player_id) REFERENCES player_account (player_id),
    CONSTRAINT ck_score_values CHECK (
        difficulty IN ('EASY','MEDIUM','HARD') AND score >= 0 AND finished_at > 0
        AND leaderboard_eligible IN (0,1)
    ),
    CONSTRAINT ck_score_payload CHECK (
        (mode = 'SOLO' AND coop_slot IS NULL AND outcome IS NULL AND reason IS NULL
            AND final_tick IS NULL AND boss_damage IS NULL AND boss_killer IS NULL)
        OR (mode = 'COOP' AND coop_slot IS NOT NULL AND coop_slot IN (1,2)
            AND final_tick IS NOT NULL AND final_tick >= 0 AND boss_damage IS NOT NULL AND boss_damage >= 0
            AND boss_killer IS NOT NULL AND boss_killer IN (0,1) AND outcome IS NOT NULL AND reason IS NOT NULL
            AND ((outcome = 'VICTORY' AND reason = 'BOSS_DEFEATED')
              OR (outcome = 'DEFEAT' AND reason = 'ALL_PLAYERS_DOWN')
              OR (outcome = 'COMPLETED' AND reason = 'TIME_LIMIT')))
    )
) ENGINE=InnoDB DEFAULT CHARACTER SET ascii COLLATE ascii_bin;
