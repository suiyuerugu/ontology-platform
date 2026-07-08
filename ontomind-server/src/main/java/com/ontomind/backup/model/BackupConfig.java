package com.ontomind.backup.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/**
 * 备份配置实体
 * 存储备份目标目录、定时策略等配置
 */
@Data
@Entity
@Table(name = "tm_backup_config")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BackupConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    /** 备份目标目录（绝对路径或相对路径） */
    @Column(nullable = false)
    private String targetDirectory;

    /** 是否启用定时备份 */
    @Column(nullable = false)
    @Builder.Default
    private Boolean scheduledEnabled = false;

    /** 定时备份频率：DAILY, WEEKLY, MONTHLY */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private ScheduleFrequency scheduleFrequency = ScheduleFrequency.DAILY;

    /** 定时备份时间（HH:mm 格式） */
    @Column(nullable = false)
    @Builder.Default
    private String scheduleTime = "02:00";

    /** 定时备份星期（仅 WEEKLY 有效，1-7 代表周一到周日） */
    @Builder.Default
    private Integer scheduleDayOfWeek = 1;

    /** 定时备份日期（仅 MONTHLY 有效，1-28） */
    @Builder.Default
    private Integer scheduleDayOfMonth = 1;

    /** 备份保留天数（超过此天数的备份自动删除） */
    @Column(nullable = false)
    @Builder.Default
    private Integer retentionDays = 30;

    /** 是否压缩备份文件 */
    @Column(nullable = false)
    @Builder.Default
    private Boolean compressEnabled = true;

    /** 备份内容选项 */
    @Column(nullable = false)
    @Builder.Default
    private Boolean includeDatabase = true;

    @Column(nullable = false)
    @Builder.Default
    private Boolean includeRedis = true;

    @Column(nullable = false)
    @Builder.Default
    private Boolean includeStorage = true;

    @Column(nullable = false)
    @Builder.Default
    private Boolean includeTdb2 = true;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /** 更新时间 */
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public enum ScheduleFrequency {
        DAILY, WEEKLY, MONTHLY, MANUAL
    }
}