package com.ontomind.workflow.orchestrator;

import com.yomahub.liteflow.core.FlowExecutor;
import com.yomahub.liteflow.flow.LiteflowResponse;
import com.yomahub.liteflow.slot.DefaultContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;

/**
 * WorkflowOrchestrator 单元测试
 */
@ExtendWith(MockitoExtension.class)
class WorkflowOrchestratorTest {

    @Mock
    private FlowExecutor flowExecutor;

    private WorkflowOrchestrator workflowOrchestrator;

    @BeforeEach
    void setUp() {
        workflowOrchestrator = new WorkflowOrchestrator(flowExecutor);
    }

    @Test
    void testExecuteWorkflow_Success() throws Exception {
        // 准备模拟响应
        LiteflowResponse mockResponse = Mockito.mock(LiteflowResponse.class);
        DefaultContext context = new DefaultContext();
        context.setData("test", "value");

        Mockito.when(mockResponse.isSuccess()).thenReturn(true);
        Mockito.when(mockResponse.getMessage()).thenReturn("执行成功");
        Mockito.when(mockResponse.getExecuteTime()).thenReturn(100L);
        Mockito.when(mockResponse.getExecuteStep()).thenReturn(new java.util.ArrayList<>());
        Mockito.when(mockResponse.getCause()).thenReturn(null);

        Mockito.when(flowExecutor.execute2Resp(eq("testChain"), any(), any(DefaultContext.class)))
                .thenReturn(mockResponse);

        // 执行测试
        Map<String, Object> contextData = new HashMap<>();
        contextData.put("key", "value");

        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeWorkflow("testChain", contextData);

        // 验证结果
        assertNotNull(result);
        assertTrue(result.isSuccess());
        assertEquals("testChain", result.getChainName());
        assertEquals("执行成功", result.getMessage());
        assertEquals(100L, result.getExecutionTime());
        assertNotNull(result.getContextData());
        assertFalse(result.hasError());
    }

    @Test
    void testExecuteWorkflow_Failure() throws Exception {
        // 准备模拟响应
        LiteflowResponse mockResponse = Mockito.mock(LiteflowResponse.class);

        Mockito.when(mockResponse.isSuccess()).thenReturn(false);
        Mockito.when(mockResponse.getMessage()).thenReturn("执行失败");
        Mockito.when(mockResponse.getExecuteTime()).thenReturn(50L);
        Mockito.when(mockResponse.getExecuteStep()).thenReturn(new java.util.ArrayList<>());
        Mockito.when(mockResponse.getCause()).thenReturn(new RuntimeException("测试错误"));

        Mockito.when(flowExecutor.execute2Resp(eq("errorChain"), any(), any(DefaultContext.class)))
                .thenReturn(mockResponse);

        // 执行测试
        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeWorkflow("errorChain", null);

        // 验证结果
        assertNotNull(result);
        assertFalse(result.isSuccess());
        assertEquals("errorChain", result.getChainName());
        assertEquals("执行失败", result.getMessage());
        assertTrue(result.hasError());
        assertEquals("测试错误", result.getError().getMessage());
    }

    @Test
    void testExecuteWorkflow_Exception() throws Exception {
        // 模拟异常
        Mockito.when(flowExecutor.execute2Resp(eq("exceptionChain"), any(), any(DefaultContext.class)))
                .thenThrow(new RuntimeException("模拟异常"));

        // 执行测试
        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeWorkflow("exceptionChain", null);

        // 验证结果
        assertNotNull(result);
        assertFalse(result.isSuccess());
        assertEquals("exceptionChain", result.getChainName());
        assertTrue(result.getMessage().contains("工作流执行异常"));
        assertTrue(result.hasError());
    }

    @Test
    void testExecuteKnowledgeExtraction() throws Exception {
        // 准备模拟响应
        LiteflowResponse mockResponse = Mockito.mock(LiteflowResponse.class);
        Mockito.when(mockResponse.isSuccess()).thenReturn(true);
        Mockito.when(mockResponse.getMessage()).thenReturn("知识抽取成功");
        Mockito.when(mockResponse.getExecuteTime()).thenReturn(200L);
        Mockito.when(mockResponse.getExecuteStep()).thenReturn(new java.util.ArrayList<>());

        Mockito.when(flowExecutor.execute2Resp(eq("knowledgeExtraction"), any(), any(DefaultContext.class)))
                .thenReturn(mockResponse);

        // 执行测试
        Map<String, Object> contextData = new HashMap<>();
        contextData.put("documentId", "doc-123");
        contextData.put("ontologyId", "onto-456");

        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeKnowledgeExtraction(contextData);

        // 验证结果
        assertNotNull(result);
        assertTrue(result.isSuccess());
        assertEquals("knowledgeExtraction", result.getChainName());
        assertEquals("知识抽取成功", result.getMessage());
    }

    @Test
    void testExecuteRuleExecution() throws Exception {
        // 准备模拟响应
        LiteflowResponse mockResponse = Mockito.mock(LiteflowResponse.class);
        Mockito.when(mockResponse.isSuccess()).thenReturn(true);
        Mockito.when(mockResponse.getMessage()).thenReturn("规则执行成功");
        Mockito.when(mockResponse.getExecuteTime()).thenReturn(150L);
        Mockito.when(mockResponse.getExecuteStep()).thenReturn(new java.util.ArrayList<>());

        Mockito.when(flowExecutor.execute2Resp(eq("ruleExecution"), any(), any(DefaultContext.class)))
                .thenReturn(mockResponse);

        // 执行测试
        WorkflowOrchestrator.WorkflowExecutionResult result =
                workflowOrchestrator.executeRuleExecution(new HashMap<>());

        // 验证结果
        assertNotNull(result);
        assertTrue(result.isSuccess());
        assertEquals("ruleExecution", result.getChainName());
        assertEquals("规则执行成功", result.getMessage());
    }

    @Test
    void testIsWorkflowReady_True() {
        Mockito.when(flowExecutor.isReady("readyChain")).thenReturn(true);

        boolean ready = workflowOrchestrator.isWorkflowReady("readyChain");

        assertTrue(ready);
    }

    @Test
    void testIsWorkflowReady_False() {
        Mockito.when(flowExecutor.isReady("notReadyChain")).thenReturn(false);

        boolean ready = workflowOrchestrator.isWorkflowReady("notReadyChain");

        assertFalse(ready);
    }

    @Test
    void testIsWorkflowReady_Exception() {
        Mockito.when(flowExecutor.isReady("errorChain")).thenThrow(new RuntimeException("检查失败"));

        boolean ready = workflowOrchestrator.isWorkflowReady("errorChain");

        assertFalse(ready);
    }

    @Test
    void testReloadWorkflowRules_Success() {
        Mockito.doNothing().when(flowExecutor).reloadRule();

        boolean result = workflowOrchestrator.reloadWorkflowRules();

        assertTrue(result);
    }

    @Test
    void testReloadWorkflowRules_Failure() {
        Mockito.doThrow(new RuntimeException("重载失败")).when(flowExecutor).reloadRule();

        boolean result = workflowOrchestrator.reloadWorkflowRules();

        assertFalse(result);
    }
}