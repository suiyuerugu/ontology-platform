package com.ontomind.backup.controller;

import com.ontomind.backup.dto.BackupConfigRequest;
import com.ontomind.backup.dto.BackupStatsResponse;
import com.ontomind.backup.model.BackupConfig;
import com.ontomind.backup.model.BackupRecord;
import com.ontomind.backup.model.RestoreRecord;
import com.ontomind.backup.service.BackupService;
import com.ontomind.common.response.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/**
 * 系统备份管理控制器
 */
@Slf4j
@Tag(name = "备份恢复管理", description = "系统备份与恢复管理接口")
@RestController
@RequestMapping("/api/v1/system/backup")
@RequiredArgsConstructor
public class BackupController {

    private final BackupService backupService;

    @Operation(summary = "获取备份配置")
    @GetMapping("/config")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<BackupConfig> getConfig() {
        Optional<BackupConfig> config = backupService.getConfig();
        return Result.success(config.orElse(null));
    }

    @Operation(summary = "保存备份配置")
    @PostMapping("/config")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<BackupConfig> saveConfig(@RequestBody BackupConfigRequest request) {
        BackupConfig config = backupService.saveConfig(request);
        return Result.success(config);
    }

    @Operation(summary = "手动执行备份")
    @PostMapping("/execute")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<BackupRecord> executeBackup() {
        String userId = "admin"; // TODO: 从 SecurityContext 获取实际用户ID
        BackupRecord record = backupService.executeManualBackup(userId);
        return Result.success(record);
    }

    @Operation(summary = "获取备份统计信息")
    @GetMapping("/stats")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<BackupStatsResponse> getStats() {
        BackupStatsResponse stats = backupService.getStats();
        return Result.success(stats);
    }

    @Operation(summary = "获取备份记录列表")
    @GetMapping("/records")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Page<BackupRecord>> getRecords(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        Pageable pageable = PageRequest.of(page, size);
        Page<BackupRecord> records = backupService.getBackupRecords(pageable);
        return Result.success(records);
    }

    @Operation(summary = "获取备份记录详情")
    @GetMapping("/records/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<BackupRecord> getRecord(@PathVariable String id) {
        Optional<BackupRecord> record = backupService.getBackupRecord(id);
        return Result.success(record.orElse(null));
    }

    @Operation(summary = "删除备份记录")
    @DeleteMapping("/records/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Void> deleteRecord(@PathVariable String id) {
        backupService.deleteBackupRecord(id);
        return Result.success(null);
    }

    @Operation(summary = "获取可用备份列表（用于恢复）")
    @GetMapping("/available")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<List<BackupRecord>> getAvailableBackups() {
        List<BackupRecord> backups = backupService.getAvailableBackups();
        return Result.success(backups);
    }

    @Operation(summary = "从已有备份恢复")
    @PostMapping("/restore/{backupId}")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<RestoreRecord> restoreFromBackup(@PathVariable String backupId) {
        String userId = "admin"; // TODO: 从 SecurityContext 获取实际用户ID
        RestoreRecord record = backupService.restoreFromBackup(backupId, userId);
        return Result.success(record);
    }

    @Operation(summary = "从上传文件恢复")
    @PostMapping("/restore/upload")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<RestoreRecord> restoreFromUpload(@RequestParam("file") MultipartFile file) {
        String userId = "admin"; // TODO: 从 SecurityContext 获取实际用户ID
        RestoreRecord record = backupService.restoreFromUploadedFile(file, userId);
        return Result.success(record);
    }

    @Operation(summary = "从本地备份文件恢复")
    @PostMapping("/restore/local")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<RestoreRecord> restoreFromLocal(@RequestParam("filePath") String filePath) {
        String userId = "admin"; // TODO: 从 SecurityContext 获取实际用户ID
        RestoreRecord record = backupService.restoreFromLocalFile(filePath, userId);
        return Result.success(record);
    }

    @Operation(summary = "获取恢复记录列表")
    @GetMapping("/restore/records")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Page<RestoreRecord>> getRestoreRecords(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        Pageable pageable = PageRequest.of(page, size);
        Page<RestoreRecord> records = backupService.getRestoreRecords(pageable);
        return Result.success(records);
    }

    @Operation(summary = "获取本地备份目录下的可用文件")
    @GetMapping("/local-files")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<List<String>> getLocalBackupFiles() {
        List<String> files = backupService.getLocalBackupFiles();
        return Result.success(files);
    }

    @Operation(summary = "删除恢复记录")
    @DeleteMapping("/restore/records/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Void> deleteRestoreRecord(@PathVariable String id) {
        backupService.deleteRestoreRecord(id);
        return Result.success(null);
    }

    @Operation(summary = "下载备份文件")
    @GetMapping("/download/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Resource> downloadBackup(@PathVariable String id) {
        Optional<BackupRecord> recordOpt = backupService.getBackupRecord(id);
        if (recordOpt.isEmpty()) {
            log.warn("备份记录不存在: {}", id);
            return ResponseEntity.notFound().build();
        }

        BackupRecord record = recordOpt.get();
        if (record.getFilePath() == null || record.getFileName() == null) {
            log.warn("备份文件路径不存在: {}", id);
            return ResponseEntity.notFound().build();
        }

        File file = new File(record.getFilePath());
        if (!file.exists()) {
            log.warn("备份文件不存在: {}", record.getFilePath());
            return ResponseEntity.notFound().build();
        }

        Resource resource = new FileSystemResource(file);
        String encodedFileName = URLEncoder.encode(record.getFileName(), StandardCharsets.UTF_8);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + encodedFileName + "\"")
                .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(file.length()))
                .body(resource);
    }
}
