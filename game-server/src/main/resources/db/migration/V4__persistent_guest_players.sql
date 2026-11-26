-- 仅在停写后的新版副本升级；旧库与旧客户端配套保留。
CREATE TABLE guest_player (
    player_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    nickname VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    credential_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_guest_credential (credential_hash),
    CONSTRAINT ck_guest_nickname CHECK (CHAR_LENGTH(nickname) BETWEEN 1 AND 20)
) ENGINE=InnoDB;

INSERT INTO guest_player (player_id, nickname, created_at)
SELECT player_id, nickname, created_at FROM player_account;

ALTER TABLE match_score
    DROP FOREIGN KEY fk_score_player,
    ADD CONSTRAINT fk_score_guest FOREIGN KEY (player_id) REFERENCES guest_player(player_id);

ALTER TABLE match_score
    DROP CHECK ck_score_payload,
    ADD CONSTRAINT ck_guest_score_payload CHECK (
        (mode = 'SOLO' AND coop_slot IS NULL AND outcome IS NULL AND reason IS NULL
            AND final_tick IS NULL AND boss_damage IS NULL AND boss_killer IS NULL)
        OR (mode = 'COOP' AND coop_slot IS NOT NULL AND coop_slot IN (1,2)
            AND final_tick IS NOT NULL AND final_tick >= 0
            AND (boss_damage IS NULL OR boss_damage >= 0)
            AND (boss_killer IS NULL OR boss_killer IN (0,1))
            AND outcome IS NOT NULL AND reason IS NOT NULL
            AND ((outcome = 'VICTORY' AND reason = 'BOSS_DEFEATED')
              OR (outcome = 'DEFEAT' AND reason = 'ALL_PLAYERS_DOWN')
              OR (outcome = 'COMPLETED' AND reason = 'TIME_LIMIT')))
    );

DROP TABLE auth_refresh_token;
DROP TABLE auth_session;
DROP TABLE player_account;
