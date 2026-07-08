package com.ontomind.instantiation.service;

import com.ontomind.instantiation.model.InstantiationTask;
import com.ontomind.instantiation.model.LoadPreview;
import com.ontomind.instantiation.model.LoadResult;
import com.ontomind.instantiation.model.MappingSuggestion;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * 本体实例化服务接口
 */
public interface InstantiationService {

    // ==================== 任务管理 ====================

    InstantiationTask createTask(InstantiationTask task);
    InstantiationTask getTask(String id);
    List<InstantiationTask> listTasks(String tenantId);
    InstantiationTask updateTask(String id, InstantiationTask task);
    void deleteTask(String id);

    /**
     * 根据本体ID获取下一个版本号
     */
    String getNextVersion(String ontologyId);

    /**
     * 获取指定本体下所有已完成实例化的版本列表
     */
    List<InstantiationTask> listCompletedVersions(String ontologyId);

    // ==================== 第一步：数据源选择 ====================

    /**
     * 获取数据源关联的表列表与本体类列表
     */
    Map<String, Object> getDataSourceInfo(String datasourceId);

    /**
     * 使用大模型自动推荐 表→类 映射
     */
    List<Map<String, String>> suggestTableClassMapping(String datasourceId, String ontologyId);

    /**
     * 获取表→类映射默认提示词
     */
    String buildTableClassMappingPrompt(String datasourceId, String ontologyId);

    /**
     * 流式调用大模型推荐 表→类 映射（SSE），支持指定模型和自定义提示词
     */
    SseEmitter suggestTableClassMappingStream(String datasourceId, String ontologyId,
                                              String providerId, String modelId, String customPrompt,
                                              String customUserPrompt);

    /**
     * 保存表→类映射到任务
     */
    InstantiationTask saveTableClassMapping(String taskId, List<Map<String, String>> mappings);

    // ==================== 第二步：数据映射配置 ====================

    /**
     * 使用大模型自动推荐 字段→属性 映射
     */
    List<MappingSuggestion> suggestFieldPropertyMapping(String taskId);

    /**
     * 获取字段→属性映射默认提示词信息（系统提示词 + 用户提示词预览）
     */
    Map<String, String> buildFieldMappingPromptInfo(String taskId);

    /**
     * 流式调用大模型推荐 字段→属性 映射（SSE），支持指定模型和自定义系统提示词
     */
    SseEmitter suggestFieldPropertyMappingStream(String taskId, String providerId,
                                                  String modelId, String customSystemPrompt);

    /**
     * 保存字段→属性映射到任务
     */
    InstantiationTask saveFieldPropertyMapping(String taskId, List<MappingSuggestion> suggestions);

    /**
     * 加载已保存的映射配置
     */
    List<MappingSuggestion> loadFieldPropertyMapping(String taskId);

    // ==================== 第三步：数据加载 ====================

    /**
     * 加载前预览
     */
    LoadPreview previewLoad(String taskId);

    /**
     * 执行数据加载
     * @param taskId 任务ID
     * @param loadMode 加载模式：OVERWRITE(全量覆盖) / APPEND(增量追加)，null时使用任务中配置的模式
     */
    LoadResult executeLoad(String taskId, InstantiationTask.LoadMode loadMode);

    /**
     * 执行推理验证
     */
    Map<String, Object> executeReasoning(String taskId);

    /**
     * 回滚加载
     */
    void rollbackLoad(String taskId);

    /**
     * 获取任务错误日志
     */
    List<Map<String, Object>> getErrorLog(String taskId);

    /**
     * 获取所有任务列表（含错误日志概要）
     */
    List<Map<String, Object>> listTaskHistory(String tenantId);
}
