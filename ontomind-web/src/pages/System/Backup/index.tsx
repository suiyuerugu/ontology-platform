import React, { useState, useEffect } from 'react';
import {
  Card,
  Row,
  Col,
  Statistic,
  Button,
  Table,
  Tag,
  Modal,
  Form,
  Input,
  Select,
  InputNumber,
  Switch,
  Space,
  message,
  Popconfirm,
  Tooltip,
  Divider,
  Upload,
  Radio,
  Tabs,
} from 'antd';
import {
  CloudUploadOutlined,
  CloudDownloadOutlined,
  SettingOutlined,
  ReloadOutlined,
  DeleteOutlined,
  ClockCircleOutlined,
  DatabaseOutlined,
  FileZipOutlined,
  WarningOutlined,
  UndoOutlined,
  FolderOpenOutlined,
  UploadOutlined,
} from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import type { UploadFile } from 'antd/es/upload/interface';
import dayjs from 'dayjs';
import {
  BackupConfig,
  BackupRecord,
  BackupStats,
  BackupConfigRequest,
  RestoreRecord,
  getBackupConfig,
  saveBackupConfig,
  executeBackup,
  getBackupStats,
  getBackupRecords,
  deleteBackupRecord,
  restoreFromBackup,
  restoreFromUpload,
  restoreFromLocal,
  getRestoreRecords,
  getLocalBackupFiles,
  deleteRestoreRecord,
} from '@/api/backup';

const { Option } = Select;

const BackupManagement: React.FC = () => {
  const [stats, setStats] = useState<BackupStats | null>(null);
  const [records, setRecords] = useState<BackupRecord[]>([]);
  const [restoreRecords, setRestoreRecords] = useState<RestoreRecord[]>([]);
  const [loading, setLoading] = useState(false);
  const [restoreLoading, setRestoreLoading] = useState(false);
  const [executing, setExecuting] = useState(false);
  const [configModalVisible, setConfigModalVisible] = useState(false);
  const [restoreModalVisible, setRestoreModalVisible] = useState(false);
  const [selectedBackup, setSelectedBackup] = useState<BackupRecord | null>(null);
  const [config, setConfig] = useState<BackupConfig | null>(null);
  const [form] = Form.useForm();
  const [pagination, setPagination] = useState({ current: 1, pageSize: 10, total: 0 });
  const [restorePagination, setRestorePagination] = useState({ current: 1, pageSize: 10, total: 0 });
  const [localFiles, setLocalFiles] = useState<string[]>([]);
  const [selectedLocalFile, setSelectedLocalFile] = useState<string>('');
  const [uploadedFile, setUploadedFile] = useState<File | null>(null);

  // 加载统计数据
  const loadStats = async () => {
    try {
      const data = await getBackupStats();
      setStats(data);
    } catch (error) {
      console.error('加载统计失败', error);
    }
  };

  // 加载备份记录
  const loadRecords = async (page = 0, size = 10) => {
    setLoading(true);
    try {
      const data = await getBackupRecords(page, size);
      setRecords(data.content);
      setPagination({
        current: page + 1,
        pageSize: size,
        total: data.totalElements,
      });
    } catch (error) {
      console.error('加载记录失败', error);
    } finally {
      setLoading(false);
    }
  };

  // 加载恢复记录
  const loadRestoreRecords = async (page = 0, size = 10) => {
    setRestoreLoading(true);
    try {
      const data = await getRestoreRecords(page, size);
      setRestoreRecords(data.content);
      setRestorePagination({
        current: page + 1,
        pageSize: size,
        total: data.totalElements,
      });
    } catch (error) {
      console.error('加载恢复记录失败', error);
    } finally {
      setRestoreLoading(false);
    }
  };

  // 加载配置
  const loadConfig = async () => {
    try {
      const data = await getBackupConfig();
      setConfig(data);
      if (data) {
        form.setFieldsValue(data);
      }
    } catch (error) {
      console.error('加载配置失败', error);
    }
  };

  // 加载本地备份文件
  const loadLocalFiles = async () => {
    try {
      const files = await getLocalBackupFiles();
      setLocalFiles(files);
    } catch (error) {
      console.error('加载本地备份文件失败', error);
    }
  };

  useEffect(() => {
    loadStats();
    loadRecords();
    loadRestoreRecords();
    loadConfig();
  }, []);

  // 执行备份
  const handleExecuteBackup = async () => {
    setExecuting(true);
    try {
      message.loading({ content: '正在执行备份...', key: 'backup', duration: 0 });
      const record = await executeBackup();
      if (record.status === 'SUCCESS') {
        message.success({ content: '备份执行成功！', key: 'backup' });
      } else if (record.status === 'PARTIAL') {
        message.warning({ content: '备份部分成功，请检查详情', key: 'backup' });
      } else {
        message.error({ content: '备份执行失败', key: 'backup' });
      }
      loadStats();
      loadRecords();
    } catch (error: any) {
      message.error({ content: error.message || '备份执行失败', key: 'backup' });
    } finally {
      setExecuting(false);
    }
  };

  // 保存配置
  const handleSaveConfig = async (values: BackupConfigRequest) => {
    try {
      await saveBackupConfig(values);
      message.success('配置保存成功');
      setConfigModalVisible(false);
      loadConfig();
    } catch (error: any) {
      message.error(error.message || '保存失败');
    }
  };

  // 删除备份
  const handleDeleteBackup = async (id: string) => {
    try {
      await deleteBackupRecord(id);
      message.success('删除成功');
      loadStats();
      loadRecords(pagination.current - 1, pagination.pageSize);
    } catch (error: any) {
      message.error(error.message || '删除失败');
    }
  };

  // 从备份恢复（从备份记录表格中点击恢复）
  const handleRestoreFromRecord = async () => {
    if (!selectedBackup) return;

    try {
      message.loading({ content: '正在恢复备份...', key: 'restore', duration: 0 });
      const record = await restoreFromBackup(selectedBackup.id);
      if (record.status === 'SUCCESS') {
        message.success({ content: '恢复成功！', key: 'restore' });
      } else if (record.status === 'PARTIAL') {
        message.warning({ content: '恢复部分成功，请检查详情', key: 'restore' });
      } else {
        message.error({ content: '恢复失败', key: 'restore' });
      }
      setRestoreModalVisible(false);
      loadRestoreRecords();
    } catch (error: any) {
      message.error({ content: error.message || '恢复失败', key: 'restore' });
    }
  };

  // 打开恢复弹窗
  const handleOpenRestoreModal = async () => {
    await loadLocalFiles();
    setSelectedBackup(null);
    setSelectedLocalFile('');
    setUploadedFile(null);
    setRestoreModalVisible(true);
  };

  // 从本地文件恢复
  const handleRestoreFromLocal = async () => {
    if (!selectedLocalFile) {
      message.warning('请选择要恢复的备份文件');
      return;
    }

    try {
      message.loading({ content: '正在从本地文件恢复...', key: 'restore', duration: 0 });
      const record = await restoreFromLocal(selectedLocalFile);
      if (record.status === 'SUCCESS') {
        message.success({ content: '恢复成功！', key: 'restore' });
      } else if (record.status === 'PARTIAL') {
        message.warning({ content: '恢复部分成功，请检查详情', key: 'restore' });
      } else {
        message.error({ content: '恢复失败', key: 'restore' });
      }
      setRestoreModalVisible(false);
      loadRestoreRecords();
    } catch (error: any) {
      message.error({ content: error.message || '恢复失败', key: 'restore' });
    }
  };

  // 从上传文件恢复
  const handleRestoreFromUpload = async () => {
    if (!uploadedFile) {
      message.warning('请选择要上传的备份文件');
      return;
    }

    try {
      message.loading({ content: '正在从上传文件恢复...', key: 'restore', duration: 0 });
      const record = await restoreFromUpload(uploadedFile);
      if (record.status === 'SUCCESS') {
        message.success({ content: '恢复成功！', key: 'restore' });
      } else if (record.status === 'PARTIAL') {
        message.warning({ content: '恢复部分成功，请检查详情', key: 'restore' });
      } else {
        message.error({ content: '恢复失败', key: 'restore' });
      }
      setRestoreModalVisible(false);
      loadRestoreRecords();
    } catch (error: any) {
      message.error({ content: error.message || '恢复失败', key: 'restore' });
    }
  };

  // 删除恢复记录
  const handleDeleteRestoreRecord = async (id: string) => {
    try {
      await deleteRestoreRecord(id);
      message.success('删除成功');
      loadRestoreRecords(restorePagination.current - 1, restorePagination.pageSize);
    } catch (error: any) {
      message.error(error.message || '删除失败');
    }
  };

  // 状态颜色映射
  const statusColorMap: Record<string, string> = {
    SUCCESS: 'success',
    FAILED: 'error',
    RUNNING: 'processing',
    PARTIAL: 'warning',
  };

  // 状态文本映射
  const statusTextMap: Record<string, string> = {
    SUCCESS: '成功',
    FAILED: '失败',
    RUNNING: '执行中',
    PARTIAL: '部分成功',
  };

  // 类型文本映射
  const typeTextMap: Record<string, string> = {
    MANUAL: '手动备份',
    SCHEDULED: '定时备份',
  };

  // 恢复来源文本映射
  const sourceTextMap: Record<string, string> = {
    BACKUP_RECORD: '已有备份',
    UPLOAD_FILE: '上传文件',
    LOCAL_FILE: '本地文件',
  };

  // 格式化文件大小
  const formatFileSize = (bytes: number) => {
    if (!bytes) return '-';
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    if (bytes < 1024 * 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
    return `${(bytes / 1024 / 1024 / 1024).toFixed(2)} GB`;
  };

  // 格式化时长
  const formatDuration = (ms: number) => {
    if (!ms) return '-';
    if (ms < 1000) return `${ms}ms`;
    if (ms < 60000) return `${(ms / 1000).toFixed(1)}s`;
    return `${(ms / 60000).toFixed(1)}min`;
  };

  // 备份记录列定义
  const columns: ColumnsType<BackupRecord> = [
    {
      title: '备份时间',
      dataIndex: 'startTime',
      key: 'startTime',
      width: 180,
      render: (text) => text ? dayjs(text).format('YYYY-MM-DD HH:mm:ss') : '-',
    },
    {
      title: '类型',
      dataIndex: 'type',
      key: 'type',
      width: 100,
      render: (type) => typeTextMap[type] || type,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 100,
      render: (status) => (
        <Tag color={statusColorMap[status]}>{statusTextMap[status]}</Tag>
      ),
    },
    {
      title: '文件名',
      dataIndex: 'fileName',
      key: 'fileName',
      ellipsis: true,
    },
    {
      title: '文件大小',
      dataIndex: 'fileSize',
      key: 'fileSize',
      width: 100,
      render: formatFileSize,
    },
    {
      title: '备份内容',
      key: 'components',
      width: 200,
      render: (_, record) => (
        <Space size="small">
          <Tooltip title={record.databaseSuccess ? '数据库备份成功' : '数据库备份失败'}>
            <Tag color={record.databaseSuccess ? 'success' : 'error'}>DB</Tag>
          </Tooltip>
          <Tooltip title={record.redisSuccess ? 'Redis备份成功' : 'Redis备份失败'}>
            <Tag color={record.redisSuccess ? 'success' : 'error'}>Redis</Tag>
          </Tooltip>
          <Tooltip title={record.storageSuccess ? '文件存储备份成功' : '文件存储备份失败'}>
            <Tag color={record.storageSuccess ? 'success' : 'error'}>存储</Tag>
          </Tooltip>
          <Tooltip title={record.tdb2Success ? 'TDB2备份成功' : 'TDB2备份失败'}>
            <Tag color={record.tdb2Success ? 'success' : 'error'}>TDB2</Tag>
          </Tooltip>
        </Space>
      ),
    },
    {
      title: '错误信息',
      dataIndex: 'errorMessage',
      key: 'errorMessage',
      width: 200,
      ellipsis: true,
      render: (text) => text ? (
        <Tooltip title={text}>
          <span style={{ color: '#ff4d4f' }}>{text}</span>
        </Tooltip>
      ) : '-',
    },
    {
      title: '耗时',
      dataIndex: 'durationMs',
      key: 'durationMs',
      width: 80,
      render: formatDuration,
    },
    {
      title: '操作',
      key: 'actions',
      width: 200,
      render: (_, record) => (
        <Space>
          {record.fileName && (
            <Tooltip title="下载备份文件">
              <Button
                type="link"
                size="small"
                icon={<CloudDownloadOutlined />}
                onClick={() => {
                  window.open(`/ontomind/api/v1/system/backup/download/${record.id}`, '_blank');
                }}
              >
                下载
              </Button>
            </Tooltip>
          )}
          {record.status === 'SUCCESS' && (
            <Tooltip title="从备份恢复数据">
              <Button
                type="link"
                size="small"
                onClick={() => {
                  setSelectedBackup(record);
                  setRestoreModalVisible(true);
                }}
              >
                恢复
              </Button>
            </Tooltip>
          )}
          <Popconfirm
            title="确定删除此备份？"
            onConfirm={() => handleDeleteBackup(record.id)}
          >
            <Button type="link" size="small" danger>
              删除
            </Button>
          </Popconfirm>
        </Space>
      ),
    },
  ];

  // 恢复记录列定义
  const restoreColumns: ColumnsType<RestoreRecord> = [
    {
      title: '恢复时间',
      dataIndex: 'startTime',
      key: 'startTime',
      width: 180,
      render: (text) => text ? dayjs(text).format('YYYY-MM-DD HH:mm:ss') : '-',
    },
    {
      title: '来源',
      dataIndex: 'source',
      key: 'source',
      width: 100,
      render: (source) => <Tag color="blue">{sourceTextMap[source] || source}</Tag>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 100,
      render: (status) => (
        <Tag color={statusColorMap[status]}>{statusTextMap[status]}</Tag>
      ),
    },
    {
      title: '来源文件',
      dataIndex: 'sourceFileName',
      key: 'sourceFileName',
      ellipsis: true,
      render: (text) => text || '-',
    },
    {
      title: '恢复内容',
      key: 'components',
      width: 200,
      render: (_, record) => (
        <Space size="small">
          <Tooltip title="数据库">
            <Tag color={record.databaseSuccess ? 'success' : 'default'}>DB</Tag>
          </Tooltip>
          <Tooltip title="Redis">
            <Tag color={record.redisSuccess ? 'success' : 'default'}>Redis</Tag>
          </Tooltip>
          <Tooltip title="文件存储">
            <Tag color={record.storageSuccess ? 'success' : 'default'}>存储</Tag>
          </Tooltip>
          <Tooltip title="TDB2">
            <Tag color={record.tdb2Success ? 'success' : 'default'}>TDB2</Tag>
          </Tooltip>
        </Space>
      ),
    },
    {
      title: '耗时',
      dataIndex: 'durationMs',
      key: 'durationMs',
      width: 80,
      render: formatDuration,
    },
    {
      title: '错误信息',
      dataIndex: 'errorMessage',
      key: 'errorMessage',
      width: 200,
      ellipsis: true,
      render: (text) => text || '-',
    },
    {
      title: '操作',
      key: 'actions',
      width: 80,
      render: (_, record) => (
        <Popconfirm
          title="确定删除此恢复记录？"
          onConfirm={() => handleDeleteRestoreRecord(record.id)}
        >
          <Button type="link" size="small" danger>
            删除
          </Button>
        </Popconfirm>
      ),
    },
  ];

  return (
    <div style={{ padding: 24 }}>
      {/* 统计卡片 */}
      <Row gutter={16} style={{ marginBottom: 24 }}>
        <Col span={4}>
          <Card>
            <Statistic
              title="总备份次数"
              value={stats?.totalBackups || 0}
              prefix={<DatabaseOutlined />}
            />
          </Card>
        </Col>
        <Col span={4}>
          <Card>
            <Statistic
              title="成功次数"
              value={stats?.successCount || 0}
              valueStyle={{ color: '#3f8600' }}
            />
          </Card>
        </Col>
        <Col span={4}>
          <Card>
            <Statistic
              title="失败次数"
              value={stats?.failedCount || 0}
              valueStyle={{ color: '#cf1322' }}
            />
          </Card>
        </Col>
        <Col span={4}>
          <Card>
            <Statistic
              title="总备份大小"
              value={stats?.totalSizeReadable || '0 B'}
              prefix={<FileZipOutlined />}
            />
          </Card>
        </Col>
        <Col span={4}>
          <Card>
            <Statistic
              title="上次备份"
              value={stats?.lastBackupTime ? dayjs(stats.lastBackupTime).format('MM-DD HH:mm') : '无'}
              suffix={stats?.lastBackupStatus && (
                <Tag color={statusColorMap[stats.lastBackupStatus]} style={{ marginLeft: 8 }}>
                  {statusTextMap[stats.lastBackupStatus]}
                </Tag>
              )}
            />
          </Card>
        </Col>
        <Col span={4}>
          <Card>
            <Statistic
              title="定时备份"
              value={stats?.scheduledEnabled ? '已启用' : '已禁用'}
              prefix={<ClockCircleOutlined />}
              valueStyle={{ color: stats?.scheduledEnabled ? '#1890ff' : '#999' }}
            />
          </Card>
        </Col>
      </Row>

      {/* 操作按钮 */}
      <Card style={{ marginBottom: 24 }}>
        <Space>
          <Button
            type="primary"
            icon={<CloudUploadOutlined />}
            onClick={handleExecuteBackup}
            loading={executing}
          >
            立即备份
          </Button>
          <Button
            icon={<UndoOutlined />}
            onClick={handleOpenRestoreModal}
          >
            恢复数据
          </Button>
          <Button
            icon={<SettingOutlined />}
            onClick={() => setConfigModalVisible(true)}
          >
            备份配置
          </Button>
          <Button
            icon={<ReloadOutlined />}
            onClick={() => {
              loadStats();
              loadRecords(pagination.current - 1, pagination.pageSize);
              loadRestoreRecords(restorePagination.current - 1, restorePagination.pageSize);
            }}
          >
            刷新
          </Button>
        </Space>
      </Card>

      {/* 备份/恢复记录标签页 */}
      <Card>
        <Tabs
          items={[
            {
              key: 'backup',
              label: '备份记录',
              children: (
                <Table
                  columns={columns}
                  dataSource={records}
                  rowKey="id"
                  loading={loading}
                  pagination={{
                    ...pagination,
                    showSizeChanger: true,
                    showQuickJumper: true,
                    showTotal: (total) => `共 ${total} 条记录`,
                    onChange: (page, pageSize) => loadRecords(page - 1, pageSize),
                  }}
                />
              ),
            },
            {
              key: 'restore',
              label: '恢复记录',
              children: (
                <Table
                  columns={restoreColumns}
                  dataSource={restoreRecords}
                  rowKey="id"
                  loading={restoreLoading}
                  pagination={{
                    ...restorePagination,
                    showSizeChanger: true,
                    showQuickJumper: true,
                    showTotal: (total) => `共 ${total} 条记录`,
                    onChange: (page, pageSize) => loadRestoreRecords(page - 1, pageSize),
                  }}
                />
              ),
            },
          ]}
        />
      </Card>

      {/* 配置弹窗 */}
      <Modal
        title="备份配置"
        open={configModalVisible}
        onCancel={() => setConfigModalVisible(false)}
        onOk={() => form.submit()}
        width={600}
      >
        <Form form={form} layout="vertical" onFinish={handleSaveConfig}>
          <Form.Item
            name="targetDirectory"
            label="备份目录"
            rules={[{ required: true, message: '请输入备份目录' }]}
          >
            <Input placeholder="例如: ./backups 或 /data/backups" />
          </Form.Item>

          <Row gutter={16}>
            <Col span={12}>
              <Form.Item
                name="scheduledEnabled"
                label="启用定时备份"
                valuePropName="checked"
              >
                <Switch />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item
                name="compressEnabled"
                label="压缩备份文件"
                valuePropName="checked"
              >
                <Switch />
              </Form.Item>
            </Col>
          </Row>

          <Row gutter={16}>
            <Col span={12}>
              <Form.Item name="scheduleFrequency" label="备份频率">
                <Select>
                  <Option value="DAILY">每天</Option>
                  <Option value="WEEKLY">每周</Option>
                  <Option value="MONTHLY">每月</Option>
                  <Option value="MANUAL">仅手动</Option>
                </Select>
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="scheduleTime" label="备份时间">
                <Input placeholder="例如: 02:00" />
              </Form.Item>
            </Col>
          </Row>

          <Form.Item name="retentionDays" label="保留天数">
            <InputNumber min={1} max={365} style={{ width: '100%' }} />
          </Form.Item>

          <Divider>备份内容</Divider>

          <Row gutter={16}>
            <Col span={12}>
              <Form.Item name="includeDatabase" label="数据库" valuePropName="checked">
                <Switch />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="includeRedis" label="Redis缓存" valuePropName="checked">
                <Switch />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="includeStorage" label="文件存储" valuePropName="checked">
                <Switch />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="includeTdb2" label="TDB2三元组" valuePropName="checked">
                <Switch />
              </Form.Item>
            </Col>
          </Row>
        </Form>
      </Modal>

      {/* 恢复弹窗 */}
      <Modal
        title={
          <span>
            <WarningOutlined style={{ color: '#faad14', marginRight: 8 }} />
            数据恢复
          </span>
        }
        open={restoreModalVisible}
        onCancel={() => setRestoreModalVisible(false)}
        footer={null}
        width={640}
      >
        {selectedBackup ? (
          // 从已有备份记录恢复
          <div>
            <p>确定要从以下备份恢复数据吗？</p>
            <Card size="small" style={{ marginTop: 16 }}>
              <p><strong>备份时间：</strong>{dayjs(selectedBackup.startTime).format('YYYY-MM-DD HH:mm:ss')}</p>
              <p><strong>文件大小：</strong>{formatFileSize(selectedBackup.fileSize)}</p>
              <p><strong>备份内容：</strong></p>
              <Space>
                {selectedBackup.databaseSuccess && <Tag color="success">数据库</Tag>}
                {selectedBackup.redisSuccess && <Tag color="success">Redis</Tag>}
                {selectedBackup.storageSuccess && <Tag color="success">文件存储</Tag>}
                {selectedBackup.tdb2Success && <Tag color="success">TDB2</Tag>}
              </Space>
            </Card>
            <p style={{ color: '#ff4d4f', marginTop: 16 }}>
              <WarningOutlined /> 注意：恢复操作将覆盖当前数据，请谨慎操作！
            </p>
            <div style={{ textAlign: 'right', marginTop: 16 }}>
              <Space>
                <Button onClick={() => setRestoreModalVisible(false)}>取消</Button>
                <Button type="primary" danger onClick={handleRestoreFromRecord}>
                  确认恢复
                </Button>
              </Space>
            </div>
          </div>
        ) : (
          // 选择恢复方式
          <Tabs
            items={[
              {
                key: 'local',
                label: (
                  <span>
                    <FolderOpenOutlined /> 从备份目录
                  </span>
                ),
                children: (
                  <div>
                    <p style={{ color: '#666', marginBottom: 16 }}>
                      从 ./backups 目录中选择已有的备份文件进行恢复
                    </p>
                    {localFiles.length > 0 ? (
                      <Select
                        style={{ width: '100%' }}
                        placeholder="请选择备份文件"
                        value={selectedLocalFile || undefined}
                        onChange={setSelectedLocalFile}
                      >
                        {localFiles.map((file) => (
                          <Option key={file} value={file}>
                            {file.split('/').pop() || file.split('\\').pop() || file}
                          </Option>
                        ))}
                      </Select>
                    ) : (
                      <p style={{ color: '#999' }}>备份目录中没有可用的备份文件</p>
                    )}
                    <p style={{ color: '#ff4d4f', marginTop: 16 }}>
                      <WarningOutlined /> 注意：恢复操作将覆盖当前数据，请谨慎操作！
                    </p>
                    <div style={{ textAlign: 'right', marginTop: 16 }}>
                      <Space>
                        <Button onClick={() => setRestoreModalVisible(false)}>取消</Button>
                        <Button
                          type="primary"
                          danger
                          onClick={handleRestoreFromLocal}
                          disabled={!selectedLocalFile}
                        >
                          确认恢复
                        </Button>
                      </Space>
                    </div>
                  </div>
                ),
              },
              {
                key: 'upload',
                label: (
                  <span>
                    <UploadOutlined /> 上传备份文件
                  </span>
                ),
                children: (
                  <div>
                    <p style={{ color: '#666', marginBottom: 16 }}>
                      上传备份文件（.zip 格式）进行恢复
                    </p>
                    <Upload
                      beforeUpload={(file) => {
                        setUploadedFile(file);
                        return false;
                      }}
                      onRemove={() => setUploadedFile(null)}
                      maxCount={1}
                      accept=".zip"
                    >
                      <Button icon={<UploadOutlined />}>选择备份文件</Button>
                    </Upload>
                    {uploadedFile && (
                      <p style={{ color: '#52c41a', marginTop: 8 }}>
                        已选择：{uploadedFile.name}
                      </p>
                    )}
                    <p style={{ color: '#ff4d4f', marginTop: 16 }}>
                      <WarningOutlined /> 注意：恢复操作将覆盖当前数据，请谨慎操作！
                    </p>
                    <div style={{ textAlign: 'right', marginTop: 16 }}>
                      <Space>
                        <Button onClick={() => setRestoreModalVisible(false)}>取消</Button>
                        <Button
                          type="primary"
                          danger
                          onClick={handleRestoreFromUpload}
                          disabled={!uploadedFile}
                        >
                          确认恢复
                        </Button>
                      </Space>
                    </div>
                  </div>
                ),
              },
            ]}
          />
        )}
      </Modal>
    </div>
  );
};

export default BackupManagement;
