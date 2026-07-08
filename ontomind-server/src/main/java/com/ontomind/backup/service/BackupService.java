package com.ontomind.backup.service;

import com.ontomind.backup.dto.BackupConfigRequest;
import com.ontomind.backup.dto.BackupStatsResponse;
import com.ontomind.backup.model.BackupConfig;
import com.ontomind.backup.model.BackupRecord;
import com.ontomind.backup.model.RestoreRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Optional;

/**
 * 备份服务接口
 */
public interface BackupService {

    /**
     * 获取当前备份配置
     */
    Optional<BackupConfig> getConfig();

    /**
     * 保存备份配置
     */
    BackupConfig saveConfig(BackupConfigRequest request);

    /**
     * 手动执行备份
     * @param userId 执行用户ID
     * @return 备份记录
     */
    BackupRecord executeManualBackup(String userId);

    /**
     * 执行定时备份（由调度器调用）
     */
    void executeScheduledBackup();

    /**
     * 获取备份记录列表
     */
    Page<BackupRecord> getBackupRecords(Pageable pageable);

    /**
     * 获取备份记录详情
     */
    Optional<BackupRecord> getBackupRecord(String id);

    /**
     * 删除备份记录及文件
     */
    void deleteBackupRecord(String id);

    /**
     * 清理过期备份
     */
    void cleanupExpiredBackups();

    /**
     * 获取备份统计信息
     */
    BackupStatsResponse getStats();

    /**
     * 获取可用的备份文件列表
     */
    List<BackupRecord> getAvailableBackups();

    /**
     * 从已有备份记录恢复
     * @param backupId 备份记录ID
     * @param userId 执行用户ID
     * @return 恢复记录
     */
    RestoreRecord restoreFromBackup(String backupId, String userId);

    /**
     * 从上传的备份文件恢复
     * @param file 上传的备份文件
     * @param userId 执行用户ID
     * @return 恢复记录
     */
    RestoreRecord restoreFromUploadedFile(MultipartFile file, String userId);

    /**
     * 从本地备份目录恢复（./backups 下的文件）
     * @param filePath 本地备份文件路径
     * @param userId 执行用户ID
     * @return 恢复记录
     */
    RestoreRecord restoreFromLocalFile(String filePath, String userId);

    /**
     * 获取恢复记录列表
     */
    Page<RestoreRecord> getRestoreRecords(Pageable pageable);

    /**
     * 获取备份目录下的可用备份文件
     */
    List<String> getLocalBackupFiles();

    /**
     * 删除恢复记录
     */
    void deleteRestoreRecord(String id);
}