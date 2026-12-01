-- 保留已删除的单机行及唯一对局键，补传仍确认原提交。
ALTER TABLE match_score
    ADD COLUMN deleted BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT ck_score_deleted CHECK (deleted IN (0,1) AND (deleted = FALSE OR mode = 'SOLO'));
