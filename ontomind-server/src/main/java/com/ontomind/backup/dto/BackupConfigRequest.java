package com.ontomind.backup.dto;

import lombok.Data;
import java.time.LocalDateTime;

/**
 * 备份配置请求DTO
 */
@Data
public class BackupConfigRequest {
    private String targetDirectory;
    private Boolean scheduledEnabled;
    private String scheduleFrequency;  // DAILY, WEEKLY, MONTHLY, MANUAL
    private String scheduleTime;       // HH:mm
    private Integer scheduleDayOfWeek; // 1-7
    private Integer scheduleDayOfMonth; // 1-28
    private Integer retentionDays;
    private Boolean compressEnabled;
    private Boolean includeDatabase;
    private Boolean includeRedis;
    private Boolean includeStorage;
    private Boolean includeTdb2;
}