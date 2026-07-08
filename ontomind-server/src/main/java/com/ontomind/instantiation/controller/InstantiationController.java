package com.ontomind.instantiation.controller;

import com.ontomind.common.response.Result;
import com.ontomind.instantiation.model.*;
import com.ontomind.instantiation.service.InstantiationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * 本体实例化管理控制器
 */
@Tag(name = "本体实例化管理", description = "结构化数据→本体实例化的三步向导")
@RestController
@RequestMapping("/api/v1/instantiation")
@RequiredArgsConstructor
public class InstantiationController {

    private final InstantiationService instantiationService;

    // ==================== 任务管理 ====================

    @Operation(summary = "创建实例化任务")
    @PostMapping("/tasks")
    public Result<InstantiationTask> createTask(@Valid @RequestBody InstantiationTask task) {
        return Result.success(instantiationService.createTask(task));
    }

    @Operation(summary = "获取任务详情")
    @GetMapping("/tasks/{id}")
    public Result<InstantiationTask> getTask(@PathVariable String id) {
        return Result.success(instantiationService.getTask(id));
    }

    @Operation(summary = "获取任务列表")
    @GetMapping("/tasks")
    public Result<List<InstantiationTask>> listTasks(
            @RequestParam(defaultValue = "default") String tenantId) {
        return Result.success(instantiationService.listTasks(tenantId));
    }

    @Operation(summary = "获取指定本体下已完成的实例化版本列表")
    @GetMapping("/versions")
    public Result<List<InstantiationTask>> listCompletedVersions(
            @RequestParam String ontologyId) {
        return Result.success(instantiationService.listCompletedVersions(ontologyId));
    }

    @Operation(summary = "获取下一个版本号")
    @GetMapping("/next-version")
    public Result<Map<String, String>> getNextVersion(@RequestParam String ontologyId) {
        String nextVersion = instantiationService.getNextVersion(ontologyId);
        return Result.success(Map.of("nextVersion", nextVersion));
    }

    @Operation(summary = "更新任务")
    @PutMapping("/tasks/{id}")
    public Result<InstantiationTask> updateTask(@PathVariable String id, @RequestBody InstantiationTask task) {
        return Result.success(instantiationService.updateTask(id, task));
    }

    @Operation(summary = "删除任务")
    @DeleteMapping("/tasks/{id}")
    public Result<Void> deleteTask(@PathVariable String id) {
        instantiationService.deleteTask(id);
        return Result.success(null);
    }

    // ==================== 第一步：数据源选择 ====================

    @Operation(summary = "获取数据源信息（表列表、行数等）")
    @GetMapping("/datasource/{datasourceId}/info")
    public Result<Map<String, Object>> getDataSourceInfo(@PathVariable String datasourceId) {
        return Result.success(instantiationService.getDataSourceInfo(datasourceId));
    }

    @Operation(summary = "大模型自动推荐 表→类 映射")
    @PostMapping("/suggest-table-class-mapping")
    public Result<List<Map<String, String>>> suggestTableClassMapping(
            @RequestParam String datasourceId,
            @RequestParam String ontologyId) {
        return Result.success(instantiationService.suggestTableClassMapping(datasourceId, ontologyId));
    }

    @Operation(summary = "获取表→类映射默认提示词")
    @GetMapping("/suggest-table-class-mapping/prompt")
    public Result<Map<String, String>> getTableClassMappingPrompt(
            @RequestParam String datasourceId,
            @RequestParam String ontologyId) {
        String prompt = instantiationService.buildTableClassMappingPrompt(datasourceId, ontologyId);
        return Result.success(Map.of("prompt", prompt));
    }

    @Operation(summary = "大模型流式推荐 表→类 映射（SSE）")
    @PostMapping(value = "/suggest-table-class-mapping-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter suggestTableClassMappingStream(
            @RequestParam String datasourceId,
            @RequestParam String ontologyId,
            @RequestParam(required = false) String providerId,
            @RequestParam(required = false) String modelId,
            @RequestBody(required = false) Map<String, String> body) {
        String customPrompt = (body != null) ? body.get("customPrompt") : null;
        String customUserPrompt = (body != null) ? body.get("userPrompt") : null;
        return instantiationService.suggestTableClassMappingStream(
                datasourceId, ontologyId, providerId, modelId, customPrompt, customUserPrompt);
    }

    @Operation(summary = "保存表→类映射")
    @PostMapping("/tasks/{taskId}/table-class-mapping")
    public Result<InstantiationTask> saveTableClassMapping(
            @PathVariable String taskId,
            @RequestBody List<Map<String, String>> mappings) {
        return Result.success(instantiationService.saveTableClassMapping(taskId, mappings));
    }

    // ==================== 第二步：数据映射配置 ====================

    @Operation(summary = "大模型自动推荐 字段→属性 映射")
    @PostMapping("/tasks/{taskId}/suggest-field-mapping")
    public Result<List<MappingSuggestion>> suggestFieldPropertyMapping(@PathVariable String taskId) {
        return Result.success(instantiationService.suggestFieldPropertyMapping(taskId));
    }

    @Operation(summary = "获取字段→属性映射默认提示词")
    @GetMapping("/tasks/{taskId}/suggest-field-mapping/prompt")
    public Result<Map<String, String>> getFieldMappingPrompt(@PathVariable String taskId) {
        return Result.success(instantiationService.buildFieldMappingPromptInfo(taskId));
    }

    @Operation(summary = "大模型流式推荐 字段→属性 映射（SSE）")
    @GetMapping(value = "/tasks/{taskId}/suggest-field-mapping-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter suggestFieldMappingStream(
            @PathVariable String taskId,
            @RequestParam(required = false) String providerId,
            @RequestParam(required = false) String modelId,
            @RequestParam(required = false) String systemPrompt) {
        return instantiationService.suggestFieldPropertyMappingStream(taskId, providerId, modelId, systemPrompt);
    }

    @Operation(summary = "保存字段→属性映射")
    @PostMapping("/tasks/{taskId}/field-property-mapping")
    public Result<InstantiationTask> saveFieldPropertyMapping(
            @PathVariable String taskId,
            @RequestBody List<MappingSuggestion> suggestions) {
        return Result.success(instantiationService.saveFieldPropertyMapping(taskId, suggestions));
    }

    @Operation(summary = "加载已保存的字段映射")
    @GetMapping("/tasks/{taskId}/field-property-mapping")
    public Result<List<MappingSuggestion>> loadFieldPropertyMapping(@PathVariable String taskId) {
        return Result.success(instantiationService.loadFieldPropertyMapping(taskId));
    }

    // ==================== 第三步：数据加载 ====================

    @Operation(summary = "加载前预览")
    @PostMapping("/tasks/{taskId}/preview")
    public Result<LoadPreview> previewLoad(@PathVariable String taskId) {
        return Result.success(instantiationService.previewLoad(taskId));
    }

    @Operation(summary = "确认加载")
    @PostMapping("/tasks/{taskId}/load")
    public Result<LoadResult> executeLoad(
            @PathVariable String taskId,
            @RequestParam(required = false) InstantiationTask.LoadMode loadMode) {
        return Result.success(instantiationService.executeLoad(taskId, loadMode));
    }

    @Operation(summary = "执行推理验证")
    @PostMapping("/tasks/{taskId}/reason")
    public Result<Map<String, Object>> executeReasoning(
            @PathVariable String taskId,
            @RequestBody(required = false) Map<String, String> reasoningConfig) {
        // 保存推理配置到任务
        if (reasoningConfig != null && !reasoningConfig.isEmpty()) {
            InstantiationTask task = instantiationService.getTask(taskId);
            try {
                task.setReasoningConfig(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(reasoningConfig));
                instantiationService.updateTask(taskId, task);
            } catch (Exception ignored) {}
        }
        return Result.success(instantiationService.executeReasoning(taskId));
    }

    @Operation(summary = "回滚加载")
    @PostMapping("/tasks/{taskId}/rollback")
    public Result<Void> rollbackLoad(@PathVariable String taskId) {
        instantiationService.rollbackLoad(taskId);
        return Result.success(null);
    }

    // ==================== 错误日志 ====================

    @Operation(summary = "获取任务错误日志")
    @GetMapping("/tasks/{taskId}/errors")
    public Result<List<Map<String, Object>>> getErrorLog(@PathVariable String taskId) {
        return Result.success(instantiationService.getErrorLog(taskId));
    }

    @Operation(summary = "获取任务历史列表（含错误概要）")
    @GetMapping("/task-history")
    public Result<List<Map<String, Object>>> listTaskHistory(
            @RequestParam(defaultValue = "default") String tenantId) {
        return Result.success(instantiationService.listTaskHistory(tenantId));
    }
}
