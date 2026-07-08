-- OntoMind 智能本体平台 - 添加模型管理表
-- V4__add_model_config_table.sql

-- =============================================
-- 模型供应商表
-- =============================================
CREATE TABLE IF NOT EXISTS tm_model_provider (
    id          VARCHAR(36)   PRIMARY KEY,
    name        VARCHAR(100)  NOT NULL,
    type        VARCHAR(20)   NOT NULL,
    api_url     VARCHAR(500)  NOT NULL,
    api_key     VARCHAR(500),
    status      VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE',
    created_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_model_provider_type ON tm_model_provider(type);
CREATE INDEX idx_model_provider_status ON tm_model_provider(status);
CREATE INDEX idx_model_provider_created_at ON tm_model_provider(created_at);

-- =============================================
-- 模型配置表
-- =============================================
CREATE TABLE IF NOT EXISTS tm_model_config (
    id              VARCHAR(36)   PRIMARY KEY,
    provider_id     VARCHAR(36)   NOT NULL,
    model_id        VARCHAR(100)  NOT NULL,
    name            VARCHAR(100),
    max_tokens      INT           DEFAULT 4096,
    temperature     DOUBLE PRECISION DEFAULT 0.7,
    capabilities    TEXT,
    created_at      TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_model_config_model_id UNIQUE (model_id),
    CONSTRAINT fk_model_config_provider FOREIGN KEY (provider_id) REFERENCES tm_model_provider(id) ON DELETE CASCADE
);

CREATE INDEX idx_model_config_provider_id ON tm_model_config(provider_id);
CREATE INDEX idx_model_config_created_at ON tm_model_config(created_at);

COMMENT ON TABLE tm_model_provider IS '模型供应商表';
COMMENT ON TABLE tm_model_config IS '模型配置表';
