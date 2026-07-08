package com.ontomind.buildtask.model;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

/**
 * 本体构建任务实体
 */
@Entity
@Table(name = "tm_build_task")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class BuildTask {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(length = 36)
    private String id;

    /** 租户ID */
    @Column(name = "tenant_id", length = 36)
    private String tenantId;

    /** 目标本体ID */
    @Column(name = "ontology_id", length = 36)
    private String ontologyId;

    /** 任务名称 */
    @Column(nullable = false, length = 200)
    private String name;

    /** 任务状态 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private TaskStatus status = TaskStatus.PENDING;

    /** 进度信息 JSON */
    @Column(name = "progress_json", columnDefinition = "TEXT")
    private String progressJson;

    /** 数据源列表 JSON */
    @Column(name = "sources_json", columnDefinition = "TEXT")
    private String sourcesJson;

    /** 构建选项 JSON */
    @Column(name = "options_json", columnDefinition = "TEXT")
    private String optionsJson;

    /** 预估耗时（分钟） */
    @Column(name = "estimated_minutes")
    private Integer estimatedMinutes;

    /** 开始时间 */
    @Column(name = "started_at")
    private LocalDateTime startedAt;

    /** 完成时间 */
    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    /** 创建时间 */
    @CreatedDate
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    /**
     * 任务状态枚举
     */
    public enum TaskStatus {
        PENDING,    // 等待中
        RUNNING,    // 运行中
        COMPLETED,  // 已完成
        FAILED,     // 失败
        CANCELLED   // 已取消
    }
}
