package com.ontomind.instantiation.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/**
 * 实例化任务实体
 */
@Data
@Entity
@Table(name = "tm_instantiation_task")
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InstantiationTask {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "tenant_id", nullable = false)
    private String tenantId;

    @Column(nullable = false, length = 200)
    private String name;

    /**
     * 本体实例化版本号，如 "1.0.0", "1.1.0", "2.0.0"
     */
    @Column(length = 50)
    private String version;

    /**
     * 加载模式: OVERWRITE(全量覆盖) / APPEND(增量追加)
     */
    @Column(name = "load_mode", length = 20)
    @Enumerated(EnumType.STRING)
    private LoadMode loadMode;

    /**
     * Jena TDB2 中对应的命名图名称，如 "inst_{taskId}_v1"
     */
    @Column(name = "jena_model_name", length = 200)
    private String jenaModelName;

    @Column(name = "ontology_id", nullable = false)
    private String ontologyId;

    @Column(name = "datasource_id", nullable = false)
    private String datasourceId;

    /**
     * 表→类映射配置 JSON
     * 格式: [{"tableName":"t_company","classIri":"http://...#Company","classLabel":"公司"},...]
     */
    @Column(name = "table_class_mapping", columnDefinition = "TEXT")
    private String tableClassMapping;

    /**
     * 字段→属性映射配置 JSON
     * 格式: [{"tableName":"t_company","classIri":"...","mappings":[
     *   {"column":"id","propertyIri":"...","propertyLabel":"标识","dataType":"string",
     *    "transformRule":"direct","confidence":0.95,"status":"suggested"}]}]
     */
    @Column(name = "field_property_mapping", columnDefinition = "TEXT")
    private String fieldPropertyMapping;

    /**
     * 推理配置 JSON
     * 格式: {"reasoningMode":"full|incremental|consistency_only",
     *        "onFailure":"block|warn|ignore"}
     */
    @Column(name = "reasoning_config", columnDefinition = "TEXT")
    private String reasoningConfig;

    /**
     * 预览信息 JSON
     * 格式: {"totalRows":1000,"estimatedIndividuals":500,"estimatedTriples":3000,
     *        "estimatedDataSize":"2.5MB","estimatedDuration":"30s"}
     */
    @Column(name = "preview_info", columnDefinition = "TEXT")
    private String previewInfo;

    /**
     * 执行结果 JSON
     * 格式: {"loadedRows":500,"generatedIndividuals":250,"generatedTriples":1500,
     *        "skippedRows":2,"errorCount":0,"durationMs":5000}
     */
    @Column(name = "result_info", columnDefinition = "TEXT")
    private String resultInfo;

    /**
     * 错误日志 JSON
     * 格式: [{"rowIndex":10,"tableName":"t_company","error":"字段类型不匹配","detail":"..."},...]
     */
    @Column(name = "error_log", columnDefinition = "TEXT")
    private String errorLog;

    @Column(length = 50)
    @Enumerated(EnumType.STRING)
    private TaskStatus status;

    @Column(name = "step", nullable = false)
    @Enumerated(EnumType.STRING)
    private TaskStep currentStep;

    @Column(length = 500)
    private String description;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (status == null) status = TaskStatus.DRAFT;
        if (currentStep == null) currentStep = TaskStep.DATA_SOURCE_SELECT;
        if (tenantId == null) tenantId = "default";
        if (version == null) version = "1.0.0";
        if (loadMode == null) loadMode = LoadMode.OVERWRITE;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public enum TaskStatus {
        DRAFT,          // 草稿
        MAPPING,        // 映射配置中
        PREVIEWING,     // 预览中
        LOADING,        // 加载中
        REASONING,      // 推理中
        COMPLETED,      // 完成
        FAILED,         // 失败
        ROLLED_BACK     // 已回滚
    }

    public enum TaskStep {
        DATA_SOURCE_SELECT,   // 第一步：数据源选择
        DATA_MAPPING,         // 第二步：数据映射配置
        DATA_LOADING          // 第三步：数据加载
    }

    public enum LoadMode {
        OVERWRITE,   // 全量覆盖
        APPEND       // 增量追加
    }
}
