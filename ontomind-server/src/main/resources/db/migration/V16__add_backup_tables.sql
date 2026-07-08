-- OntoMind 智能本体平台 - 添加系统备份管理表
-- V16__add_backup_tables.sql

-- =============================================
-- 备份配置表
-- =============================================
CREATE TABLE IF NOT EXISTS tm_backup_config (
    id                      VARCHAR(36)   PRIMARY KEY,
    target_directory        VARCHAR(500)  NOT NULL,
    scheduled_enabled       BOOLEAN       NOT NULL DEFAULT FALSE,
    schedule_frequency      VARCHAR(20)   NOT NULL DEFAULT 'DAILY',
    schedule_time           VARCHAR(10)   NOT NULL DEFAULT '02:00',
    schedule_day_of_week    INT           DEFAULT 1,
    schedule_day_of_month   INT           DEFAULT 1,
    retention_days          INT           NOT NULL DEFAULT 30,
    compress_enabled        BOOLEAN       NOT NULL DEFAULT TRUE,
    include_database        BOOLEAN       NOT NULL DEFAULT TRUE,
    include_redis           BOOLEAN       NOT NULL DEFAULT TRUE,
    include_storage         BOOLEAN       NOT NULL DEFAULT TRUE,
    include_tdb2            BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE tm_backup_config IS '备份配置表';
COMMENT ON COLUMN tm_backup_config.target_directory IS '备份目标目录';
COMMENT ON COLUMN tm_backup_config.scheduled_enabled IS '是否启用定时备份';
COMMENT ON COLUMN tm_backup_config.schedule_frequency IS '定时频率：DAILY, WEEKLY, MONTHLY, MANUAL';
COMMENT ON COLUMN tm_backup_config.schedule_time IS '定时备份时间（HH:mm）';
COMMENT ON COLUMN tm_backup_config.retention_days IS '备份保留天数';

-- =============================================
-- 备份记录表
-- =============================================
CREATE TABLE IF NOT EXISTS tm_backup_record (
    id                      VARCHAR(36)   PRIMARY KEY,
    type                    VARCHAR(20)   NOT NULL,
    status                  VARCHAR(20)   NOT NULL DEFAULT 'RUNNING',
    file_name               VARCHAR(255),
    file_path               VARCHAR(500),
    file_size               BIGINT,
    component_status        TEXT,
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

CREATE INDEX idx_backup_record_type ON tm_backup_record(type);
CREATE INDEX idx_backup_record_status ON tm_backup_record(status);
CREATE INDEX idx_backup_record_start_time ON tm_backup_record(start_time);

COMMENT ON TABLE tm_backup_record IS '备份记录表';
COMMENT ON COLUMN tm_backup_record.type IS '备份类型：MANUAL, SCHEDULED';
COMMENT ON COLUMN tm_backup_record.status IS '备份状态：RUNNING, SUCCESS, FAILED, PARTIAL';

-- =============================================
-- 插入默认备份配置
-- =============================================
INSERT INTO tm_backup_config (
    id, target_directory, scheduled_enabled, schedule_frequency,
    schedule_time, retention_days, compress_enabled,
    include_database, include_redis, include_storage, include_tdb2
) VALUES (
    'backup-config-default',
    './backups',
    FALSE,
    'DAILY',
    '02:00',
    30,
    TRUE,
    TRUE,
    TRUE,
    TRUE,
    TRUE
) ON CONFLICT (id) DO NOTHING;