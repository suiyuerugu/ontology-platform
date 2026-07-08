package com.ontomind.rule.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.common.exception.BusinessException;
import com.ontomind.rule.model.BusinessRule;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 规则执行引擎
 * 执行业务规则，评估条件并触发动作
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RuleEngine {

    private final ObjectMapper objectMapper;

    // 规则执行缓存
    private final Map<String, RuleExecutionCache> executionCache = new ConcurrentHashMap<>();

    /**
     * 执行单个规则
     */
    public RuleExecutionResult executeRule(BusinessRule rule, Map<String, Object> context) {
        try {
            log.debug("执行规则: {} ({})", rule.getName(), rule.getId());

            // 检查规则状态
            if (!isRuleActive(rule)) {
                return RuleExecutionResult.builder()
                        .ruleId(rule.getId())
                        .ruleName(rule.getName())
                        .executed(false)
                        .message("规则未激活")
                        .executedAt(new Date())
                        .build();
            }

            // 检查规则是否在有效期内
            if (!isRuleEffective(rule)) {
                return RuleExecutionResult.builder()
                        .ruleId(rule.getId())
                        .ruleName(rule.getName())
                        .executed(false)
                        .message("规则不在有效期内")
                        .executedAt(new Date())
                        .build();
            }

            // 评估条件
            boolean conditionMet = evaluateCondition(rule, context);

            if (conditionMet) {
                // 执行动作
                Object actionResult = executeAction(rule, context);

                // 记录执行结果
                RuleExecutionResult result = RuleExecutionResult.builder()
                        .ruleId(rule.getId())
                        .ruleName(rule.getName())
                        .executed(true)
                        .conditionMet(true)
                        .actionResult(actionResult)
                        .executedAt(new Date())
                        .context(context)
                        .build();

                // 更新缓存
                updateExecutionCache(rule.getId(), result);

                log.info("规则执行成功: {} - 条件满足，动作已执行", rule.getName());
                return result;

            } else {
                // 条件不满足
                RuleExecutionResult result = RuleExecutionResult.builder()
                        .ruleId(rule.getId())
                        .ruleName(rule.getName())
                        .executed(true)
                        .conditionMet(false)
                        .message("条件不满足")
                        .executedAt(new Date())
                        .context(context)
                        .build();

                log.debug("规则条件不满足: {}", rule.getName());
                return result;
            }

        } catch (Exception e) {
            log.error("规则执行失败: {}", rule.getName(), e);
            return RuleExecutionResult.builder()
                    .ruleId(rule.getId())
                    .ruleName(rule.getName())
                    .executed(false)
                    .errorMessage("执行失败: " + e.getMessage())
                    .executedAt(new Date())
                    .context(context)
                    .build();
        }
    }

    /**
     * 批量执行规则
     */
    public List<RuleExecutionResult> executeRules(List<BusinessRule> rules,
                                                Map<String, Object> context) {
        List<RuleExecutionResult> results = new ArrayList<>();

        // 按优先级排序
        List<BusinessRule> sortedRules = sortRulesByPriority(rules);

        for (BusinessRule rule : sortedRules) {
            RuleExecutionResult result = executeRule(rule, context);
            results.add(result);

            // 如果规则执行成功且设置了停止后续执行，则中断
            if (result.isExecuted() && result.isConditionMet() &&
                    shouldStopAfterExecution(rule)) {
                log.debug("规则设置了停止后续执行: {}", rule.getName());
                break;
            }
        }

        return results;
    }

    /**
     * 执行规则链（前一个规则的结果作为下一个规则的上下文）
     */
    public RuleChainExecutionResult executeRuleChain(List<BusinessRule> rules,
                                                   Map<String, Object> initialContext) {
        List<RuleExecutionResult> chainResults = new ArrayList<>();
        Map<String, Object> currentContext = new HashMap<>(initialContext);
        boolean chainBroken = false;

        for (BusinessRule rule : rules) {
            RuleExecutionResult result = executeRule(rule, currentContext);
            chainResults.add(result);

            if (result.isExecuted() && result.isConditionMet()) {
                // 将动作结果添加到上下文
                if (result.getActionResult() != null) {
                    currentContext.put("previous_action_result", result.getActionResult());
                    currentContext.put("last_executed_rule", rule.getId());
                }
            } else {
                // 规则未执行或条件不满足，链可能中断
                chainBroken = true;
                if (shouldBreakChainOnFailure(rule)) {
                    log.debug("规则链在规则 {} 处中断", rule.getName());
                    break;
                }
            }
        }

        return RuleChainExecutionResult.builder()
                .results(chainResults)
                .finalContext(currentContext)
                .chainBroken(chainBroken)
                .totalRules(rules.size())
                .executedRules(chainResults.size())
                .executedAt(new Date())
                .build();
    }

    /**
     * 检查规则是否激活
     */
    private boolean isRuleActive(BusinessRule rule) {
        return rule.getStatus() == BusinessRule.RuleStatus.ACTIVE;
    }

    /**
     * 检查规则是否在有效期内
     */
    private boolean isRuleEffective(BusinessRule rule) {
        LocalDateTime now = LocalDateTime.now();

        if (rule.getEffectiveFrom() != null && now.isBefore(rule.getEffectiveFrom())) {
            return false;
        }

        if (rule.getEffectiveUntil() != null && now.isAfter(rule.getEffectiveUntil())) {
            return false;
        }

        return true;
    }

    /**
     * 评估规则条件
     */
    private boolean evaluateCondition(BusinessRule rule, Map<String, Object> context) {
        try {
            // 解析条件JSON
            Map<String, Object> condition = objectMapper.readValue(
                    rule.getConditionJson(), Map.class);

            String conditionType = (String) condition.get("type");
            String expression = (String) condition.get("expression");

            if (expression == null) {
                log.warn("规则条件缺少表达式: {}", rule.getName());
                return false;
            }

            // 根据条件类型使用不同的评估方法
            boolean result;
            if ("text".equals(conditionType)) {
                result = evaluateTextCondition(expression, context);
            } else if ("numeric".equals(conditionType)) {
                result = evaluateNumericCondition(expression, context);
            } else if ("temporal".equals(conditionType)) {
                result = evaluateTemporalCondition(expression, context);
            } else if ("composite".equals(conditionType)) {
                result = evaluateCompositeCondition(expression, context);
            } else {
                // 默认使用文本条件评估
                result = evaluateTextCondition(expression, context);
            }

            // 应用置信度
            if (rule.getConfidence() != null && rule.getConfidence() < 1.0) {
                // 置信度影响：低置信度规则需要更严格的评估
                double confidenceFactor = rule.getConfidence();
                // 简单实现：随机模拟置信度影响
                if (confidenceFactor < 0.7 && result) {
                    Random random = new Random();
                    if (random.nextDouble() > confidenceFactor) {
                        log.debug("规则置信度影响: {} (置信度: {})", rule.getName(), confidenceFactor);
                        return false;
                    }
                }
            }

            return result;

        } catch (Exception e) {
            log.error("评估规则条件失败: {}", rule.getName(), e);
            return false;
        }
    }

    /**
     * 评估文本条件
     */
    private boolean evaluateTextCondition(String expression, Map<String, Object> context) {
        // 简单实现：检查表达式是否包含上下文中的关键词
        String normalizedExpr = expression.toLowerCase();

        // 替换上下文变量
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();

            if (value != null) {
                String placeholder = "\\$\\{" + key + "\\}";
                String replacement = value.toString();
                normalizedExpr = normalizedExpr.replaceAll(placeholder, replacement);
            }
        }

        // 简单的逻辑评估
        return evaluateSimpleLogic(normalizedExpr, context);
    }

    /**
     * 评估数值条件
     */
    private boolean evaluateNumericCondition(String expression, Map<String, Object> context) {
        try {
            // 提取变量名、操作符和值
            Pattern pattern = Pattern.compile("([a-zA-Z_][a-zA-Z0-9_]*)\\s*([><]=?|==|!=)\\s*([0-9.]+)");
            Matcher matcher = pattern.matcher(expression);

            if (matcher.find()) {
                String variable = matcher.group(1);
                String operator = matcher.group(2);
                String valueStr = matcher.group(3);

                // 从上下文中获取变量值
                Object variableValue = context.get(variable);
                if (variableValue == null) {
                    log.debug("变量未找到: {}", variable);
                    return false;
                }

                double variableNum;
                double compareNum = Double.parseDouble(valueStr);

                try {
                    variableNum = Double.parseDouble(variableValue.toString());
                } catch (NumberFormatException e) {
                    log.debug("变量不是数值: {}", variable);
                    return false;
                }

                // 执行比较
                switch (operator) {
                    case ">": return variableNum > compareNum;
                    case ">=": return variableNum >= compareNum;
                    case "<": return variableNum < compareNum;
                    case "<=": return variableNum <= compareNum;
                    case "==": return Math.abs(variableNum - compareNum) < 0.0001;
                    case "!=": return Math.abs(variableNum - compareNum) > 0.0001;
                    default: return false;
                }
            }

            // 如果没有匹配到模式，回退到文本条件评估
            return evaluateTextCondition(expression, context);

        } catch (Exception e) {
            log.error("评估数值条件失败: {}", expression, e);
            return false;
        }
    }

    /**
     * 评估时序条件
     */
    private boolean evaluateTemporalCondition(String expression, Map<String, Object> context) {
        try {
            LocalDateTime now = LocalDateTime.now();

            // 检查时间表达式
            if (expression.contains("当前时间")) {
                // 简单实现：总是返回true（模拟时间条件）
                return true;
            }

            // 检查是否包含特定时间关键词
            if (expression.contains("工作时间") || expression.contains("工作日")) {
                // 检查是否是工作日和工作时间
                int hour = now.getHour();
                int dayOfWeek = now.getDayOfWeek().getValue(); // 1=Monday, 7=Sunday
                return dayOfWeek >= 1 && dayOfWeek <= 5 && hour >= 9 && hour <= 17;
            }

            // 默认回退到文本条件
            return evaluateTextCondition(expression, context);

        } catch (Exception e) {
            log.error("评估时序条件失败: {}", expression, e);
            return false;
        }
    }

    /**
     * 评估组合条件
     */
    private boolean evaluateCompositeCondition(String expression, Map<String, Object> context) {
        try {
            // 简单的组合条件解析：支持AND和OR
            String[] parts = expression.split("(并且|而且|同时|AND|and)");
            if (parts.length > 1) {
                // AND逻辑：所有部分都必须为真
                for (String part : parts) {
                    if (!evaluateTextCondition(part.trim(), context)) {
                        return false;
                    }
                }
                return true;
            }

            parts = expression.split("(或者|要么|OR|or)");
            if (parts.length > 1) {
                // OR逻辑：至少一个部分为真
                for (String part : parts) {
                    if (evaluateTextCondition(part.trim(), context)) {
                        return true;
                    }
                }
                return false;
            }

            // 默认回退到文本条件
            return evaluateTextCondition(expression, context);

        } catch (Exception e) {
            log.error("评估组合条件失败: {}", expression, e);
            return false;
        }
    }

    /**
     * 评估简单逻辑
     */
    private boolean evaluateSimpleLogic(String expression, Map<String, Object> context) {
        // 简单实现：检查是否包含否定词或肯定词
        expression = expression.toLowerCase().trim();

        // 处理否定
        boolean negated = false;
        if (expression.startsWith("不") || expression.startsWith("非") ||
                expression.startsWith("!") || expression.contains(" not ")) {
            negated = true;
            // 移除否定词
            expression = expression.replaceAll("^(不|非|!)|\\s+not\\s+", "");
        }

        // 检查表达式是否包含上下文中的值
        boolean containsContextValue = false;
        for (Object value : context.values()) {
            if (value != null && expression.contains(value.toString().toLowerCase())) {
                containsContextValue = true;
                break;
            }
        }

        // 检查常见的关键词
        boolean result = false;
        if (expression.contains("包含") || expression.contains("包括")) {
            // 检查是否包含特定值
            String[] parts = expression.split("包含|包括");
            if (parts.length > 1) {
                String searchValue = parts[1].trim();
                for (Object value : context.values()) {
                    if (value != null && value.toString().toLowerCase().contains(searchValue)) {
                        result = true;
                        break;
                    }
                }
            }
        } else if (expression.contains("等于") || expression.contains("==")) {
            // 检查是否等于特定值
            String[] parts = expression.split("等于|==");
            if (parts.length > 1) {
                String searchValue = parts[1].trim();
                for (Object value : context.values()) {
                    if (value != null && value.toString().equalsIgnoreCase(searchValue)) {
                        result = true;
                        break;
                    }
                }
            }
        } else {
            // 默认：如果表达式不为空且包含上下文值，则为真
            result = !expression.isEmpty() && containsContextValue;
        }

        return negated ? !result : result;
    }

    /**
     * 执行规则动作
     */
    private Object executeAction(BusinessRule rule, Map<String, Object> context) {
        try {
            // 解析动作JSON
            Map<String, Object> action = objectMapper.readValue(
                    rule.getActionJson(), Map.class);

            String actionType = (String) action.get("type");
            String description = (String) action.get("description");

            if (description == null) {
                log.warn("规则动作缺少描述: {}", rule.getName());
                return null;
            }

            // 根据动作类型执行不同的动作
            Object result = null;
            if ("notification".equals(actionType)) {
                result = executeNotificationAction(description, context);
            } else if ("data_update".equals(actionType)) {
                result = executeDataUpdateAction(description, context);
            } else if ("workflow".equals(actionType)) {
                result = executeWorkflowAction(description, context);
            } else {
                // 默认动作：记录日志
                result = executeDefaultAction(description, context);
            }

            log.info("规则动作执行完成: {} - {}", rule.getName(), description);
            return result;

        } catch (Exception e) {
            log.error("执行规则动作失败: {}", rule.getName(), e);
            throw new BusinessException("执行规则动作失败: " + e.getMessage());
        }
    }

    /**
     * 执行通知动作
     */
    private Object executeNotificationAction(String description, Map<String, Object> context) {
        // 模拟发送通知
        String message = replaceVariables(description, context);
        log.info("发送通知: {}", message);
        return Map.of("type", "notification", "message", message, "sent", true);
    }

    /**
     * 执行数据更新动作
     */
    private Object executeDataUpdateAction(String description, Map<String, Object> context) {
        // 模拟数据更新
        String operation = replaceVariables(description, context);
        log.info("执行数据更新: {}", operation);
        return Map.of("type", "data_update", "operation", operation, "success", true);
    }

    /**
     * 执行工作流动作
     */
    private Object executeWorkflowAction(String description, Map<String, Object> context) {
        // 模拟工作流触发
        String workflow = replaceVariables(description, context);
        log.info("触发工作流: {}", workflow);
        return Map.of("type", "workflow", "name", workflow, "triggered", true);
    }

    /**
     * 执行默认动作
     */
    private Object executeDefaultAction(String description, Map<String, Object> context) {
        // 默认动作：记录日志
        String message = replaceVariables(description, context);
        log.info("规则动作: {}", message);
        return Map.of("type", "log", "message", message, "logged", true);
    }

    /**
     * 替换变量
     */
    private String replaceVariables(String text, Map<String, Object> context) {
        String result = text;
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value != null) {
                result = result.replace("${" + key + "}", value.toString());
            }
        }
        return result;
    }

    /**
     * 按优先级排序规则
     */
    private List<BusinessRule> sortRulesByPriority(List<BusinessRule> rules) {
        List<BusinessRule> sorted = new ArrayList<>(rules);
        sorted.sort((r1, r2) -> {
            // 按优先级排序：CRITICAL > HIGH > MEDIUM > LOW
            BusinessRule.RulePriority p1 = r1.getPriority();
            BusinessRule.RulePriority p2 = r2.getPriority();

            if (p1 == p2) {
                // 相同优先级按置信度排序
                Double c1 = r1.getConfidence();
                Double c2 = r2.getConfidence();
                if (c1 != null && c2 != null) {
                    return c2.compareTo(c1); // 降序：高置信度优先
                }
                return 0;
            }

            // 优先级比较
            return Integer.compare(getPriorityValue(p2), getPriorityValue(p1)); // 降序
        });
        return sorted;
    }

    /**
     * 获取优先级数值
     */
    private int getPriorityValue(BusinessRule.RulePriority priority) {
        switch (priority) {
            case CRITICAL: return 4;
            case HIGH: return 3;
            case MEDIUM: return 2;
            case LOW: return 1;
            default: return 0;
        }
    }

    /**
     * 检查规则是否应该在执行后停止后续规则
     */
    private boolean shouldStopAfterExecution(BusinessRule rule) {
        // 简单实现：高优先级规则可能停止后续执行
        return rule.getPriority() == BusinessRule.RulePriority.CRITICAL;
    }

    /**
     * 检查规则链是否应该在失败时中断
     */
    private boolean shouldBreakChainOnFailure(BusinessRule rule) {
        // 简单实现：高优先级规则失败时中断链
        return rule.getPriority() == BusinessRule.RulePriority.CRITICAL ||
                rule.getPriority() == BusinessRule.RulePriority.HIGH;
    }

    /**
     * 更新执行缓存
     */
    private void updateExecutionCache(String ruleId, RuleExecutionResult result) {
        RuleExecutionCache cache = executionCache.get(ruleId);
        if (cache == null) {
            cache = new RuleExecutionCache();
            executionCache.put(ruleId, cache);
        }
        cache.addExecution(result);
    }

    /**
     * 获取规则执行统计
     */
    public RuleExecutionStats getRuleStats(String ruleId) {
        RuleExecutionCache cache = executionCache.get(ruleId);
        if (cache == null) {
            return RuleExecutionStats.builder()
                    .ruleId(ruleId)
                    .totalExecutions(0)
                    .successfulExecutions(0)
                    .conditionMetCount(0)
                    .build();
        }
        return cache.getStats();
    }

    /**
     * 清除规则缓存
     */
    public void clearCache(String ruleId) {
        executionCache.remove(ruleId);
        log.debug("清除规则缓存: {}", ruleId);
    }

    /**
     * 规则执行结果
     */
    @Data
    @Builder
    public static class RuleExecutionResult {
        private String ruleId;
        private String ruleName;
        private boolean executed;
        private boolean conditionMet;
        private Object actionResult;
        private String message;
        private String errorMessage;
        private Map<String, Object> context;
        private Date executedAt;
    }

    /**
     * 规则链执行结果
     */
    @Data
    @Builder
    public static class RuleChainExecutionResult {
        private List<RuleExecutionResult> results;
        private Map<String, Object> finalContext;
        private boolean chainBroken;
        private int totalRules;
        private int executedRules;
        private Date executedAt;
    }

    /**
     * 规则执行统计
     */
    @Data
    @Builder
    public static class RuleExecutionStats {
        private String ruleId;
        private int totalExecutions;
        private int successfulExecutions;
        private int conditionMetCount;
        private double successRate;
        private double conditionMetRate;
        private Date lastExecutedAt;
    }

    /**
     * 规则执行缓存
     */
    private static class RuleExecutionCache {
        private static final int MAX_EXECUTIONS = 200;
        private final List<RuleExecutionResult> executions = new ArrayList<>();
        private RuleExecutionStats stats;

        void addExecution(RuleExecutionResult result) {
            if (executions.size() >= MAX_EXECUTIONS) {
                executions.remove(0); // 淘汰最旧记录
            }
            executions.add(result);
            updateStats();
        }

        void updateStats() {
            int total = executions.size();
            int successful = 0;
            int conditionMet = 0;
            Date lastExecuted = null;

            for (RuleExecutionResult exec : executions) {
                if (exec.isExecuted()) {
                    successful++;
                }
                if (exec.isConditionMet()) {
                    conditionMet++;
                }
                if (lastExecuted == null || exec.getExecutedAt().after(lastExecuted)) {
                    lastExecuted = exec.getExecutedAt();
                }
            }

            stats = RuleExecutionStats.builder()
                    .totalExecutions(total)
                    .successfulExecutions(successful)
                    .conditionMetCount(conditionMet)
                    .successRate(total > 0 ? (double) successful / total : 0.0)
                    .conditionMetRate(total > 0 ? (double) conditionMet / total : 0.0)
                    .lastExecutedAt(lastExecuted)
                    .build();
        }

        RuleExecutionStats getStats() {
            if (stats == null) {
                updateStats();
            }
            return stats;
        }
    }
}