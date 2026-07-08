package com.ontomind.workflow.service;

import com.ontomind.workflow.orchestrator.WorkflowOrchestrator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 业务流程服务
 * 提供业务级别的流程编排服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BusinessProcessService {

    private final WorkflowOrchestrator workflowOrchestrator;

    /**
     * 执行完整的知识抽取流程
     *
     * @param documentId 文档ID
     * @param ontologyId 本体ID
     * @return 抽取结果
     */
    public Map<String, Object> executeKnowledgeExtractionProcess(String documentId, String ontologyId) {
        log.info("执行知识抽取流程: document={}, ontology={}", documentId, ontologyId);

        Map<String, Object> context = new HashMap<>();
        context.put("documentId", documentId);
        context.put("ontologyId", ontologyId);
        context.put("processType", "knowledge_extraction");
        context.put("timestamp", System.currentTimeMillis());

        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeKnowledgeExtraction(context);

        Map<String, Object> processResult = new HashMap<>();
        processResult.put("success", result.isSuccess());
        processResult.put("chainName", result.getChainName());
        processResult.put("executionTime", result.getExecutionTime());
        processResult.put("stepCount", result.getStepCount());
        processResult.put("contextData", result.getContextData());

        if (result.hasError()) {
            processResult.put("error", result.getError().getMessage());
            log.error("知识抽取流程执行失败: {}", result.getMessage());
        } else {
            log.info("知识抽取流程执行成功: {}ms, {} steps",
                    result.getExecutionTime(), result.getStepCount());
        }

        return processResult;
    }

    /**
     * 执行规则执行流程
     *
     * @param ruleIds 规则ID列表
     * @param executionContext 执行上下文
     * @return 执行结果
     */
    public Map<String, Object> executeRuleExecutionProcess(String[] ruleIds, Map<String, Object> executionContext) {
        log.info("执行规则执行流程: {} rules", ruleIds.length);

        Map<String, Object> context = new HashMap<>();
        if (executionContext != null) {
            context.putAll(executionContext);
        }
        context.put("ruleIds", ruleIds);
        context.put("processType", "rule_execution");
        context.put("timestamp", System.currentTimeMillis());

        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeRuleExecution(context);

        Map<String, Object> processResult = new HashMap<>();
        processResult.put("success", result.isSuccess());
        processResult.put("chainName", result.getChainName());
        processResult.put("executionTime", result.getExecutionTime());
        processResult.put("stepCount", result.getStepCount());
        processResult.put("contextData", result.getContextData());

        if (result.hasError()) {
            processResult.put("error", result.getError().getMessage());
            log.error("规则执行流程失败: {}", result.getMessage());
        } else {
            log.info("规则执行流程成功: {}ms, {} steps",
                    result.getExecutionTime(), result.getStepCount());
        }

        return processResult;
    }

    /**
     * 执行本体验证流程
     *
     * @param ontologyId 本体ID
     * @param validationOptions 验证选项
     * @return 验证结果
     */
    public Map<String, Object> executeOntologyValidationProcess(String ontologyId, Map<String, Object> validationOptions) {
        log.info("执行本体验证流程: ontology={}", ontologyId);

        Map<String, Object> context = new HashMap<>();
        context.put("ontologyId", ontologyId);
        context.put("processType", "ontology_validation");
        context.put("timestamp", System.currentTimeMillis());
        if (validationOptions != null) {
            context.putAll(validationOptions);
        }

        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeOntologyValidation(context);

        Map<String, Object> processResult = new HashMap<>();
        processResult.put("success", result.isSuccess());
        processResult.put("chainName", result.getChainName());
        processResult.put("executionTime", result.getExecutionTime());
        processResult.put("stepCount", result.getStepCount());
        processResult.put("contextData", result.getContextData());

        if (result.hasError()) {
            processResult.put("error", result.getError().getMessage());
            log.error("本体验证流程失败: {}", result.getMessage());
        } else {
            log.info("本体验证流程成功: {}ms, {} steps",
                    result.getExecutionTime(), result.getStepCount());
        }

        return processResult;
    }

    /**
     * 执行Agent智能流程
     *
     * @param taskDescription 任务描述
     * @param agentConfig Agent配置
     * @return 执行结果
     */
    public Map<String, Object> executeAgentProcess(String taskDescription, Map<String, Object> agentConfig) {
        log.info("执行Agent智能流程: task={}", taskDescription);

        Map<String, Object> context = new HashMap<>();
        context.put("taskDescription", taskDescription);
        context.put("processType", "agent_pipeline");
        context.put("timestamp", System.currentTimeMillis());
        if (agentConfig != null) {
            context.putAll(agentConfig);
        }

        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeAgentPipeline(context);

        Map<String, Object> processResult = new HashMap<>();
        processResult.put("success", result.isSuccess());
        processResult.put("chainName", result.getChainName());
        processResult.put("executionTime", result.getExecutionTime());
        processResult.put("stepCount", result.getStepCount());
        processResult.put("contextData", result.getContextData());

        if (result.hasError()) {
            processResult.put("error", result.getError().getMessage());
            log.error("Agent智能流程失败: {}", result.getMessage());
        } else {
            log.info("Agent智能流程成功: {}ms, {} steps",
                    result.getExecutionTime(), result.getStepCount());
        }

        return processResult;
    }

    /**
     * 执行业务流程
     *
     * @param businessProcessId 业务流程ID
     * @param processData 流程数据
     * @return 执行结果
     */
    public Map<String, Object> executeBusinessProcess(String businessProcessId, Map<String, Object> processData) {
        log.info("执行业务流程: processId={}", businessProcessId);

        Map<String, Object> context = new HashMap<>();
        context.put("businessProcessId", businessProcessId);
        context.put("processType", "business_process");
        context.put("timestamp", System.currentTimeMillis());
        if (processData != null) {
            context.putAll(processData);
        }

        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeBusinessProcess(context);

        Map<String, Object> processResult = new HashMap<>();
        processResult.put("success", result.isSuccess());
        processResult.put("chainName", result.getChainName());
        processResult.put("executionTime", result.getExecutionTime());
        processResult.put("stepCount", result.getStepCount());
        processResult.put("contextData", result.getContextData());

        if (result.hasError()) {
            processResult.put("error", result.getError().getMessage());
            log.error("业务流程执行失败: {}", result.getMessage());
        } else {
            log.info("业务流程执行成功: {}ms, {} steps",
                    result.getExecutionTime(), result.getStepCount());
        }

        return processResult;
    }

    /**
     * 检查工作流就绪状态
     */
    public Map<String, Boolean> checkWorkflowReadiness() {
        Map<String, Boolean> readiness = new HashMap<>();
        String[] workflows = {
                "knowledgeExtraction",
                "ruleExecution",
                "ontologyValidation",
                "businessProcess",
                "agentPipeline",
                "dataSync",
                "errorHandling"
        };

        for (String workflow : workflows) {
            boolean ready = workflowOrchestrator.isWorkflowReady(workflow);
            readiness.put(workflow, ready);
            log.debug("工作流就绪状态: {} = {}", workflow, ready);
        }

        return readiness;
    }

    /**
     * 重新加载所有工作流规则
     */
    public boolean reloadAllWorkflows() {
        log.info("重新加载所有工作流规则");
        return workflowOrchestrator.reloadWorkflowRules();
    }
}