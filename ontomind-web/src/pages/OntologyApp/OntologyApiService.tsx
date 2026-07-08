import { useState, useEffect } from 'react';
import {
  Card, Form, Input, Select, Button, Typography, Space, Tag, Switch,
  InputNumber, Table, message, Spin, Empty, Descriptions, Divider, Alert, Modal,
} from 'antd';
import {
  ApiOutlined, CopyOutlined, ReloadOutlined, CheckCircleOutlined,
  CloseCircleOutlined, PlusOutlined, DeleteOutlined, SettingOutlined,
  PlayCircleOutlined, GlobalOutlined,
} from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import {
  getApiServiceConfigs, createApiServiceConfig,
  updateApiServiceConfig, deleteApiServiceConfig,
} from '@/api/apiService';
import type { ApiServiceConfig } from '@/api/apiService';
import { listTasks } from '@/api/instantiation';

const { Title, Text } = Typography;

/** 本体API服务配置页面 */
export default function OntologyApiServicePage() {
  const [configs, setConfigs] = useState<ApiServiceConfig[]>([]);
  const [loading, setLoading] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);
  const [editingConfig, setEditingConfig] = useState<ApiServiceConfig | null>(null);
  const [testModalOpen, setTestModalOpen] = useState(false);
  const [testConfig, setTestConfig] = useState<ApiServiceConfig | null>(null);
  const [testQuery, setTestQuery] = useState('');
  const [testResult, setTestResult] = useState<string | null>(null);
  const [testLoading, setTestLoading] = useState(false);
  const [ontologyOptions, setOntologyOptions] = useState<{ label: string; value: string }[]>([]);
  const [ontologyLoading, setOntologyLoading] = useState(false);
  const [form] = Form.useForm();

  useEffect(() => {
    loadConfigs();
    loadInstantiatedOntologies();
  }, []);

  /** 加载已实例化的本体版本列表（直接读取实例化管理列表） */
  const loadInstantiatedOntologies = async () => {
    setOntologyLoading(true);
    try {
      const tasks = await listTasks();
      const completedTasks = tasks.filter((t: any) => t.status === 'COMPLETED');
      const options = completedTasks.map((t: any) => ({
        label: `${t.name || '未命名版本'}${t.version ? ` [v${t.version}]` : ''}`,
        value: t.jenaModelName || t.id,
        ontologyId: t.ontologyId,
        taskId: t.id,
      }));
      setOntologyOptions(options);
    } catch (err) {
      console.error('加载实例化版本列表失败:', err);
    } finally {
      setOntologyLoading(false);
    }
  };

  /** 根据 taskId 或 ontologyId 获取本体名称 */
  const getOntologyName = (id: string): string => {
    const opt = ontologyOptions.find(o => o.value === id);
    if (opt) return opt.label;
    // 兼容旧的 ontologyId 查找
    const opt2 = ontologyOptions.find(o => (o as any).ontologyId === id);
    return opt2 ? opt2.label : id;
  };

  const loadConfigs = async () => {
    setLoading(true);
    try {
      const data = await getApiServiceConfigs();
      setConfigs(data);
    } catch (err) {
      console.error('加载API服务配置失败:', err);
      message.error('加载API服务配置失败');
    } finally {
      setLoading(false);
    }
  };

  const handleSave = async () => {
    try {
      const values = await form.validateFields();
      if (editingConfig) {
        const updated = await updateApiServiceConfig(editingConfig.id, values);
        setConfigs(prev => prev.map(c => c.id === editingConfig.id ? { ...c, ...updated, ontologyName: getOntologyName(updated.ontologyId || '') } : c));
        message.success('更新成功');
      } else {
        const created = await createApiServiceConfig(values);
        setConfigs(prev => [...prev, { ...created, ontologyName: getOntologyName(created.ontologyId || '') }]);
        message.success('创建成功');
      }
      setModalOpen(false);
      setEditingConfig(null);
      form.resetFields();
    } catch (err: any) {
      if (err?.errorFields) return; // 表单校验错误
      console.error('保存失败:', err);
      message.error('保存失败');
    }
  };

  const handleDelete = async (id: string) => {
    try {
      await deleteApiServiceConfig(id);
      setConfigs(prev => prev.filter(c => c.id !== id));
      message.success('删除成功');
    } catch (err) {
      console.error('删除失败:', err);
      message.error('删除失败');
    }
  };

  const handleTest = (config: ApiServiceConfig) => {
    setTestConfig(config);
    setTestQuery('');
    setTestResult(null);
    setTestModalOpen(true);
  };

  const executeTestQuery = async () => {
    if (!testQuery.trim()) {
      message.warning('请输入查询内容');
      return;
    }
    if (!testConfig) return;
    setTestLoading(true);
    setTestResult(null);
    try {
      const url = testConfig.baseUrl.replace(/\/+$/, '');
      const headers: Record<string, string> = { 'Content-Type': 'application/json', Accept: 'application/json' };
      if (testConfig.authEnabled && testConfig.authToken) {
        headers.Authorization = `Bearer ${testConfig.authToken}`;
      }
      const body: Record<string, string> = { query: testQuery };
      if (testConfig.ontologyId) {
        body.ontologyId = testConfig.ontologyId;
      }
      const resp = await fetch(url, {
        method: 'POST',
        headers,
        body: JSON.stringify(body),
      });
      if (!resp.ok) {
        const text = await resp.text().catch(() => '');
        let errMsg = `HTTP ${resp.status}`;
        try {
          const errJson = JSON.parse(text);
          errMsg = errJson.message || errJson.error || errMsg;
        } catch { /* 非 JSON 响应 */ }
        setTestResult(JSON.stringify({ status: resp.status, error: errMsg, url }, null, 2));
        return;
      }
      const data = await resp.json();
      setTestResult(JSON.stringify(data, null, 2));
    } catch (err: any) {
      setTestResult(`查询失败: ${err.message}`);
    } finally {
      setTestLoading(false);
    }
  };

  const columns: ColumnsType<ApiServiceConfig> = [
    {
      title: '服务名称',
      dataIndex: 'name',
      key: 'name',
      render: (name: string) => (
        <Space><ApiOutlined style={{ color: '#1677ff' }} /><Text strong>{name}</Text></Space>
      ),
    },
    {
      title: '关联本体实例化版本',
      dataIndex: 'ontologyName',
      key: 'ontologyName',
      width: 180,
      ellipsis: true,
      render: (name: string | undefined, record: ApiServiceConfig) => (
        <Tag color="geekblue">{name || getOntologyName(record.ontologyId || '')}</Tag>
      ),
    },
    {
      title: 'API 类型',
      dataIndex: 'apiType',
      key: 'apiType',
      width: 120,
      render: (v: string) => {
        const colorMap: Record<string, string> = { sparql: 'blue', rest: 'green', graphql: 'purple' };
        const labelMap: Record<string, string> = { sparql: 'SPARQL', rest: 'REST', graphql: 'GraphQL' };
        return <Tag color={colorMap[v]}>{labelMap[v] || v}</Tag>;
      },
    },
    {
      title: 'API 地址',
      dataIndex: 'baseUrl',
      key: 'baseUrl',
      ellipsis: true,
      render: (url: string) => <Text code style={{ fontSize: 12 }}>{url}</Text>,
    },
    {
      title: '状态',
      key: 'enabled',
      width: 80,
      render: (_, record) => record.enabled
        ? <Tag icon={<CheckCircleOutlined />} color="success">启用</Tag>
        : <Tag icon={<CloseCircleOutlined />} color="default">停用</Tag>,
    },
    {
      title: '查询上限',
      dataIndex: 'maxQueryLimit',
      key: 'maxQueryLimit',
      width: 100,
      align: 'center',
    },
    {
      title: '超时(秒)',
      dataIndex: 'timeout',
      key: 'timeout',
      width: 90,
      align: 'center',
    },
    {
      title: '操作',
      key: 'actions',
      width: 200,
      render: (_, record) => (
        <Space size="small">
          <Button type="link" size="small" icon={<PlayCircleOutlined />} onClick={() => handleTest(record)}>测试</Button>
          <Button type="link" size="small" icon={<SettingOutlined />} onClick={() => { setEditingConfig(record); form.setFieldsValue(record); setModalOpen(true); }}>编辑</Button>
          <Button type="link" size="small" danger icon={<DeleteOutlined />} onClick={() => handleDelete(record.id)}>删除</Button>
        </Space>
      ),
    },
  ];

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16 }}>
        <div>
          <Title level={4} style={{ margin: 0 }}>本体 API 服务</Title>
          <Text type="secondary">配置和管理本体 API 服务端点，支持 SPARQL / REST / GraphQL 接口对外提供服务</Text>
        </div>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => { setEditingConfig(null); form.resetFields(); form.setFieldsValue({ timeout: 30, maxQueryLimit: 1000, enabled: true }); setModalOpen(true); }}>
          新建服务
        </Button>
      </div>

      <Alert
        style={{ marginBottom: 16 }}
        type="info"
        showIcon
        icon={<GlobalOutlined />}
        message="本体 API 服务允许外部系统通过标准化接口查询本体知识图谱，可配置访问地址、认证方式和查询限制。"
      />

      <Card>
        <Table columns={columns} dataSource={configs} rowKey="id" loading={loading}
          locale={{ emptyText: <Empty description="暂无 API 服务配置" /> }}
        />
      </Card>

      {/* 新建/编辑服务 Modal */}
      <Modal title={editingConfig ? '编辑 API 服务' : '新建 API 服务'} open={modalOpen} onOk={handleSave}
        onCancel={() => { setModalOpen(false); setEditingConfig(null); form.resetFields(); }} width={560} okText="保存" cancelText="取消">
        <Form form={form} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item name="ontologyId" label="关联本体实例化版本" rules={[{ required: true, message: '请选择关联本体实例化版本' }]}>
            <Select
              placeholder="选择已完成的实例化版本"
              showSearch
              optionFilterProp="label"
              loading={ontologyLoading}
              notFoundContent={ontologyLoading ? <Spin size="small" /> : '暂无可用的实例化版本'}
              options={ontologyOptions}
              onChange={(value) => {
                const opt = ontologyOptions.find(o => o.value === value);
                if (opt) {
                  // 自动填充服务名称和API地址（包含实例名和版本号）
                  const namePrefix = opt.label.replace(/\s*\[.*?\]\s*/g, '').trim();
                  const versionMatch = opt.label.match(/v(\d+\.\d+\.\d+)/);
                  const versionStr = versionMatch ? versionMatch[1] : '';
                  const dynamicBaseUrl = window.location.origin + '/ontomind/api/v1/query/' + encodeURIComponent(value);
                  if (!editingConfig && !form.getFieldValue('name')) {
                    form.setFieldsValue({
                      name: namePrefix + (versionStr ? ` v${versionStr}` : '') + ' SPARQL 服务',
                      baseUrl: dynamicBaseUrl,
                      apiType: 'sparql',
                    });
                  }
                  if (!form.getFieldValue('baseUrl')) {
                    form.setFieldsValue({ baseUrl: dynamicBaseUrl });
                  }
                }
              }}
            />
          </Form.Item>
          <Form.Item name="name" label="服务名称" rules={[{ required: true, message: '请输入服务名称' }]}>
            <Input placeholder="如：信贷风控本体 SPARQL 服务" />
          </Form.Item>
          <Form.Item name="apiType" label="API 类型" rules={[{ required: true }]}>
            <Select options={[
              { label: 'SPARQL Endpoint', value: 'sparql' },
              { label: 'REST API', value: 'rest' },
              { label: 'GraphQL', value: 'graphql' },
            ]} />
          </Form.Item>
          <Form.Item name="baseUrl" label="API 地址" tooltip="查询端点地址，包含实例名和版本号（如 inst_xxx_v1.0.0），选择本体实例化版本后自动生成"
            rules={[{ required: true, message: '请输入 API 地址' }]}>
            <Input placeholder="选择本体实例化版本后自动生成" />
          </Form.Item>
          <Form.Item name="enabled" label="启用状态" valuePropName="checked">
            <Switch checkedChildren="启用" unCheckedChildren="停用" />
          </Form.Item>
          <Form.Item name="authEnabled" label="启用认证" valuePropName="checked">
            <Switch checkedChildren="是" unCheckedChildren="否" />
          </Form.Item>
          <Form.Item noStyle shouldUpdate={(prev, cur) => prev.authEnabled !== cur.authEnabled}>
            {({ getFieldValue }) => getFieldValue('authEnabled') ? (
              <Form.Item name="authToken" label="认证 Token">
                <Input.Password placeholder="Bearer token 或 API Key" />
              </Form.Item>
            ) : null}
          </Form.Item>
          <Space size="large">
            <Form.Item name="maxQueryLimit" label="查询结果上限">
              <InputNumber min={1} max={100000} style={{ width: 140 }} />
            </Form.Item>
            <Form.Item name="timeout" label="超时时间(秒)">
              <InputNumber min={1} max={300} style={{ width: 140 }} />
            </Form.Item>
          </Space>
        </Form>
      </Modal>

      {/* 测试 Modal */}
      <Modal title={testConfig ? `测试 API - ${testConfig.name}` : '测试 API'} open={testModalOpen}
        onCancel={() => { setTestModalOpen(false); setTestResult(null); }} width={720} footer={null}>
        {testConfig && (
          <div>
            <Descriptions size="small" column={2} style={{ marginBottom: 16 }}>
              <Descriptions.Item label="API 类型"><Tag>{testConfig.apiType.toUpperCase()}</Tag></Descriptions.Item>
              <Descriptions.Item label="地址"><Text code style={{ fontSize: 11 }}>{testConfig.baseUrl}</Text></Descriptions.Item>
              <Descriptions.Item label="超时">{testConfig.timeout}s</Descriptions.Item>
              <Descriptions.Item label="查询上限">{testConfig.maxQueryLimit}</Descriptions.Item>
            </Descriptions>
            <Divider style={{ margin: '12px 0' }} />
            {testConfig.apiType === 'sparql' && (
              <>
                <Text strong>SPARQL 查询</Text>
                <div style={{ marginTop: 8, marginBottom: 12 }}>
                  <Input.TextArea
                    value={testQuery}
                    onChange={(e) => setTestQuery(e.target.value)}
                    placeholder={'SELECT ?s ?p ?o WHERE { ?s ?p ?o } LIMIT 10'}
                    rows={5}
                    style={{ fontFamily: 'monospace', fontSize: 13 }}
                  />
                </div>
              </>
            )}
            {testConfig.apiType === 'rest' && (
              <>
                <Text strong>REST 路径</Text>
                <div style={{ marginTop: 8, marginBottom: 12 }}>
                  <Input placeholder="/api/classes" value={testQuery} onChange={(e) => setTestQuery(e.target.value)} />
                </div>
              </>
            )}
            {testConfig.apiType === 'graphql' && (
              <>
                <Text strong>GraphQL 查询</Text>
                <div style={{ marginTop: 8, marginBottom: 12 }}>
                  <Input.TextArea
                    value={testQuery}
                    onChange={(e) => setTestQuery(e.target.value)}
                    placeholder={'{ classes { name properties { name } } }'}
                    rows={5}
                    style={{ fontFamily: 'monospace', fontSize: 13 }}
                  />
                </div>
              </>
            )}
            <Space>
              <Button type="primary" icon={<PlayCircleOutlined />} loading={testLoading} onClick={executeTestQuery}>执行查询</Button>
              <Button icon={<ReloadOutlined />} onClick={() => { setTestResult(null); setTestQuery(''); }}>清空</Button>
            </Space>
            {testLoading && (
              <div style={{ textAlign: 'center', padding: 24 }}>
                <Spin />
                <div style={{ marginTop: 8 }}><Text type="secondary">正在执行查询...</Text></div>
              </div>
            )}
            {testResult && !testLoading && (
              <div style={{ marginTop: 16 }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
                  <Text strong>查询结果</Text>
                  <Button type="text" size="small" icon={<CopyOutlined />} onClick={() => { navigator.clipboard.writeText(testResult!); message.success('已复制'); }}>复制</Button>
                </div>
                <pre style={{ background: '#f5f5f5', padding: 12, borderRadius: 6, maxHeight: 300, overflow: 'auto', fontFamily: 'monospace', fontSize: 12, border: '1px solid #e8e8e8' }}>
                  {testResult}
                </pre>
              </div>
            )}
          </div>
        )}
      </Modal>
    </div>
  );
}
