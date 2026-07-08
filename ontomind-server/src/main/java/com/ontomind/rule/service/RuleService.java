package com.ontomind.rule.service;

import com.ontomind.rule.engine.RuleEngine;
import com.ontomind.rule.extraction.RuleExtractor;
import com.ontomind.rule.validation.RuleValidator;

import com.ontomind.rule.model.BusinessRule;
import java.util.List;
import java.util.Map;

/**
 * 业务规则服务接口
 */
public interface RuleService {

    /**
     * 创建规则
     */
    BusinessRule create(BusinessRule rule);

    /**
     * 查询所有规则
     */
    List<BusinessRule> findAll();

    /**
     * 根据ID查询规则
     */
    BusinessRule findById(String id);

    /**
     * 根据本体ID查询规则列表
     */
    List<BusinessRule> findByOntologyId(String ontologyId);

    /**
     * 更新规则
     */
    BusinessRule update(String id, BusinessRule rule);

    /**
     * 删除规则
     */
    void delete(String id);

    /**
     * 激活规则
     */
    BusinessRule activate(String id);

    /**
     * 停用规则
     */
    BusinessRule deactivate(String id);

    /**
     * 从文本中提取规则
     */
    List<BusinessRule> extractRulesFromText(String text, String ontologyId);

    /**
     * 验证单个规则
     */
    RuleValidator.ValidationResult validateRule(String ruleId);

    /**
     * 批量验证规则
     */
    List<RuleValidator.ValidationResult> validateRules(List<String> ruleIds);

    /**
     * 检测规则冲突
     */
    RuleValidator.ConflictDetectionResult detectConflicts(String ontologyId);

    /**
     * 执行单个规则
     */
    RuleEngine.RuleExecutionResult executeRule(String ruleId, Map<String, Object> context);

    /**
     * 批量执行规则
     */
    List<RuleEngine.RuleExecutionResult> executeRules(List<String> ruleIds, Map<String, Object> context);

    /**
     * 执行规则链
     */
    RuleEngine.RuleChainExecutionResult executeRuleChain(List<String> ruleIds, Map<String, Object> context);

    /**
     * 获取规则执行统计
     */
    RuleEngine.RuleExecutionStats getRuleStats(String ruleId);

    /**
     * 统计SWRL规则数量
     */
    long countSwrlRules();
}
