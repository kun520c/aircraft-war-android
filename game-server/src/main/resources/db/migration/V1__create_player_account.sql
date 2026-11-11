CREATE TABLE player_account (
    player_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    nickname VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    -- A1 不接收密码或哈希，NULL 表示尚无凭据，不能通过密码认证。
    password_hash VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    auth_version BIGINT UNSIGNED NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    last_login_at DATETIME(6) NULL,
    PRIMARY KEY (player_id),
    UNIQUE KEY uk_player_username (username),
    CONSTRAINT ck_player_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_player_username CHECK (
        REGEXP_LIKE(username, '^[a-z][a-z0-9_]{3,31}$', 'c')
        -- ICU 的 $ 也可能匹配末尾换行之前；额外排除所有非白名单字符。
        AND NOT REGEXP_LIKE(username, '[^a-z0-9_]', 'c')
    ),
    CONSTRAINT ck_player_nickname_length CHECK (CHAR_LENGTH(nickname) BETWEEN 1 AND 20),
    -- 正式密码哈希由 A2 接入；无凭据记录只能保持禁用，不能伪造可登录账号。
    CONSTRAINT ck_player_credentials CHECK (password_hash IS NOT NULL OR status = 'DISABLED')
) ENGINE=InnoDB;
