package com.ontomind.rule.extraction;

import com.ontomind.rule.model.BusinessRule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class RuleExtractorTest {

    @Autowired
    private RuleExtractor ruleExtractor;

    @Test
    void testExtractRulesFromText() {
        String text = "如果用户年龄大于18则允许访问系统。当系统故障事件发生时执行报警通知。";
        String ontologyId = "test-ontology-1";

        List<BusinessRule> rules = ruleExtractor.extractRulesFromText(text, ontologyId);

        assertNotNull(rules);
        assertFalse(rules.isEmpty());
        assertEquals(2, rules.size());

        // 验证第一个规则
        BusinessRule rule1 = rules.get(0);
        assertEquals("CONDITION", rule1.getType().toString());
        assertEquals("test-ontology-1", rule1.getOntologyId());
        assertNotNull(rule1.getConditionJson());
        assertNotNull(rule1.getActionJson());
        assertEquals("AUTO_EXTRACTED", rule1.getSource());
        assertTrue(rule1.getConfidence() > 0.5);

        // 验证第二个规则
        BusinessRule rule2 = rules.get(1);
        assertEquals("EVENT", rule2.getType().toString());
    }

    @Test
    void testExtractConditionRule() {
        String text = "如果温度大于30度则启动空调";
        String ontologyId = "test-ontology-2";

        List<BusinessRule> rules = ruleExtractor.extractRulesFromText(text, ontologyId);

        assertFalse(rules.isEmpty());
        BusinessRule rule = rules.get(0);
        assertEquals("CONDITION", rule.getType().toString());
        assertTrue(rule.getName().contains("CONDITION"));
    }

    @Test
    void testExtractEventRule() {
        String text = "当火灾事件发生时执行疏散流程";
        String ontologyId = "test-ontology-3";

        List<BusinessRule> rules = ruleExtractor.extractRulesFromText(text, ontologyId);

        assertFalse(rules.isEmpty());
        BusinessRule rule = rules.get(0);
        assertEquals("EVENT", rule.getType().toString());
    }

    @Test
    void testExtractTemporalRule() {
        String text = "在每天9点执行数据备份";
        String ontologyId = "test-ontology-4";

        List<BusinessRule> rules = ruleExtractor.extractRulesFromText(text, ontologyId);

        assertFalse(rules.isEmpty());
        BusinessRule rule = rules.get(0);
        assertEquals("TEMPORAL", rule.getType().toString());
    }

    @Test
    void testExtractCompositeRule() {
        String text = "如果用户是VIP并且余额大于1000则提供专属服务";
        String ontologyId = "test-ontology-5";

        List<BusinessRule> rules = ruleExtractor.extractRulesFromText(text, ontologyId);

        assertFalse(rules.isEmpty());
        BusinessRule rule = rules.get(0);
        assertEquals("COMPOSITE", rule.getType().toString());
    }

    @Test
    void testEmptyText() {
        String text = "";
        String ontologyId = "test-ontology-6";

        List<BusinessRule> rules = ruleExtractor.extractRulesFromText(text, ontologyId);

        assertNotNull(rules);
        assertTrue(rules.isEmpty());
    }

    @Test
    void testGetSupportedRuleTypes() {
        List<String> supportedTypes = ruleExtractor.getSupportedRuleTypes();

        assertNotNull(supportedTypes);
        assertFalse(supportedTypes.isEmpty());
        assertTrue(supportedTypes.contains("CONDITION"));
        assertTrue(supportedTypes.contains("EVENT"));
        assertTrue(supportedTypes.contains("TEMPORAL"));
        assertTrue(supportedTypes.contains("COMPOSITE"));
    }
}