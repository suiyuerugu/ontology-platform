package com.ontomind.rule.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.common.exception.BusinessException;
import com.ontomind.rule.model.BusinessRule;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;

/**
 * 规则验证器
 * 验证业务规则的语法、逻辑和语义一致性
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RuleValidator {

    private final ObjectMapper objectMapper;

    /**
     * 验证规则
     */
    public ValidationResult validateRule(BusinessRule rule) {
        try {
            log.debug("验证规则: {} ({})", rule.getName(), rule.getId());

            List<String> errors = new ArrayList<>();
            List<String> warnings = new ArrayList<>();

            // 1. 基础结构验证
            validateBasicStructure(rule, errors, warnings);

            // 2. 语法验证
            validateSyntax(rule, errors, warnings);

            // 3. 逻辑一致性验证
            validateLogicalConsistency(rule, errors, warnings);

            // 4. 语义验证
            validateSemantics(rule, errors, warnings);

            boolean valid = errors.isEmpty();

            log.debug("规则验证完成: {}, valid={}, errors={}, warnings={}",
                    rule.getName(), valid, errors.size(), warnings.size());

            return ValidationResult.builder()
                    .ruleId(rule.getId())
                    .ruleName(rule.getName())
                    .valid(valid)
                    .errors(errors)
                    .warnings(warnings)
                    .ruleType(rule.getType())
                    .checkedAt(new Date())
                    .build();

        } catch (Exception e) {
            log.error("规则验证失败", e);
            throw new BusinessException("规则验证失败: " + e.getMessage());
        }
    }

    /**
     * 批量验证规则
     */
    public List<ValidationResult> validateRules(List<BusinessRule> rules) {
        List<ValidationResult> results = new ArrayList<>();
        for (BusinessRule rule : rules) {
            results.add(validateRule(rule));
        }
        return results;
    }

    /**
     * 验证规则之间的冲突
     */
    public ConflictDetectionResult detectConflicts(List<BusinessRule> rules) {
        List<String> conflicts = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        // 检查条件冲突
        for (int i = 0; i < rules.size(); i++) {
            for (int j = i + 1; j < rules.size(); j++) {
                BusinessRule rule1 = rules.get(i);
                BusinessRule rule2 = rules.get(j);

                if (areRulesConflicting(rule1, rule2)) {
                    String conflict = String.format("规则冲突: %s (ID: %s) 与 %s (ID: %s)",
                            rule1.getName(), rule1.getId(),
                            rule2.getName(), rule2.getId());
                    conflicts.add(conflict);
                }
            }
        }

        return ConflictDetectionResult.builder()
                .conflicts(conflicts)
                .warnings(warnings)
                .totalRules(rules.size())
                .conflictCount(conflicts.size())
                .checkedAt(new Date())
                .build();
    }

    /**
     * 基础结构验证
     */
    private void validateBasicStructure(BusinessRule rule,
                                       List<String> errors,
                                       List<String> warnings) {
        // 检查名称
        if (rule.getName() == null || rule.getName().trim().isEmpty()) {
            errors.add("规则缺少名称");
        } else if (rule.getName().length() > 200) {
            errors.add("规则名称过长（最大200字符）");
        }

        // 检查类型
        if (rule.getType() == null) {
            errors.add("规则缺少类型");
        }

        // 检查本体ID
        if (rule.getOntologyId() == null || rule.getOntologyId().trim().isEmpty()) {
            warnings.add("规则未关联到本体");
        }

        // 检查条件JSON
        if (rule.getConditionJson() == null || rule.getConditionJson().trim().isEmpty()) {
            errors.add("规则缺少条件定义");
        } else {
            try {
                objectMapper.readTree(rule.getConditionJson());
            } catch (Exception e) {
                errors.add("规则条件JSON格式无效: " + e.getMessage());
            }
        }

        // 检查动作JSON
        if (rule.getActionJson() == null || rule.getActionJson().trim().isEmpty()) {
            errors.add("规则缺少动作定义");
        } else {
            try {
                objectMapper.readTree(rule.getActionJson());
            } catch (Exception e) {
                errors.add("规则动作JSON格式无效: " + e.getMessage());
            }
        }

        // 检查置信度
        if (rule.getConfidence() != null) {
            if (rule.getConfidence() < 0.0 || rule.getConfidence() > 1.0) {
                errors.add("置信度必须在0.0到1.0之间");
            }
        }

        // 检查生效时间
        if (rule.getEffectiveFrom() != null && rule.getEffectiveUntil() != null) {
            if (rule.getEffectiveFrom().isAfter(rule.getEffectiveUntil())) {
                errors.add("生效开始时间不能晚于结束时间");
            }
        }
    }

    /**
     * 语法验证
     */
    private void validateSyntax(BusinessRule rule,
                               List<String> errors,
                               List<String> warnings) {
        try {
            // 解析条件JSON
            Map<String, Object> condition = objectMapper.readValue(
                    rule.getConditionJson(), Map.class);

            // 检查条件表达式
            String expression = (String) condition.get("expression");
            if (expression == null || expression.trim().isEmpty()) {
                errors.add("条件缺少表达式");
            } else {
                // 验证表达式语法
                validateExpressionSyntax(expression, errors, warnings);
            }

            // 检查条件类型
            String conditionType = (String) condition.get("type");
            if (conditionType == null) {
                warnings.add("条件未指定类型，默认使用'text'");
            }

            // 解析动作JSON
            Map<String, Object> action = objectMapper.readValue(
                    rule.getActionJson(), Map.class);

            // 检查动作描述
            String actionDescription = (String) action.get("description");
            if (actionDescription == null || actionDescription.trim().isEmpty()) {
                errors.add("动作缺少描述");
            }

        } catch (Exception e) {
            errors.add("语法验证失败: " + e.getMessage());
        }
    }

    /**
     * 验证表达式语法
     */
    private void validateExpressionSyntax(String expression,
                                        List<String> errors,
                                        List<String> warnings) {
        // 检查是否包含无效字符
        Pattern invalidCharPattern = Pattern.compile("[<>{}|\\\\^`]");
        if (invalidCharPattern.matcher(expression).find()) {
            warnings.add("表达式包含可能不安全的字符");
        }

        // 检查表达式长度
        if (expression.length() > 1000) {
            warnings.add("表达式过长，建议拆分为多个简单规则");
        }

        // 检查常见的语法问题
        if (expression.contains("=") && !expression.contains("==")) {
            // 检查是否可能使用了赋值而不是比较
            if (expression.matches(".*[a-zA-Z_][a-zA-Z0-9_]*\\s*=\\s*[^=].*")) {
                warnings.add("表达式可能使用了赋值操作符'='而不是比较操作符'=='");
            }
        }

        // 检查括号匹配
        if (!areParenthesesBalanced(expression)) {
            errors.add("表达式括号不匹配");
        }
    }

    /**
     * 逻辑一致性验证
     */
    private void validateLogicalConsistency(BusinessRule rule,
                                          List<String> errors,
                                          List<String> warnings) {
        // 根据规则类型进行不同的逻辑检查
        switch (rule.getType()) {
            case CONDITION:
                validateConditionRule(rule, errors, warnings);
                break;
            case EVENT:
                validateEventRule(rule, errors, warnings);
                break;
            case TEMPORAL:
                validateTemporalRule(rule, errors, warnings);
                break;
            case COMPOSITE:
                validateCompositeRule(rule, errors, warnings);
                break;
        }

        // 检查条件是否总是为真或总是为假
        try {
            String conditionJson = rule.getConditionJson();
            Map<String, Object> condition = objectMapper.readValue(conditionJson, Map.class);
            String expression = (String) condition.get("expression");

            if (expression != null) {
                if (isAlwaysTrue(expression)) {
                    warnings.add("条件可能总是为真，规则可能过度通用");
                }
                if (isAlwaysFalse(expression)) {
                    warnings.add("条件可能总是为假，规则永远不会触发");
                }
            }
        } catch (Exception e) {
            // 忽略解析错误，已在语法验证中处理
        }
    }

    /**
     * 语义验证
     */
    private void validateSemantics(BusinessRule rule,
                                 List<String> errors,
                                 List<String> warnings) {
        // 检查规则是否在有效期内
        if (rule.getEffectiveFrom() != null) {
            if (rule.getEffectiveFrom().isAfter(java.time.LocalDateTime.now())) {
                warnings.add("规则尚未生效");
            }
        }

        if (rule.getEffectiveUntil() != null) {
            if (rule.getEffectiveUntil().isBefore(java.time.LocalDateTime.now())) {
                warnings.add("规则已过期");
            }
        }

        // 检查置信度
        if (rule.getConfidence() != null && rule.getConfidence() < 0.5) {
            warnings.add("规则置信度较低（< 0.5），建议人工审核");
        }

        // 检查规则来源
        if ("AUTO_EXTRACTED".equals(rule.getSource())) {
            warnings.add("规则为自动抽取，建议人工验证");
        }
    }

    /**
     * 验证条件规则
     */
    private void validateConditionRule(BusinessRule rule,
                                     List<String> errors,
                                     List<String> warnings) {
        // 条件规则特定的验证
        try {
            Map<String, Object> condition = objectMapper.readValue(
                    rule.getConditionJson(), Map.class);
            String expression = (String) condition.get("expression");

            if (expression != null) {
                // 检查是否包含比较操作符
                if (!expression.matches(".*(>|<|==|!=|>=|<=|包含|属于|等于|大于|小于).*")) {
                    warnings.add("条件规则表达式可能缺少比较操作符");
                }
            }
        } catch (Exception e) {
            // 忽略解析错误
        }
    }

    /**
     * 验证事件规则
     */
    private void validateEventRule(BusinessRule rule,
                                 List<String> errors,
                                 List<String> warnings) {
        // 事件规则特定的验证
        try {
            Map<String, Object> condition = objectMapper.readValue(
                    rule.getConditionJson(), Map.class);
            String expression = (String) condition.get("expression");

            if (expression != null) {
                // 检查是否包含事件关键词
                if (!expression.matches(".*(事件|发生|触发|通知|报警).*")) {
                    warnings.add("事件规则表达式可能缺少事件相关关键词");
                }
            }
        } catch (Exception e) {
            // 忽略解析错误
        }
    }

    /**
     * 验证时序规则
     */
    private void validateTemporalRule(BusinessRule rule,
                                    List<String> errors,
                                    List<String> warnings) {
        // 时序规则特定的验证
        try {
            Map<String, Object> condition = objectMapper.readValue(
                    rule.getConditionJson(), Map.class);
            String expression = (String) condition.get("expression");

            if (expression != null) {
                // 检查是否包含时间关键词
                if (!expression.matches(".*(时间|日期|时刻|周期|频率|每天|每周|每月|每年).*")) {
                    warnings.add("时序规则表达式可能缺少时间相关关键词");
                }
            }
        } catch (Exception e) {
            // 忽略解析错误
        }
    }

    /**
     * 验证组合规则
     */
    private void validateCompositeRule(BusinessRule rule,
                                     List<String> errors,
                                     List<String> warnings) {
        // 组合规则特定的验证
        try {
            Map<String, Object> condition = objectMapper.readValue(
                    rule.getConditionJson(), Map.class);
            String expression = (String) condition.get("expression");

            if (expression != null) {
                // 检查是否包含逻辑连接词
                if (!expression.matches(".*(并且|而且|同时|或者|要么|除非).*")) {
                    warnings.add("组合规则表达式可能缺少逻辑连接词");
                }
            }
        } catch (Exception e) {
            // 忽略解析错误
        }
    }

    /**
     * 检查规则是否冲突
     */
    private boolean areRulesConflicting(BusinessRule rule1, BusinessRule rule2) {
        // 简单的冲突检测：相同条件下有矛盾的动作
        try {
            String condition1 = objectMapper.readValue(rule1.getConditionJson(), Map.class)
                    .get("expression").toString();
            String condition2 = objectMapper.readValue(rule2.getConditionJson(), Map.class)
                    .get("expression").toString();

            String action1 = objectMapper.readValue(rule1.getActionJson(), Map.class)
                    .get("description").toString();
            String action2 = objectMapper.readValue(rule2.getActionJson(), Map.class)
                    .get("description").toString();

            // 如果条件相似但动作矛盾，则可能冲突
            if (areConditionsSimilar(condition1, condition2) &&
                    areActionsContradictory(action1, action2)) {
                return true;
            }
        } catch (Exception e) {
            // 如果解析失败，假设不冲突
            log.debug("解析规则失败，跳过冲突检测: {}", e.getMessage());
        }

        return false;
    }

    /**
     * 检查条件是否相似
     */
    private boolean areConditionsSimilar(String condition1, String condition2) {
        // 简单的相似性检查：相同的词汇和结构
        String normalized1 = condition1.toLowerCase().replaceAll("\\s+", " ");
        String normalized2 = condition2.toLowerCase().replaceAll("\\s+", " ");

        // 如果条件完全相同，肯定相似
        if (normalized1.equals(normalized2)) {
            return true;
        }

        // 计算词汇重叠率
        Set<String> words1 = new HashSet<>(Arrays.asList(normalized1.split(" ")));
        Set<String> words2 = new HashSet<>(Arrays.asList(normalized2.split(" ")));

        Set<String> intersection = new HashSet<>(words1);
        intersection.retainAll(words2);

        double overlap = (double) intersection.size() / Math.max(words1.size(), words2.size());
        return overlap > 0.7; // 70%重叠认为是相似的
    }

    /**
     * 检查动作是否矛盾
     */
    private boolean areActionsContradictory(String action1, String action2) {
        // 简单的矛盾检测：动作包含相反的词汇
        String normalized1 = action1.toLowerCase();
        String normalized2 = action2.toLowerCase();

        // 定义相反词汇对
        Map<String, String> opposites = new HashMap<>();
        opposites.put("允许", "禁止");
        opposites.put("开启", "关闭");
        opposites.put("启动", "停止");
        opposites.put("增加", "减少");
        opposites.put("同意", "拒绝");
        opposites.put("是", "否");
        opposites.put("真", "假");

        for (Map.Entry<String, String> entry : opposites.entrySet()) {
            String word1 = entry.getKey();
            String word2 = entry.getValue();

            if ((normalized1.contains(word1) && normalized2.contains(word2)) ||
                    (normalized1.contains(word2) && normalized2.contains(word1))) {
                return true;
            }
        }

        return false;
    }

    /**
     * 检查括号是否平衡
     */
    private boolean areParenthesesBalanced(String expression) {
        int balance = 0;
        for (char c : expression.toCharArray()) {
            if (c == '(') balance++;
            else if (c == ')') balance--;
            if (balance < 0) return false; // 闭括号多于开括号
        }
        return balance == 0;
    }

    /**
     * 检查表达式是否总是为真
     */
    private boolean isAlwaysTrue(String expression) {
        // 简单的总是为真检测
        String normalized = expression.toLowerCase().trim();
        return normalized.equals("true") ||
                normalized.equals("真") ||
                normalized.equals("是") ||
                normalized.equals("1") ||
                normalized.matches(".*(总是|一定|必然|肯定).*");
    }

    /**
     * 检查表达式是否总是为假
     */
    private boolean isAlwaysFalse(String expression) {
        // 简单的总是为假检测
        String normalized = expression.toLowerCase().trim();
        return normalized.equals("false") ||
                normalized.equals("假") ||
                normalized.equals("否") ||
                normalized.equals("0") ||
                normalized.matches(".*(从不|绝不|不可能|不会).*");
    }

    /**
     * 验证结果
     */
    @Data
    @Builder
    public static class ValidationResult {
        private String ruleId;
        private String ruleName;
        private boolean valid;
        private List<String> errors;
        private List<String> warnings;
        private BusinessRule.RuleType ruleType;
        private Date checkedAt;
    }

    /**
     * 冲突检测结果
     */
    @Data
    @Builder
    public static class ConflictDetectionResult {
        private List<String> conflicts;
        private List<String> warnings;
        private int totalRules;
        private int conflictCount;
        private Date checkedAt;
    }
}