-- OntoMind 智能本体平台 - 添加文件上传表
-- V3__add_file_upload_table.sql

-- =============================================
-- 文件上传记录表
-- =============================================
CREATE TABLE IF NOT EXISTS tm_file_upload (
    id                  VARCHAR(36)   PRIMARY KEY,
    tenant_id           VARCHAR(36)   NOT NULL DEFAULT 'default',
    filename            VARCHAR(255)  NOT NULL,
    original_filename   VARCHAR(255)  NOT NULL,
    file_type           VARCHAR(20)   NOT NULL,
    file_size           BIGINT        NOT NULL,
    file_path           VARCHAR(500)  NOT NULL,
    storage_type        VARCHAR(20)   NOT NULL DEFAULT 'LOCAL',
    storage_path        VARCHAR(500),
    config_json         TEXT,
    status              VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    error_message       TEXT,
    virtual_table_id    VARCHAR(36),
    created_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_file_upload_tenant_id ON tm_file_upload(tenant_id);
CREATE INDEX idx_file_upload_status ON tm_file_upload(status);
CREATE INDEX idx_file_upload_created_at ON tm_file_upload(created_at);
CREATE INDEX idx_file_upload_storage_type ON tm_file_upload(storage_type);
CREATE INDEX idx_file_upload_file_type ON tm_file_upload(file_type);

COMMENT ON TABLE tm_file_upload IS '文件上传记录表';
COMMENT ON COLUMN tm_file_upload.id IS '主键ID，UUID';
COMMENT ON COLUMN tm_file_upload.tenant_id IS '租户ID';
COMMENT ON COLUMN tm_file_upload.filename IS '存储的文件名（唯一）';
COMMENT ON COLUMN tm_file_upload.original_filename IS '原始文件名';
COMMENT ON COLUMN tm_file_upload.file_type IS '文件类型：CSV、EXCEL、JSON、XML、TEXT等';
COMMENT ON COLUMN tm_file_upload.file_size IS '文件大小（字节）';
COMMENT ON COLUMN tm_file_upload.file_path IS '文件存储路径';
COMMENT ON COLUMN tm_file_upload.storage_type IS '存储类型：LOCAL、MINIO、S3';
COMMENT ON COLUMN tm_file_upload.storage_path IS '存储路径（对象名称或相对路径）';
COMMENT ON COLUMN tm_file_upload.config_json IS '文件解析配置，JSON格式';
COMMENT ON COLUMN tm_file_upload.status IS '状态：PENDING、PROCESSING、COMPLETED、FAILED';
COMMENT ON COLUMN tm_file_upload.error_message IS '错误信息（当状态为FAILED时）';
COMMENT ON COLUMN tm_file_upload.virtual_table_id IS '关联的虚拟表ID';
COMMENT ON COLUMN tm_file_upload.created_at IS '创建时间';
COMMENT ON COLUMN tm_file_upload.updated_at IS '更新时间';