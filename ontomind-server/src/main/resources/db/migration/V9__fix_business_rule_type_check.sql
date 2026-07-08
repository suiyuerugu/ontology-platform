-- 修复业务规则类型检查约束，添加 SWRL 类型支持
ALTER TABLE tm_business_rule DROP CONSTRAINT IF EXISTS tm_business_rule_type_check;
ALTER TABLE tm_business_rule ADD CONSTRAINT tm_business_rule_type_check
    CHECK (type IN ('CONDITION', 'EVENT', 'TEMPORAL', 'COMPOSITE', 'SWRL'));
