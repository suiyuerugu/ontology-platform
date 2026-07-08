package com.ontomind.rule.model;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

/**
 * 业务规则实体
 */
@Entity
@Table(name = "tm_business_rule")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class BusinessRule {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(length = 36)
    private String id;

    /** 所属本体ID */
    @Column(name = "ontology_id", length = 36)
    private String ontologyId;

    /** 规则名称 */
    @Column(nullable = false, length = 200)
    private String name;

    /** 规则类型 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RuleType type;

    /** 优先级 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private RulePriority priority = RulePriority.MEDIUM;

    /** 条件 JSON */
    @Column(name = "condition_json", columnDefinition = "TEXT")
    private String conditionJson;

    /** 动作 JSON */
    @Column(name = "action_json", columnDefinition = "TEXT")
    private String actionJson;

    /** SWRL 规则表达式 */
    @Column(name = "swrl_rule", columnDefinition = "TEXT")
    private String swrlRule;

    /** SWRL 规则涉及的类 IRI 列表（JSON数组） */
    @Column(name = "involved_classes", columnDefinition = "TEXT")
    private String involvedClasses;

    /** SWRL 规则涉及的数据属性 IRI 列表（JSON数组） */
    @Column(name = "involved_data_properties", columnDefinition = "TEXT")
    private String involvedDataProperties;

    /** 规则来源（人工/自动） */
    @Column(length = 50)
    private String source;

    /** 置信度 */
    @Column
    @Builder.Default
    private Double confidence = 1.0;

    /** 状态 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private RuleStatus status = RuleStatus.DRAFT;

    /** 生效时间 */
    @Column(name = "effective_from")
    private LocalDateTime effectiveFrom;

    /** 失效时间 */
    @Column(name = "effective_until")
    private LocalDateTime effectiveUntil;

    /** 创建时间 */
    @CreatedDate
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    /** 更新时间 */
    @LastModifiedDate
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /**
     * 规则类型枚举
     */
    public enum RuleType {
        CONDITION,  // 条件规则
        EVENT,      // 事件规则
        TEMPORAL,   // 时序规则
        COMPOSITE,  // 组合规则
        SWRL        // SWRL 语义规则
    }

    /**
     * 规则优先级枚举
     */
    public enum RulePriority {
        CRITICAL,  // 严重
        HIGH,      // 高
        MEDIUM,    // 中
        LOW        // 低
    }

    /**
     * 规则状态枚举
     */
    public enum RuleStatus {
        DRAFT,      // 草稿
        ACTIVE,     // 活跃
        DEPRECATED  // 已弃用
    }
}
