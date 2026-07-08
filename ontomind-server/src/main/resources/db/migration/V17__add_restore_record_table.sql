-- OntoMind 智能本体平台 - 添加恢复记录表
-- V17__add_restore_record_table.sql

-- =============================================
-- 恢复记录表
-- =============================================
CREATE TABLE IF NOT EXISTS tm_restore_record (
    id                      VARCHAR(36)   PRIMARY KEY,
    source                  VARCHAR(20)   NOT NULL,
    status                  VARCHAR(20)   NOT NULL DEFAULT 'RUNNING',
    backup_record_id        VARCHAR(36),
    source_file_name        VARCHAR(255),
    source_file_path        VARCHAR(500),
    database_success        BOOLEAN       DEFAULT FALSE,
    redis_success           BOOLEAN       DEFAULT FALSE,
    storage_success         BOOLEAN       DEFAULT FALSE,
    tdb2_success            BOOLEAN       DEFAULT FALSE,
    duration_ms             BIGINT,
    error_message           TEXT,
    executed_by             VARCHAR(36),
    start_time              TIMESTAMP,
    end_time                TIMESTAMP
);

CREATE INDEX idx_restore_record_source ON tm_restore_record(source);
CREATE INDEX idx_restore_record_status ON tm_restore_record(status);
CREATE INDEX idx_restore_record_start_time ON tm_restore_record(start_time);

COMMENT ON TABLE tm_restore_record IS '恢复记录表';
COMMENT ON COLUMN tm_restore_record.source IS '恢复来源：BACKUP_RECORD, UPLOAD_FILE, LOCAL_FILE';
COMMENT ON COLUMN tm_restore_record.status IS '恢复状态：RUNNING, SUCCESS, FAILED, PARTIAL';
COMMENT ON COLUMN tm_restore_record.backup_record_id IS '来源备份记录ID';
COMMENT ON COLUMN tm_restore_record.source_file_name IS '来源文件名';
COMMENT ON COLUMN tm_restore_record.source_file_path IS '来源文件路径';
