import { useEffect, useState } from 'react';
import {
  Card, Table, Button, Space, Modal, Form, Input, Select, InputNumber,
  Tag, Typography, Popconfirm, message, Tooltip, Steps, Descriptions, Badge,
} from 'antd';
import {
  PlusOutlined, DeleteOutlined, EyeOutlined, SearchOutlined,
  ThunderboltOutlined, PlayCircleOutlined, CheckCircleOutlined,
  LoadingOutlined, CloseCircleOutlined, ClockCircleOutlined,
} from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import {
  getSkillList, createSkill, deleteSkill, executeSkill, getExecutionResult,
} from '@/api/skill';
import { formatDateTime, formatDuration } from '@/utils/format';
import type { Skill, CreateSkillRequest, ExecuteSkillResult } from '@/types';

const { Title, Text, Paragraph } = Typography;
const { TextArea } = Input;

/**
 * Skill 管理页面
 * 支持 Skill CRUD 和执行
 */
export default function SkillPage() {
  const [skills, setSkills] = useState<Skill[]>([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(false);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(10);

  // 创建 Skill Modal
  const [createModalOpen, setCreateModalOpen] = useState(false);
  const [createForm] = Form.useForm();
  const [submitting, setSubmitting] = useState(false);

  // 执行 Skill Modal
  const [execModalOpen, setExecModalOpen] = useState(false);
  const [execForm] = Form.useForm();
  const [executingSkill, setExecutingSkill] = useState<Skill | null>(null);
  const [execResult, setExecResult] = useState<ExecuteSkillResult | null>(null);
  const [executing, setExecuting] = useState(false);

  useEffect(() => {
    loadSkills();
  }, [page, pageSize]);

  /** 加载 Skill 列表 */
  const loadSkills = async () => {
    setLoading(true);
    try {
      const res = await getSkillList({ page, size: pageSize });
      setSkills(res.records);
      setTotal(res.total);
    } catch {
      setSkills([
        {
          id: 's1', name: '本体自动补全', description: '基于现有数据和文档，自动补全本体中的缺失类和属性',
          inputSchema: { type: 'object', properties: { ontologyId: { type: 'string' } } },
          outputSchema: { type: 'object', properties: { addedClasses: { type: 'array' }, addedProperties: { type: 'array' } } },
          steps: [
            { id: 'st1', name: '分析现有本体', description: '读取本体结构', retryCount: 2, timeout: 60 },
            { id: 'st2', name: '分析数据源', description: '扫描数据源表结构', dependencies: ['st1'], retryCount: 2, timeout: 120 },
            { id: 'st3', name: 'LLM 推断', description: '调用 LLM 推断缺失元素', dependencies: ['st2'], agentConfig: { model: 'deepseek-v3', promptTemplate: '...', temperature: 0.3 } },
          ],
          executionMode: 'CHAIN', status: 'ACTIVE',
          createdAt: '2026-03-28T10:00:00Z', updatedAt: '2026-03-30T15:00:00Z',
        },
        {
          id: 's2', name: '数据质量检测', description: '检测数据源中的数据质量问题',
          inputSchema: { type: 'object', properties: { dataSourceId: { type: 'string' } } },
          outputSchema: { type: 'object', properties: { report: { type: 'object' } } },
          steps: [
            { id: 'st1', name: '采样数据', description: '从数据源采样', timeout: 30 },
            { id: 'st2', name: '质量分析', description: '分析数据质量', dependencies: ['st1'], agentConfig: { model: 'deepseek-v3', promptTemplate: '...' } },
          ],
          executionMode: 'CHAIN', status: 'ACTIVE',
          createdAt: '2026-03-29T10:00:00Z', updatedAt: '2026-03-29T10:00:00Z',
        },
        {
          id: 's3', name: '规则形式化转换', description: '将自然语言规则转换为形式化表达式',
          inputSchema: { type: 'object', properties: { naturalLanguageRule: { type: 'string' }, ontologyId: { type: 'string' } } },
          outputSchema: { type: 'object', properties: { formalExpression: { type: 'string' } } },
          steps: [
            { id: 'st1', name: '解析规则', description: '解析自然语言规则', agentConfig: { model: 'deepseek-r1', promptTemplate: '...' } },
          ],
          executionMode: 'CHAIN', status: 'DRAFT',
          createdAt: '2026-03-30T10:00:00Z', updatedAt: '2026-03-30T10:00:00Z',
        },
      ]);
      setTotal(3);
    } finally {
      setLoading(false);
    }
  };

  /** 打开创建 Modal */
  const openCreateModal = () => {
    createForm.resetFields();
    setCreateModalOpen(true);
  };

  /** 创建 Skill */
  const handleCreate = async () => {
    try {
      const values = await createForm.validateFields();
      setSubmitting(true);
      const data: CreateSkillRequest = {
        name: values.name,
        description: values.description,
        inputSchema: JSON.parse(values.inputSchema || '{}'),
        outputSchema: JSON.parse(values.outputSchema || '{}'),
        steps: [],
        executionMode: values.executionMode || 'CHAIN',
      };
      await createSkill(data);
      message.success('Skill 创建成功');
      setCreateModalOpen(false);
      loadSkills();
    } catch {
      // 校验或 API 错误
    } finally {
      setSubmitting(false);
    }
  };

  /** 删除 Skill */
  const handleDelete = async (id: string) => {
    try {
      await deleteSkill(id);
      message.success('Skill 已删除');
      loadSkills();
    } catch {
      message.error('删除失败');
    }
  };

  /** 打开执行 Modal */
  const openExecModal = (skill: Skill) => {
    setExecutingSkill(skill);
    setExecResult(null);
    execForm.resetFields();
    setExecModalOpen(true);
  };

  /** 执行 Skill */
  const handleExecute = async () => {
    if (!executingSkill) return;
    setExecuting(true);
    try {
      const result = await executeSkill({
        skillId: executingSkill.id,
        inputs: { ontologyId: 'o1' },
      });
      setExecResult(result);

      // 如果还在运行中，轮询结果
      if (result.status === 'RUNNING') {
        const pollId = setInterval(async () => {
          try {
            const latest = await getExecutionResult(result.executionId);
            setExecResult(latest);
            if (latest.status !== 'RUNNING') {
              clearInterval(pollId);
              setExecuting(false);
            }
          } catch {
            clearInterval(pollId);
            setExecuting(false);
          }
        }, 3000);
      } else {
        setExecuting(false);
      }
    } catch {
      message.error('执行失败');
      setExecuting(false);
    }
  };

  /** 执行模式颜色 */
  const modeColor: Record<string, string> = { CHAIN: 'blue', DAG: 'green', LOOP: 'orange' };

  /** 步骤状态图标 */
  const stepStatusIcon = (status: string) => {
    switch (status) {
      case 'COMPLETED': return <CheckCircleOutlined style={{ color: '#52c41a' }} />;
      case 'RUNNING': return <LoadingOutlined style={{ color: '#1677ff' }} />;
      case 'FAILED': return <CloseCircleOutlined style={{ color: '#ff4d4f' }} />;
      default: return <ClockCircleOutlined style={{ color: '#999' }} />;
    }
  };

  /** 表格列 */
  const columns: ColumnsType<Skill> = [
    {
      title: 'Skill 名称',
      dataIndex: 'name',
      key: 'name',
      render: (name: string) => (
        <Space><ThunderboltOutlined style={{ color: '#722ed1' }} /><Text strong>{name}</Text></Space>
      ),
    },
    {
      title: '描述',
      dataIndex: 'description',
      key: 'description',
      ellipsis: true,
    },
    {
      title: '执行模式',
      dataIndex: 'executionMode',
      key: 'executionMode',
      width: 100,
      render: (v: string) => <Tag color={modeColor[v]}>{v}</Tag>,
    },
    {
      title: '步骤数',
      key: 'stepCount',
      width: 80,
      align: 'center',
      render: (_: unknown, record) => record.steps.length,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 80,
      render: (status: string) => {
        const map: Record<string, { color: string; text: string }> = {
          ACTIVE: { color: 'success', text: '已激活' },
          DRAFT: { color: 'default', text: '草稿' },
          INACTIVE: { color: 'warning', text: '已停用' },
        };
        const cfg = map[status] || { color: 'default', text: status };
        return <Tag color={cfg.color}>{cfg.text}</Tag>;
      },
    },
    {
      title: '更新时间',
      dataIndex: 'updatedAt',
      key: 'updatedAt',
      width: 170,
      render: (date: string) => formatDateTime(date),
    },
    {
      title: '操作',
      key: 'actions',
      width: 150,
      render: (_: unknown, record) => (
        <Space>
          <Tooltip title="执行"><Button type="link" size="small" icon={<PlayCircleOutlined />} onClick={() => openExecModal(record)} /></Tooltip>
          <Popconfirm title="确定删除？" onConfirm={() => handleDelete(record.id)} okText="确定" cancelText="取消">
            <Button type="link" size="small" danger icon={<DeleteOutlined />} />
          </Popconfirm>
        </Space>
      ),
    },
  ];

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 16 }}>
        <Title level={4} style={{ margin: 0 }}>Skill 管理</Title>
        <Space>
          <Input placeholder="搜索 Skill" prefix={<SearchOutlined />} allowClear style={{ width: 200 }} />
          <Button type="primary" icon={<PlusOutlined />} onClick={openCreateModal}>创建 Skill</Button>
        </Space>
      </div>

      <Card>
        <Table
          columns={columns}
          dataSource={skills}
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

      {/* 创建 Skill Modal */}
      <Modal title="创建 Skill" open={createModalOpen} onOk={handleCreate} onCancel={() => setCreateModalOpen(false)} confirmLoading={submitting} width={600} okText="创建" cancelText="取消">
        <Form form={createForm} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item label="Skill 名称" name="name" rules={[{ required: true, message: '请输入名称' }]}>
            <Input placeholder="如：本体自动补全" />
          </Form.Item>
          <Form.Item label="描述" name="description">
            <TextArea placeholder="Skill 功能描述" rows={2} />
          </Form.Item>
          <Form.Item label="执行模式" name="executionMode" initialValue="CHAIN">
            <Select options={[
              { label: '链式 (CHAIN)', value: 'CHAIN' },
              { label: '有向无环图 (DAG)', value: 'DAG' },
              { label: '循环 (LOOP)', value: 'LOOP' },
            ]} />
          </Form.Item>
          <Form.Item label="输入 Schema (JSON)" name="inputSchema" initialValue='{"type":"object","properties":{}}'>
            <TextArea rows={4} style={{ fontFamily: 'monospace' }} />
          </Form.Item>
          <Form.Item label="输出 Schema (JSON)" name="outputSchema" initialValue='{"type":"object","properties":{}}'>
            <TextArea rows={4} style={{ fontFamily: 'monospace' }} />
          </Form.Item>
        </Form>
      </Modal>

      {/* 执行 Skill Modal */}
      <Modal
        title={executingSkill ? `执行 Skill - ${executingSkill.name}` : '执行 Skill'}
        open={execModalOpen}
        onCancel={() => { setExecModalOpen(false); setExecResult(null); }}
        width={640}
        footer={execResult ? [null, <Button key="close" onClick={() => { setExecModalOpen(false); setExecResult(null); }}>关闭</Button>] : undefined}
      >
        {!execResult ? (
          <div style={{ padding: '16px 0' }}>
            <Paragraph type="secondary">{executingSkill?.description}</Paragraph>
            <Form form={execForm} layout="vertical">
              {executingSkill?.steps.map((step) => (
                <Form.Item key={step.id} label={step.name}>
                  <Input placeholder={step.description} disabled />
                </Form.Item>
              ))}
            </Form>
            <Button type="primary" icon={<PlayCircleOutlined />} loading={executing} onClick={handleExecute} block>
              开始执行
            </Button>
          </div>
        ) : (
          <div style={{ padding: '16px 0' }}>
            {/* 执行状态 */}
            <Badge status={execResult.status === 'COMPLETED' ? 'success' : execResult.status === 'FAILED' ? 'error' : 'processing'} />
            <Text strong style={{ marginLeft: 8 }}>
              {execResult.status === 'COMPLETED' ? '执行完成' : execResult.status === 'FAILED' ? '执行失败' : '执行中...'}
            </Text>
            {execResult.duration && <Text type="secondary" style={{ marginLeft: 12 }}>耗时: {formatDuration(execResult.duration)}</Text>}

            {/* 步骤状态 */}
            <div style={{ marginTop: 16 }}>
              <Text strong>执行步骤</Text>
              <div style={{ marginTop: 8 }}>
                {execResult.steps.map((step, i) => (
                  <div key={i} style={{
                    padding: '8px 12px', marginBottom: 4, borderRadius: 6,
                    background: step.status === 'RUNNING' ? '#e6f4ff' : step.status === 'COMPLETED' ? '#f6ffed' : step.status === 'FAILED' ? '#fff2f0' : '#fafafa',
                    border: `1px solid ${step.status === 'RUNNING' ? '#91caff' : step.status === 'COMPLETED' ? '#b7eb8f' : step.status === 'FAILED' ? '#ffccc7' : '#f0f0f0'}`,
                  }}>
                    <Space>
                      {stepStatusIcon(step.status)}
                      <Text strong>Step {i + 1}</Text>
                      {step.duration && <Text type="secondary">{formatDuration(step.duration)}</Text>}
                    </Space>
                    {step.error && <div style={{ marginTop: 4 }}><Text type="danger" style={{ fontSize: 12 }}>{step.error}</Text></div>}
                  </div>
                ))}
              </div>
            </div>

            {/* 输出结果 */}
            {execResult.outputs && (
              <div style={{ marginTop: 16 }}>
                <Text strong>输出结果</Text>
                <pre style={{ background: '#f5f5f5', padding: 12, borderRadius: 6, marginTop: 8, fontFamily: 'monospace', fontSize: 12, maxHeight: 200, overflow: 'auto' }}>
                  {JSON.stringify(execResult.outputs, null, 2)}
                </pre>
              </div>
            )}

            {/* 错误信息 */}
            {execResult.error && (
              <div style={{ marginTop: 16 }}>
                <Text strong type="danger">错误信息</Text>
                <pre style={{ background: '#fff2f0', padding: 12, borderRadius: 6, marginTop: 8, border: '1px solid #ffccc7' }}>
                  {execResult.error}
                </pre>
              </div>
            )}
          </div>
        )}
      </Modal>
    </div>
  );
}
