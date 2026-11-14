CREATE TABLE auth_session (
    session_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    player_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    auth_version BIGINT UNSIGNED NOT NULL,
    access_token_hash BINARY(32) NOT NULL,
    access_expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    PRIMARY KEY (session_id),
    UNIQUE KEY uk_session_player (player_id),
    UNIQUE KEY uk_session_access_hash (access_token_hash),
    KEY ix_session_expiry (expires_at),
    CONSTRAINT fk_session_player FOREIGN KEY (player_id)
        REFERENCES player_account(player_id) ON DELETE RESTRICT,
    CONSTRAINT ck_session_dates CHECK (
        created_at < access_expires_at AND access_expires_at <= expires_at
    ),
    CONSTRAINT ck_session_revocation CHECK (revoked_at IS NULL OR revoked_at >= created_at)
) ENGINE=InnoDB;

CREATE TABLE auth_refresh_token (
    token_hash BINARY(32) NOT NULL,
    session_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    issued_at DATETIME(6) NOT NULL,
    used_at DATETIME(6) NULL,
    PRIMARY KEY (token_hash),
    KEY ix_refresh_session (session_id),
    CONSTRAINT fk_refresh_session FOREIGN KEY (session_id)
        REFERENCES auth_session(session_id) ON DELETE CASCADE,
    CONSTRAINT ck_refresh_used CHECK (used_at IS NULL OR used_at >= issued_at)
) ENGINE=InnoDB;
