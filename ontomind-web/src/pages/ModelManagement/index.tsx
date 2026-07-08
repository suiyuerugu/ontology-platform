import { useState, useEffect, useCallback, useRef } from 'react';
import {
  Button,
  Switch,
  Modal,
  Form,
  Input,
  Select,
  Tag,
  message,
  Empty,
  Popconfirm,
  InputNumber,
  Tooltip,
  Avatar,
  Spin,
  Slider,
  Typography,
} from 'antd';
import {
  PlusOutlined,
  DeleteOutlined,
  EditOutlined,
  ApiOutlined,
  RobotOutlined,
  SendOutlined,
  UserOutlined,
  MessageOutlined,
  ClearOutlined,
  CopyOutlined,
  SettingOutlined,
  ThunderboltOutlined,
  CloseCircleFilled,
} from '@ant-design/icons';
import type { ModelProvider, ModelConfig } from '@/types';
import {
  getProviderList,
  createProvider,
  updateProvider,
  deleteProvider,
  testProviderConnection,
  createModelConfig,
  updateModelConfig,
  deleteModelConfig,
} from '@/api/model';

const { Text } = Typography;

const PROVIDER_TYPES = [
  { value: 'deepseek', label: 'DeepSeek', icon: '🤖', color: '#4d6bfe', bg: '#eef1fe' },
  { value: 'qwen', label: '通义千问', icon: '💬', color: '#6f42c1', bg: '#f3eef9' },
  { value: 'openai', label: 'OpenAI', icon: '🧠', color: '#10a37f', bg: '#e6f7f1' },
  { value: 'zhipu', label: '智谱 AI', icon: '🔮', color: '#1a73e8', bg: '#e8f0fe' },
  { value: 'custom', label: '自定义', icon: '⚙️', color: '#666', bg: '#f5f5f5' },
];

const CAPABILITY_OPTIONS = [
  { label: '本体提取', value: 'ontology_extraction', color: 'blue' },
  { label: '实体识别', value: 'entity_recognition', color: 'cyan' },
  { label: '关系抽取', value: 'relation_extraction', color: 'green' },
  { label: '规则提取', value: 'rule_extraction', color: 'orange' },
  { label: 'NL2SPARQL', value: 'nl2sparql', color: 'purple' },
  { label: '对话问答', value: 'chat', color: 'geekblue' },
  { label: '推理', value: 'reasoning', color: 'magenta' },
  { label: '代码生成', value: 'code_generation', color: 'volcano' },
];

const getProviderMeta = (type: string) => PROVIDER_TYPES.find(t => t.value === type?.toLowerCase()) || PROVIDER_TYPES[4];

const ModelManagementPage: React.FC = () => {
  const [providers, setProviders] = useState<ModelProvider[]>([]);
  const [loading, setLoading] = useState(false);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [providerModalOpen, setProviderModalOpen] = useState(false);
  const [modelModalOpen, setModelModalOpen] = useState(false);
  const [editingProvider, setEditingProvider] = useState<ModelProvider | null>(null);
  const [editingModel, setEditingModel] = useState<ModelConfig | null>(null);
  const [modelProviderId, setModelProviderId] = useState('');
  const [testingId, setTestingId] = useState<string | null>(null);
  const [form] = Form.useForm();
  const [modelForm] = Form.useForm();

  // Chat test state
  const [chatModalOpen, setChatModalOpen] = useState(false);
  const [chatMessages, setChatMessages] = useState<{ role: 'user' | 'assistant'; content: string }[]>([]);
  const [chatInput, setChatInput] = useState('');
  const [chatLoading, setChatLoading] = useState(false);
  const [chatTestModel, setChatTestModel] = useState<ModelConfig | null>(null);
  const [chatTestProvider, setChatTestProvider] = useState<ModelProvider | null>(null);
  const [chatTemperature, setChatTemperature] = useState(0.7);
  const [chatMaxTokens, setChatMaxTokens] = useState(16384);
  const chatEndRef = useRef<HTMLDivElement>(null);

  const selectedProvider = providers.find(p => p.id === selectedId) || null;

  const loadProviders = useCallback(async () => {
    setLoading(true);
    try {
      const data = await getProviderList();
      const list = data || [];
      setProviders(list);
      if (list.length > 0 && !selectedId) setSelectedId(list[0].id);
      else if (list.length > 0 && !list.find(p => p.id === selectedId)) setSelectedId(list[0].id);
    } catch {
      message.error('加载模型供应商列表失败');
    } finally {
      setLoading(false);
    }
  }, [selectedId]);

  useEffect(() => { loadProviders(); }, []);

  const handleToggleProvider = async (record: ModelProvider, checked: boolean) => {
    try {
      await updateProvider(record.id, { status: checked ? 'active' : 'inactive' } as any);
      loadProviders();
    } catch { message.error('切换状态失败'); }
  };

  const handleSaveProvider = async () => {
    try {
      const values = await form.validateFields();
      if (editingProvider) {
        await updateProvider(editingProvider.id, values);
        message.success('更新成功');
      } else {
        await createProvider(values);
        message.success('创建成功');
      }
      setProviderModalOpen(false);
      form.resetFields();
      setEditingProvider(null);
      loadProviders();
    } catch (error: any) {
      if (error.errorFields) return;
      const msg = error?.response?.data?.message || error?.message;
      message.error(msg ? `保存失败: ${msg}` : '保存失败，请检查网络连接');
    }
  };

  const handleDeleteProvider = async (id: string) => {
    try {
      await deleteProvider(id);
      message.success('删除成功');
      if (selectedId === id) setSelectedId(null);
      loadProviders();
    } catch { message.error('删除失败'); }
  };

  const handleTestConnection = async (id: string) => {
    setTestingId(id);
    try {
      const result = await testProviderConnection(id);
      if (result.success) message.success('连接成功');
      else message.error('连接失败');
    } catch { message.error('连接测试失败'); }
    finally { setTestingId(null); }
  };

  const handleSaveModel = async () => {
    try {
      const values = await modelForm.validateFields();
      // 后端 capabilities 是 JSON 字符串，需要将数组序列化
      const data = {
        ...values,
        capabilities: values.capabilities ? JSON.stringify(values.capabilities) : undefined,
      };
      if (editingModel) {
        await updateModelConfig(editingModel.id, data);
        message.success('更新成功');
      } else {
        await createModelConfig({ ...data, providerId: modelProviderId });
        message.success('创建成功');
      }
      setModelModalOpen(false);
      modelForm.resetFields();
      setEditingModel(null);
      loadProviders();
    } catch (error: any) {
      if (error.errorFields) return;
      const msg = error?.response?.data?.message || error?.message;
      message.error(msg ? `保存失败: ${msg}` : '保存失败，请检查网络连接');
    }
  };

  const handleDeleteModel = async (id: string) => {
    try {
      await deleteModelConfig(id);
      message.success('删除成功');
      loadProviders();
    } catch { message.error('删除失败'); }
  };

  const openChatTest = (model: ModelConfig, provider: ModelProvider) => {
    setChatTestModel(model);
    setChatTestProvider(provider);
    setChatMessages([]);
    setChatInput('');
    setChatTemperature(model.temperature || 0.7);
    setChatMaxTokens(model.maxTokens || 16384);
    setChatModalOpen(true);
  };

  const handleChatSend = async () => {
    if (!chatInput.trim() || !chatTestModel || !chatTestProvider) return;
    const userMsg = chatInput;
    setChatMessages(prev => [...prev, { role: 'user', content: userMsg }]);
    setChatInput('');
    setChatLoading(true);
    try {
      // 智能拼接 API URL：若用户已填写完整路径则直接使用，否则追加 /chat/completions
      let apiUrl = chatTestProvider.apiUrl.replace(/\/$/, '');
      if (!apiUrl.endsWith('/chat/completions')) {
        apiUrl = `${apiUrl}/chat/completions`;
      }
      const res = await fetch(apiUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'Authorization': `Bearer ${chatTestProvider.apiKey}` },
        body: JSON.stringify({
          model: chatTestModel.modelId,
          messages: [...chatMessages.map(m => ({ role: m.role, content: m.content })), { role: 'user', content: userMsg }],
          temperature: chatTemperature,
          max_tokens: chatMaxTokens,
        }),
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}: ${res.statusText}`);
      const data = await res.json();
      if (data.error) {
        const errMsg = data.error.message || data.error.type || JSON.stringify(data.error);
        throw new Error(errMsg);
      }
      const content = data.choices?.[0]?.message?.content || '(无回复内容)';
      setChatMessages(prev => [...prev, { role: 'assistant', content }]);
    } catch (err: any) {
      let errContent = `[请求失败] ${err.message || '网络连接失败'}`;
      // 针对常见 API 错误给出更友好的提示
      const errStr = err.message || '';
      if (errStr.includes('model engine error') || errStr.includes('20057')) {
        errContent = `[模型引擎错误] ${errStr}\n\n可能原因：\n1. 模型 ID 不正确（请确认模型名称，如 glm-4、glm-4-flash 等）\n2. 最大 Token 超出该模型限制（请检查模型管理中的Max Tokens设置）\n3. 模型服务暂时不可用`;
      } else if (errStr.includes('does not exist') || errStr.includes('not found') || errStr.includes('model_not_found')) {
        errContent = `[模型不存在] 请确认模型 ID 是否正确。不同供应商的模型名称格式不同，如智谱: glm-4 / glm-4-flash，DeepSeek: deepseek-chat / deepseek-reasoner`;
      } else if (errStr.includes('auth') || errStr.includes('401') || errStr.includes('api_key') || errStr.includes('invalid')) {
        errContent = `[认证失败] 请检查 API Key 是否正确`;
      }
      setChatMessages(prev => [...prev, { role: 'assistant', content: errContent }]);
    } finally { setChatLoading(false); }
  };

  useEffect(() => { chatEndRef.current?.scrollIntoView({ behavior: 'smooth' }); }, [chatMessages, chatLoading]);

  // ---- styles ----
  const panelStyle: React.CSSProperties = {
    height: 'calc(100vh - 140px)',
    display: 'flex',
    gap: 0,
    borderRadius: 12,
    border: '1px solid #e8e8e8',
    background: '#fff',
    overflow: 'hidden',
  };
  const leftPanelStyle: React.CSSProperties = {
    width: 260,
    minWidth: 260,
    borderRight: '1px solid #f0f0f0',
    display: 'flex',
    flexDirection: 'column',
    background: '#fafbfc',
  };
  const rightPanelStyle: React.CSSProperties = {
    flex: 1,
    display: 'flex',
    flexDirection: 'column',
    overflow: 'hidden',
  };

  return (
    <div style={{ padding: '0 0' }}>
      {/* Header */}
      <div style={{ display: 'flex', alignItems: 'center', marginBottom: 16 }}>
        <div>
          <Typography.Title level={4} style={{ margin: 0 }}>模型服务设置</Typography.Title>
          <Text type="secondary" style={{ fontSize: 13 }}>管理 LLM 供应商和模型配置，为本体平台提供 AI 能力支持</Text>
        </div>
      </div>

      {/* Main Panel */}
      <Spin spinning={loading}>
        <div style={panelStyle}>
          {/* ===== Left: Provider List ===== */}
          <div style={leftPanelStyle}>
            <div style={{ padding: '12px 16px 8px', fontWeight: 600, fontSize: 13, color: '#8c8c8c', textTransform: 'uppercase', letterSpacing: '0.5px' }}>
              模型供应商
            </div>
            <div style={{ flex: 1, overflowY: 'auto' }}>
              {providers.length === 0 && (
                <div style={{ padding: '32px 16px', textAlign: 'center' }}>
                  <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无供应商" />
                </div>
              )}
              {providers.map(p => {
                const meta = getProviderMeta(p.type);
                const isActive = p.id === selectedId;
                const isOn = p.status?.toUpperCase() === 'ACTIVE';
                return (
                  <div
                    key={p.id}
                    onClick={() => setSelectedId(p.id)}
                    style={{
                      padding: '10px 14px',
                      margin: '2px 8px',
                      borderRadius: 8,
                      cursor: 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      gap: 10,
                      background: isActive ? '#e6f4ff' : 'transparent',
                      borderLeft: isActive ? '3px solid #1677ff' : '3px solid transparent',
                      transition: 'all 0.15s',
                    }}
                  >
                    <span style={{ fontSize: 22 }}>{meta.icon}</span>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ fontWeight: isActive ? 600 : 500, fontSize: 14, color: isActive ? '#1677ff' : '#262626', lineHeight: '22px' }}>
                        {p.name}
                      </div>
                      <div style={{ fontSize: 11, color: '#8c8c8c', display: 'flex', alignItems: 'center', gap: 4, marginTop: 1 }}>
                        <span>{meta.label}</span>
                        <span style={{ color: '#d9d9d9' }}>·</span>
                        <span>{p.models?.length || 0} 个模型</span>
                      </div>
                    </div>
                    <span style={{
                      fontSize: 10,
                      fontWeight: 700,
                      color: isOn ? '#52c41a' : '#bfbfbf',
                      background: isOn ? '#f6ffed' : '#f5f5f5',
                      border: `1px solid ${isOn ? '#b7eb8f' : '#d9d9d9'}`,
                      borderRadius: 4,
                      padding: '1px 5px',
                      lineHeight: '16px',
                      letterSpacing: '0.5px',
                    }}>
                      {isOn ? 'ON' : 'OFF'}
                    </span>
                    <Switch
                      size="small"
                      checked={isOn}
                      onChange={(checked) => { handleToggleProvider(p, checked); }}
                      // eslint-disable-next-line @typescript-eslint/no-explicit-any
                      onClick={((e: any) => e?.stopPropagation?.()) as any}
                      style={{ marginTop: -2 }}
                    />
                  </div>
                );
              })}
            </div>
            <div style={{ padding: '8px 12px', borderTop: '1px solid #f0f0f0' }}>
              <Button block icon={<PlusOutlined />} onClick={() => { setEditingProvider(null); form.resetFields(); setProviderModalOpen(true); }}>
                添加供应商
              </Button>
            </div>
          </div>

          {/* ===== Right: Provider Detail ===== */}
          <div style={rightPanelStyle}>
            {!selectedProvider ? (
              <div style={{ flex: 1, display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                <Empty description="请选择一个供应商" />
              </div>
            ) : (
              <>
                {/* Provider Info Header */}
                <div style={{ padding: '20px 24px 16px', borderBottom: '1px solid #f0f0f0' }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 12, marginBottom: 16 }}>
                    <div style={{
                      width: 44, height: 44, borderRadius: 10, display: 'flex', alignItems: 'center', justifyContent: 'center',
                      fontSize: 24, background: getProviderMeta(selectedProvider.type).bg,
                    }}>
                      {getProviderMeta(selectedProvider.type).icon}
                    </div>
                    <div style={{ flex: 1 }}>
                      <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                        <span style={{ fontSize: 18, fontWeight: 600 }}>{selectedProvider.name}</span>
                        {selectedProvider.status?.toUpperCase() !== 'ACTIVE' && (
                          <Tag color="default" style={{ fontSize: 11 }}>已停用</Tag>
                        )}
                      </div>
                      <Tag style={{ marginTop: 2 }} color={getProviderMeta(selectedProvider.type).color}>
                        {getProviderMeta(selectedProvider.type).label}
                      </Tag>
                    </div>
                    <div style={{ display: 'flex', gap: 8 }}>
                      <Tooltip title={selectedProvider.status?.toUpperCase() !== 'ACTIVE' ? '请先启用供应商' : '测试连接'}>
                        <Button icon={<ApiOutlined />} loading={testingId === selectedProvider.id}
                          disabled={selectedProvider.status?.toUpperCase() !== 'ACTIVE'}
                          onClick={() => handleTestConnection(selectedProvider.id)}>
                          测试
                        </Button>
                      </Tooltip>
                      <Tooltip title="编辑供应商">
                        <Button icon={<EditOutlined />}
                          onClick={() => { setEditingProvider(selectedProvider); form.setFieldsValue(selectedProvider); setProviderModalOpen(true); }} />
                      </Tooltip>
                      <Popconfirm title="确认删除此供应商及其所有模型？" onConfirm={() => handleDeleteProvider(selectedProvider.id)}>
                        <Tooltip title="删除"><Button danger icon={<DeleteOutlined />} /></Tooltip>
                      </Popconfirm>
                    </div>
                  </div>

                  {/* API Config */}
                  <div style={{ display: 'flex', gap: 24 }}>
                    <div style={{ flex: 1 }}>
                      <Text type="secondary" style={{ fontSize: 12 }}>API 地址</Text>
                      <div style={{ marginTop: 4, padding: '6px 10px', background: '#f5f5f5', borderRadius: 6, fontSize: 13, fontFamily: 'monospace', color: '#595959' }}>
                        {selectedProvider.apiUrl}
                      </div>
                    </div>
                    <div style={{ flex: 1 }}>
                      <Text type="secondary" style={{ fontSize: 12 }}>API Key</Text>
                      <div style={{ marginTop: 4, padding: '6px 10px', background: '#f5f5f5', borderRadius: 6, fontSize: 13, fontFamily: 'monospace', color: '#595959' }}>
                        {selectedProvider.apiKey ? `${selectedProvider.apiKey.slice(0, 8)}${'•'.repeat(16)}${selectedProvider.apiKey.slice(-4)}` : '未配置'}
                      </div>
                    </div>
                  </div>
                </div>

                {/* Models Section */}
                <div style={{ flex: 1, overflowY: 'auto', padding: '16px 24px', position: 'relative' }}>
                  {/* OFF 状态遮罩提示 */}
                  {selectedProvider.status?.toUpperCase() !== 'ACTIVE' && (
                    <div style={{
                      position: 'absolute', top: 0, left: 0, right: 0, bottom: 0,
                      background: 'rgba(255,255,255,0.7)', backdropFilter: 'blur(2px)',
                      zIndex: 10, borderRadius: 0,
                      display: 'flex', alignItems: 'center', justifyContent: 'center',
                    }}>
                      <div style={{ textAlign: 'center' }}>
                        <CloseCircleFilled style={{ fontSize: 40, color: '#d9d9d9', marginBottom: 12 }} />
                        <div style={{ fontSize: 15, fontWeight: 600, color: '#8c8c8c', marginBottom: 4 }}>供应商已停用</div>
                        <div style={{ fontSize: 13, color: '#bfbfbf' }}>模型不对外提供服务，请开启开关启用</div>
                      </div>
                    </div>
                  )}
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 12 }}>
                    <Text strong style={{ fontSize: 15 }}>
                      <RobotOutlined style={{ marginRight: 6 }} />
                      模型列表
                      <Tag style={{ marginLeft: 8 }}>{selectedProvider.models?.length || 0}</Tag>
                    </Text>
                    <Button type="primary" size="small" icon={<PlusOutlined />}
                      disabled={selectedProvider.status?.toUpperCase() !== 'ACTIVE'}
                      onClick={() => {
                        setModelProviderId(selectedProvider.id);
                        setEditingModel(null);
                        modelForm.resetFields();
                        modelForm.setFieldsValue({ maxTokens: 16384, temperature: 0.7 });
                        setModelModalOpen(true);
                      }}>
                      添加模型
                    </Button>
                  </div>

                  {(!selectedProvider.models || selectedProvider.models.length === 0) ? (
                    <Empty description="暂无模型，点击上方添加" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                  ) : (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                      {selectedProvider.models.map(model => {
                        // capabilities 可能是字符串或数组，需要统一处理
                        let caps: string[] = [];
                        if (model.capabilities) {
                          if (Array.isArray(model.capabilities)) {
                            caps = model.capabilities;
                          } else if (typeof model.capabilities === 'string') {
                            try {
                              const parsed = JSON.parse(model.capabilities);
                              caps = Array.isArray(parsed) ? parsed : [];
                            } catch { caps = []; }
                          }
                        }
                        const providerOff = selectedProvider.status?.toUpperCase() !== 'ACTIVE';
                        return (
                          <div key={model.id} style={{
                            padding: '14px 16px',
                            borderRadius: 10,
                            border: '1px solid #f0f0f0',
                            transition: 'box-shadow 0.2s',
                            opacity: providerOff ? 0.5 : 1,
                          }}
                            onMouseEnter={e => { if (!providerOff) (e.currentTarget as HTMLDivElement).style.boxShadow = '0 2px 8px rgba(0,0,0,0.06)'; }}
                            onMouseLeave={e => { (e.currentTarget as HTMLDivElement).style.boxShadow = 'none'; }}
                          >
                            {/* Model Header */}
                            <div style={{ display: 'flex', alignItems: 'center', gap: 10, marginBottom: 8 }}>
                              <div style={{
                                width: 32, height: 32, borderRadius: 8, background: '#e6f4ff',
                                display: 'flex', alignItems: 'center', justifyContent: 'center',
                                fontSize: 16, color: '#1677ff', fontWeight: 600,
                              }}>
                                {model.name?.charAt(0) || '?'}
                              </div>
                              <div style={{ flex: 1 }}>
                                <div style={{ fontWeight: 600, fontSize: 14 }}>{model.name}</div>
                                <Text type="secondary" style={{ fontSize: 12, fontFamily: 'monospace' }}>{model.modelId}</Text>
                              </div>
                              <div style={{ display: 'flex', gap: 4 }}>
                                <Tooltip title={providerOff ? '供应商已停用' : '在线测试'}><Button type="text" size="small" icon={<MessageOutlined />}
                                  disabled={providerOff}
                                  onClick={() => openChatTest(model, selectedProvider)} /></Tooltip>
                                <Tooltip title="编辑"><Button type="text" size="small" icon={<EditOutlined />}
                                  onClick={() => {
                                    setEditingModel(model);
                                    setModelProviderId(model.providerId);
                                    // capabilities 后端存的是 JSON 字符串，需要解析为数组供 Select 使用
                                    let caps: string[] = [];
                                    if (model.capabilities) {
                                      if (Array.isArray(model.capabilities)) {
                                        caps = model.capabilities;
                                      } else if (typeof model.capabilities === 'string') {
                                        try { caps = JSON.parse(model.capabilities) || []; } catch { caps = []; }
                                      }
                                    }
                                    modelForm.setFieldsValue({ ...model, capabilities: caps });
                                    setModelModalOpen(true);
                                  }} /></Tooltip>
                                <Popconfirm title="确认删除此模型？" onConfirm={() => handleDeleteModel(model.id)}>
                                  <Tooltip title="删除"><Button type="text" size="small" danger icon={<DeleteOutlined />} /></Tooltip>
                                </Popconfirm>
                              </div>
                            </div>

                            {/* Params */}
                            <div style={{ display: 'flex', gap: 16, marginBottom: caps.length > 0 ? 8 : 0, fontSize: 12, color: '#8c8c8c' }}>
                              <span><ThunderboltOutlined style={{ marginRight: 4 }} />Max Tokens: <Text strong style={{ color: '#595959' }}>{model.maxTokens || 16384}</Text></span>
                              <span><SettingOutlined style={{ marginRight: 4 }} />温度: <Text strong style={{ color: '#595959' }}>{model.temperature ?? 0.7}</Text></span>
                            </div>

                            {/* Capabilities */}
                            {caps.length > 0 && (
                              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4 }}>
                                {caps.map((c: string) => {
                                  const opt = CAPABILITY_OPTIONS.find(o => o.value === c);
                                  return opt
                                    ? <Tag key={c} color={opt.color} style={{ margin: 0, fontSize: 11 }}>{opt.label}</Tag>
                                    : <Tag key={c} style={{ margin: 0, fontSize: 11 }}>{c}</Tag>;
                                })}
                              </div>
                            )}
                          </div>
                        );
                      })}
                    </div>
                  )}
                </div>
              </>
            )}
          </div>
        </div>
      </Spin>

      {/* ===== Modals ===== */}

      {/* Provider Modal */}
      <Modal
        open={providerModalOpen}
        title={editingProvider ? '编辑供应商' : '添加供应商'}
        onOk={handleSaveProvider}
        onCancel={() => { setProviderModalOpen(false); setEditingProvider(null); form.resetFields(); }}
        okText="保存" cancelText="取消" width={520}
      >
        <Form form={form} layout="vertical">
          <Form.Item name="name" label="供应商名称" rules={[{ required: true, message: '请输入名称' }]}>
            <Input placeholder="例如: DeepSeek" />
          </Form.Item>
          <Form.Item name="type" label="供应商类型" rules={[{ required: true }]}>
            <Select options={PROVIDER_TYPES.map(t => ({ value: t.value, label: `${t.icon} ${t.label}` }))} placeholder="选择类型" />
          </Form.Item>
          <Form.Item name="apiUrl" label="API 地址" rules={[{ required: true, message: '请输入 API 地址' }]}>
            <Input placeholder="https://api.deepseek.com/v1" />
          </Form.Item>
          <Form.Item name="apiKey" label="API Key" rules={[{ required: true, message: '请输入 API Key' }]}>
            <Input.Password placeholder="sk-..." />
          </Form.Item>
        </Form>
      </Modal>

      {/* Model Modal */}
      <Modal
        open={modelModalOpen}
        title={editingModel ? '编辑模型' : '添加模型'}
        onOk={handleSaveModel}
        onCancel={() => { setModelModalOpen(false); setEditingModel(null); modelForm.resetFields(); }}
        okText="保存" cancelText="取消" width={520}
      >
        <Form form={modelForm} layout="vertical">
          <Form.Item name="modelId" label="模型 ID" rules={[{ required: true }]}>
            <Input placeholder="deepseek-chat" disabled={!!editingModel} />
          </Form.Item>
          <Form.Item name="name" label="显示名称" rules={[{ required: true }]}>
            <Input placeholder="DeepSeek Chat" />
          </Form.Item>
          <div style={{ display: 'flex', gap: 16 }}>
            <div style={{ flex: 1 }}>
              <Form.Item
                name="maxTokens"
                label="最大输出 Token"
                tooltip="此值用于控制模型单次输出的最大长度。不同模型厂商有API层面的输出上限（如智谱GLM-5可达128K，DeepSeek-V3.1可达64K，GPT-4约4096）。上下文窗口大小（输入+输出总和）由系统自动根据模型类型判断。"
              >
                <InputNumber min={1} max={131072} style={{ width: '100%' }} />
              </Form.Item>
            </div>
            <div style={{ flex: 1 }}>
              <Form.Item name="temperature" label="温度">
                <InputNumber min={0} max={2} step={0.1} style={{ width: '100%' }} />
              </Form.Item>
            </div>
          </div>
          <Form.Item name="capabilities" label="能力标签">
            <Select mode="multiple" options={CAPABILITY_OPTIONS} placeholder="选择模型能力" />
          </Form.Item>
        </Form>
      </Modal>

      {/* Chat Test Modal */}
      <Modal
        open={chatModalOpen}
        title={
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <MessageOutlined style={{ color: '#1677ff' }} />
            <span>模型在线测试</span>
            {chatTestModel && chatTestProvider && (
              <Tag color="blue">{chatTestProvider.name} / {chatTestModel.modelId}</Tag>
            )}
          </div>
        }
        onCancel={() => { setChatModalOpen(false); setChatMessages([]); }}
        width={700} footer={null}
      >
        {chatTestModel && chatTestProvider && (
          <div style={{ display: 'flex', flexDirection: 'column', height: 520 }}>
            <div style={{ display: 'flex', gap: 16, marginBottom: 12, padding: '8px 12px', background: '#fafafa', borderRadius: 6 }}>
              <div style={{ flex: 1 }}>
                <Text type="secondary" style={{ fontSize: 12 }}>温度: {chatTemperature}</Text>
                <Slider value={chatTemperature} onChange={setChatTemperature} min={0} max={2} step={0.1} style={{ marginTop: 2 }} />
              </div>
              <div>
                <Text type="secondary" style={{ fontSize: 12 }}>最大Token</Text>
                <InputNumber value={chatMaxTokens} onChange={(v) => setChatMaxTokens(v || 16384)} min={256} size="small" style={{ width: 110, display: 'block', marginTop: 2 }} />
              </div>
              <div style={{ display: 'flex', alignItems: 'flex-end' }}>
                <Button size="small" icon={<ClearOutlined />} onClick={() => setChatMessages([])}>清空</Button>
              </div>
            </div>

            <div style={{ flex: 1, overflow: 'auto', padding: '8px 0', marginBottom: 12 }}>
              {chatMessages.length === 0 && (
                <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', height: '100%' }}>
                  <Empty image={<RobotOutlined style={{ fontSize: 40, color: '#d9d9d9' }} />} description="输入消息开始测试模型接口" />
                </div>
              )}
              {chatMessages.map((msg, idx) => (
                <div key={idx} style={{ display: 'flex', gap: 10, marginBottom: 16, justifyContent: msg.role === 'user' ? 'flex-end' : 'flex-start' }}>
                  {msg.role === 'assistant' && <Avatar icon={<RobotOutlined />} style={{ background: '#1677ff', flexShrink: 0 }} size="small" />}
                  <div style={{
                    maxWidth: '75%', padding: '10px 14px', borderRadius: 10,
                    background: msg.role === 'user' ? '#1677ff' : msg.content.startsWith('[请求失败]') ? '#fff2f0' : '#f5f5f5',
                    color: msg.role === 'user' ? '#fff' : 'rgba(0,0,0,0.88)',
                    border: msg.content.startsWith('[请求失败]') ? '1px solid #ffccc7' : undefined,
                    position: 'relative',
                  }}>
                    <div style={{ whiteSpace: 'pre-wrap', fontSize: 13, lineHeight: 1.7 }}>{msg.content}</div>
                    {msg.role === 'assistant' && !msg.content.startsWith('[请求失败]') && (
                      <Tooltip title="复制">
                        <Button type="text" size="small" icon={<CopyOutlined style={{ fontSize: 11 }} />}
                          onClick={() => { navigator.clipboard.writeText(msg.content); message.success('已复制'); }}
                          style={{ position: 'absolute', top: 4, right: 4, padding: 0, height: 20, minWidth: 20, opacity: 0.5 }} />
                      </Tooltip>
                    )}
                  </div>
                  {msg.role === 'user' && <Avatar icon={<UserOutlined />} style={{ background: '#87d068', flexShrink: 0 }} size="small" />}
                </div>
              ))}
              {chatLoading && (
                <div style={{ display: 'flex', gap: 10, marginBottom: 16 }}>
                  <Avatar icon={<RobotOutlined />} style={{ background: '#1677ff' }} size="small" />
                  <div style={{ padding: '10px 14px', borderRadius: 10, background: '#f5f5f5' }}>
                    <Spin size="small" /> <Text type="secondary" style={{ fontSize: 13 }}>思考中...</Text>
                  </div>
                </div>
              )}
              <div ref={chatEndRef} />
            </div>

            <div style={{ borderTop: '1px solid #f0f0f0', paddingTop: 12 }}>
              <Input.TextArea
                value={chatInput}
                onChange={(e) => setChatInput(e.target.value)}
                onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); handleChatSend(); } }}
                placeholder="输入消息测试模型... (Enter 发送, Shift+Enter 换行)"
                autoSize={{ minRows: 2, maxRows: 4 }}
                disabled={chatLoading}
              />
              <div style={{ display: 'flex', justifyContent: 'flex-end', marginTop: 8 }}>
                <Button type="primary" icon={<SendOutlined />} loading={chatLoading} onClick={handleChatSend} disabled={!chatInput.trim()}>
                  发送
                </Button>
              </div>
            </div>
          </div>
        )}
      </Modal>
    </div>
  );
};

export default ModelManagementPage;
