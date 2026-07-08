import React, { useState, useEffect, useCallback } from 'react';
import {
  Card, Steps, Button, Select, Input, Space, Empty,
  Modal, Typography, Tag, Tooltip, message, Table,
} from 'antd';
import {
  PlusOutlined, ReloadOutlined, DeleteOutlined,
  CheckCircleOutlined, WarningOutlined,
  HistoryOutlined, ArrowLeftOutlined,
} from '@ant-design/icons';
import {
  createTask, listTasks, deleteTask, getTask, getNextVersion,
} from '@/api/instantiation';
import { getDataSourceList } from '@/api/datasource';
import { getOntologyList } from '@/api/ontology';
import {
  TaskStatusMap, type InstantiationTask, type TaskStatus,
} from '@/types/instantiation';
import Step1DataMapping from './Step1DataMapping';
import Step2DataLoading from './Step3DataLoading';
import TaskHistory from './TaskHistory';
import ErrorLogModal from './ErrorLogModal';
import type { DataSource } from '@/types';
import type { Ontology } from '@/types';

const { Title, Text } = Typography;
const { Option } = Select;

const InstantiationPage: React.FC = () => {
  const [mode, setMode] = useState<'list' | 'wizard' | 'history'>('list');
  const [taskId, setTaskId] = useState<string | null>(null);
  const [currentStep, setCurrentStep] = useState(0);

  const [tasks, setTasks] = useState<InstantiationTask[]>([]);
  const [loading, setLoading] = useState(false);

  const [taskName, setTaskName] = useState('');
  const [taskVersion, setTaskVersion] = useState('');
  const [selectedOntology, setSelectedOntology] = useState<string | undefined>();
  const [selectedDatasource, setSelectedDatasource] = useState<string | undefined>();
  const [taskDesc, setTaskDesc] = useState('');
  const [creating, setCreating] = useState(false);

  const [ontologies, setOntologies] = useState<Ontology[]>([]);
  const [datasources, setDatasources] = useState<DataSource[]>([]);

  const [createModalOpen, setCreateModalOpen] = useState(false);
  const [errorLogVisible, setErrorLogVisible] = useState(false);
  const [errorLogTaskId, setErrorLogTaskId] = useState<string>('');

  const fetchTasks = useCallback(async () => {
    setLoading(true);
    try {
      const data = await listTasks();
      setTasks(data);
    } catch { /* handled by interceptor */ }
    setLoading(false);
  }, []);

  const fetchOptions = useCallback(async () => {
    try {
      const [ontoRes, dsRes] = await Promise.all([
        getOntologyList(),
        getDataSourceList({ page: 0, size: 200 }),
      ]);
      setOntologies(ontoRes);
      setDatasources(dsRes.content || dsRes);
    } catch { /* handled */ }
  }, []);

  useEffect(() => {
    fetchTasks();
    fetchOptions();
  }, [fetchTasks, fetchOptions]);

  const handleCreateTask = async () => {
    const name = taskName.trim();
    if (!name) { message.warning('请输入任务名称'); return; }
    if (!selectedOntology) { message.warning('请选择本体模型'); return; }
    if (!selectedDatasource) { message.warning('请选择数据源'); return; }

    // 重名检查
    if (tasks.some(t => t.name === name)) {
      message.warning('任务名称已存在，请使用其他名称');
      return;
    }

    setCreating(true);
    try {
      const task = await createTask({
        name,
        ontologyId: selectedOntology,
        datasourceId: selectedDatasource,
        description: taskDesc.trim(),
        version: taskVersion || undefined,
      });
      setTaskId(task.id);
      setMode('wizard');
      setCurrentStep(0);
      setCreateModalOpen(false);
      message.success('任务创建成功');
    } catch { /* handled */ }
    setCreating(false);
  };

  const handleStartWizard = async (task: InstantiationTask) => {
    try {
      const detail = await getTask(task.id);
      const stepMap: Record<string, number> = {
        DATA_SOURCE_SELECT: 0,
        DATA_MAPPING: 0,
        DATA_LOADING: 1,
      };
      setTaskId(task.id);
      setSelectedOntology(task.ontologyId);
      setSelectedDatasource(task.datasourceId);
      setTaskName(task.name);
      setCurrentStep(stepMap[detail.currentStep] || stepMap[task.currentStep] || 0);
      setMode('wizard');
    } catch { /* handled */ }
  };

  const handleDeleteTask = async (id: string) => {
    const task = tasks.find(t => t.id === id);
    const versionInfo = task?.version ? `（版本 ${task.version}）` : '';
    Modal.confirm({
      title: '确认删除',
      content: `删除后将同步清除Jena本体库中对应版本${versionInfo}的数据，且无法恢复。确认要删除该实例化版本吗？`,
      okText: '确认删除',
      cancelText: '取消',
      okButtonProps: { danger: true },
      onOk: async () => {
        try {
          await deleteTask(id);
          message.success('已删除');
          fetchTasks();
        } catch { /* handled */ }
      },
    });
  };

  const handleViewErrorLog = (id: string) => {
    setErrorLogTaskId(id);
    setErrorLogVisible(true);
  };

  const handleStepChange = (step: number) => {
    setCurrentStep(step);
  };

  const handleBackToList = () => {
    setMode('list');
    setTaskId(null);
    setCurrentStep(0);
    setTaskName('');
    setSelectedOntology(undefined);
    setSelectedDatasource(undefined);
    setTaskDesc('');
    fetchTasks();
  };

  const openCreateModal = () => {
    setTaskName('');
    setTaskVersion('');
    setSelectedOntology(undefined);
    setSelectedDatasource(undefined);
    setTaskDesc('');
    fetchOptions();
    setCreateModalOpen(true);
  };

  const renderStatus = (status: TaskStatus) => {
    const info = TaskStatusMap[status];
    if (!info) return <Tag>{status}</Tag>;
    return <Tag color={info.color}>{info.label}</Tag>;
  };

  // ==================== 任务表格列定义 ====================
  const columns = [
    {
      title: '本体实例化版本',
      dataIndex: 'name',
      key: 'name',
      ellipsis: true,
      width: 200,
      render: (text: string, record: InstantiationTask) => (
        <a onClick={() => handleStartWizard(record)}>
          {text}
          {record.version ? (
            <Tag color="blue" style={{ marginLeft: 8 }}>{record.version}</Tag>
          ) : null}
        </a>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 100,
      render: (status: TaskStatus) => renderStatus(status),
    },
    {
      title: '描述',
      dataIndex: 'description',
      key: 'description',
      ellipsis: true,
      width: 200,
      render: (text: string) => text || '-',
    },
    {
      title: '本体模型',
      dataIndex: 'ontologyId',
      key: 'ontologyId',
      width: 140,
      ellipsis: true,
      render: (id: string) => {
        const onto = ontologies.find(o => o.id === id);
        return onto
          ? `${onto.name}${onto.versionName ? ` (${onto.versionName})` : ''}`
          : (id ? id.substring(0, 16) + '...' : '-');
      },
    },
    {
      title: '数据源',
      dataIndex: 'datasourceId',
      key: 'datasourceId',
      width: 140,
      ellipsis: true,
      render: (id: string) => {
        const ds = datasources.find(d => d.id === id);
        return ds ? ds.name : (id ? id.substring(0, 16) + '...' : '-');
      },
    },
    {
      title: '执行结果',
      key: 'result',
      width: 240,
      render: (_: any, record: InstantiationTask) => {
        const resultInfo = record.resultInfo ? (() => {
          try { return JSON.parse(record.resultInfo); } catch { return null; }
        })() : null;
        if (!resultInfo) return <Text type="secondary">-</Text>;
        return (
          <Space size={4} wrap>
            <Tag>加载 {resultInfo.loadedRows ?? 0} 行</Tag>
            <Tag color="blue">{resultInfo.generatedTriples ?? 0} 三元组</Tag>
            {resultInfo.durationMs > 0 && <Tag>{(resultInfo.durationMs / 1000).toFixed(1)}s</Tag>}
            {(resultInfo.errorCount ?? 0) > 0 && (
              <Tag color="error">{resultInfo.errorCount} 错误</Tag>
            )}
          </Space>
        );
      },
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 170,
      render: (text: string) => text ? new Date(text).toLocaleString('zh-CN') : '-',
    },
    {
      title: '操作',
      key: 'action',
      width: 160,
      fixed: 'right' as const,
      render: (_: any, record: InstantiationTask) => (
        <Space size={0}>
          <Tooltip title="继续执行">
            <Button type="link" size="small" icon={<CheckCircleOutlined />}
              onClick={() => handleStartWizard(record)} />
          </Tooltip>
          <Tooltip title={(record.resultInfo && JSON.parse(record.resultInfo).errorCount > 0) || record.status === 'FAILED' ? '错误日志' : '执行详情'}>
            <Button type="link" size="small"
              icon={record.status === 'FAILED' ? <WarningOutlined style={{ color: '#faad14' }} /> : <HistoryOutlined />}
              onClick={() => handleViewErrorLog(record.id)} />
          </Tooltip>
          <Tooltip title="删除">
            <Button type="link" size="small" danger icon={<DeleteOutlined />}
              onClick={() => handleDeleteTask(record.id)} />
          </Tooltip>
        </Space>
      ),
    },
  ];

  // ==================== 列表视图 ====================
  const renderListView = () => (
    <>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16 }}>
        <Title level={4} style={{ margin: 0 }}>本体实例化管理</Title>
        <Space>
          <Button icon={<HistoryOutlined />} onClick={() => setMode('history')}>
            版本历史
          </Button>
          <Button type="primary" icon={<PlusOutlined />} onClick={openCreateModal}>
            新建版本
          </Button>
          <Button icon={<ReloadOutlined />} onClick={fetchTasks}>
            刷新
          </Button>
        </Space>
      </div>

      <Card styles={{ body: { padding: 0 } }}>
        <Table
          rowKey="id"
          columns={columns}
          dataSource={tasks}
          loading={loading}
          pagination={{ pageSize: 10, showSizeChanger: true, showTotal: (t) => `共 ${t} 条` }}
          scroll={{ x: 1200 }}
          locale={{ emptyText: (
            <Empty description="暂无实例化版本">
              <Button type="primary" icon={<PlusOutlined />} onClick={openCreateModal}>
                创建第一个实例化版本
              </Button>
            </Empty>
          )}}
        />
      </Card>
    </>
  );

  // ==================== 向导视图 ====================
  const renderWizardView = () => {
    if (!taskId) return null;
    return (
      <div>
        <div style={{ display: 'flex', alignItems: 'center', marginBottom: 16 }}>
          <Button icon={<ArrowLeftOutlined />} onClick={handleBackToList} style={{ marginRight: 16 }}>
            返回列表
          </Button>
          <Title level={4} style={{ margin: 0 }}>{taskName}</Title>
        </div>
        <Steps
          current={currentStep}
          onChange={handleStepChange}
          items={[
            { title: '数据映射配置', description: '配置表/列与本体类/属性的映射关系' },
            { title: '数据加载', description: '预览并加载，推理验证' },
          ]}
          style={{ marginBottom: 24 }}
        />
        <Card>
          {currentStep === 0 && (
            <Step1DataMapping
              taskId={taskId}
              ontologyId={selectedOntology!}
              datasourceId={selectedDatasource!}
              onStepComplete={() => setCurrentStep(1)}
            />
          )}
          {currentStep === 1 && (
            <Step2DataLoading
              taskId={taskId}
              onPrev={() => setCurrentStep(0)}
              onComplete={handleBackToList}
            />
          )}
        </Card>
      </div>
    );
  };

  // ==================== 历史视图 ====================
  const renderHistoryView = () => (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16 }}>
        <Title level={4} style={{ margin: 0 }}>版本历史</Title>
        <Button icon={<ArrowLeftOutlined />} onClick={() => setMode('list')}>
          返回列表
        </Button>
      </div>
      <TaskHistory
        onViewErrorLog={handleViewErrorLog}
        onResume={(task: any) => handleStartWizard(task)}
      />
    </div>
  );

  return (
    <div>
      {mode === 'list' && renderListView()}
      {mode === 'wizard' && renderWizardView()}
      {mode === 'history' && renderHistoryView()}

      {/* 新建任务弹窗 */}
      <Modal
        title="新建本体实例化版本"
        open={createModalOpen}
        onOk={handleCreateTask}
        onCancel={() => setCreateModalOpen(false)}
        okText="创建并进入配置"
        confirmLoading={creating}
        width={560}
        destroyOnHidden
      >
        <Space direction="vertical" style={{ width: '100%' }} size="middle">
          <div>
            <Text strong>本体实例化版本名称 *</Text>
            <Input
              placeholder="请输入版本名称"
              value={taskName}
              onChange={(e) => setTaskName(e.target.value)}
              style={{ marginTop: 4 }}
              maxLength={50}
              showCount
            />
          </div>
          <div>
            <Text strong>本体模型 (TTL) *</Text>
            <Select
              placeholder="请选择本体模型"
              value={selectedOntology}
              onChange={async (val) => {
                setSelectedOntology(val);
                try {
                  const res = await getNextVersion(val);
                  setTaskVersion(res.nextVersion);
                } catch { /* ignore */ }
              }}
              style={{ width: '100%', marginTop: 4 }}
              showSearch
              optionFilterProp="children"
            >
              {ontologies.map((o) => (
                <Option key={o.id} value={o.id}>
                  {o.name}{o.versionName ? ` (${o.versionName})` : ''} {o.classCount ? `[${o.classCount}类]` : ''}
                </Option>
              ))}
            </Select>
          </div>
          <div>
            <Text strong>版本号</Text>
            <Input
              placeholder="自动生成"
              value={taskVersion}
              onChange={(e) => setTaskVersion(e.target.value)}
              style={{ marginTop: 4 }}
              maxLength={20}
            />
          </div>
          <div>
            <Text strong>数据源 (数据库) *</Text>
            <Select
              placeholder="请选择已配置的数据源"
              value={selectedDatasource}
              onChange={setSelectedDatasource}
              style={{ width: '100%', marginTop: 4 }}
              showSearch
              optionFilterProp="children"
            >
              {datasources.map((ds) => (
                <Option key={ds.id} value={ds.id}>
                  {ds.name} ({ds.type})
                </Option>
              ))}
            </Select>
          </div>
          <div>
            <Text strong>版本描述</Text>
            <Input.TextArea
              placeholder="可选，描述本次实例化版本的目的"
              value={taskDesc}
              onChange={(e) => setTaskDesc(e.target.value)}
              rows={3}
              style={{ marginTop: 4 }}
              maxLength={200}
              showCount
            />
          </div>
        </Space>
      </Modal>

      {/* 错误日志弹窗 */}
      <ErrorLogModal
        visible={errorLogVisible}
        taskId={errorLogTaskId}
        onClose={() => setErrorLogVisible(false)}
      />
    </div>
  );
};

export default InstantiationPage;
