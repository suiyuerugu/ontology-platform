package com.ontomind.rule.service.impl;

import com.ontomind.common.exception.NotFoundException;
import com.ontomind.rule.engine.RuleEngine;
import com.ontomind.rule.extraction.RuleExtractor;
import com.ontomind.rule.validation.RuleValidator;
import com.ontomind.rule.model.BusinessRule;
import com.ontomind.rule.repository.BusinessRuleRepository;
import com.ontomind.rule.service.RuleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 业务规则服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RuleServiceImpl implements RuleService {

    private final BusinessRuleRepository businessRuleRepository;
    private final RuleExtractor ruleExtractor;
    private final RuleValidator ruleValidator;
    private final RuleEngine ruleEngine;

    @Override
    @Transactional
    public BusinessRule create(BusinessRule rule) {
        BusinessRule saved = businessRuleRepository.save(rule);
        log.info("业务规则创建成功: {} ({})", saved.getName(), saved.getId());
        return saved;
    }

    @Override
    public List<BusinessRule> findAll() {
        return businessRuleRepository.findAll();
    }

    @Override
    public BusinessRule findById(String id) {
        return businessRuleRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("业务规则", id));
    }

    @Override
    public List<BusinessRule> findByOntologyId(String ontologyId) {
        return businessRuleRepository.findByOntologyId(ontologyId);
    }

    @Override
    @Transactional
    public BusinessRule update(String id, BusinessRule rule) {
        BusinessRule existing = findById(id);
        if (rule.getName() != null) {
            existing.setName(rule.getName());
        }
        if (rule.getType() != null) {
            existing.setType(rule.getType());
        }
        if (rule.getPriority() != null) {
            existing.setPriority(rule.getPriority());
        }
        if (rule.getConditionJson() != null) {
            existing.setConditionJson(rule.getConditionJson());
        }
        if (rule.getActionJson() != null) {
            existing.setActionJson(rule.getActionJson());
        }
        if (rule.getSource() != null) {
            existing.setSource(rule.getSource());
        }
        if (rule.getConfidence() != null) {
            existing.setConfidence(rule.getConfidence());
        }
        if (rule.getEffectiveFrom() != null) {
            existing.setEffectiveFrom(rule.getEffectiveFrom());
        }
        if (rule.getEffectiveUntil() != null) {
            existing.setEffectiveUntil(rule.getEffectiveUntil());
        }
        BusinessRule saved = businessRuleRepository.save(existing);
        log.info("业务规则更新成功: {} ({})", saved.getName(), saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public void delete(String id) {
        BusinessRule existing = findById(id);
        businessRuleRepository.delete(existing);
        log.info("业务规则删除成功: {} ({})", existing.getName(), existing.getId());
    }

    @Override
    @Transactional
    public BusinessRule activate(String id) {
        BusinessRule existing = findById(id);
        existing.setStatus(BusinessRule.RuleStatus.ACTIVE);
        BusinessRule saved = businessRuleRepository.save(existing);
        log.info("业务规则激活: {} ({})", saved.getName(), saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public BusinessRule deactivate(String id) {
        BusinessRule existing = findById(id);
        existing.setStatus(BusinessRule.RuleStatus.DRAFT);
        BusinessRule saved = businessRuleRepository.save(existing);
        log.info("业务规则停用: {} ({})", saved.getName(), saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public List<BusinessRule> extractRulesFromText(String text, String ontologyId) {
        try {
            log.info("从文本中提取规则: ontologyId={}", ontologyId);

            List<BusinessRule> extractedRules = ruleExtractor.extractRulesFromText(text, ontologyId);

            // 保存提取的规则
            List<BusinessRule> savedRules = new ArrayList<>();
            for (BusinessRule rule : extractedRules) {
                BusinessRule saved = businessRuleRepository.save(rule);
                savedRules.add(saved);
            }

            log.info("规则提取完成: 提取{}条，保存{}条", extractedRules.size(), savedRules.size());
            return savedRules;

        } catch (Exception e) {
            log.error("提取规则失败", e);
            throw new RuntimeException("提取规则失败: " + e.getMessage());
        }
    }

    @Override
    public RuleValidator.ValidationResult validateRule(String ruleId) {
        try {
            BusinessRule rule = findById(ruleId);
            return ruleValidator.validateRule(rule);
        } catch (Exception e) {
            log.error("验证规则失败: {}", ruleId, e);
            throw new RuntimeException("验证规则失败: " + e.getMessage());
        }
    }

    @Override
    public List<RuleValidator.ValidationResult> validateRules(List<String> ruleIds) {
        try {
            List<BusinessRule> rules = new ArrayList<>();
            for (String ruleId : ruleIds) {
                BusinessRule rule = findById(ruleId);
                rules.add(rule);
            }
            return ruleValidator.validateRules(rules);
        } catch (Exception e) {
            log.error("批量验证规则失败", e);
            throw new RuntimeException("批量验证规则失败: " + e.getMessage());
        }
    }

    @Override
    public RuleValidator.ConflictDetectionResult detectConflicts(String ontologyId) {
        try {
            List<BusinessRule> rules = findByOntologyId(ontologyId);
            return ruleValidator.detectConflicts(rules);
        } catch (Exception e) {
            log.error("检测规则冲突失败: {}", ontologyId, e);
            throw new RuntimeException("检测规则冲突失败: " + e.getMessage());
        }
    }

    @Override
    public RuleEngine.RuleExecutionResult executeRule(String ruleId, Map<String, Object> context) {
        try {
            BusinessRule rule = findById(ruleId);
            return ruleEngine.executeRule(rule, context);
        } catch (Exception e) {
            log.error("执行规则失败: {}", ruleId, e);
            throw new RuntimeException("执行规则失败: " + e.getMessage());
        }
    }

    @Override
    public List<RuleEngine.RuleExecutionResult> executeRules(List<String> ruleIds, Map<String, Object> context) {
        try {
            List<BusinessRule> rules = new ArrayList<>();
            for (String ruleId : ruleIds) {
                BusinessRule rule = findById(ruleId);
                rules.add(rule);
            }
            return ruleEngine.executeRules(rules, context);
        } catch (Exception e) {
            log.error("批量执行规则失败", e);
            throw new RuntimeException("批量执行规则失败: " + e.getMessage());
        }
    }

    @Override
    public RuleEngine.RuleChainExecutionResult executeRuleChain(List<String> ruleIds, Map<String, Object> context) {
        try {
            List<BusinessRule> rules = new ArrayList<>();
            for (String ruleId : ruleIds) {
                BusinessRule rule = findById(ruleId);
                rules.add(rule);
            }
            return ruleEngine.executeRuleChain(rules, context);
        } catch (Exception e) {
            log.error("执行规则链失败", e);
            throw new RuntimeException("执行规则链失败: " + e.getMessage());
        }
    }

    @Override
    public RuleEngine.RuleExecutionStats getRuleStats(String ruleId) {
        try {
            return ruleEngine.getRuleStats(ruleId);
        } catch (Exception e) {
            log.error("获取规则统计失败: {}", ruleId, e);
            throw new RuntimeException("获取规则统计失败: " + e.getMessage());
        }
    }

    @Override
    public long countSwrlRules() {
        return businessRuleRepository.countByType(BusinessRule.RuleType.SWRL);
    }
}
