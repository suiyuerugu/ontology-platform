import { useEffect, useState, useRef, useCallback } from 'react';
import {
  Card, Table, Button, Space, Modal, Form, Input, Select, Switch, InputNumber,
  Tag, Typography, Popconfirm, message, Tooltip, Progress, Timeline,
  Descriptions, Badge, Steps, Empty, Drawer,
} from 'antd';
import {
  PlusOutlined, DeleteOutlined, EyeOutlined, SearchOutlined,
  BuildOutlined, StopOutlined, ReloadOutlined, CheckCircleOutlined,
  LoadingOutlined, CloseCircleOutlined, ClockCircleOutlined,
  RobotOutlined, FileTextOutlined, DatabaseOutlined,
} from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import {
  getBuildTaskList, createBuildTask, getBuildTask, cancelBuildTask, getBuildProgress,
} from '@/api/buildTask';
import { formatDateTime, formatDuration, buildStatusMap } from '@/utils/format';
import type { BuildTask, CreateBuildTaskRequest, BuildOptions, BuildStep, AgentPhase } from '@/types';

const { Title, Text, Paragraph } = Typography;
const { TextArea } = Input;

/** Agent 阶段配置 */
const phaseConfig: Record<AgentPhase, { title: string; color: string; icon: React.ReactNode }> = {
  INIT: { title: '初始化', color: '#1677ff', icon: <DatabaseOutlined /> },
  PLAN: { title: '规划', color: '#722ed1', icon: <RobotOutlined /> },
  EXECUTE: { title: '执行', color: '#fa8c16', icon: <BuildOutlined /> },
  VERIFY: { title: '验证', color: '#52c41a', icon: <CheckCircleOutlined /> },
};

/**
 * 构建中心页面
 * 支持创建构建任务、查看进度、查看详情
 */
export default function BuildCenterPage() {
  const [tasks, setTasks] = useState<BuildTask[]>([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(false);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(10);

  // 创建构建 Modal
  const [createModalOpen, setCreateModalOpen] = useState(false);
  const [createForm] = Form.useForm();
  const [submitting, setSubmitting] = useState(false);

  // 构建详情 Drawer
  const [detailDrawerOpen, setDetailDrawerOpen] = useState(false);
  const [selectedTask, setSelectedTask] = useState<BuildTask | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);

  // 轮询 ref
  const pollingRef = useRef<NodeJS.Timeout | null>(null);

  useEffect(() => {
    loadTasks();
    return () => stopPolling();
  }, [page, pageSize]);

  /** 加载任务列表 */
  const loadTasks = async () => {
    setLoading(true);
    try {
      const res = await getBuildTaskList({ page, size: pageSize });
      setTasks(res.records);
      setTotal(res.total);
    } catch {
      setTasks([
        {
          id: 'bt1', name: '银行信贷风控本体构建 v2', ontologyId: 'o1', ontologyName: '银行信贷风控本体',
          dataSourceIds: ['ds1'], documentIds: [],
          currentPhase: 'EXECUTE', status: 'EXECUTING', progress: 65,
          steps: [
            { id: 's1', phase: 'INIT', name: '初始化环境', description: '加载本体模板和数据源', status: 'COMPLETED', duration: 5000, startedAt: '2026-04-01T18:00:00Z', completedAt: '2026-04-01T18:00:05Z' },
            { id: 's2', phase: 'PLAN', name: '构建规划', description: 'LLM 分析数据源，制定构建计划', status: 'COMPLETED', output: '识别 5 个核心实体类，8 个关系属性', duration: 12000, startedAt: '2026-04-01T18:00:05Z', completedAt: '2026-04-01T18:00:17Z' },
            { id: 's3', phase: 'EXECUTE', name: '抽取实体', description: '从数据源抽取实体和关系', status: 'RUNNING', startedAt: '2026-04-01T18:00:17Z' },
            { id: 's4', phase: 'EXECUTE', name: '属性映射', description: '映射字段到本体属性', status: 'PENDING' },
            { id: 's5', phase: 'VERIFY', name: '一致性验证', description: '验证本体的 OWL 2 DL 合规性', status: 'PENDING' },
          ],
          options: { enableLLM: true, autoVerify: true, incremental: false },
          startedAt: '2026-04-01T18:00:00Z', createdAt: '2026-04-01T18:00:00Z',
        },
        {
          id: 'bt2', name: '客户信息本体初始化', ontologyId: 'o2', ontologyName: '客户信息本体',
          dataSourceIds: ['ds2'], documentIds: [],
          currentPhase: 'VERIFY', status: 'VERIFYING', progress: 90,
          steps: [], options: { enableLLM: true, autoVerify: true },
          startedAt: '2026-04-01T17:15:00Z', createdAt: '2026-04-01T17:15:00Z',
        },
        {
          id: 'bt3', name: '反洗钱规则本体构建', ontologyId: 'o3', ontologyName: '反洗钱规则本体',
          dataSourceIds: ['ds1', 'ds3'], documentIds: [],
          currentPhase: 'EXECUTE', status: 'COMPLETED', progress: 100,
          steps: [], options: { enableLLM: true, autoVerify: true },
          startedAt: '2026-04-01T16:00:00Z', completedAt: '2026-04-01T16:30:00Z', createdAt: '2026-04-01T16:00:00Z',
        },
        {
          id: 'bt4', name: '产品知识图谱构建', ontologyId: 'o1', ontologyName: '银行信贷风控本体',
          dataSourceIds: ['ds4'], documentIds: [],
          currentPhase: 'PLAN', status: 'FAILED', progress: 30,
          steps: [], options: { enableLLM: true },
          error: 'LLM 服务超时，请检查 Agent 服务状态',
          startedAt: '2026-04-01T15:00:00Z', createdAt: '2026-04-01T15:00:00Z',
        },
      ]);
      setTotal(4);
    } finally {
      setLoading(false);
    }
  };

  /** 停止轮询 */
  const stopPolling = () => {
    if (pollingRef.current) {
      clearInterval(pollingRef.current);
      pollingRef.current = null;
    }
  };

  /** 创建构建任务 */
  const handleCreate = async () => {
    try {
      const values = await createForm.validateFields();
      setSubmitting(true);
      const data: CreateBuildTaskRequest = {
        name: values.name,
        ontologyId: values.ontologyId,
        dataSourceIds: values.dataSourceIds || [],
        documentIds: values.documentIds || [],
        options: {
          enableLLM: values.enableLLM ?? true,
          autoVerify: values.autoVerify ?? true,
          incremental: values.incremental ?? false,
          industryTemplate: values.industryTemplate,
          model: values.model,
        },
      };
      const task = await createBuildTask(data);
      message.success('构建任务已创建');
      setCreateModalOpen(false);
      createForm.resetFields();
      loadTasks();
      // 打开详情
      openDetail(task);
    } catch {
      // 校验或 API 错误
    } finally {
      setSubmitting(false);
    }
  };

  /** 取消构建 */
  const handleCancel = async (id: string) => {
    try {
      await cancelBuildTask(id);
      message.success('构建任务已取消');
      loadTasks();
    } catch {
      message.error('取消失败');
    }
  };

  /** 打开详情 */
  const openDetail = async (task: BuildTask) => {
    setSelectedTask(task);
    setDetailDrawerOpen(true);
    setDetailLoading(true);

    try {
      const detail = await getBuildTask(task.id);
      setSelectedTask(detail);
    } catch {
      // 使用传入的 task
    } finally {
      setDetailLoading(false);
    }

    // 如果任务还在运行，开启轮询
    if (task.status === 'EXECUTING' || task.status === 'INITIALIZING' || task.status === 'PLANNING' || task.status === 'VERIFYING') {
      stopPolling();
      pollingRef.current = setInterval(async () => {
        try {
          const progress = await getBuildProgress(task.id);
          setSelectedTask(progress);
          if (progress.status === 'COMPLETED' || progress.status === 'FAILED' || progress.status === 'CANCELLED') {
            stopPolling();
            loadTasks();
          }
        } catch {
          stopPolling();
        }
      }, 5000);
    }
  };

  /** 关闭详情 */
  const closeDetail = () => {
    stopPolling();
    setDetailDrawerOpen(false);
    setSelectedTask(null);
  };

  /** 当前阶段索引 */
  const getPhaseIndex = (phase: AgentPhase) => {
    return ['INIT', 'PLAN', 'EXECUTE', 'VERIFY'].indexOf(phase);
  };

  /** 步骤状态图标 */
  const stepStatusIcon = (status: string) => {
    switch (status) {
      case 'COMPLETED': return <CheckCircleOutlined style={{ color: '#52c41a' }} />;
      case 'RUNNING': return <LoadingOutlined style={{ color: '#1677ff' }} />;
      case 'FAILED': return <CloseCircleOutlined style={{ color: '#ff4d4f' }} />;
      case 'SKIPPED': return <ClockCircleOutlined style={{ color: '#999' }} />;
      default: return <ClockCircleOutlined style={{ color: '#d9d9d9' }} />;
    }
  };

  /** 表格列 */
  const columns: ColumnsType<BuildTask> = [
    {
      title: '任务名称',
      dataIndex: 'name',
      key: 'name',
      render: (name: string, record) => (
        <a onClick={() => openDetail(record)}><Space><BuildOutlined style={{ color: '#1677ff' }} /><Text strong>{name}</Text></Space></a>
      ),
    },
    {
      title: '本体',
      dataIndex: 'ontologyName',
      key: 'ontologyName',
      width: 140,
    },
    {
      title: '当前阶段',
      dataIndex: 'currentPhase',
      key: 'currentPhase',
      width: 100,
      render: (phase: AgentPhase) => {
        const cfg = phaseConfig[phase];
        return cfg ? <Tag color={cfg.color} icon={cfg.icon}>{cfg.title}</Tag> : phase;
      },
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 100,
      render: (status: string) => {
        const cfg = buildStatusMap[status] || { text: status, color: 'default' };
        return <Tag color={cfg.color}>{cfg.text}</Tag>;
      },
    },
    {
      title: '进度',
      dataIndex: 'progress',
      key: 'progress',
      width: 180,
      render: (progress: number, record) => (
        <Progress
          percent={progress}
          size="small"
          status={record.status === 'COMPLETED' ? 'success' : record.status === 'FAILED' ? 'exception' : 'active'}
          format={(p) => `${p}%`}
        />
      ),
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 170,
      render: (date: string) => formatDateTime(date),
    },
    {
      title: '操作',
      key: 'actions',
      width: 120,
      render: (_: unknown, record) => (
        <Space>
          <Tooltip title="查看详情">
            <Button type="link" size="small" icon={<EyeOutlined />} onClick={() => openDetail(record)} />
          </Tooltip>
          {(record.status === 'EXECUTING' || record.status === 'INITIALIZING' || record.status === 'PLANNING') && (
            <Popconfirm title="确定取消该构建任务吗？" onConfirm={() => handleCancel(record.id)} okText="确定" cancelText="取消">
              <Button type="link" size="small" danger icon={<StopOutlined />} />
            </Popconfirm>
          )}
        </Space>
      ),
    },
  ];

  const isTaskRunning = selectedTask && ['EXECUTING', 'INITIALIZING', 'PLANNING', 'VERIFYING'].includes(selectedTask.status);

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 16 }}>
        <Title level={4} style={{ margin: 0 }}>构建中心</Title>
        <Space>
          <Input placeholder="搜索构建任务" prefix={<SearchOutlined />} allowClear style={{ width: 200 }} />
          <Button type="primary" icon={<PlusOutlined />} onClick={() => { createForm.resetFields(); setCreateModalOpen(true); }}>
            新建构建
          </Button>
        </Space>
      </div>

      <Card>
        <Table
          columns={columns}
          dataSource={tasks}
          rowKey="id"
          loading={loading}
          pagination={{
            current: page, pageSize, total,
            showSizeChanger: true,
            showTotal: (t) => `共 ${t} 条`,
            onChange: (p, ps) => { setPage(p); setPageSize(ps); },
          }}
        />
      </Card>

      {/* 创建构建 Modal */}
      <Modal title="新建构建任务" open={createModalOpen} onOk={handleCreate} onCancel={() => setCreateModalOpen(false)} confirmLoading={submitting} width={560} okText="开始构建" cancelText="取消">
        <div style={{ padding: '12px 0', marginBottom: 16, background: '#e6f4ff', borderRadius: 8, border: '1px solid #91caff' }}>
          <Space><RobotOutlined style={{ color: '#1677ff' }} /><Text>CodeAgent 将自动执行 4 阶段构建流程：初始化 → 规划 → 执行 → 验证</Text></Space>
        </div>
        <Form form={createForm} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item label="任务名称" name="name" rules={[{ required: true, message: '请输入任务名称' }]}>
            <Input placeholder="如：银行信贷风控本体构建 v3" />
          </Form.Item>
          <Form.Item label="目标本体" name="ontologyId" rules={[{ required: true }]}>
            <Select placeholder="选择本体" options={[
              { label: '银行信贷风控本体', value: 'o1' },
              { label: '客户信息本体', value: 'o2' },
              { label: '反洗钱规则本体', value: 'o3' },
            ]} />
          </Form.Item>
          <Form.Item label="数据源" name="dataSourceIds">
            <Select mode="multiple" placeholder="选择数据源（可多选）" options={[
              { label: '银行核心数据库 (MySQL)', value: 'ds1' },
              { label: '信贷业务数据库 (PostgreSQL)', value: 'ds2' },
              { label: '风控数据仓库 (Oracle)', value: 'ds3' },
            ]} />
          </Form.Item>
          <Space style={{ display: 'flex', gap: 32 }}>
            <Form.Item label="启用 LLM 推断" name="enableLLM" valuePropName="checked" initialValue={true}>
              <Switch />
            </Form.Item>
            <Form.Item label="自动验证" name="autoVerify" valuePropName="checked" initialValue={true}>
              <Switch />
            </Form.Item>
            <Form.Item label="增量构建" name="incremental" valuePropName="checked" initialValue={false}>
              <Switch />
            </Form.Item>
          </Space>
        </Form>
      </Modal>

      {/* 构建详情 Drawer */}
      <Drawer
        title={selectedTask ? `构建详情 - ${selectedTask.name}` : '构建详情'}
        open={detailDrawerOpen}
        onClose={closeDetail}
        width={720}
        extra={
          isTaskRunning ? (
            <Popconfirm title="确定取消该构建任务吗？" onConfirm={() => { if (selectedTask) handleCancel(selectedTask.id); closeDetail(); }} okText="确定" cancelText="取消">
              <Button danger icon={<StopOutlined />}>取消构建</Button>
            </Popconfirm>
          ) : null
        }
      >
        {selectedTask && (
          <div>
            {/* 基本信息卡片 */}
            <Card size="small" style={{ marginBottom: 16 }}>
              <Descriptions column={2} size="small">
                <Descriptions.Item label="任务名称">{selectedTask.name}</Descriptions.Item>
                <Descriptions.Item label="状态">
                  <Badge
                    status={isTaskRunning ? 'processing' : selectedTask.status === 'COMPLETED' ? 'success' : selectedTask.status === 'FAILED' ? 'error' : 'default'}
                    text={(buildStatusMap[selectedTask.status] || {}).text || selectedTask.status}
                  />
                </Descriptions.Item>
                <Descriptions.Item label="本体">{selectedTask.ontologyName}</Descriptions.Item>
                <Descriptions.Item label="数据源">{selectedTask.dataSourceIds.length} 个</Descriptions.Item>
                <Descriptions.Item label="创建时间">{formatDateTime(selectedTask.createdAt)}</Descriptions.Item>
                {selectedTask.startedAt && <Descriptions.Item label="开始时间">{formatDateTime(selectedTask.startedAt)}</Descriptions.Item>}
                {selectedTask.completedAt && <Descriptions.Item label="完成时间">{formatDateTime(selectedTask.completedAt)}</Descriptions.Item>}
                {selectedTask.startedAt && (
                  <Descriptions.Item label="总耗时">
                    {formatDuration(
                      new Date(selectedTask.completedAt || new Date().toISOString()).getTime() -
                      new Date(selectedTask.startedAt).getTime()
                    )}
                  </Descriptions.Item>
                )}
              </Descriptions>
            </Card>

            {/* Agent 阶段进度 */}
            <Card title={<Space><RobotOutlined /><span>Agent 构建流程</span></Space>} size="small" style={{ marginBottom: 16 }}>
              <Steps
                current={getPhaseIndex(selectedTask.currentPhase)}
                status={selectedTask.status === 'FAILED' ? 'error' : selectedTask.status === 'CANCELLED' ? 'wait' : 'process'}
                items={['INIT', 'PLAN', 'EXECUTE', 'VERIFY'].map((phase) => ({
                  title: phaseConfig[phase as AgentPhase].title,
                  icon: phaseConfig[phase as AgentPhase].icon,
                }))}
              />

              {/* 总进度 */}
              <div style={{ marginTop: 16 }}>
                <Text type="secondary">总体进度</Text>
                <Progress
                  percent={selectedTask.progress}
                  status={
                    selectedTask.status === 'COMPLETED' ? 'success' :
                    selectedTask.status === 'FAILED' ? 'exception' :
                    'active'
                  }
                  strokeColor={{
                    '0%': '#1677ff',
                    '50%': '#722ed1',
                    '100%': '#52c41a',
                  }}
                />
              </div>
            </Card>

            {/* 步骤时间线 */}
            <Card title={<Space><ClockCircleOutlined /><span>执行步骤</span></Space>} size="small" style={{ marginBottom: 16 }}>
              {selectedTask.steps.length > 0 ? (
                <Timeline
                  items={selectedTask.steps.map((step) => ({
                    color:
                      step.status === 'COMPLETED' ? 'green' :
                      step.status === 'RUNNING' ? 'blue' :
                      step.status === 'FAILED' ? 'red' : 'gray',
                    dot: stepStatusIcon(step.status),
                    children: (
                      <div>
                        <Space>
                          <Text strong>{step.name}</Text>
                          <Tag color={phaseConfig[step.phase]?.color}>{phaseConfig[step.phase]?.title}</Tag>
                          {step.duration && <Text type="secondary">{formatDuration(step.duration)}</Text>}
                        </Space>
                        <div><Text type="secondary" style={{ fontSize: 12 }}>{step.description}</Text></div>
                        {step.output && (
                          <div style={{ marginTop: 4, padding: '4px 8px', background: '#f6ffed', borderRadius: 4, border: '1px solid #b7eb8f' }}>
                            <Text style={{ fontSize: 12 }}>{step.output}</Text>
                          </div>
                        )}
                        {step.error && (
                          <div style={{ marginTop: 4, padding: '4px 8px', background: '#fff2f0', borderRadius: 4, border: '1px solid #ffccc7' }}>
                            <Text type="danger" style={{ fontSize: 12 }}>{step.error}</Text>
                          </div>
                        )}
                      </div>
                    ),
                  }))}
                />
              ) : (
                <Empty description="暂无步骤信息" />
              )}
            </Card>

            {/* 错误信息 */}
            {selectedTask.error && (
              <Card title={<Space><CloseCircleOutlined style={{ color: '#ff4d4f' }} /><span>错误信息</span></Space>} size="small" style={{ marginBottom: 16 }}>
                <pre style={{ background: '#fff2f0', padding: 12, borderRadius: 6, border: '1px solid #ffccc7', fontSize: 13 }}>
                  {selectedTask.error}
                </pre>
              </Card>
            )}

            {/* 构建选项 */}
            <Card title="构建选项" size="small">
              <Descriptions column={2} size="small">
                <Descriptions.Item label="LLM 推断">{selectedTask.options.enableLLM ? '启用' : '禁用'}</Descriptions.Item>
                <Descriptions.Item label="自动验证">{selectedTask.options.autoVerify ? '启用' : '禁用'}</Descriptions.Item>
                <Descriptions.Item label="增量构建">{selectedTask.options.incremental ? '是' : '否'}</Descriptions.Item>
                <Descriptions.Item label="行业模板">{selectedTask.options.industryTemplate || '-'}</Descriptions.Item>
              </Descriptions>
            </Card>
          </div>
        )}
      </Drawer>
    </div>
  );
}
