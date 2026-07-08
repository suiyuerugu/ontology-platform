import client from './client';

// 备份配置类型
export interface BackupConfig {
  id: string;
  targetDirectory: string;
  scheduledEnabled: boolean;
  scheduleFrequency: 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'MANUAL';
  scheduleTime: string;
  scheduleDayOfWeek: number;
  scheduleDayOfMonth: number;
  retentionDays: number;
  compressEnabled: boolean;
  includeDatabase: boolean;
  includeRedis: boolean;
  includeStorage: boolean;
  includeTdb2: boolean;
  createdAt: string;
  updatedAt: string;
}

// 备份记录类型
export interface BackupRecord {
  id: string;
  type: 'MANUAL' | 'SCHEDULED';
  status: 'RUNNING' | 'SUCCESS' | 'FAILED' | 'PARTIAL';
  fileName: string;
  filePath: string;
  fileSize: number;
  databaseSuccess: boolean;
  redisSuccess: boolean;
  storageSuccess: boolean;
  tdb2Success: boolean;
  durationMs: number;
  errorMessage: string;
  executedBy: string;
  startTime: string;
  endTime: string;
}

// 恢复记录类型
export interface RestoreRecord {
  id: string;
  source: 'BACKUP_RECORD' | 'UPLOAD_FILE' | 'LOCAL_FILE';
  status: 'RUNNING' | 'SUCCESS' | 'FAILED' | 'PARTIAL';
  backupRecordId: string;
  sourceFileName: string;
  sourceFilePath: string;
  databaseSuccess: boolean;
  redisSuccess: boolean;
  storageSuccess: boolean;
  tdb2Success: boolean;
  durationMs: number;
  errorMessage: string;
  executedBy: string;
  startTime: string;
  endTime: string;
}

// 备份统计类型
export interface BackupStats {
  totalBackups: number;
  successCount: number;
  failedCount: number;
  totalSizeBytes: number;
  totalSizeReadable: string;
  lastBackupTime: string;
  lastBackupStatus: string;
  scheduledEnabled: boolean;
  nextBackupTime: string;
}

// 备份配置请求
export interface BackupConfigRequest {
  targetDirectory: string;
  scheduledEnabled: boolean;
  scheduleFrequency: string;
  scheduleTime: string;
  scheduleDayOfWeek: number;
  scheduleDayOfMonth: number;
  retentionDays: number;
  compressEnabled: boolean;
  includeDatabase: boolean;
  includeRedis: boolean;
  includeStorage: boolean;
  includeTdb2: boolean;
}

// 获取备份配置
export const getBackupConfig = async (): Promise<BackupConfig | null> => {
  const res = await client.get('/system/backup/config');
  return res.data;
};

// 保存备份配置
export const saveBackupConfig = async (config: BackupConfigRequest): Promise<BackupConfig> => {
  const res = await client.post('/system/backup/config', config);
  return res.data;
};

// 执行手动备份
export const executeBackup = async (): Promise<BackupRecord> => {
  const res = await client.post('/system/backup/execute');
  return res.data;
};

// 获取备份统计
export const getBackupStats = async (): Promise<BackupStats> => {
  const res = await client.get('/system/backup/stats');
  return res.data;
};

// 获取备份记录列表
export const getBackupRecords = async (
  page: number = 0,
  size: number = 10
): Promise<{ content: BackupRecord[]; totalElements: number; totalPages: number }> => {
  const res = await client.get('/system/backup/records', {
    params: { page, size },
  });
  return res.data;
};

// 获取备份记录详情
export const getBackupRecord = async (id: string): Promise<BackupRecord> => {
  const res = await client.get(`/system/backup/records/${id}`);
  return res.data;
};

// 删除备份记录
export const deleteBackupRecord = async (id: string): Promise<void> => {
  await client.delete(`/system/backup/records/${id}`);
};

// 获取可用备份列表
export const getAvailableBackups = async (): Promise<BackupRecord[]> => {
  const res = await client.get('/system/backup/available');
  return res.data;
};

// 从已有备份恢复
export const restoreFromBackup = async (backupId: string): Promise<RestoreRecord> => {
  const res = await client.post(`/system/backup/restore/${backupId}`);
  return res.data;
};

// 从上传文件恢复
export const restoreFromUpload = async (file: File): Promise<RestoreRecord> => {
  const formData = new FormData();
  formData.append('file', file);
  const res = await client.post('/system/backup/restore/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  });
  return res.data;
};

// 从本地备份文件恢复
export const restoreFromLocal = async (filePath: string): Promise<RestoreRecord> => {
  const res = await client.post('/system/backup/restore/local', null, {
    params: { filePath },
  });
  return res.data;
};

// 获取恢复记录列表
export const getRestoreRecords = async (
  page: number = 0,
  size: number = 10
): Promise<{ content: RestoreRecord[]; totalElements: number; totalPages: number }> => {
  const res = await client.get('/system/backup/restore/records', {
    params: { page, size },
  });
  return res.data;
};

// 获取本地备份目录下的可用文件
export const getLocalBackupFiles = async (): Promise<string[]> => {
  const res = await client.get('/system/backup/local-files');
  return res.data;
};

// 删除恢复记录
export const deleteRestoreRecord = async (id: string): Promise<void> => {
  await client.delete(`/system/backup/restore/records/${id}`);
};

// 下载备份文件
export const getBackupDownloadUrl = (id: string): string => {
  return `/ontomind/api/v1/system/backup/download/${id}`;
};
