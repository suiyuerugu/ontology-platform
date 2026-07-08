package com.ontomind.backup.dto;

import lombok.Builder;
import lombok.Data;

/**
 * 备份统计响应DTO
 */
@Data
@Builder
public class BackupStatsResponse {
    private long totalBackups;
    private long successCount;
    private long failedCount;
    private Long totalSizeBytes;
    private String totalSizeReadable;
    private String lastBackupTime;
    private String lastBackupStatus;
    private Boolean scheduledEnabled;
    private String nextBackupTime;
}