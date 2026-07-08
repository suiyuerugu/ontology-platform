import React, { useState, useEffect, useCallback, useRef } from 'react';
import {
  Table, Button, Space, Tag, message, Empty, Spin,
  Alert, Typography, Popconfirm, Tooltip, Progress, Tabs, Card,
  Modal, Select, Input,
} from 'antd';
import {
  RobotOutlined, SaveOutlined, CheckOutlined,
  UndoOutlined, DeleteOutlined, FileTextOutlined,
  SelectOutlined, RedoOutlined, ArrowLeftOutlined, ArrowRightOutlined,
  CloseCircleOutlined, ThunderboltOutlined,
} from '@ant-design/icons';
import {
  suggestFieldPropertyMapping, saveFieldPropertyMapping,
  loadFieldPropertyMapping, getFieldMappingPrompt, createFieldMappingSSE,
} from '@/api/instantiation';
import { getActiveProviders } from '@/api/model';
import type { MappingSuggestion, FieldMapping } from '@/types/instantiation';
import type { ModelProvider } from '@/types';

const { Text } = Typography;

interface Step2Props {
  taskId: string;
  onNext: () => void;
  onPrev: () => void;
}

const Step2FieldMapping: React.FC<Step2Props> = ({ taskId, onNext, onPrev }) => {
  const [suggestions, setSuggestions] = useState<MappingSuggestion[]>([]);
  const [loading, setLoading] = useState(false);
  const [suggesting, setSuggesting] = useState(false);
  const [saving, setSaving] = useState(false);
  const [activeTab, setActiveTab] = useState('');

  // AI 对话框状态
  const [aiDialogOpen, setAiDialogOpen] = useState(false);
  const [aiDialogLoading, setAiDialogLoading] = useState(false);
  const [providers, setProviders] = useState<ModelProvider[]>([]);
  const [selectedProviderId, setSelectedProviderId] = useState('');
  const [selectedModelId, setSelectedModelId] = useState('');
  const [systemPrompt, setSystemPrompt] = useState('');
  const [userPromptPreview, setUserPromptPreview] = useState('');
  const [streamOutput, setStreamOutput] = useState('');
  const [streaming, setStreaming] = useState(false);
  const [streamDone, setStreamDone] = useState(false);
  const sseRef = useRef<{ close: () => void } | null>(null);
  const outputEndRef = useRef<HTMLDivElement>(null);

  const currentModels = providers.find(p => p.id === selectedProviderId)?.models || [];

  const fetchSuggestions = useCallback(async () => {
    setLoading(true);
    try {
      const data = await loadFieldPropertyMapping(taskId);
      if (data && data.length > 0) {
        setSuggestions(data);
        setActiveTab(data[0]?.tableName || '');
      }
    } catch { /* no saved mapping yet */ }
    setLoading(false);
  }, [taskId]);

  useEffect(() => {
    fetchSuggestions();
  }, [fetchSuggestions]);

  const handleAutoSuggest = async () => {
    setSuggesting(true);
    try {
      const data = await suggestFieldPropertyMapping(taskId);
      if (data && data.length > 0) {
        setSuggestions(data);
        setActiveTab(data[0]?.tableName || '');
        message.success(`已为 ${data.length} 张表生成映射建议`);
      } else {
        message.info('未生成映射建议');
      }
    } catch {
      message.error('大模型推荐失败，请检查任务配置');
    }
    setSuggesting(false);
  };

  const handleRegenerate = async () => {
    setSuggesting(true);
    try {
      const data = await suggestFieldPropertyMapping(taskId);
      if (data && data.length > 0) {
        setSuggestions(data);
        message.success('已重新生成映射建议');
      }
    } catch {
      message.error('重新生成失败');
    }
    setSuggesting(false);
  };

  const updateFieldMapping = (
    tableName: string,
    columnIndex: number,
    updates: Partial<FieldMapping>,
  ) => {
    setSuggestions((prev) =>
      prev.map((s) => {
        if (s.tableName !== tableName) return s;
        const newMappings = [...s.mappings];
        newMappings[columnIndex] = { ...newMappings[columnIndex], ...updates };
        return { ...s, mappings: newMappings };
      })
    );
  };

  const handleRemoveMapping = (tableName: string, columnIndex: number) => {
    setSuggestions((prev) =>
      prev.map((s) => {
        if (s.tableName !== tableName) return s;
        const newMappings = [...s.mappings];
        newMappings[columnIndex] = { ...newMappings[columnIndex], status: 'removed' };
        return { ...s, mappings: newMappings };
      })
    );
  };

  const handleRestoreMapping = (tableName: string, columnIndex: number) => {
    setSuggestions((prev) =>
      prev.map((s) => {
        if (s.tableName !== tableName) return s;
        const newMappings = [...s.mappings];
        newMappings[columnIndex] = { ...newMappings[columnIndex], status: 'suggested' };
        return { ...s, mappings: newMappings };
      })
    );
  };

  const handleAcceptAll = () => {
    setSuggestions((prev) =>
      prev.map((s) => ({
        ...s,
        mappings: s.mappings.map((m) =>
          m.status !== 'removed' ? { ...m, status: 'confirmed' } : m
        ),
      }))
    );
    message.success('已采纳全部建议');
  };

  const handleConfirmOneByOne = () => {
    let count = 0;
    setSuggestions((prev) =>
      prev.map((s) => ({
        ...s,
        mappings: s.mappings.map((m) => {
          if (m.status === 'suggested') {
            count++;
            return { ...m, status: 'confirmed' };
          }
          return m;
        }),
      }))
    );
    message.success(`已逐条确认 ${count} 条建议`);
  };

  const handleSave = async () => {
    setSaving(true);
    try {
      await saveFieldPropertyMapping(taskId, suggestions);
      message.success('映射配置保存成功');
    } catch {
      message.error('保存失败');
    }
    setSaving(false);
  };

  // ==================== AI 对话框处理 ====================

  const handleOpenAiDialog = async () => {
    setAiDialogOpen(true);
    setAiDialogLoading(true);
    setStreamOutput('');
    setStreamDone(false);
    setStreaming(false);

    try {
      const [providerList, promptInfo] = await Promise.all([
        getActiveProviders(),
        getFieldMappingPrompt(taskId),
      ]);
      setProviders(providerList);
      setSystemPrompt(promptInfo.systemPrompt);
      setUserPromptPreview(promptInfo.userPromptPreview);
      if (providerList.length > 0) {
        setSelectedProviderId(providerList[0].id);
        if (providerList[0].models?.length > 0) {
          setSelectedModelId(providerList[0].models[0].modelId);
        }
      } else {
        message.warning('未找到可用的模型供应商，请先在模型管理中配置');
      }
    } catch {
      message.error('获取模型配置或提示词失败');
    }
    setAiDialogLoading(false);
  };

  const handleProviderChange = (providerId: string) => {
    setSelectedProviderId(providerId);
    const p = providers.find(pr => pr.id === providerId);
    if (p?.models?.length > 0) {
      setSelectedModelId(p.models[0].modelId);
    } else {
      setSelectedModelId('');
    }
  };

  const handleStartAiMapping = () => {
    if (!selectedProviderId) {
      message.warning('请选择模型供应商');
      return;
    }
    setStreamOutput('');
    setStreamDone(false);
    setStreaming(true);

    const conn = createFieldMappingSSE(taskId, {
      providerId: selectedProviderId,
      modelId: selectedModelId,
      systemPrompt,
    }, {
      onEvent: (event: string, data: any) => {
        if (event === 'chunk') {
          setStreamOutput(prev => prev + (data?.content || ''));
        } else if (event === 'table_start') {
          setStreamOutput(prev => prev + `\n\n--- 正在处理表 ${data.tableIndex}/${data.totalTables}: ${data.tableName} (${data.classLabel}) ---\n`);
        } else if (event === 'table_done') {
          const fallback = data.fallback ? ' (降级匹配)' : '';
          setStreamOutput(prev => prev + `\n✓ 表 ${data.tableName}: 完成，${data.mappingCount} 条映射${fallback}\n`);
        } else if (event === 'status') {
          setStreamOutput(prev => prev + `\n▶ 使用模型: ${data.provider} / ${data.model}，共 ${data.totalTables} 张表\n`);
        } else if (event === 'error') {
          setStreamOutput(prev => prev + `\n✗ 错误: ${data?.message || '未知错误'}\n`);
        } else if (event === 'result') {
          const sugs: MappingSuggestion[] = data?.suggestions || [];
          if (sugs.length > 0) {
            setSuggestions(sugs);
            setActiveTab(sugs[0]?.tableName || '');
          }
        } else if (event === 'done') {
          setStreamDone(true);
          setStreaming(false);
          message.success('AI 自动映射完成');
        }
      },
      onError: (err: any) => {
        setStreaming(false);
        setStreamOutput(prev => prev + `\n✗ 连接错误: ${err?.message || '未知'}\n`);
        message.error('AI 映射过程中出错');
      },
      onComplete: () => {
        setStreaming(false);
      },
    });

    sseRef.current = conn;
  };

  const handleCloseAiDialog = () => {
    if (sseRef.current) {
      sseRef.current.close();
      sseRef.current = null;
    }
    setStreaming(false);
    setAiDialogOpen(false);
  };

  // 自动滚动到底部
  useEffect(() => {
    outputEndRef.current?.scrollIntoView({ behavior: 'instant' });
  }, [streamOutput]);

  const getConfidenceColor = (conf: number) => {
    if (conf >= 0.8) return '#52c41a';
    if (conf >= 0.5) return '#faad14';
    return '#ff4d4f';
  };

  const getConfidenceLabel = (conf: number) => {
    if (conf >= 0.8) return '高';
    if (conf >= 0.5) return '中';
    return '低';
  };

  const getStatusTag = (status: string) => {
    switch (status) {
      case 'confirmed': return <Tag color="green">已确认</Tag>;
      case 'modified': return <Tag color="blue">已编辑</Tag>;
      case 'removed': return <Tag color="red">已删除</Tag>;
      default: return <Tag color="default">待确认</Tag>;
    }
  };

  const renderMappingTable = (suggestion: MappingSuggestion) => {
    const activeMappings = suggestion.mappings.filter((m) => m.status !== 'removed');

    const columns = [
      {
        title: '数据库字段',
        key: 'column',
        width: 160,
        render: (_: any, record: FieldMapping, index: number) => {
          const originalIndex = suggestion.mappings.indexOf(record);
          return (
            <div>
              <Text strong>{record.column}</Text>
              <br />
              <Text type="secondary" style={{ fontSize: 12 }}>
                {record.columnType} {record.columnComment ? `| ${record.columnComment}` : ''}
              </Text>
            </div>
          );
        },
      },
      {
        title: '本体属性',
        key: 'property',
        width: 200,
        render: (_: any, record: FieldMapping) => (
          <div>
            <Text strong>{record.propertyLabel || '-'}</Text>
            <br />
            <Text type="secondary" style={{ fontSize: 11 }}>
              {record.propertyIri ? record.propertyIri.split('#').pop() : '-'}
            </Text>
          </div>
        ),
      },
      {
        title: '数据类型',
        dataIndex: 'dataType',
        key: 'dataType',
        width: 120,
        render: (v: string) => v ? <Tag>{v}</Tag> : '-',
      },
      {
        title: '转换规则',
        dataIndex: 'transformRule',
        key: 'transformRule',
        width: 160,
        render: (v: string) => v || <Text type="secondary">直接映射</Text>,
      },
      {
        title: '置信度',
        key: 'confidence',
        width: 100,
        render: (_: any, record: FieldMapping) => (
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <Progress
              percent={Math.round(record.confidence * 100)}
              size="small"
              strokeColor={getConfidenceColor(record.confidence)}
              style={{ width: 60, marginBottom: 0 }}
              format={() => ''}
            />
            <Text style={{ fontSize: 12, color: getConfidenceColor(record.confidence) }}>
              {getConfidenceLabel(record.confidence)}
            </Text>
          </div>
        ),
      },
      {
        title: '状态',
        key: 'status',
        width: 80,
        render: (_: any, record: FieldMapping) => getStatusTag(record.status),
      },
      {
        title: '操作',
        key: 'actions',
        width: 120,
        render: (_: any, record: FieldMapping, index: number) => {
          const originalIndex = suggestion.mappings.indexOf(record);
          if (record.status === 'removed') {
            return (
              <Button
                type="link"
                size="small"
                icon={<UndoOutlined />}
                onClick={() => handleRestoreMapping(suggestion.tableName, originalIndex)}
              >
                恢复
              </Button>
            );
          }
          return (
            <Space size={0}>
              <Tooltip title="确认">
                <Button
                  type="link"
                  size="small"
                  icon={<CheckOutlined />}
                  style={record.status === 'confirmed' ? { color: '#52c41a' } : {}}
                  onClick={() => updateFieldMapping(suggestion.tableName, originalIndex, { status: 'confirmed' })}
                />
              </Tooltip>
              <Popconfirm
                title="确认删除此映射？"
                onConfirm={() => handleRemoveMapping(suggestion.tableName, originalIndex)}
              >
                <Button type="link" size="small" danger icon={<DeleteOutlined />} />
              </Popconfirm>
            </Space>
          );
        },
      },
    ];

    return (
      <Table
        columns={columns}
        dataSource={activeMappings}
        rowKey={(r) => `${r.column}_${r.propertyIri || 'none'}`}
        pagination={false}
        size="small"
        scroll={{ y: 360 }}
        locale={{ emptyText: <Empty description="暂无映射" /> }}
      />
    );
  };

  const totalMappings = suggestions.reduce((sum, s) => sum + s.mappings.filter((m) => m.status !== 'removed').length, 0);
  const confirmedMappings = suggestions.reduce((sum, s) => sum + s.mappings.filter((m) => m.status === 'confirmed').length, 0);

  return (
    <Spin spinning={loading}>
      <Alert
        message="第二步：数据映射配置"
        description="通过大模型自动实现数据库字段与本体属性的语义匹配。您可以采纳、编辑或删除映射建议。"
        type="info"
        showIcon
        style={{ marginBottom: 16 }}
      />

      <Space style={{ marginBottom: 16 }} wrap>
        <Button
          type="primary"
          icon={<RobotOutlined />}
          onClick={handleOpenAiDialog}
        >
          AI自动映射
        </Button>
        <Button
          icon={<RedoOutlined />}
          loading={suggesting}
          onClick={handleRegenerate}
          disabled={suggestions.length === 0}
        >
          重新生成
        </Button>
        <Button icon={<CheckOutlined />} onClick={handleAcceptAll} disabled={suggestions.length === 0}>
          采纳全部建议
        </Button>
        <Button icon={<SelectOutlined />} onClick={handleConfirmOneByOne} disabled={suggestions.length === 0}>
          逐条确认
        </Button>
        <Button
          type="primary"
          icon={<SaveOutlined />}
          loading={saving}
          onClick={handleSave}
          disabled={totalMappings === 0}
        >
          保存映射模板
        </Button>
      </Space>

      {totalMappings > 0 && (
        <div style={{ marginBottom: 16, display: 'flex', gap: 24 }}>
          <Text>总映射: <Text strong>{totalMappings}</Text></Text>
          <Text>已确认: <Text strong style={{ color: '#52c41a' }}>{confirmedMappings}</Text></Text>
          <Text>待确认: <Text strong style={{ color: '#faad14' }}>{totalMappings - confirmedMappings}</Text></Text>
        </div>
      )}

      {suggestions.length > 0 ? (
        <Tabs
          activeKey={activeTab}
          onChange={setActiveTab}
          type="card"
          items={suggestions.map((s) => {
            const active = s.mappings.filter((m) => m.status !== 'removed').length;
            const confirmed = s.mappings.filter((m) => m.status === 'confirmed').length;
            return {
              key: s.tableName,
              label: (
                <Space>
                  <span>{s.tableName}</span>
                  <Tag>{s.classLabel}</Tag>
                  <Text type="secondary" style={{ fontSize: 12 }}>
                    {confirmed}/{active}
                  </Text>
                </Space>
              ),
              children: renderMappingTable(s),
            };
          })}
        />
      ) : (
        <Card>
          <Empty description="请先点击「AI自动匹配」生成映射建议" />
        </Card>
      )}

      <div style={{ marginTop: 24, display: 'flex', justifyContent: 'space-between' }}>
        <Button icon={<ArrowLeftOutlined />} onClick={onPrev}>
          上一步
        </Button>
        <Space>
          <Button onClick={handleSave} loading={saving} disabled={totalMappings === 0}>
            保存映射模板
          </Button>
          <Button type="primary" onClick={onNext} disabled={totalMappings === 0}>
            下一步：数据加载
          </Button>
        </Space>
      </div>

      {/* AI 自动映射对话框 */}
      <Modal
        title={
          <Space>
            <RobotOutlined />
            <span>AI 自动字段映射</span>
          </Space>
        }
        open={aiDialogOpen}
        onCancel={handleCloseAiDialog}
        width={800}
        footer={
          <Space>
            <Button onClick={handleCloseAiDialog}>
              {streamDone ? '关闭' : '取消'}
            </Button>
            {streamDone && suggestions.length > 0 && (
              <Button type="primary" onClick={handleCloseAiDialog}>
                确认并关闭
              </Button>
            )}
          </Space>
        }
        destroyOnClose={false}
      >
        <Spin spinning={aiDialogLoading}>
          {/* 模型选择 */}
          <div style={{ marginBottom: 16 }}>
            <div style={{ marginBottom: 8 }}>
              <Text strong>选择模型</Text>
            </div>
            <Space wrap>
              <Select
                style={{ width: 240 }}
                placeholder="选择供应商"
                value={selectedProviderId || undefined}
                onChange={handleProviderChange}
                disabled={streaming}
                options={providers.map(p => ({
                  label: p.name,
                  value: p.id,
                }))}
              />
              <Select
                style={{ width: 240 }}
                placeholder="选择模型"
                value={selectedModelId || undefined}
                onChange={setSelectedModelId}
                disabled={streaming || !selectedProviderId}
                options={currentModels.map(m => ({
                  label: m.name || m.modelId,
                  value: m.modelId,
                }))}
              />
            </Space>
          </div>

          {/* 系统提示词 */}
          <div style={{ marginBottom: 16 }}>
            <div style={{ marginBottom: 8 }}>
              <Text strong>系统提示词 (System Prompt)</Text>
              <Tooltip title="该提示词将作为大模型的系统指令，影响映射结果的准确性和风格">
                <FileTextOutlined style={{ marginLeft: 8, color: '#999' }} />
              </Tooltip>
            </div>
            <Input.TextArea
              value={systemPrompt}
              onChange={e => setSystemPrompt(e.target.value)}
              rows={3}
              disabled={streaming}
              placeholder="输入系统提示词..."
            />
          </div>

          {/* 用户提示词预览 */}
          {userPromptPreview && (
            <div style={{ marginBottom: 16 }}>
              <div style={{ marginBottom: 8 }}>
                <Text strong style={{ color: '#666' }}>用户提示词预览（首张表，自动生成）</Text>
              </div>
              <Input.TextArea
                value={userPromptPreview}
                rows={4}
                disabled
                style={{ background: '#f5f5f5' }}
              />
            </div>
          )}

          {/* 操作按钮 */}
          <div style={{ marginBottom: 16 }}>
            <Button
              type="primary"
              icon={<ThunderboltOutlined />}
              onClick={handleStartAiMapping}
              loading={streaming}
              disabled={!selectedProviderId || streaming}
            >
              {streaming ? '映射中...' : '开始映射'}
            </Button>
            {streaming && (
              <Button
                danger
                icon={<CloseCircleOutlined />}
                onClick={() => sseRef.current?.close()}
                style={{ marginLeft: 8 }}
              >
                停止
              </Button>
            )}
          </div>

          {/* 流式输出区域 */}
          {(streamOutput || streaming) && (
            <div
              style={{
                border: '1px solid #d9d9d9',
                borderRadius: 6,
                padding: 12,
                background: '#1a1a2e',
                color: '#e0e0e0',
                fontFamily: 'Consolas, Monaco, "Courier New", monospace',
                fontSize: 13,
                lineHeight: 1.6,
                maxHeight: 400,
                overflowY: 'auto',
                whiteSpace: 'pre-wrap',
                wordBreak: 'break-all',
              }}
            >
              {streamOutput}
              {streaming && <span style={{ color: '#888' }}>▌</span>}
              <div ref={outputEndRef} />
            </div>
          )}
        </Spin>
      </Modal>
    </Spin>
  );
};

export default Step2FieldMapping;
