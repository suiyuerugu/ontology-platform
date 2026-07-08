package com.ontomind.rule.engine;

import com.ontomind.rule.model.BusinessRule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class RuleEngineTest {

    @Autowired
    private RuleEngine ruleEngine;

    @Test
    void testExecuteRuleConditionMet() {
        BusinessRule rule = createTestRule("test-rule-1", BusinessRule.RuleStatus.ACTIVE);

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 35);
        context.put("用户", "VIP用户");

        RuleEngine.RuleExecutionResult result = ruleEngine.executeRule(rule, context);

        assertNotNull(result);
        assertTrue(result.isExecuted());
        assertTrue(result.isConditionMet());
        assertNotNull(result.getActionResult());
        assertNull(result.getErrorMessage());
    }

    @Test
    void testExecuteRuleConditionNotMet() {
        BusinessRule rule = createTestRule("test-rule-2", BusinessRule.RuleStatus.ACTIVE);

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 25);  // 不满足条件（小于30）
        context.put("用户", "普通用户");

        RuleEngine.RuleExecutionResult result = ruleEngine.executeRule(rule, context);

        assertNotNull(result);
        assertTrue(result.isExecuted());
        assertFalse(result.isConditionMet());
        assertEquals("条件不满足", result.getMessage());
    }

    @Test
    void testExecuteRuleNotActive() {
        BusinessRule rule = createTestRule("test-rule-3", BusinessRule.RuleStatus.DRAFT);

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 35);

        RuleEngine.RuleExecutionResult result = ruleEngine.executeRule(rule, context);

        assertNotNull(result);
        assertFalse(result.isExecuted());
        assertEquals("规则未激活", result.getMessage());
    }

    @Test
    void testExecuteRuleOutsideEffectivePeriod() {
        BusinessRule rule = BusinessRule.builder()
                .id("test-rule-4")
                .ontologyId("test-ontology")
                .name("过期规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"如果温度大于30度\"}")
                .actionJson("{\"description\": \"启动空调\"}")
                .status(BusinessRule.RuleStatus.ACTIVE)
                .effectiveFrom(LocalDateTime.now().minusDays(10))
                .effectiveUntil(LocalDateTime.now().minusDays(5))  // 已过期
                .build();

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 35);

        RuleEngine.RuleExecutionResult result = ruleEngine.executeRule(rule, context);

        assertNotNull(result);
        assertFalse(result.isExecuted());
        assertEquals("规则不在有效期内", result.getMessage());
    }

    @Test
    void testExecuteRulesBatch() {
        BusinessRule rule1 = createTestRule("test-rule-5", BusinessRule.RuleStatus.ACTIVE);
        BusinessRule rule2 = createTestRule("test-rule-6", BusinessRule.RuleStatus.ACTIVE);
        rule2.setPriority(BusinessRule.RulePriority.HIGH);

        List<BusinessRule> rules = Arrays.asList(rule1, rule2);

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 35);
        context.put("用户", "VIP用户");

        List<RuleEngine.RuleExecutionResult> results = ruleEngine.executeRules(rules, context);

        assertNotNull(results);
        assertEquals(2, results.size());

        // 规则应按优先级排序：rule2（HIGH）优先于rule1（MEDIUM）
        assertEquals("test-rule-6", results.get(0).getRuleId());
        assertEquals("test-rule-5", results.get(1).getRuleId());

        assertTrue(results.get(0).isExecuted());
        assertTrue(results.get(1).isExecuted());
    }

    @Test
    void testExecuteRuleChain() {
        BusinessRule rule1 = createTestRule("test-rule-7", BusinessRule.RuleStatus.ACTIVE);
        BusinessRule rule2 = createTestRule("test-rule-8", BusinessRule.RuleStatus.ACTIVE);

        List<BusinessRule> rules = Arrays.asList(rule1, rule2);

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 35);
        context.put("用户", "VIP用户");

        RuleEngine.RuleChainExecutionResult chainResult = ruleEngine.executeRuleChain(rules, context);

        assertNotNull(chainResult);
        assertNotNull(chainResult.getResults());
        assertEquals(2, chainResult.getResults().size());
        assertNotNull(chainResult.getFinalContext());
        assertEquals(2, chainResult.getExecutedRules());
        assertFalse(chainResult.isChainBroken());

        // 验证第一个规则的动作结果被添加到上下文
        assertTrue(chainResult.getFinalContext().containsKey("previous_action_result"));
    }

    @Test
    void testExecuteRuleChainWithBreak() {
        BusinessRule rule1 = createTestRule("test-rule-9", BusinessRule.RuleStatus.ACTIVE);
        rule1.setPriority(BusinessRule.RulePriority.CRITICAL);

        BusinessRule rule2 = createTestRule("test-rule-10", BusinessRule.RuleStatus.DRAFT);  // 未激活

        List<BusinessRule> rules = Arrays.asList(rule1, rule2);

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 25);  // 不满足条件

        RuleEngine.RuleChainExecutionResult chainResult = ruleEngine.executeRuleChain(rules, context);

        assertNotNull(chainResult);
        // 由于rule1条件不满足且是CRITICAL优先级，链应该中断
        assertTrue(chainResult.isChainBroken());
    }

    @Test
    void testExecuteRuleWithNumericCondition() {
        BusinessRule rule = BusinessRule.builder()
                .id("test-rule-11")
                .ontologyId("test-ontology")
                .name("数值条件规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"type\": \"numeric\", \"expression\": \"温度 > 30\"}")
                .actionJson("{\"description\": \"启动空调\"}")
                .status(BusinessRule.RuleStatus.ACTIVE)
                .build();

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 35);

        RuleEngine.RuleExecutionResult result = ruleEngine.executeRule(rule, context);

        assertNotNull(result);
        assertTrue(result.isExecuted());
        assertTrue(result.isConditionMet());
    }

    @Test
    void testExecuteRuleWithTemporalCondition() {
        BusinessRule rule = BusinessRule.builder()
                .id("test-rule-12")
                .ontologyId("test-ontology")
                .name("时序条件规则")
                .type(BusinessRule.RuleType.TEMPORAL)
                .conditionJson("{\"type\": \"temporal\", \"expression\": \"工作时间\"}")
                .actionJson("{\"description\": \"允许访问\"}")
                .status(BusinessRule.RuleStatus.ACTIVE)
                .build();

        Map<String, Object> context = new HashMap<>();

        RuleEngine.RuleExecutionResult result = ruleEngine.executeRule(rule, context);

        assertNotNull(result);
        assertTrue(result.isExecuted());
        // 根据当前时间，条件可能满足也可能不满足
        // 只验证执行过程正常
    }

    @Test
    void testExecuteRuleWithCompositeCondition() {
        BusinessRule rule = BusinessRule.builder()
                .id("test-rule-13")
                .ontologyId("test-ontology")
                .name("组合条件规则")
                .type(BusinessRule.RuleType.COMPOSITE)
                .conditionJson("{\"type\": \"composite\", \"expression\": \"用户是VIP并且余额大于1000\"}")
                .actionJson("{\"description\": \"提供专属服务\"}")
                .status(BusinessRule.RuleStatus.ACTIVE)
                .build();

        Map<String, Object> context = new HashMap<>();
        context.put("用户", "VIP用户");
        context.put("余额", "1500");

        RuleEngine.RuleExecutionResult result = ruleEngine.executeRule(rule, context);

        assertNotNull(result);
        assertTrue(result.isExecuted());
        assertTrue(result.isConditionMet());
    }

    @Test
    void testExecuteRuleWithLowConfidence() {
        BusinessRule rule = createTestRule("test-rule-14", BusinessRule.RuleStatus.ACTIVE);
        rule.setConfidence(0.3);  // 低置信度

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 35);
        context.put("用户", "VIP用户");

        RuleEngine.RuleExecutionResult result = ruleEngine.executeRule(rule, context);

        assertNotNull(result);
        assertTrue(result.isExecuted());
        // 低置信度可能影响结果，但至少执行了
    }

    @Test
    void testGetRuleStats() {
        BusinessRule rule = createTestRule("test-rule-15", BusinessRule.RuleStatus.ACTIVE);

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 35);

        // 执行规则多次
        ruleEngine.executeRule(rule, context);
        ruleEngine.executeRule(rule, context);

        RuleEngine.RuleExecutionStats stats = ruleEngine.getRuleStats(rule.getId());

        assertNotNull(stats);
        assertEquals(rule.getId(), stats.getRuleId());
        assertTrue(stats.getTotalExecutions() >= 2);
        assertTrue(stats.getSuccessRate() >= 0.0);
    }

    @Test
    void testClearCache() {
        BusinessRule rule = createTestRule("test-rule-16", BusinessRule.RuleStatus.ACTIVE);

        Map<String, Object> context = new HashMap<>();
        context.put("温度", 35);

        ruleEngine.executeRule(rule, context);

        // 清除缓存
        ruleEngine.clearCache(rule.getId());

        RuleEngine.RuleExecutionStats stats = ruleEngine.getRuleStats(rule.getId());
        assertNotNull(stats);
        // 清除后，统计应该重置或为空
    }

    private BusinessRule createTestRule(String id, BusinessRule.RuleStatus status) {
        return BusinessRule.builder()
                .id(id)
                .ontologyId("test-ontology")
                .name("测试规则")
                .type(BusinessRule.RuleType.CONDITION)
                .priority(BusinessRule.RulePriority.MEDIUM)
                .conditionJson("{\"type\": \"text\", \"expression\": \"如果温度大于30度\"}")
                .actionJson("{\"type\": \"notification\", \"description\": \"启动空调\"}")
                .source("TEST")
                .confidence(0.9)
                .status(status)
                .build();
    }
}