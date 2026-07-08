package com.ontomind.auth.model;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

/**
 * 用户实体
 */
@Entity
@Table(name = "tm_user")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(length = 36)
    private String id;

    /** 用户名 */
    @Column(nullable = false, unique = true, length = 50)
    private String username;

    /** 密码哈希 */
    @Column(name = "password_hash", nullable = false, length = 200)
    private String passwordHash;

    /** 邮箱 */
    @Column(length = 100)
    private String email;

    /** 角色 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private UserRole role;

    /** 租户ID */
    @Column(name = "tenant_id", length = 36)
    private String tenantId;

    /** 账户状态 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private UserStatus status = UserStatus.ACTIVE;

    /** 创建时间 */
    @CreatedDate
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    /** 更新时间 */
    @LastModifiedDate
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /**
     * 用户角色枚举
     */
    public enum UserRole {
        ADMIN,            // 管理员
        DATA_ENGINEER,    // 数据工程师
        BUSINESS_ANALYST, // 业务分析师
        DOMAIN_EXPERT,    // 领域专家
        VIEWER            // 只读查看者
    }

    /**
     * 用户状态枚举
     */
    public enum UserStatus {
        ACTIVE,    // 正常
        DISABLED,  // 禁用
        LOCKED     // 锁定
    }
}
