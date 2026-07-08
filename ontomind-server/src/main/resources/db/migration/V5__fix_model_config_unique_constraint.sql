-- OntoMind 智能本体平台 - 修复模型配置唯一约束
-- V5__fix_model_config_unique_constraint.sql
-- 将 model_id 全局唯一约束改为 (provider_id, model_id) 联合唯一约束

-- 删除旧的全局唯一约束
ALTER TABLE tm_model_config DROP CONSTRAINT IF EXISTS uq_model_config_model_id;

-- 添加联合唯一约束
ALTER TABLE tm_model_config ADD CONSTRAINT uq_model_config_provider_model UNIQUE (provider_id, model_id);
