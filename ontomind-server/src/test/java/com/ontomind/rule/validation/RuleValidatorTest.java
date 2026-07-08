package com.ontomind.rule.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.rule.model.BusinessRule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class RuleValidatorTest {

    @Autowired
    private RuleValidator ruleValidator;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void testValidateValidConditionRule() throws Exception {
        BusinessRule rule = BusinessRule.builder()
                .ontologyId("test-ontology-1")
                .name("有效条件规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"type\": \"text\", \"expression\": \"如果温度大于30度\"}")
                .actionJson("{\"type\": \"notification\", \"description\": \"启动空调\"}")
                .source("MANUAL")
                .confidence(0.9)
                .status(BusinessRule.RuleStatus.ACTIVE)
                .build();

        RuleValidator.ValidationResult result = ruleValidator.validateRule(rule);

        assertNotNull(result);
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    void testValidateRuleMissingName() throws Exception {
        BusinessRule rule = BusinessRule.builder()
                .ontologyId("test-ontology-2")
                .name("")  // 空名称
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"条件\"}")
                .actionJson("{\"description\": \"动作\"}")
                .build();

        RuleValidator.ValidationResult result = ruleValidator.validateRule(rule);

        assertNotNull(result);
        assertFalse(result.isValid());
        assertFalse(result.getErrors().isEmpty());
        assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("名称")));
    }

    @Test
    void testValidateRuleInvalidConditionJson() throws Exception {
        BusinessRule rule = BusinessRule.builder()
                .ontologyId("test-ontology-3")
                .name("无效JSON规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{这不是有效的JSON}")  // 无效JSON
                .actionJson("{\"description\": \"动作\"}")
                .build();

        RuleValidator.ValidationResult result = ruleValidator.validateRule(rule);

        assertNotNull(result);
        assertFalse(result.isValid());
        assertFalse(result.getErrors().isEmpty());
        assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("JSON格式")));
    }

    @Test
    void testValidateRuleInvalidConfidence() throws Exception {
        BusinessRule rule = BusinessRule.builder()
                .ontologyId("test-ontology-4")
                .name("无效置信度规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"条件\"}")
                .actionJson("{\"description\": \"动作\"}")
                .confidence(1.5)  // 大于1.0
                .build();

        RuleValidator.ValidationResult result = ruleValidator.validateRule(rule);

        assertNotNull(result);
        assertFalse(result.isValid());
        assertFalse(result.getErrors().isEmpty());
        assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("置信度")));
    }

    @Test
    void testValidateRuleEffectiveDateConflict() throws Exception {
        BusinessRule rule = BusinessRule.builder()
                .ontologyId("test-ontology-5")
                .name("日期冲突规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"条件\"}")
                .actionJson("{\"description\": \"动作\"}")
                .effectiveFrom(LocalDateTime.now().plusDays(10))
                .effectiveUntil(LocalDateTime.now().plusDays(5))  // 结束早于开始
                .build();

        RuleValidator.ValidationResult result = ruleValidator.validateRule(rule);

        assertNotNull(result);
        assertFalse(result.isValid());
        assertFalse(result.getErrors().isEmpty());
        assertTrue(result.getErrors().stream().anyMatch(e -> e.contains("生效时间")));
    }

    @Test
    void testValidateRuleWithWarnings() throws Exception {
        BusinessRule rule = BusinessRule.builder()
                .ontologyId("test-ontology-6")
                .name("低置信度规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"条件\"}")
                .actionJson("{\"description\": \"动作\"}")
                .confidence(0.3)  // 低置信度
                .source("AUTO_EXTRACTED")
                .build();

        RuleValidator.ValidationResult result = ruleValidator.validateRule(rule);

        assertNotNull(result);
        assertTrue(result.isValid());  // 应该有效，但有警告
        assertFalse(result.getWarnings().isEmpty());
        assertTrue(result.getWarnings().stream().anyMatch(w -> w.contains("置信度较低")));
    }

    @Test
    void testBatchValidateRules() throws Exception {
        BusinessRule rule1 = BusinessRule.builder()
                .ontologyId("test-ontology-7")
                .name("规则1")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"条件1\"}")
                .actionJson("{\"description\": \"动作1\"}")
                .build();

        BusinessRule rule2 = BusinessRule.builder()
                .ontologyId("test-ontology-7")
                .name("规则2")
                .type(BusinessRule.RuleType.EVENT)
                .conditionJson("{\"expression\": \"事件条件\"}")
                .actionJson("{\"description\": \"事件动作\"}")
                .build();

        List<BusinessRule> rules = Arrays.asList(rule1, rule2);
        List<RuleValidator.ValidationResult> results = ruleValidator.validateRules(rules);

        assertNotNull(results);
        assertEquals(2, results.size());
        assertTrue(results.get(0).isValid());
        assertTrue(results.get(1).isValid());
    }

    @Test
    void testDetectConflicts() throws Exception {
        BusinessRule rule1 = BusinessRule.builder()
                .ontologyId("test-ontology-8")
                .name("允许规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"用户是VIP\"}")
                .actionJson("{\"description\": \"允许访问\"}")
                .build();

        BusinessRule rule2 = BusinessRule.builder()
                .ontologyId("test-ontology-8")
                .name("禁止规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"用户是VIP\"}")
                .actionJson("{\"description\": \"禁止访问\"}")
                .build();

        List<BusinessRule> rules = Arrays.asList(rule1, rule2);
        RuleValidator.ConflictDetectionResult result = ruleValidator.detectConflicts(rules);

        assertNotNull(result);
        assertFalse(result.getConflicts().isEmpty());
        assertTrue(result.getConflictCount() > 0);
        assertTrue(result.getConflicts().stream().anyMatch(c -> c.contains("冲突")));
    }

    @Test
    void testDetectNoConflicts() throws Exception {
        BusinessRule rule1 = BusinessRule.builder()
                .ontologyId("test-ontology-9")
                .name("规则A")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"条件A\"}")
                .actionJson("{\"description\": \"动作A\"}")
                .build();

        BusinessRule rule2 = BusinessRule.builder()
                .ontologyId("test-ontology-9")
                .name("规则B")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"条件B\"}")
                .actionJson("{\"description\": \"动作B\"}")
                .build();

        List<BusinessRule> rules = Arrays.asList(rule1, rule2);
        RuleValidator.ConflictDetectionResult result = ruleValidator.detectConflicts(rules);

        assertNotNull(result);
        assertTrue(result.getConflicts().isEmpty());
        assertEquals(0, result.getConflictCount());
    }

    @Test
    void testValidateEventRule() throws Exception {
        BusinessRule rule = BusinessRule.builder()
                .ontologyId("test-ontology-10")
                .name("事件规则")
                .type(BusinessRule.RuleType.EVENT)
                .conditionJson("{\"expression\": \"系统故障事件发生\"}")
                .actionJson("{\"description\": \"发送报警\"}")
                .build();

        RuleValidator.ValidationResult result = ruleValidator.validateRule(rule);

        assertNotNull(result);
        assertTrue(result.isValid());
    }

    @Test
    void testValidateTemporalRule() throws Exception {
        BusinessRule rule = BusinessRule.builder()
                .ontologyId("test-ontology-11")
                .name("时序规则")
                .type(BusinessRule.RuleType.TEMPORAL)
                .conditionJson("{\"expression\": \"每天9点\"}")
                .actionJson("{\"description\": \"执行备份\"}")
                .build();

        RuleValidator.ValidationResult result = ruleValidator.validateRule(rule);

        assertNotNull(result);
        assertTrue(result.isValid());
    }

    @Test
    void testValidateCompositeRule() throws Exception {
        BusinessRule rule = BusinessRule.builder()
                .ontologyId("test-ontology-12")
                .name("组合规则")
                .type(BusinessRule.RuleType.COMPOSITE)
                .conditionJson("{\"expression\": \"条件1并且条件2\"}")
                .actionJson("{\"description\": \"组合动作\"}")
                .build();

        RuleValidator.ValidationResult result = ruleValidator.validateRule(rule);

        assertNotNull(result);
        assertTrue(result.isValid());
    }
}