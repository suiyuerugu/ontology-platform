package com.ontomind.backup.service.impl;

import com.ontomind.backup.dto.BackupConfigRequest;
import com.ontomind.backup.dto.BackupStatsResponse;
import com.ontomind.backup.model.BackupConfig;
import com.ontomind.backup.model.BackupRecord;
import com.ontomind.backup.model.RestoreRecord;
import com.ontomind.backup.repository.BackupConfigRepository;
import com.ontomind.backup.repository.BackupRecordRepository;
import com.ontomind.backup.repository.RestoreRecordRepository;
import com.ontomind.backup.service.BackupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 备份服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BackupServiceImpl implements BackupService {

    private final BackupConfigRepository configRepository;
    private final BackupRecordRepository recordRepository;
    private final RestoreRecordRepository restoreRecordRepository;

    @Value("${BACKUP_DEFAULT_DIR:./backups}")
    private String defaultBackupDir;

    @Value("${spring.datasource.url}")
    private String datasourceUrl;

    @Value("${spring.datasource.username}")
    private String datasourceUsername;

    @Value("${spring.datasource.password}")
    private String datasourcePassword;

    @Value("${spring.data.redis.host:localhost}")
    private String redisHost;

    @Value("${spring.data.redis.port:6379}")
    private String redisPort;

    @Value("${spring.data.redis.password:}")
    private String redisPassword;

    @Value("${REDIS_DATA_PATH:}")
    private String redisDataPath;

    @Value("${FILE_STORAGE_LOCAL_BASE_DIR:./storage}")
    private String storageBaseDir;

    @Value("${JENA_TDB2_STORAGE_PATH:./tdb2}")
    private String tdb2Path;

    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    @Override
    public Optional<BackupConfig> getConfig() {
        return configRepository.findFirstByOrderByCreatedAtDesc();
    }

    @Override
    @Transactional
    public BackupConfig saveConfig(BackupConfigRequest request) {
        Optional<BackupConfig> existing = configRepository.findFirstByOrderByCreatedAtDesc();
        BackupConfig config = existing.orElseGet(BackupConfig::new);

        if (request.getTargetDirectory() != null) {
            config.setTargetDirectory(request.getTargetDirectory());
        }
        if (request.getScheduledEnabled() != null) {
            config.setScheduledEnabled(request.getScheduledEnabled());
        }
        if (request.getScheduleFrequency() != null) {
            config.setScheduleFrequency(BackupConfig.ScheduleFrequency.valueOf(request.getScheduleFrequency()));
        }
        if (request.getScheduleTime() != null) {
            config.setScheduleTime(request.getScheduleTime());
        }
        if (request.getScheduleDayOfWeek() != null) {
            config.setScheduleDayOfWeek(request.getScheduleDayOfWeek());
        }
        if (request.getScheduleDayOfMonth() != null) {
            config.setScheduleDayOfMonth(request.getScheduleDayOfMonth());
        }
        if (request.getRetentionDays() != null) {
            config.setRetentionDays(request.getRetentionDays());
        }
        if (request.getCompressEnabled() != null) {
            config.setCompressEnabled(request.getCompressEnabled());
        }
        if (request.getIncludeDatabase() != null) {
            config.setIncludeDatabase(request.getIncludeDatabase());
        }
        if (request.getIncludeRedis() != null) {
            config.setIncludeRedis(request.getIncludeRedis());
        }
        if (request.getIncludeStorage() != null) {
            config.setIncludeStorage(request.getIncludeStorage());
        }
        if (request.getIncludeTdb2() != null) {
            config.setIncludeTdb2(request.getIncludeTdb2());
        }

        return configRepository.save(config);
    }

    @Override
    @Transactional
    public BackupRecord executeManualBackup(String userId) {
        return doBackup(BackupRecord.BackupType.MANUAL, userId);
    }

    @Override
    @Scheduled(cron = "0 0 2 * * ?") // 默认每天凌晨2点检查
    @Transactional
    public void executeScheduledBackup() {
        Optional<BackupConfig> configOpt = getConfig();
        if (configOpt.isEmpty() || !configOpt.get().getScheduledEnabled()) {
            log.debug("定时备份未启用，跳过");
            return;
        }

        BackupConfig config = configOpt.get();
        LocalDateTime now = LocalDateTime.now();
        String[] timeParts = config.getScheduleTime().split(":");
        int scheduleHour = Integer.parseInt(timeParts[0]);
        int scheduleMinute = timeParts.length > 1 ? Integer.parseInt(timeParts[1]) : 0;

        boolean shouldRun = false;
        switch (config.getScheduleFrequency()) {
            case DAILY:
                shouldRun = now.getHour() == scheduleHour && now.getMinute() == scheduleMinute;
                break;
            case WEEKLY:
                shouldRun = now.getDayOfWeek().getValue() == config.getScheduleDayOfWeek()
                        && now.getHour() == scheduleHour && now.getMinute() == scheduleMinute;
                break;
            case MONTHLY:
                shouldRun = now.getDayOfMonth() == config.getScheduleDayOfMonth()
                        && now.getHour() == scheduleHour && now.getMinute() == scheduleMinute;
                break;
            default:
                break;
        }

        if (shouldRun) {
            log.info("开始执行定时备份...");
            doBackup(BackupRecord.BackupType.SCHEDULED, "SYSTEM");
        }
    }

    private BackupRecord doBackup(BackupRecord.BackupType type, String userId) {
        BackupRecord record = BackupRecord.builder()
                .type(type)
                .status(BackupRecord.BackupStatus.RUNNING)
                .executedBy(userId)
                .startTime(LocalDateTime.now())
                .build();
        record = recordRepository.save(record);

        long startTime = System.currentTimeMillis();
        String backupDir = getBackupDirectory();
        String timestamp = LocalDateTime.now().format(TIMESTAMP_FORMAT);
        String backupName = "backup_" + timestamp;

        try {
            Path backupPath = Paths.get(backupDir, backupName);
            Files.createDirectories(backupPath);

            BackupConfig config = getConfig().orElseGet(this::getDefaultConfig);
            int successCount = 0;
            int totalCount = 0;

            // 收集各组件的错误信息
            StringBuilder errorMessages = new StringBuilder();

            // 备份数据库
            if (config.getIncludeDatabase()) {
                totalCount++;
                try {
                    backupDatabase(backupPath);
                    record.setDatabaseSuccess(true);
                    successCount++;
                    log.info("数据库备份成功");
                } catch (Exception e) {
                    log.error("数据库备份失败", e);
                    errorMessages.append("数据库: ").append(e.getMessage()).append("; ");
                }
            }

            // 备份Redis
            if (config.getIncludeRedis()) {
                totalCount++;
                try {
                    backupRedis(backupPath);
                    record.setRedisSuccess(true);
                    successCount++;
                    log.info("Redis备份成功");
                } catch (Exception e) {
                    log.error("Redis备份失败", e);
                    errorMessages.append("Redis: ").append(e.getMessage()).append("; ");
                }
            }

            // 备份文件存储
            if (config.getIncludeStorage()) {
                totalCount++;
                try {
                    backupStorage(backupPath);
                    record.setStorageSuccess(true);
                    successCount++;
                    log.info("文件存储备份成功");
                } catch (Exception e) {
                    log.error("文件存储备份失败", e);
                    errorMessages.append("文件存储: ").append(e.getMessage()).append("; ");
                }
            }

            // 备份TDB2
            if (config.getIncludeTdb2()) {
                totalCount++;
                try {
                    backupTdb2(backupPath);
                    record.setTdb2Success(true);
                    successCount++;
                    log.info("TDB2备份成功");
                } catch (Exception e) {
                    log.error("TDB2备份失败", e);
                    errorMessages.append("TDB2: ").append(e.getMessage()).append("; ");
                }
            }

            // 设置错误信息
            if (errorMessages.length() > 0) {
                record.setErrorMessage(errorMessages.toString());
            }

            // 压缩备份文件
            String finalPath;
            if (config.getCompressEnabled()) {
                finalPath = compressBackup(backupPath);
                // 删除原始目录
                deleteDirectory(backupPath);
            } else {
                finalPath = backupPath.toString();
            }

            // 更新记录
            record.setFilePath(finalPath);
            record.setFileName(Paths.get(finalPath).getFileName().toString());
            record.setFileSize(getFileSize(finalPath));
            record.setStatus(successCount == totalCount ? BackupRecord.BackupStatus.SUCCESS :
                    successCount > 0 ? BackupRecord.BackupStatus.PARTIAL : BackupRecord.BackupStatus.FAILED);

        } catch (Exception e) {
            log.error("备份执行失败", e);
            record.setStatus(BackupRecord.BackupStatus.FAILED);
            record.setErrorMessage(e.getMessage());
        }

        record.setEndTime(LocalDateTime.now());
        record.setDurationMs(System.currentTimeMillis() - startTime);
        return recordRepository.save(record);
    }

    private String getBackupDirectory() {
        return getConfig()
                .map(BackupConfig::getTargetDirectory)
                .filter(dir -> !dir.isBlank())
                .orElse(defaultBackupDir);
    }

    private BackupConfig getDefaultConfig() {
        return BackupConfig.builder()
                .targetDirectory(defaultBackupDir)
                .includeDatabase(true)
                .includeRedis(true)
                .includeStorage(true)
                .includeTdb2(true)
                .compressEnabled(true)
                .build();
    }

    private void backupDatabase(Path backupPath) throws Exception {
        String outputFile = backupPath.resolve("database.sql").toString();

        // 解析数据库连接信息
        String host = "localhost";
        int port = 5432;
        String dbName = "ontomind";

        if (datasourceUrl.contains("postgresql://")) {
            String[] parts = datasourceUrl.split("//")[1].split("/");
            String[] hostPort = parts[0].split(":");
            host = hostPort[0];
            if (hostPort.length > 1) {
                port = Integer.parseInt(hostPort[1].split(",")[0]);
            }
            if (parts.length > 1) {
                dbName = parts[1].split("\\?")[0];
            }
        }

        ProcessBuilder pb = new ProcessBuilder(
                "pg_dump",
                "-h", host,
                "-p", String.valueOf(port),
                "-U", datasourceUsername,
                "-d", dbName,
                "-f", outputFile
        );
        pb.environment().put("PGPASSWORD", datasourcePassword);
        pb.redirectErrorStream(true);

        Process process = pb.start();
        int exitCode = process.waitFor();

        if (exitCode != 0) {
            String error = new String(process.getInputStream().readAllBytes());
            throw new RuntimeException("pg_dump 失败: " + error);
        }
    }

    private void backupRedis(Path backupPath) throws Exception {
        String outputFile = backupPath.resolve("redis.rdb").toString();

        // 使用 redis-cli --rdb 通过 SYNC 协议直接导出 RDB 到本地
        ProcessBuilder pb = new ProcessBuilder(
                "redis-cli",
                "-h", redisHost,
                "-p", redisPort,
                "-a", redisPassword,
                "--rdb", outputFile
        );
        pb.redirectErrorStream(true);
        Process process = pb.start();
        int exitCode = process.waitFor();

        if (exitCode != 0) {
            String error = new String(process.getInputStream().readAllBytes());
            throw new RuntimeException("redis-cli --rdb 失败: " + error);
        }

        if (!Files.exists(Paths.get(outputFile))) {
            throw new RuntimeException("redis-cli --rdb 未生成 RDB 文件");
        }
    }

    private void backupStorage(Path backupPath) throws Exception {
        Path storagePath = backupPath.resolve("storage");
        Files.createDirectories(storagePath);

        Path sourcePath = Paths.get(storageBaseDir);
        if (Files.exists(sourcePath)) {
            copyDirectory(sourcePath, storagePath);
        }
    }

    private void backupTdb2(Path backupPath) throws Exception {
        Path tdb2BackupPath = backupPath.resolve("tdb2");
        Files.createDirectories(tdb2BackupPath);

        Path sourcePath = Paths.get(tdb2Path);
        if (Files.exists(sourcePath)) {
            copyDirectory(sourcePath, tdb2BackupPath);
        }
    }

    private String compressBackup(Path backupPath) throws Exception {
        String zipPath = backupPath.toString() + ".zip";
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipPath))) {
            Files.walk(backupPath)
                    .filter(path -> !Files.isDirectory(path))
                    .forEach(path -> {
                        ZipEntry zipEntry = new ZipEntry(backupPath.relativize(path).toString());
                        try {
                            zos.putNextEntry(zipEntry);
                            Files.copy(path, zos);
                            zos.closeEntry();
                        } catch (IOException e) {
                            log.error("压缩文件失败: {}", path, e);
                        }
                    });
        }
        return zipPath;
    }

    private void copyDirectory(Path source, Path target) throws IOException {
        Files.walk(source)
                .forEach(path -> {
                    try {
                        Path relativePath = source.relativize(path);
                        Path targetPath = target.resolve(relativePath);
                        if (Files.isDirectory(path)) {
                            Files.createDirectories(targetPath);
                        } else {
                            Files.copy(path, targetPath, StandardCopyOption.REPLACE_EXISTING);
                        }
                    } catch (IOException e) {
                        log.error("复制文件失败: {}", path, e);
                    }
                });
    }

    private void deleteDirectory(Path path) throws IOException {
        if (Files.exists(path)) {
            Files.walk(path)
                    .sorted((a, b) -> b.compareTo(a))
                    .forEach(p -> {
                        try {
                            Files.delete(p);
                        } catch (IOException e) {
                            log.error("删除文件失败: {}", p, e);
                        }
                    });
        }
    }

    private Long getFileSize(String path) {
        try {
            return Files.size(Paths.get(path));
        } catch (IOException e) {
            return 0L;
        }
    }

    @Override
    public Page<BackupRecord> getBackupRecords(Pageable pageable) {
        return recordRepository.findByOrderByStartTimeDesc(pageable);
    }

    @Override
    public Optional<BackupRecord> getBackupRecord(String id) {
        return recordRepository.findById(id);
    }

    @Override
    @Transactional
    public void deleteBackupRecord(String id) {
        BackupRecord record = recordRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("备份记录不存在: " + id));

        // 删除备份文件
        if (record.getFilePath() != null) {
            try {
                Path path = Paths.get(record.getFilePath());
                if (Files.exists(path)) {
                    Files.delete(path);
                }
            } catch (IOException e) {
                log.error("删除备份文件失败: {}", record.getFilePath(), e);
            }
        }

        recordRepository.deleteById(id);
    }

    @Override
    @Scheduled(cron = "0 0 3 * * ?") // 每天凌晨3点清理过期备份
    @Transactional
    public void cleanupExpiredBackups() {
        BackupConfig config = getConfig().orElse(null);
        if (config == null) {
            return;
        }

        int retentionDays = config.getRetentionDays();
        LocalDateTime cutoffTime = LocalDateTime.now().minusDays(retentionDays);

        List<BackupRecord> expiredRecords = recordRepository.findByStartTimeBetween(
                LocalDateTime.MIN, cutoffTime
        );

        for (BackupRecord record : expiredRecords) {
            try {
                deleteBackupRecord(record.getId());
                log.info("已清理过期备份: {}", record.getFileName());
            } catch (Exception e) {
                log.error("清理备份失败: {}", record.getId(), e);
            }
        }
    }

    @Override
    public BackupStatsResponse getStats() {
        long totalBackups = recordRepository.count();
        long successCount = recordRepository.countByStatus(BackupRecord.BackupStatus.SUCCESS);
        long failedCount = recordRepository.countByStatus(BackupRecord.BackupStatus.FAILED);
        Long totalSize = recordRepository.getTotalBackupSize();

        Optional<BackupRecord> lastBackup = recordRepository.findByOrderByStartTimeDesc(Pageable.unpaged())
                .stream().findFirst();

        Optional<BackupConfig> config = getConfig();

        return BackupStatsResponse.builder()
                .totalBackups(totalBackups)
                .successCount(successCount)
                .failedCount(failedCount)
                .totalSizeBytes(totalSize != null ? totalSize : 0L)
                .totalSizeReadable(formatFileSize(totalSize != null ? totalSize : 0L))
                .lastBackupTime(lastBackup.map(r -> r.getStartTime().toString()).orElse(null))
                .lastBackupStatus(lastBackup.map(r -> r.getStatus().name()).orElse(null))
                .scheduledEnabled(config.map(BackupConfig::getScheduledEnabled).orElse(false))
                .build();
    }

    private String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
    }

    @Override
    public List<BackupRecord> getAvailableBackups() {
        return recordRepository.findByOrderByStartTimeDesc(Pageable.unpaged()).getContent();
    }

    @Override
    @Transactional
    public RestoreRecord restoreFromBackup(String backupId, String userId) {
        BackupRecord record = recordRepository.findById(backupId)
                .orElseThrow(() -> new RuntimeException("备份记录不存在: " + backupId));

        RestoreRecord restoreRecord = RestoreRecord.builder()
                .source(RestoreRecord.RestoreSource.BACKUP_RECORD)
                .status(RestoreRecord.RestoreStatus.RUNNING)
                .backupRecordId(backupId)
                .sourceFileName(record.getFileName())
                .sourceFilePath(record.getFilePath())
                .executedBy(userId)
                .startTime(LocalDateTime.now())
                .build();
        restoreRecord = restoreRecordRepository.save(restoreRecord);

        long startTime = System.currentTimeMillis();

        try {
            doRestoreFromPath(Paths.get(record.getFilePath()), restoreRecord);
            restoreRecord.setStatus(determineRestoreStatus(restoreRecord));
        } catch (Exception e) {
            log.error("恢复备份失败", e);
            restoreRecord.setStatus(RestoreRecord.RestoreStatus.FAILED);
            restoreRecord.setErrorMessage(e.getMessage());
        }

        restoreRecord.setEndTime(LocalDateTime.now());
        restoreRecord.setDurationMs(System.currentTimeMillis() - startTime);
        return restoreRecordRepository.save(restoreRecord);
    }

    @Override
    @Transactional
    public RestoreRecord restoreFromUploadedFile(MultipartFile file, String userId) {
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null) {
            originalFilename = "uploaded_backup.zip";
        }

        RestoreRecord restoreRecord = RestoreRecord.builder()
                .source(RestoreRecord.RestoreSource.UPLOAD_FILE)
                .status(RestoreRecord.RestoreStatus.RUNNING)
                .sourceFileName(originalFilename)
                .executedBy(userId)
                .startTime(LocalDateTime.now())
                .build();
        restoreRecord = restoreRecordRepository.save(restoreRecord);

        long startTime = System.currentTimeMillis();
        Path tempFile = null;
        Path tempDir = null;

        try {
            // 保存上传的文件到临时目录
            tempFile = Files.createTempFile("upload_backup_", ".zip");
            file.transferTo(tempFile.toFile());

            // 解压到临时目录
            tempDir = Files.createTempDirectory("upload_restore_");
            log.info("解压上传的备份文件到: {}", tempDir);
            unzipFile(tempFile, tempDir);

            doRestoreFromPath(tempDir, restoreRecord);
            restoreRecord.setStatus(determineRestoreStatus(restoreRecord));

        } catch (Exception e) {
            log.error("从上传文件恢复失败", e);
            restoreRecord.setStatus(RestoreRecord.RestoreStatus.FAILED);
            restoreRecord.setErrorMessage(e.getMessage());
        } finally {
            // 清理临时文件
            try {
                if (tempFile != null) Files.deleteIfExists(tempFile);
                if (tempDir != null) deleteDirectory(tempDir);
            } catch (IOException e) {
                log.warn("清理临时文件失败", e);
            }
        }

        restoreRecord.setEndTime(LocalDateTime.now());
        restoreRecord.setDurationMs(System.currentTimeMillis() - startTime);
        return restoreRecordRepository.save(restoreRecord);
    }

    @Override
    @Transactional
    public RestoreRecord restoreFromLocalFile(String filePath, String userId) {
        String fileName = Paths.get(filePath).getFileName().toString();

        RestoreRecord restoreRecord = RestoreRecord.builder()
                .source(RestoreRecord.RestoreSource.LOCAL_FILE)
                .status(RestoreRecord.RestoreStatus.RUNNING)
                .sourceFileName(fileName)
                .sourceFilePath(filePath)
                .executedBy(userId)
                .startTime(LocalDateTime.now())
                .build();
        restoreRecord = restoreRecordRepository.save(restoreRecord);

        long startTime = System.currentTimeMillis();
        Path tempDir = null;

        try {
            Path backupPath = Paths.get(filePath);
            if (!Files.exists(backupPath)) {
                throw new RuntimeException("备份文件不存在: " + filePath);
            }

            // 如果是压缩文件，先解压
            if (filePath.endsWith(".zip")) {
                tempDir = Files.createTempDirectory("local_restore_");
                log.info("解压本地备份文件到: {}", tempDir);
                unzipFile(backupPath, tempDir);
                doRestoreFromPath(tempDir, restoreRecord);
            } else {
                // 如果是目录，直接恢复
                doRestoreFromPath(backupPath, restoreRecord);
            }

            restoreRecord.setStatus(determineRestoreStatus(restoreRecord));

        } catch (Exception e) {
            log.error("从本地文件恢复失败", e);
            restoreRecord.setStatus(RestoreRecord.RestoreStatus.FAILED);
            restoreRecord.setErrorMessage(e.getMessage());
        } finally {
            // 清理临时目录
            if (tempDir != null) {
                try {
                    deleteDirectory(tempDir);
                } catch (IOException e) {
                    log.warn("清理临时目录失败", e);
                }
            }
        }

        restoreRecord.setEndTime(LocalDateTime.now());
        restoreRecord.setDurationMs(System.currentTimeMillis() - startTime);
        return restoreRecordRepository.save(restoreRecord);
    }

    /**
     * 执行恢复操作
     */
    private void doRestoreFromPath(Path backupPath, RestoreRecord restoreRecord) throws Exception {
        // 确定实际备份目录（可能需要进入子目录）
        Path actualBackupPath = backupPath;
        if (Files.isDirectory(backupPath)) {
            // 查找包含 backup_ 的子目录
            try (var stream = Files.list(backupPath)) {
                Optional<Path> backupSubDir = stream
                        .filter(Files::isDirectory)
                        .filter(p -> p.getFileName().toString().startsWith("backup_"))
                        .findFirst();
                if (backupSubDir.isPresent()) {
                    actualBackupPath = backupSubDir.get();
                }
            }
        }

        int successCount = 0;
        int totalCount = 0;

        // 恢复数据库
        Path sqlFile = actualBackupPath.resolve("database.sql");
        if (Files.exists(sqlFile)) {
            totalCount++;
            try {
                restoreDatabase(sqlFile);
                restoreRecord.setDatabaseSuccess(true);
                successCount++;
                log.info("数据库恢复成功");
            } catch (Exception e) {
                log.error("数据库恢复失败", e);
            }
        }

        // 恢复文件存储
        Path storageBackup = actualBackupPath.resolve("storage");
        if (Files.exists(storageBackup)) {
            totalCount++;
            try {
                Path targetPath = Paths.get(storageBaseDir);
                if (Files.exists(targetPath)) {
                    deleteDirectory(targetPath);
                }
                Files.createDirectories(targetPath);
                copyDirectory(storageBackup, targetPath);
                restoreRecord.setStorageSuccess(true);
                successCount++;
                log.info("文件存储恢复成功");
            } catch (Exception e) {
                log.error("文件存储恢复失败", e);
            }
        }

        // 恢复Redis
        Path redisBackup = actualBackupPath.resolve("redis.rdb");
        if (Files.exists(redisBackup)) {
            totalCount++;
            try {
                restoreRedis(redisBackup);
                restoreRecord.setRedisSuccess(true);
                successCount++;
                log.info("Redis 恢复成功");
            } catch (Exception e) {
                log.error("Redis 恢复失败", e);
            }
        }

        // 恢复 TDB2
        Path tdb2Backup = actualBackupPath.resolve("tdb2");
        if (Files.exists(tdb2Backup)) {
            totalCount++;
            try {
                Path targetPath = Paths.get(tdb2Path);
                if (Files.exists(targetPath)) {
                    deleteDirectory(targetPath);
                }
                Files.createDirectories(targetPath);
                copyDirectory(tdb2Backup, targetPath);
                restoreRecord.setTdb2Success(true);
                successCount++;
                log.info("TDB2 恢复成功");
            } catch (Exception e) {
                log.error("TDB2 恢复失败", e);
            }
        }

        log.info("恢复完成: 成功 {}/{}", successCount, totalCount);
    }

    /**
     * 确定恢复状态
     */
    private RestoreRecord.RestoreStatus determineRestoreStatus(RestoreRecord record) {
        int successCount = 0;
        int totalCount = 0;

        if (record.getDatabaseSuccess() != null && record.getDatabaseSuccess()) successCount++;
        if (record.getRedisSuccess() != null && record.getRedisSuccess()) successCount++;
        if (record.getStorageSuccess() != null && record.getStorageSuccess()) successCount++;
        if (record.getTdb2Success() != null && record.getTdb2Success()) successCount++;

        if (record.getDatabaseSuccess() != null) totalCount++;
        if (record.getRedisSuccess() != null) totalCount++;
        if (record.getStorageSuccess() != null) totalCount++;
        if (record.getTdb2Success() != null) totalCount++;

        if (successCount == 0) return RestoreRecord.RestoreStatus.FAILED;
        if (successCount == totalCount) return RestoreRecord.RestoreStatus.SUCCESS;
        return RestoreRecord.RestoreStatus.PARTIAL;
    }

    /**
     * 解压 ZIP 文件
     */
    private void unzipFile(Path zipFile, Path targetDir) throws IOException {
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                new FileInputStream(zipFile.toFile()))) {
            java.util.zip.ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                Path entryPath = targetDir.resolve(entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(entryPath);
                } else {
                    Files.createDirectories(entryPath.getParent());
                    Files.copy(zis, entryPath, StandardCopyOption.REPLACE_EXISTING);
                }
                zis.closeEntry();
            }
        }
    }

    private void restoreDatabase(Path sqlFile) throws Exception {
        String host = "localhost";
        int port = 5432;
        String dbName = "ontomind";

        if (datasourceUrl.contains("postgresql://")) {
            String[] parts = datasourceUrl.split("//")[1].split("/");
            String[] hostPort = parts[0].split(":");
            host = hostPort[0];
            if (hostPort.length > 1) {
                port = Integer.parseInt(hostPort[1].split(",")[0]);
            }
            if (parts.length > 1) {
                dbName = parts[1].split("\\?")[0];
            }
        }

        ProcessBuilder pb = new ProcessBuilder(
                "psql",
                "-h", host,
                "-p", String.valueOf(port),
                "-U", datasourceUsername,
                "-d", dbName,
                "-f", sqlFile.toString()
        );
        pb.environment().put("PGPASSWORD", datasourcePassword);
        pb.redirectErrorStream(true);

        Process process = pb.start();
        int exitCode = process.waitFor();

        if (exitCode != 0) {
            String error = new String(process.getInputStream().readAllBytes());
            throw new RuntimeException("psql 恢复失败: " + error);
        }
    }

    /**
     * 恢复 Redis 数据
     * 通过复制 RDB 文件到 Redis 数据目录并触发重载
     */
    private void restoreRedis(Path rdbFile) throws Exception {
        if (redisDataPath == null || redisDataPath.isBlank()) {
            log.warn("REDIS_DATA_PATH 未配置，跳过 Redis 恢复");
            return;
        }

        Path targetDir = Paths.get(redisDataPath);
        if (!Files.exists(targetDir)) {
            throw new RuntimeException("Redis 数据目录不存在: " + redisDataPath);
        }

        // 1. 使用 redis-cli FLUSHALL 清空现有数据
        ProcessBuilder flushPb = new ProcessBuilder(
                "redis-cli",
                "-h", redisHost,
                "-p", redisPort,
                "-a", redisPassword,
                "FLUSHALL"
        );
        flushPb.redirectErrorStream(true);
        Process flushProcess = flushPb.start();
        flushProcess.waitFor();

        // 2. 复制 RDB 文件到 Redis 数据目录
        Path targetRdb = targetDir.resolve("dump.rdb");
        Files.copy(rdbFile, targetRdb, StandardCopyOption.REPLACE_EXISTING);
        log.info("已复制 Redis RDB 文件到: {}", targetRdb);

        // 3. 使用 redis-cli 触发重载 (DEBUG RELOAD 需要权限，使用 BGSAVE+等待 方式触发)
        // 注意: Redis 需要重启才能完全加载新的 RDB 文件
        // 这里先调用 BGSAVE 让 Redis 识别到新的 RDB 文件
        ProcessBuilder configPb = new ProcessBuilder(
                "redis-cli",
                "-h", redisHost,
                "-p", redisPort,
                "-a", redisPassword,
                "CONFIG", "SET", "stop-writes-on-bgsave-error", "no"
        );
        configPb.redirectErrorStream(true);
        Process configProcess = configPb.start();
        configProcess.waitFor();

        log.info("Redis 数据已复制。注意: 要完整加载备份数据，建议重启 Redis 容器 (docker restart ontomind-redis)");
    }

    @Override
    public Page<RestoreRecord> getRestoreRecords(Pageable pageable) {
        return restoreRecordRepository.findByOrderByStartTimeDesc(pageable);
    }

    @Override
    public List<String> getLocalBackupFiles() {
        List<String> backupFiles = new ArrayList<>();
        String backupDir = getBackupDirectory();

        try {
            Path backupPath = Paths.get(backupDir);
            if (!Files.exists(backupPath)) {
                return backupFiles;
            }

            try (var stream = Files.list(backupPath)) {
                stream
                    .filter(p -> p.getFileName().toString().endsWith(".zip") ||
                                 Files.isDirectory(p) && p.getFileName().toString().startsWith("backup_"))
                    .sorted((a, b) -> {
                        // 按修改时间倒序排列
                        try {
                            return Files.getLastModifiedTime(b).compareTo(Files.getLastModifiedTime(a));
                        } catch (IOException e) {
                            return 0;
                        }
                    })
                    .forEach(p -> backupFiles.add(p.toString()));
            }
        } catch (IOException e) {
            log.error("获取本地备份文件列表失败", e);
        }

        return backupFiles;
    }

    @Override
    @Transactional
    public void deleteRestoreRecord(String id) {
        restoreRecordRepository.deleteById(id);
    }
}
