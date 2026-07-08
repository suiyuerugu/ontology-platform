package com.ontomind.skill.model;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

/**
 * 技能实体
 */
@Entity
@Table(name = "tm_skill")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class Skill {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(length = 36)
    private String id;

    /** 所属本体ID */
    @Column(name = "ontology_id", length = 36)
    private String ontologyId;

    /** 技能名称 */
    @Column(nullable = false, length = 200)
    private String name;

    /** 描述 */
    @Column(columnDefinition = "TEXT")
    private String description;

    /** 版本 */
    @Column(length = 20)
    private String version;

    /** 输入Schema JSON */
    @Column(name = "input_schema_json", columnDefinition = "TEXT")
    private String inputSchemaJson;

    /** 输出Schema JSON */
    @Column(name = "output_schema_json", columnDefinition = "TEXT")
    private String outputSchemaJson;

    /** 执行步骤 JSON */
    @Column(name = "steps_json", columnDefinition = "TEXT")
    private String stepsJson;

    /** 执行模式 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private ExecutionMode executionMode = ExecutionMode.AI_AGENT;

    /** 状态 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private SkillStatus status = SkillStatus.DRAFT;

    /** 创建时间 */
    @CreatedDate
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    /**
     * 执行模式枚举
     */
    public enum ExecutionMode {
        AI_AGENT,   // AI Agent 执行
        API_CALL,   // API 调用
        HUMAN       // 人工执行
    }

    /**
     * 技能状态枚举
     */
    public enum SkillStatus {
        DRAFT,      // 草稿
        ACTIVE,     // 活跃
        DEPRECATED  // 已弃用
    }
}
