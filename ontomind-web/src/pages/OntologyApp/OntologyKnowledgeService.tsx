import { useState, useEffect, useRef, useCallback } from 'react';
import {
  Card, Input, Button, Space, Typography, Select, Tag, Slider,
  Avatar, Spin, Empty, Tooltip, message,
} from 'antd';
import ReactMarkdown from 'react-markdown';
import {
  SendOutlined, RobotOutlined, UserOutlined, DeleteOutlined,
  SettingOutlined, HistoryOutlined, PlusOutlined, CopyOutlined,
  StopOutlined,
  ClearOutlined,
} from '@ant-design/icons';
import { listTasks } from '@/api/instantiation';
import { getProviderList } from '@/api/model';
import type { ModelProvider } from '@/types';

const { Text, Paragraph } = Typography;

interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  content: string;
  timestamp: string;
  metadata?: {
    intent?: string;
    sparql?: string;
    confidence?: number;
  };
}

interface ChatSession {
  id: string;
  title: string;
  messages: ChatMessage[];
  modelKey: string;
  ontologyId: string;
  createdAt: string;
}

const AGENT_API_BASE = '/ontomind/agent';
const STORAGE_KEY = 'ontokb_sessions';
const ACTIVE_SESSION_KEY = 'ontokb_active_session';

/** 本体知识服务 - Agent 驱动的交互式多轮对话页面 */
export default function OntologyKnowledgeServicePage() {
  const [sessions, setSessions] = useState<ChatSession[]>(() => {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      return raw ? JSON.parse(raw) : [];
    } catch { return []; }
  });
  const [activeSessionId, setActiveSessionId] = useState<string | null>(() => {
    try {
      return localStorage.getItem(ACTIVE_SESSION_KEY);
    } catch { return null; }
  });
  const [inputValue, setInputValue] = useState('');
  const [loading, setLoading] = useState(false);
  const [thinkingStep, setThinkingStep] = useState('');
  const [showSettings, setShowSettings] = useState(false);

  // 会话变化时持久化到 localStorage
  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(sessions));
    } catch { /* quota exceeded */ }
  }, [sessions]);

  // 活跃会话变化时持久化
  useEffect(() => {
    try {
      if (activeSessionId) localStorage.setItem(ACTIVE_SESSION_KEY, activeSessionId);
      else localStorage.removeItem(ACTIVE_SESSION_KEY);
    } catch { /* ignore */ }
  }, [activeSessionId]);

  // 模型选择
  const [activeProviders, setActiveProviders] = useState<ModelProvider[]>([]);
  const [selectedModelKey, setSelectedModelKey] = useState<string>('');

  // 本体选择
  const [selectedOntology, setSelectedOntology] = useState<string>('');
  const [ontologyOptions, setOntologyOptions] = useState<{ label: string; value: string; ontologyId?: string }[]>([]);
  const [ontologyLoading, setOntologyLoading] = useState(false);

  // 参数
  const [temperature, setTemperature] = useState<number>(0.5);
  // maxTokens 直接使用模型管理中配置的值，无需在此设置

  // 流式输出
  const abortControllerRef = useRef<AbortController | null>(null);

  const messagesEndRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<any>(null);

  // 获取当前选中本体的实际 ontologyId（而非 jenaModelName）
  const actualOntologyId = ontologyOptions.find(o => o.value === selectedOntology)?.ontologyId || selectedOntology;
  const activeSession = sessions.find(s => s.id === activeSessionId);
  const loadActiveProviders = useCallback(async () => {
    try {
      const allProviders = await getProviderList();
      const active = (allProviders || []).filter(p => p.status?.toUpperCase() === 'ACTIVE');
      setActiveProviders(active);
      if (active.length > 0 && !selectedModelKey) {
        const firstWithModels = active.find(p => p.models?.length > 0);
        if (firstWithModels?.models?.[0]) {
          setSelectedModelKey(`${firstWithModels.id}::${firstWithModels.models[0].modelId}`);
        }
      }
    } catch { /* silent */ }
  }, [selectedModelKey]);

  // 加载已实例化本体版本列表（直接读取实例化管理列表）
  const loadInstantiatedOntologies = useCallback(async () => {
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
      if (options.length > 0 && !selectedOntology) {
        setSelectedOntology(options[0].value);
      }
    } catch (err) {
      console.error('加载实例化版本列表失败:', err);
    } finally {
      setOntologyLoading(false);
    }
  }, [selectedOntology]);

  useEffect(() => {
    loadActiveProviders();
    loadInstantiatedOntologies();
  }, []);

  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [activeSession?.messages]);

  const handleSend = async () => {
    if (!inputValue.trim() || loading) return;
    if (!selectedModelKey) { message.warning('请先选择大模型'); return; }
    if (!selectedOntology) { message.warning('请先选择本体模型'); return; }

    let sessionId = activeSessionId;
    if (!sessionId) {
      sessionId = createSession(inputValue.slice(0, 20));
    }

    const userMsg: ChatMessage = {
      id: `m_${Date.now()}`,
      role: 'user',
      content: inputValue,
      timestamp: new Date().toISOString(),
    };

    setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, messages: [...s.messages, userMsg] } : s));
    setInputValue('');
    setLoading(true);
    setThinkingStep('正在分析问题...');

    // 创建占位 assistant 消息
    const assistantMsgId = `m_${Date.now() + 1}`;
    const assistantMsg: ChatMessage = {
      id: assistantMsgId,
      role: 'assistant',
      content: '',
      timestamp: new Date().toISOString(),
      metadata: {},
    };
    setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, messages: [...s.messages, assistantMsg] } : s));

    // 收集当前会话的对话历史
    const currentSession = sessions.find(s => s.id === sessionId);
    const chatHistory = (currentSession?.messages || [])
      .concat(userMsg)
      .filter(m => m.content)
      .map(m => ({ role: m.role, content: m.content }));

    const abortController = new AbortController();
    abortControllerRef.current = abortController;

    let fullContent = '';
    let metadata: any = {};

    try {
      const response = await fetch(`${AGENT_API_BASE}/query/nl-stream`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          question: inputValue,
          ontologyId: actualOntologyId,
          model: selectedModelKey,
          messages: chatHistory,
        }),
        signal: abortController.signal,
      });

      if (!response.ok) {
        throw new Error(`HTTP ${response.status}: ${response.statusText}`);
      }

      const reader = response.body?.getReader();
      if (!reader) throw new Error('No response body');

      const decoder = new TextDecoder();
      let buffer = '';

      while (true) {
        const { done, value } = await reader.read();
        if (done) break;

        buffer += decoder.decode(value, { stream: true });
        const lines = buffer.split('\n');
        buffer = lines.pop() || '';

        for (const line of lines) {
          if (!line.startsWith('data: ')) continue;
          try {
            const data = JSON.parse(line.slice(6));
            if (data.type === 'content') {
              fullContent += data.content;
              setThinkingStep('');
              const currentContent = fullContent;
              setSessions(prev => prev.map(s => s.id === sessionId ? {
                ...s,
                messages: s.messages.map(m => m.id === assistantMsgId ? { ...m, content: currentContent } : m),
              } : s));
            } else if (data.type === 'done') {
              if (data.data) metadata = data.data;
              setThinkingStep('');
            } else if (data.type === 'error') {
              fullContent += `\n\n> 查询出错: ${data.message}`;
              setThinkingStep('');
            } else if (data.type === 'step') {
              setThinkingStep(data.message || '');
            } else if (data.type === 'step_done') {
              // step完成时保持最后一条有意义的提示
              if (data.step === 'intent_plan' && data.success) {
                setThinkingStep(data.message || '');
              }
            }
          } catch { /* ignore parse errors */ }
        }
      }

      // 更新 metadata
      setSessions(prev => prev.map(s => s.id === sessionId ? {
        ...s,
        messages: s.messages.map(m => m.id === assistantMsgId ? { ...m, metadata } : m),
      } : s));

      // 自动更新会话标题
      if (currentSession?.messages.length === 0) {
        setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, title: inputValue.slice(0, 30) } : s));
      }
    } catch (err: any) {
      if (err.name === 'AbortError') {
        fullContent += '\n\n> 已取消';
      } else {
        fullContent = `请求失败: ${err.message}\n\n请检查：\n1. Agent 服务是否已启动\n2. 是否选择了正确的模型和本体`;
      }
      setSessions(prev => prev.map(s => s.id === sessionId ? {
        ...s,
        messages: s.messages.map(m => m.id === assistantMsgId ? { ...m, content: fullContent } : m),
      } : s));
    } finally {
      setLoading(false);
      setThinkingStep('');
      abortControllerRef.current = null;
    }
  };

  const createSession = (title?: string) => {
    const newSession: ChatSession = {
      id: `sess_${Date.now()}`,
      title: title || '新对话',
      modelKey: selectedModelKey,
      ontologyId: selectedOntology,
      createdAt: new Date().toISOString(),
      messages: [],
    };
    setSessions(prev => [newSession, ...prev]);
    setActiveSessionId(newSession.id);
    return newSession.id;
  };

  const deleteSession = (sessionId: string) => {
    setSessions(prev => prev.filter(s => s.id !== sessionId));
    if (activeSessionId === sessionId) {
      setActiveSessionId(sessions.find(s => s.id !== sessionId)?.id || null);
    }
  };

  const clearMessages = () => {
    if (!activeSessionId) return;
    setSessions(prev => prev.map(s => s.id === activeSessionId ? { ...s, messages: [] } : s));
    message.success('对话已清空');
  };

  const handleKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSend();
    }
  };

  const copyMessage = (content: string) => {
    navigator.clipboard.writeText(content);
    message.success('已复制');
  };

  const handleStop = () => {
    abortControllerRef.current?.abort();
  };

  // 解析模型 key
  const getModelLabel = (key: string) => {
    if (!key) return '未选择';
    const [providerId, modelId] = key.split('::');
    const provider = activeProviders.find(p => p.id === providerId);
    const model = provider?.models?.find(m => m.modelId === modelId);
    return model ? `${model.name} · ${provider?.name || ''}` : key;
  };

  return (
    <div style={{ display: 'flex', gap: 16, height: 'calc(100vh - 140px)' }}>
      {/* 左侧：会话列表 */}
      <Card
        style={{ width: 280, flexShrink: 0, display: 'flex', flexDirection: 'column' }}
        styles={{ body: { padding: 0, flex: 1, display: 'flex', flexDirection: 'column', overflow: 'hidden' } }}
        title={<Space><HistoryOutlined /><span>对话历史</span></Space>}
        extra={
          <Tooltip title="新建对话">
            <Button type="text" size="small" icon={<PlusOutlined />} onClick={() => createSession()} />
          </Tooltip>
        }
      >
        <div style={{ flex: 1, overflow: 'auto', padding: '8px 0' }}>
          {sessions.length > 0 ? sessions.map(session => (
            <div
              key={session.id}
              onClick={() => setActiveSessionId(session.id)}
              style={{
                padding: '10px 16px',
                cursor: 'pointer',
                background: activeSessionId === session.id ? '#e6f4ff' : 'transparent',
                borderRight: activeSessionId === session.id ? '3px solid #1677ff' : '3px solid transparent',
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
              }}
            >
              <div style={{ flex: 1, minWidth: 0 }}>
                <Text ellipsis style={{ fontSize: 13, fontWeight: activeSessionId === session.id ? 600 : 400 }}>
                  {session.title}
                </Text>
                <div style={{ marginTop: 2 }}>
                  <Text type="secondary" style={{ fontSize: 11 }}>
                    {session.messages.length} 条消息
                  </Text>
                </div>
              </div>
              <Tooltip title="删除">
                <Button type="text" size="small" danger icon={<DeleteOutlined />}
                  onClick={(e) => { e.stopPropagation(); deleteSession(session.id); }} />
              </Tooltip>
            </div>
          )) : (
            <Empty description="暂无对话" image={Empty.PRESENTED_IMAGE_SIMPLE} style={{ marginTop: 40 }} />
          )}
        </div>
      </Card>

      {/* 右侧：对话区域 */}
      <Card
        style={{ flex: 1, display: 'flex', flexDirection: 'column', overflow: 'hidden' }}
        styles={{ body: { padding: 0, flex: 1, display: 'flex', flexDirection: 'column', overflow: 'hidden' } }}
        title={
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', width: '100%' }}>
            <Space>
              <RobotOutlined style={{ color: '#1677ff' }} />
              <span>本体知识问答</span>
              {activeSession && <Tag>{activeSession.title}</Tag>}
            </Space>
            <Space>
              <Tooltip title="清空对话">
                <Button type="text" size="small" icon={<ClearOutlined />} onClick={clearMessages} disabled={!activeSession?.messages.length} />
              </Tooltip>
              <Tooltip title="对话设置">
                <Button type="text" size="small" icon={<SettingOutlined />} onClick={() => setShowSettings(!showSettings)} />
              </Tooltip>
            </Space>
          </div>
        }
      >
        {/* 设置面板 - 含大模型选择 */}
        {showSettings && (
          <div style={{ padding: '12px 24px', borderBottom: '1px solid #f0f0f0', background: '#fafafa' }}>
            <Space size="large" wrap>
              <div>
                <Text type="secondary" style={{ fontSize: 12, display: 'block', marginBottom: 4 }}>
                  选择大模型 <span style={{ color: '#ff4d4f' }}>*</span>
                </Text>
                <Select
                  value={selectedModelKey || undefined}
                  onChange={setSelectedModelKey}
                  style={{ width: 260 }}
                  size="small"
                  allowClear
                  showSearch
                  optionFilterProp="label"
                  placeholder="选择用于问答的 AI 模型"
                  notFoundContent={activeProviders.length === 0 ? '暂无可用模型，请先在模型管理中配置' : '无匹配模型'}
                  options={activeProviders.flatMap(p =>
                    (p.models || []).map(m => ({
                      value: `${p.id}::${m.modelId}`,
                      label: `${m.name} · ${p.name}`,
                    })),
                  )}
                />
              </div>
              <div>
                <Text type="secondary" style={{ fontSize: 12, display: 'block', marginBottom: 4 }}>
                  本体实例化版本 <span style={{ color: '#ff4d4f' }}>*</span>
                </Text>
                <Select value={selectedOntology} onChange={setSelectedOntology} style={{ width: 260 }} size="small"
                  showSearch optionFilterProp="label"
                  loading={ontologyLoading}
                  notFoundContent={ontologyLoading ? <Spin size="small" /> : '暂无已实例化的本体版本'}
                  options={ontologyOptions}
                  placeholder="选择已实例化的本体版本"
                />
              </div>
              <div>
                <Text type="secondary" style={{ fontSize: 12, display: 'block', marginBottom: 4 }}>温度: {temperature}</Text>
                <Slider value={temperature} onChange={setTemperature} min={0} max={2} step={0.1} style={{ width: 120 }} />
              </div>
            </Space>
          </div>
        )}

        {/* 当前配置信息栏 */}
        {!showSettings && (
          <div style={{ padding: '6px 24px', borderBottom: '1px solid #f0f0f0', display: 'flex', gap: 8, alignItems: 'center' }}>
            <Tag color="blue" style={{ fontSize: 11 }}>{getModelLabel(selectedModelKey)}</Tag>
            {selectedOntology && (
              <Tag color="geekblue" style={{ fontSize: 11 }}>{ontologyOptions.find(o => o.value === selectedOntology)?.label || selectedOntology}</Tag>
            )}
            <Text type="secondary" style={{ fontSize: 11, marginLeft: 'auto' }}>点击 <SettingOutlined /> 可切换模型和本体</Text>
          </div>
        )}

        {/* 消息列表 */}
        <div style={{ flex: 1, overflow: 'auto', padding: '16px 24px' }}>
          {activeSession?.messages.length ? activeSession.messages.map(msg => (
            <div key={msg.id} style={{ display: 'flex', gap: 12, marginBottom: 20, justifyContent: msg.role === 'user' ? 'flex-end' : 'flex-start' }}>
              {msg.role === 'assistant' && (
                <Avatar icon={<RobotOutlined />} style={{ background: '#1677ff', flexShrink: 0 }} />
              )}
              <div style={{
                maxWidth: '70%',
                padding: '12px 16px',
                borderRadius: 12,
                background: msg.role === 'user' ? '#1677ff' : '#f5f5f5',
                color: msg.role === 'user' ? '#fff' : 'rgba(0,0,0,0.88)',
                position: 'relative',
              }}>
                {/* 意图和 SPARQL 标签 */}
                {msg.role === 'assistant' && msg.metadata?.intent && (
                  <div style={{ marginBottom: 6 }}>
                    <Tag color="orange" style={{ fontSize: 11 }}>
                      {msg.metadata.intent === 'sparql_query' ? 'SPARQL 查询' :
                       msg.metadata.intent === 'concept_explain' ? '概念解释' :
                       msg.metadata.intent === 'structure_analysis' ? '结构分析' : '对话'}
                    </Tag>
                    {msg.metadata.sparql && (
                      <Tooltip title={msg.metadata.sparql}>
                        <Tag color="purple" style={{ fontSize: 11, cursor: 'pointer' }}>
                          查看 SPARQL
                        </Tag>
                      </Tooltip>
                    )}
                  </div>
                )}
                {/* 消息内容 - 支持 Markdown 渲染 */}
                {msg.role === 'assistant' ? (
                  <div className="markdown-body" style={{ fontSize: 14, lineHeight: 1.7 }}>
                    <ReactMarkdown>{msg.content || ''}</ReactMarkdown>
                    {loading && msg === activeSession?.messages[activeSession.messages.length - 1] && (
                      msg.content
                        ? <span className="cursor-blink">|</span>
                        : <Space><Spin size="small" /><Text type="secondary" style={{ fontSize: 13 }}>正在生成回答...</Text></Space>
                    )}
                  </div>
                ) : (
                  <div style={{ whiteSpace: 'pre-wrap', fontSize: 14, lineHeight: 1.7 }}>
                    {msg.content}
                  </div>
                )}
                <div style={{
                  fontSize: 11, marginTop: 6, opacity: 0.6,
                  display: 'flex', justifyContent: 'space-between', alignItems: 'center',
                }}>
                  <span>{new Date(msg.timestamp).toLocaleTimeString()}</span>
                  {msg.content && (
                    <Tooltip title="复制">
                      <Button type="text" size="small"
                        icon={<CopyOutlined style={{ color: msg.role === 'user' ? '#fff' : undefined, fontSize: 12 }} />}
                        onClick={() => copyMessage(msg.content)}
                        style={{ padding: 0, height: 20, minWidth: 20 }} />
                    </Tooltip>
                  )}
                </div>
              </div>
              {msg.role === 'user' && (
                <Avatar icon={<UserOutlined />} style={{ background: '#87d068', flexShrink: 0 }} />
              )}
            </div>
          )) : (
            <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', height: '100%' }}>
              <Empty
                image={<RobotOutlined style={{ fontSize: 48, color: '#d9d9d9' }} />}
                description={
                  <Space>
                    <span>开始新的对话</span>
                  </Space>
                }
              >
                <Paragraph type="secondary" style={{ fontSize: 12 }}>
                  基于 Agent 架构的本体知识图谱智能问答
                </Paragraph>
                <Paragraph type="secondary" style={{ fontSize: 11 }}>
                  意图识别 → 任务规划 → SPARQL 执行 → 回答生成
                </Paragraph>
              </Empty>
            </div>
          )}
          {loading && activeSession?.messages[activeSession.messages.length - 1]?.role !== 'assistant' && (
            <div style={{ display: 'flex', gap: 12, marginBottom: 20 }}>
              <Avatar icon={<RobotOutlined />} style={{ background: '#1677ff' }} />
              <div style={{ padding: '12px 16px', borderRadius: 12, background: '#f5f5f5' }}>
                <Space>
                  <Spin size="small" />
                  <Text type="secondary">{thinkingStep || '正在思考中...'}</Text>
                </Space>
              </div>
            </div>
          )}
          <div ref={messagesEndRef} />
        </div>

        {/* 输入区域 */}
        <div style={{ padding: '12px 24px', borderTop: '1px solid #f0f0f0' }}>
          <div style={{ display: 'flex', gap: 12, alignItems: 'flex-end' }}>
            <Input.TextArea
              ref={inputRef}
              value={inputValue}
              onChange={(e) => setInputValue(e.target.value)}
              onKeyDown={handleKeyDown}
              placeholder="输入问题，基于本体知识图谱进行问答... (Enter 发送, Shift+Enter 换行)"
              autoSize={{ minRows: 1, maxRows: 4 }}
              style={{ flex: 1 }}
              disabled={loading}
            />
            {loading ? (
              <Button danger onClick={handleStop}
                style={{ height: 40, flexShrink: 0, display: 'flex', alignItems: 'center', gap: 4 }}
                icon={<StopOutlined />}>
                停止生成
              </Button>
            ) : (
              <Button type="primary" icon={<SendOutlined />} onClick={handleSend}
                style={{ height: 40, width: 40, flexShrink: 0 }}
                disabled={!selectedModelKey || !selectedOntology}>
              </Button>
            )}
          </div>

        </div>
      </Card>
    </div>
  );
}
