package com.ontomind.rule.service;

import com.ontomind.rule.engine.RuleEngine;
import com.ontomind.rule.extraction.RuleExtractor;
import com.ontomind.rule.model.BusinessRule;
import com.ontomind.rule.repository.BusinessRuleRepository;
import com.ontomind.rule.service.impl.RuleServiceImpl;
import com.ontomind.rule.validation.RuleValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RuleServiceImplTest {

    @Mock
    private BusinessRuleRepository businessRuleRepository;

    @Mock
    private RuleExtractor ruleExtractor;

    @Mock
    private RuleValidator ruleValidator;

    @Mock
    private RuleEngine ruleEngine;

    @InjectMocks
    private RuleServiceImpl ruleService;

    private BusinessRule testRule;

    @BeforeEach
    void setUp() {
        testRule = BusinessRule.builder()
                .id("test-rule-1")
                .ontologyId("test-ontology")
                .name("测试规则")
                .type(BusinessRule.RuleType.CONDITION)
                .conditionJson("{\"expression\": \"条件\"}")
                .actionJson("{\"description\": \"动作\"}")
                .status(BusinessRule.RuleStatus.ACTIVE)
                .build();
    }

    @Test
    void testCreate() {
        when(businessRuleRepository.save(any(BusinessRule.class))).thenReturn(testRule);

        BusinessRule result = ruleService.create(testRule);

        assertNotNull(result);
        assertEquals(testRule.getId(), result.getId());
        verify(businessRuleRepository, times(1)).save(testRule);
    }

    @Test
    void testFindById() {
        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));

        BusinessRule result = ruleService.findById("test-rule-1");

        assertNotNull(result);
        assertEquals(testRule.getId(), result.getId());
    }

    @Test
    void testFindByOntologyId() {
        List<BusinessRule> rules = Collections.singletonList(testRule);
        when(businessRuleRepository.findByOntologyId("test-ontology")).thenReturn(rules);

        List<BusinessRule> result = ruleService.findByOntologyId("test-ontology");

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(testRule.getId(), result.get(0).getId());
    }

    @Test
    void testUpdate() {
        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));
        when(businessRuleRepository.save(any(BusinessRule.class))).thenReturn(testRule);

        BusinessRule updated = BusinessRule.builder()
                .name("更新后的规则")
                .type(BusinessRule.RuleType.EVENT)
                .build();

        BusinessRule result = ruleService.update("test-rule-1", updated);

        assertNotNull(result);
        verify(businessRuleRepository, times(1)).save(testRule);
    }

    @Test
    void testDelete() {
        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));

        ruleService.delete("test-rule-1");

        verify(businessRuleRepository, times(1)).delete(testRule);
    }

    @Test
    void testActivate() {
        testRule.setStatus(BusinessRule.RuleStatus.DRAFT);
        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));
        when(businessRuleRepository.save(any(BusinessRule.class))).thenReturn(testRule);

        BusinessRule result = ruleService.activate("test-rule-1");

        assertNotNull(result);
        assertEquals(BusinessRule.RuleStatus.ACTIVE, result.getStatus());
        verify(businessRuleRepository, times(1)).save(testRule);
    }

    @Test
    void testDeactivate() {
        testRule.setStatus(BusinessRule.RuleStatus.ACTIVE);
        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));
        when(businessRuleRepository.save(any(BusinessRule.class))).thenReturn(testRule);

        BusinessRule result = ruleService.deactivate("test-rule-1");

        assertNotNull(result);
        assertEquals(BusinessRule.RuleStatus.DRAFT, result.getStatus());
        verify(businessRuleRepository, times(1)).save(testRule);
    }

    @Test
    void testExtractRulesFromText() {
        String text = "如果条件满足则执行动作";
        String ontologyId = "test-ontology";

        List<BusinessRule> extractedRules = Collections.singletonList(testRule);
        when(ruleExtractor.extractRulesFromText(text, ontologyId)).thenReturn(extractedRules);
        when(businessRuleRepository.save(any(BusinessRule.class))).thenReturn(testRule);

        List<BusinessRule> result = ruleService.extractRulesFromText(text, ontologyId);

        assertNotNull(result);
        assertEquals(1, result.size());
        verify(ruleExtractor, times(1)).extractRulesFromText(text, ontologyId);
        verify(businessRuleRepository, times(1)).save(testRule);
    }

    @Test
    void testValidateRule() {
        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));

        RuleValidator.ValidationResult validationResult = RuleValidator.ValidationResult.builder()
                .ruleId("test-rule-1")
                .valid(true)
                .errors(new ArrayList<>())
                .warnings(new ArrayList<>())
                .build();

        when(ruleValidator.validateRule(testRule)).thenReturn(validationResult);

        RuleValidator.ValidationResult result = ruleService.validateRule("test-rule-1");

        assertNotNull(result);
        assertTrue(result.isValid());
        verify(ruleValidator, times(1)).validateRule(testRule);
    }

    @Test
    void testValidateRules() {
        List<String> ruleIds = Arrays.asList("test-rule-1", "test-rule-2");

        BusinessRule rule2 = BusinessRule.builder()
                .id("test-rule-2")
                .name("规则2")
                .build();

        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));
        when(businessRuleRepository.findById("test-rule-2")).thenReturn(Optional.of(rule2));

        List<RuleValidator.ValidationResult> validationResults = Arrays.asList(
                RuleValidator.ValidationResult.builder().valid(true).build(),
                RuleValidator.ValidationResult.builder().valid(true).build()
        );

        when(ruleValidator.validateRules(anyList())).thenReturn(validationResults);

        List<RuleValidator.ValidationResult> results = ruleService.validateRules(ruleIds);

        assertNotNull(results);
        assertEquals(2, results.size());
        verify(ruleValidator, times(1)).validateRules(anyList());
    }

    @Test
    void testDetectConflicts() {
        String ontologyId = "test-ontology";
        List<BusinessRule> rules = Collections.singletonList(testRule);

        when(businessRuleRepository.findByOntologyId(ontologyId)).thenReturn(rules);

        RuleValidator.ConflictDetectionResult conflictResult = RuleValidator.ConflictDetectionResult.builder()
                .conflicts(new ArrayList<>())
                .warnings(new ArrayList<>())
                .totalRules(1)
                .conflictCount(0)
                .build();

        when(ruleValidator.detectConflicts(rules)).thenReturn(conflictResult);

        RuleValidator.ConflictDetectionResult result = ruleService.detectConflicts(ontologyId);

        assertNotNull(result);
        assertEquals(0, result.getConflictCount());
        verify(ruleValidator, times(1)).detectConflicts(rules);
    }

    @Test
    void testExecuteRule() {
        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));

        Map<String, Object> context = new HashMap<>();
        context.put("key", "value");

        RuleEngine.RuleExecutionResult executionResult = RuleEngine.RuleExecutionResult.builder()
                .ruleId("test-rule-1")
                .executed(true)
                .conditionMet(true)
                .build();

        when(ruleEngine.executeRule(testRule, context)).thenReturn(executionResult);

        RuleEngine.RuleExecutionResult result = ruleService.executeRule("test-rule-1", context);

        assertNotNull(result);
        assertTrue(result.isExecuted());
        assertTrue(result.isConditionMet());
        verify(ruleEngine, times(1)).executeRule(testRule, context);
    }

    @Test
    void testExecuteRules() {
        List<String> ruleIds = Arrays.asList("test-rule-1", "test-rule-2");

        BusinessRule rule2 = BusinessRule.builder()
                .id("test-rule-2")
                .name("规则2")
                .build();

        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));
        when(businessRuleRepository.findById("test-rule-2")).thenReturn(Optional.of(rule2));

        Map<String, Object> context = new HashMap<>();

        List<BusinessRule> rules = Arrays.asList(testRule, rule2);
        List<RuleEngine.RuleExecutionResult> executionResults = Arrays.asList(
                RuleEngine.RuleExecutionResult.builder().executed(true).build(),
                RuleEngine.RuleExecutionResult.builder().executed(true).build()
        );

        when(ruleEngine.executeRules(rules, context)).thenReturn(executionResults);

        List<RuleEngine.RuleExecutionResult> results = ruleService.executeRules(ruleIds, context);

        assertNotNull(results);
        assertEquals(2, results.size());
        verify(ruleEngine, times(1)).executeRules(rules, context);
    }

    @Test
    void testExecuteRuleChain() {
        List<String> ruleIds = Arrays.asList("test-rule-1", "test-rule-2");

        BusinessRule rule2 = BusinessRule.builder()
                .id("test-rule-2")
                .name("规则2")
                .build();

        when(businessRuleRepository.findById("test-rule-1")).thenReturn(Optional.of(testRule));
        when(businessRuleRepository.findById("test-rule-2")).thenReturn(Optional.of(rule2));

        Map<String, Object> context = new HashMap<>();

        List<BusinessRule> rules = Arrays.asList(testRule, rule2);
        RuleEngine.RuleChainExecutionResult chainResult = RuleEngine.RuleChainExecutionResult.builder()
                .results(new ArrayList<>())
                .finalContext(new HashMap<>())
                .chainBroken(false)
                .totalRules(2)
                .executedRules(2)
                .build();

        when(ruleEngine.executeRuleChain(rules, context)).thenReturn(chainResult);

        RuleEngine.RuleChainExecutionResult result = ruleService.executeRuleChain(ruleIds, context);

        assertNotNull(result);
        assertEquals(2, result.getTotalRules());
        verify(ruleEngine, times(1)).executeRuleChain(rules, context);
    }

    @Test
    void testGetRuleStats() {
        RuleEngine.RuleExecutionStats stats = RuleEngine.RuleExecutionStats.builder()
                .ruleId("test-rule-1")
                .totalExecutions(5)
                .successfulExecutions(4)
                .conditionMetCount(3)
                .successRate(0.8)
                .conditionMetRate(0.6)
                .build();

        when(ruleEngine.getRuleStats("test-rule-1")).thenReturn(stats);

        RuleEngine.RuleExecutionStats result = ruleService.getRuleStats("test-rule-1");

        assertNotNull(result);
        assertEquals("test-rule-1", result.getRuleId());
        assertEquals(5, result.getTotalExecutions());
        verify(ruleEngine, times(1)).getRuleStats("test-rule-1");
    }
}