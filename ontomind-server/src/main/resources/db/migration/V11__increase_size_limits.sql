-- V11: 放宽大文件转换相关的大小限制
-- 1. 模型配置默认 max_tokens 从 4096 提升到 16384
-- 2. description 字段从 VARCHAR 改为 TEXT（无限制）
-- 3. FileUpload 路径/文件名字段从 VARCHAR(255) 扩展到 VARCHAR(500)

-- 更新已有模型配置的 max_tokens（仅更新仍为旧默认值 4096 的记录）
UPDATE tm_model_config SET max_tokens = 16384 WHERE max_tokens = 4096;

-- 修改 tm_model_config 的默认值
ALTER TABLE tm_model_config ALTER COLUMN max_tokens SET DEFAULT 16384;

-- ObjectType.description: VARCHAR(1000) -> TEXT
ALTER TABLE tm_object_type ALTER COLUMN description TYPE TEXT;

-- LinkType.description: VARCHAR(1000) -> TEXT
ALTER TABLE tm_link_type ALTER COLUMN description TYPE TEXT;

-- Ontology.description: VARCHAR(500) -> TEXT
ALTER TABLE tm_ontology ALTER COLUMN description TYPE TEXT;

-- FileUpload: 扩展文件名和路径字段长度
ALTER TABLE tm_file_upload ALTER COLUMN filename TYPE VARCHAR(500);
ALTER TABLE tm_file_upload ALTER COLUMN original_filename TYPE VARCHAR(500);
ALTER TABLE tm_file_upload ALTER COLUMN file_path TYPE VARCHAR(500);
ALTER TABLE tm_file_upload ALTER COLUMN storage_path TYPE VARCHAR(500);
