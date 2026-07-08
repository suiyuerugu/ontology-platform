-- OntoMind 智能本体平台 - 种子数据
-- V2__seed_data.sql

-- 插入默认管理员用户（密码: admin123，BCrypt加密）
INSERT INTO tm_user (id, username, password_hash, email, role, tenant_id, status)
VALUES (
    '00000000-0000-0000-0000-000000000001',
    'admin',
    '$2b$10$/ynLObar2VA62wk93Gwh/.Y94UEDxCAQU7NjYgtTNiirets4E5iU.',
    'admin@ontomind.io',
    'ADMIN',
    'default-tenant',
    'ACTIVE'
) ON CONFLICT (id) DO NOTHING;

-- 插入示例数据工程师用户
INSERT INTO tm_user (id, username, password_hash, email, role, tenant_id, status)
VALUES (
    '00000000-0000-0000-0000-000000000002',
    'data_engineer',
    '$2b$10$/ynLObar2VA62wk93Gwh/.Y94UEDxCAQU7NjYgtTNiirets4E5iU.',
    'data_engineer@ontomind.io',
    'DATA_ENGINEER',
    'default-tenant',
    'ACTIVE'
) ON CONFLICT (id) DO NOTHING;

-- 插入示例业务分析师用户
INSERT INTO tm_user (id, username, password_hash, email, role, tenant_id, status)
VALUES (
    '00000000-0000-0000-0000-000000000003',
    'analyst',
    '$2b$10$/ynLObar2VA62wk93Gwh/.Y94UEDxCAQU7NjYgtTNiirets4E5iU.',
    'analyst@ontomind.io',
    'BUSINESS_ANALYST',
    'default-tenant',
    'ACTIVE'
) ON CONFLICT (id) DO NOTHING;
