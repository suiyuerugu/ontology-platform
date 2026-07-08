package com.ontomind.rule.extraction;

import com.ontomind.common.exception.BusinessException;
import com.ontomind.rule.model.BusinessRule;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 规则抽取器
 * 从文本中提取业务规则
 */
@Slf4j
@Service
public class RuleExtractor {

    // 预定义的规则模式
    private static final List<RulePattern> RULE_PATTERNS = new ArrayList<>();

    static {
        // 条件规则模式
        RULE_PATTERNS.add(new RulePattern(
                "CONDITION",
                Pattern.compile("如果\\s*(.+?)\\s*则\\s*(.+)"),
                "condition", "action"
        ));

        RULE_PATTERNS.add(new RulePattern(
                "CONDITION",
                Pattern.compile("当\\s*(.+?)\\s*时\\s*执行\\s*(.+)"),
                "condition", "action"
        ));

        // 事件规则模式
        RULE_PATTERNS.add(new RulePattern(
                "EVENT",
                Pattern.compile("当\\s*(.+?)\\s*事件发生\\s*时\\s*执行\\s*(.+)"),
                "event", "action"
        ));

        // 数值范围规则
        RULE_PATTERNS.add(new RulePattern(
                "CONDITION",
                Pattern.compile("(.+?)\\s*(大于|小于|等于|大于等于|小于等于)\\s*(\\d+)\\s*时\\s*执行\\s*(.+)"),
                "numeric_condition", "action"
        ));

        // 时间规则
        RULE_PATTERNS.add(new RulePattern(
                "TEMPORAL",
                Pattern.compile("在\\s*(.+?)\\s*时间\\s*执行\\s*(.+)"),
                "temporal_condition", "action"
        ));

        // 组合规则
        RULE_PATTERNS.add(new RulePattern(
                "COMPOSITE",
                Pattern.compile("如果\\s*(.+?)\\s*并且\\s*(.+?)\\s*则\\s*(.+)"),
                "composite_condition", "action"
        ));
    }

    /**
     * 从文本中提取规则
     */
    public List<BusinessRule> extractRulesFromText(String text, String ontologyId) {
        try {
            log.debug("开始从文本中提取规则: {}", ontologyId);

            List<BusinessRule> rules = new ArrayList<>();

            if (text == null || text.trim().isEmpty()) {
                return rules;
            }

            // 按段落分割文本
            String[] paragraphs = text.split("\\n\\n|\\r\\n\\r\\n");

            for (String paragraph : paragraphs) {
                rules.addAll(extractRulesFromParagraph(paragraph, ontologyId));
            }

            log.debug("规则提取完成: {}", rules.size());
            return rules;

        } catch (Exception e) {
            log.error("规则提取失败", e);
            throw new BusinessException("规则提取失败: " + e.getMessage());
        }
    }

    /**
     * 从单个段落中提取规则
     */
    private List<BusinessRule> extractRulesFromParagraph(String paragraph, String ontologyId) {
        List<BusinessRule> rules = new ArrayList<>();

        for (RulePattern pattern : RULE_PATTERNS) {
            Matcher matcher = pattern.pattern.matcher(paragraph);
            while (matcher.find()) {
                BusinessRule rule = createRuleFromMatch(pattern, matcher, paragraph, ontologyId);
                if (rule != null) {
                    rules.add(rule);
                }
            }
        }

        return rules;
    }

    /**
     * 从匹配结果创建规则
     */
    private BusinessRule createRuleFromMatch(RulePattern pattern, Matcher matcher,
                                           String context, String ontologyId) {
        try {
            // 提取条件和动作
            String condition = extractCondition(pattern, matcher);
            String action = extractAction(pattern, matcher);

            // 生成规则名称
            String ruleName = generateRuleName(pattern.ruleType, condition);

            // 计算置信度
            Double confidence = calculateConfidence(pattern.ruleType, matcher.groupCount());

            // 构建规则对象
            BusinessRule rule = BusinessRule.builder()
                    .ontologyId(ontologyId)
                    .name(ruleName)
                    .type(BusinessRule.RuleType.valueOf(pattern.ruleType))
                    .conditionJson(buildConditionJson(condition))
                    .actionJson(buildActionJson(action))
                    .source("AUTO_EXTRACTED")
                    .confidence(confidence)
                    .status(BusinessRule.RuleStatus.DRAFT)
                    .build();

            log.debug("提取规则: {} - {}", ruleName, pattern.ruleType);
            return rule;

        } catch (Exception e) {
            log.warn("创建规则失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 提取条件
     */
    private String extractCondition(RulePattern pattern, Matcher matcher) {
        if (pattern.groupNames.contains("condition")) {
            return matcher.group(1);
        } else if (pattern.groupNames.contains("numeric_condition")) {
            String variable = matcher.group(1);
            String operator = matcher.group(2);
            String value = matcher.group(3);
            return variable + " " + operator + " " + value;
        } else if (pattern.groupNames.contains("composite_condition")) {
            String condition1 = matcher.group(1);
            String condition2 = matcher.group(2);
            return condition1 + " AND " + condition2;
        } else if (pattern.groupNames.contains("event")) {
            return matcher.group(1);
        } else if (pattern.groupNames.contains("temporal_condition")) {
            return matcher.group(1);
        }
        return "";
    }

    /**
     * 提取动作
     */
    private String extractAction(RulePattern pattern, Matcher matcher) {
        int actionGroup = 0;

        if (pattern.groupNames.contains("action")) {
            // 找出动作所在的组
            for (int i = 1; i <= matcher.groupCount(); i++) {
                if (matcher.group(i) != null && !matcher.group(i).isEmpty()) {
                    // 简单逻辑：最后一个非空组通常是动作
                    actionGroup = i;
                }
            }
        }

        return actionGroup > 0 ? matcher.group(actionGroup) : "";
    }

    /**
     * 生成规则名称
     */
    private String generateRuleName(String ruleType, String condition) {
        String shortCondition = condition.length() > 30
                ? condition.substring(0, 30) + "..."
                : condition;
        return ruleType + "_" + shortCondition.replaceAll("[^a-zA-Z0-9]", "_");
    }

    /**
     * 计算置信度
     */
    private Double calculateConfidence(String ruleType, int groupCount) {
        double baseConfidence = 0.7;

        // 根据规则类型调整置信度
        switch (ruleType) {
            case "CONDITION":
                if (groupCount >= 2) baseConfidence = 0.8;
                break;
            case "EVENT":
                baseConfidence = 0.75;
                break;
            case "TEMPORAL":
                baseConfidence = 0.7;
                break;
            case "COMPOSITE":
                if (groupCount >= 3) baseConfidence = 0.85;
                break;
        }

        return baseConfidence;
    }

    /**
     * 构建条件JSON
     */
    private String buildConditionJson(String condition) {
        Map<String, Object> conditionMap = new HashMap<>();
        conditionMap.put("type", "text");
        conditionMap.put("expression", condition);
        conditionMap.put("language", "chinese");

        try {
            // 这里可以添加更复杂的JSON构建逻辑
            return "{\"expression\": \"" + condition.replace("\"", "\\\"") + "\"}";
        } catch (Exception e) {
            return "{\"expression\": \"" + condition + "\"}";
        }
    }

    /**
     * 构建动作JSON
     */
    private String buildActionJson(String action) {
        Map<String, Object> actionMap = new HashMap<>();
        actionMap.put("type", "text");
        actionMap.put("description", action);
        actionMap.put("language", "chinese");

        try {
            return "{\"description\": \"" + action.replace("\"", "\\\"") + "\"}";
        } catch (Exception e) {
            return "{\"description\": \"" + action + "\"}";
        }
    }

    /**
     * 获取支持的规则类型
     */
    public List<String> getSupportedRuleTypes() {
        List<String> types = new ArrayList<>();
        for (RulePattern pattern : RULE_PATTERNS) {
            if (!types.contains(pattern.ruleType)) {
                types.add(pattern.ruleType);
            }
        }
        return types;
    }

    /**
     * 添加自定义规则模式
     */
    public void addRulePattern(String ruleType, String patternStr,
                              List<String> groupNames) {
        try {
            Pattern compiledPattern = Pattern.compile(patternStr);
            RULE_PATTERNS.add(new RulePattern(ruleType, compiledPattern, groupNames));
            log.info("添加规则模式: {} -> {}", ruleType, patternStr);
        } catch (Exception e) {
            log.error("无效的正则表达式: {}", patternStr, e);
            throw new BusinessException("无效的正则表达式: " + patternStr);
        }
    }

    /**
     * 规则模式定义
     */
    private static class RulePattern {
        final String ruleType;
        final Pattern pattern;
        final List<String> groupNames;

        RulePattern(String ruleType, Pattern pattern, String... groupNames) {
            this.ruleType = ruleType;
            this.pattern = pattern;
            this.groupNames = Arrays.asList(groupNames);
        }

        RulePattern(String ruleType, Pattern pattern, List<String> groupNames) {
            this.ruleType = ruleType;
            this.pattern = pattern;
            this.groupNames = groupNames;
        }
    }
}