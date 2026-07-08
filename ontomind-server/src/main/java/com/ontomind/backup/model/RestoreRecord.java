package com.ontomind.backup.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/**
 * 恢复记录实体
 * 记录每次恢复操作的详细信息
 */
@Data
@Entity
@Table(name = "tm_restore_record")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RestoreRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    /** 恢复来源：BACKUP_RECORD（从已有备份恢复）、UPLOAD_FILE（从上传文件恢复）、LOCAL_FILE（从本地目录恢复） */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RestoreSource source;

    /** 恢复状态：RUNNING, SUCCESS, FAILED, PARTIAL */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private RestoreStatus status = RestoreStatus.RUNNING;

    /** 来源备份记录ID（从已有备份恢复时） */
    private String backupRecordId;

    /** 来源文件名 */
    private String sourceFileName;

    /** 来源文件路径 */
    private String sourceFilePath;

    /** 数据库恢复是否成功 */
    @Builder.Default
    private Boolean databaseSuccess = false;

    /** Redis 恢复是否成功 */
    @Builder.Default
    private Boolean redisSuccess = false;

    /** 文件存储恢复是否成功 */
    @Builder.Default
    private Boolean storageSuccess = false;

    /** TDB2 恢复是否成功 */
    @Column(name = "tdb2_success")
    @Builder.Default
    private Boolean tdb2Success = false;

    /** 恢复耗时（毫秒） */
    private Long durationMs;

    /** 错误信息 */
    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    /** 执行恢复的用户ID */
    private String executedBy;

    /** 开始时间 */
    private LocalDateTime startTime;

    /** 结束时间 */
    private LocalDateTime endTime;

    @PrePersist
    protected void onCreate() {
        if (startTime == null) {
            startTime = LocalDateTime.now();
        }
    }

    public enum RestoreSource {
        BACKUP_RECORD, UPLOAD_FILE, LOCAL_FILE
    }

    public enum RestoreStatus {
        RUNNING, SUCCESS, FAILED, PARTIAL
    }
}
