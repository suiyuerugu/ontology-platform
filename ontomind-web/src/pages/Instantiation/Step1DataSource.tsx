import React, { useState, useEffect, useCallback, useRef } from 'react';
import {
  Table, Button, Space, Tag, message, Empty, Spin,
  Alert, Typography, Select, Tooltip,
  Modal, Input,
} from 'antd';
import {
  RobotOutlined, SaveOutlined, ThunderboltOutlined,
  SwapOutlined, PlusOutlined, CheckCircleOutlined,
  CloseCircleOutlined,
} from '@ant-design/icons';
import {
  getDataSourceInfo, suggestTableClassMapping,
  saveTableClassMapping, getTask,
  getTableClassMappingPrompt, createTableClassMappingSSE,
} from '@/api/instantiation';
import { getObjectTypes } from '@/api/ontology';
import { getActiveProviders } from '@/api/model';
import type { TableClassMapping } from '@/types/instantiation';
import type { ModelProvider } from '@/types';

const { Text } = Typography;
const { Option } = Select;

interface Step1Props {
  taskId: string;
  ontologyId: string;
  datasourceId: string;
  onStepComplete: () => void;
}

interface TableInfo {
  tableName: string;
  rowCount: number;
  columns: Array<{ name: string; type: string; comment: string }>;
}

interface ClassInfo {
  iri: string;
  label: string;
}

const Step1DataSource: React.FC<Step1Props> = ({ taskId, ontologyId, datasourceId, onStepComplete }) => {
  const [tables, setTables] = useState<TableInfo[]>([]);
  const [classes, setClasses] = useState<ClassInfo[]>([]);
  const [mappings, setMappings] = useState<TableClassMapping[]>([]);
  const [loading, setLoading] = useState(false);
  const [suggesting, setSuggesting] = useState(false);
  const [saving, setSaving] = useState(false);
  const [loaded, setLoaded] = useState(false);

  // AI 对话框状态
  const [aiDialogOpen, setAiDialogOpen] = useState(false);
  const [aiDialogLoading, setAiDialogLoading] = useState(false);
  const [providers, setProviders] = useState<ModelProvider[]>([]);
  const [selectedModelKey, setSelectedModelKey] = useState('');
  const [systemPrompt, setSystemPrompt] = useState('');
  const [userPromptPreview, setUserPromptPreview] = useState('');
  const [streamOutput, setStreamOutput] = useState('');
  const [streaming, setStreaming] = useState(false);
  const [streamDone, setStreamDone] = useState(false);
  const [aiResultMappings, setAiResultMappings] = useState<TableClassMapping[]>([]);
  const sseRef = useRef<{ close: () => void } | null>(null);
  const outputEndRef = useRef<HTMLDivElement>(null);

  const fetchData = useCallback(async () => {
    setLoading(true);
    try {
      const [dsInfo, ontoClasses] = await Promise.all([
        getDataSourceInfo(datasourceId),
        getObjectTypes(ontologyId),
      ]);
      const tableList = dsInfo?.tables || [];
      const rowCounts = dsInfo?.tableRowCounts || {};
      setTables(tableList.map((t: any) => ({
        ...t,
        rowCount: rowCounts[t.tableName] != null ? rowCounts[t.tableName] : -1,
      })));
      setClasses(
        (ontoClasses || []).map((c: any) => ({
          iri: c.iri,
          label: c.label || c.iri?.split('#').pop() || c.iri?.split('/').pop() || '',
        }))
      );
    } catch {
      message.error('获取数据源信息失败');
    }
    setLoading(false);
  }, [datasourceId, ontologyId]);

  // 加载已保存的映射
  const fetchExistingMapping = useCallback(async () => {
    try {
      const task = await getTask(taskId);
      if (task.tableClassMapping) {
        const parsed = JSON.parse(task.tableClassMapping);
        setMappings(Array.isArray(parsed) ? parsed : []);
        setLoaded(true);
      }
    } catch { /* ignore */ }
  }, [taskId]);

  useEffect(() => {
    fetchData();
    fetchExistingMapping();
  }, [fetchData, fetchExistingMapping]);

  // ==================== AI 对话框处理 ====================

  const handleOpenAiDialog = async () => {
    setAiDialogOpen(true);
    setAiDialogLoading(true);
    setStreamOutput('');
    setStreamDone(false);
    setStreaming(false);
    setAiResultMappings([]);

    try {
      const [providerList, promptInfo] = await Promise.all([
        getActiveProviders(),
        getTableClassMappingPrompt(datasourceId, ontologyId),
      ]);
      setProviders(providerList);
      const defaultSystemPrompt = '你是本体工程专家，擅长数据库表结构与本体模型的语义映射。请严格按照要求的JSON格式输出，不要输出多余内容。所有输出必须是合法JSON。';
      setSystemPrompt(defaultSystemPrompt);
      setUserPromptPreview(promptInfo.prompt || '');
      if (providerList.length > 0 && providerList[0].models?.length > 0) {
        setSelectedModelKey(`${providerList[0].id}::${providerList[0].models[0].modelId}`);
      } else {
        setSelectedModelKey('');
      }
    } catch {
      message.error('获取模型配置或提示词失败');
    }
    setAiDialogLoading(false);
  };

  const handleStartAiMapping = () => {
    if (!selectedModelKey) {
      message.warning('请先选择映射模型');
      return;
    }
    const [providerId, modelId] = selectedModelKey.split('::');
    setStreamOutput('');
    setStreamDone(false);
    setStreaming(true);
    setAiResultMappings([]);

    const conn = createTableClassMappingSSE(datasourceId, ontologyId, {
      providerId,
      modelId,
      customPrompt: systemPrompt,
      userPrompt: userPromptPreview,
    }, {
      onEvent: (event: string, data: any) => {
        if (event === 'chunk') {
          if (data?.type === 'reasoning') {
            setStreamOutput(prev => prev + (data?.content || ''));
          } else {
            setStreamOutput(prev => prev + (data?.content || ''));
          }
        } else if (event === 'system_prompt') {
          setStreamOutput(prev => prev + '> 系统提示词已设置\n');
        } else if (event === 'status') {
          setStreamOutput(prev => prev + `\n> 开始映射，使用模型: ${data.provider} / ${data.model}\n\n`);
        } else if (event === 'error') {
          setStreamOutput(prev => prev + `\n错误: ${data?.message || '未知错误'}\n`);
          setStreaming(false);
        } else if (event === 'result') {
          const result = data?.mappings || data;
          if (Array.isArray(result) && result.length > 0) {
            const formatted = result.map((item: any) => ({
              tableName: item.tableName,
              classIri: item.classIri,
              classLabel: item.classLabel || '',
              confidence: parseFloat(item.confidence) || 0,
              reason: 'AI推荐',
            }));
            setAiResultMappings(formatted);
            message.success(`AI 推荐了 ${formatted.length} 条映射，请确认后保存`);
          } else if (data?.parseError) {
            setStreamOutput(prev => prev + `\n解析失败: ${data.parseError}\n`);
            message.error('AI 返回结果解析失败');
          }
        } else if (event === 'done') {
          setStreamDone(true);
          setStreaming(false);
          message.success('AI 表→类映射完成');
        }
      },
      onError: (err: any) => {
        setStreaming(false);
        setStreamOutput(prev => prev + `\n连接错误: ${err?.message || '未知'}\n`);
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

  // 对话框内保存映射结果到主表格
  const handleAiSaveMappings = () => {
    if (aiResultMappings.length === 0) {
      message.warning('暂无有效的映射结果可保存，请检查 AI 输出或调整提示词后重试');
      return;
    }
    setMappings(aiResultMappings);
    setActiveMapping(aiResultMappings);
    message.success(`已将 ${aiResultMappings.length} 条映射写入映射表`);
    handleCloseAiDialog();
  };

  // 自动滚动到底部
  useEffect(() => {
    outputEndRef.current?.scrollIntoView({ behavior: 'instant' });
  }, [streamOutput]);

  const setActiveMapping = (mappingList: TableClassMapping[]) => {
    setMappings(mappingList);
    setLoaded(true);
  };

  const handleAutoSuggest = async () => {
    setSuggesting(true);
    try {
      const result = await suggestTableClassMapping(datasourceId, ontologyId);
      if (result && result.length > 0) {
        const formatted = result.map((item: any) => ({
          tableName: item.tableName,
          classIri: item.classIri,
          classLabel: item.classLabel || '',
          confidence: item.confidence || 0,
          reason: item.reason || '',
        }));
        setActiveMapping(formatted);
        message.success(`已自动推荐 ${formatted.length} 条映射`);
      } else {
        message.info('未找到合适的映射建议，请手动配置');
      }
    } catch {
      message.error('大模型推荐失败，请手动配置');
    }
    setSuggesting(false);
  };

  const handleMappingChange = (tableName: string, classIri: string) => {
    setMappings((prev) => {
      const exists = prev.find((m) => m.tableName === tableName);
      if (exists) {
        return prev.map((m) =>
          m.tableName === tableName
            ? { ...m, classIri, classLabel: classes.find((c) => c.iri === classIri)?.label || '' }
            : m
        );
      }
      return [
        ...prev,
        {
          tableName,
          classIri,
          classLabel: classes.find((c) => c.iri === classIri)?.label || '',
          confidence: 1,
          reason: '手动映射',
        },
      ];
    });
  };

  const handleRemoveMapping = (tableName: string) => {
    setMappings((prev) => prev.filter((m) => m.tableName !== tableName));
  };

  const handleAddMapping = () => {
    const unmapped = tables.find((t) => !mappings.find((m) => m.tableName === t.tableName));
    if (unmapped) {
      setMappings((prev) => [
        ...prev,
        { tableName: unmapped.tableName, classIri: '', classLabel: '', confidence: 0, reason: '' },
      ]);
    } else {
      message.info('所有表已添加到映射列表');
    }
  };

  const handleSave = async () => {
    const validMappings = mappings.filter((m) => m.classIri);
    if (validMappings.length === 0) {
      message.warning('请至少配置一条有效的表→类映射');
      return;
    }
    setSaving(true);
    try {
      await saveTableClassMapping(
        taskId,
        validMappings.map(({ tableName, classIri, classLabel }) => ({ tableName, classIri, classLabel }))
      );
      message.success('映射保存成功');
      setLoaded(true);
    } catch {
      message.error('保存失败');
    }
    setSaving(false);
  };

  const handleNext = () => {
    const validCount = mappings.filter((m) => m.classIri).length;
    if (validCount === 0) {
      message.warning('请至少配置一条有效的表→类映射');
      return;
    }
    onStepComplete();
  };

  const getConfidenceColor = (conf: number) => {
    if (conf >= 0.8) return 'green';
    if (conf >= 0.5) return 'orange';
    return 'red';
  };

  const columns = [
    {
      title: '数据库表',
      dataIndex: 'tableName',
      key: 'tableName',
      width: 200,
      render: (name: string) => <Text strong>{name}</Text>,
    },
    {
      title: '列数',
      key: 'columnCount',
      width: 80,
      render: (_: any, record: any) => <Text type="secondary">{record.columns?.length || 0}</Text>,
    },
    {
      title: '映射到本体类',
      key: 'classIri',
      width: 280,
      render: (_: any, record: any) => {
        const mapping = mappings.find((m) => m.tableName === record.tableName);
        return (
          <Select
            placeholder="选择本体类"
            value={mapping?.classIri || undefined}
            onChange={(val) => handleMappingChange(record.tableName, val)}
            style={{ width: '100%' }}
            showSearch
            optionFilterProp="children"
            allowClear
            onClear={() => handleRemoveMapping(record.tableName)}
          >
            {classes.map((c) => (
              <Option key={c.iri} value={c.iri}>
                {c.label || c.iri?.split('#').pop()} {c.label ? `(${c.iri?.split('#').pop()})` : ''}
              </Option>
            ))}
          </Select>
        );
      },
    },
    {
      title: '置信度',
      key: 'confidence',
      width: 100,
      render: (_: any, record: any) => {
        const mapping = mappings.find((m) => m.tableName === record.tableName);
        if (!mapping || !mapping.confidence) return '-';
        return (
          <Tag color={getConfidenceColor(mapping.confidence)}>
            {(mapping.confidence * 100).toFixed(0)}%
          </Tag>
        );
      },
    },
    {
      title: '来源',
      key: 'reason',
      width: 100,
      render: (_: any, record: any) => {
        const mapping = mappings.find((m) => m.tableName === record.tableName);
        if (!mapping) return null;
        return mapping.reason?.includes('手动')
          ? <Tag color="blue">手动</Tag>
          : <Tag color="purple">AI推荐</Tag>;
      },
    },
  ];

  return (
    <Spin spinning={loading}>
      <Alert
        message="第一步：数据源选择"
        description="选择数据库表与本体类的对应关系。您可以使用大模型自动推荐，也可以手动配置映射。"
        type="info"
        showIcon
        style={{ marginBottom: 16 }}
      />

      <Space style={{ marginBottom: 16 }}>
        <Button
          type="primary"
          icon={<ThunderboltOutlined />}
          onClick={handleOpenAiDialog}
        >
          AI自动推荐映射
        </Button>
        <Button
          icon={<SaveOutlined />}
          loading={saving}
          onClick={handleSave}
        >
          保存映射
        </Button>
        <Button icon={<PlusOutlined />} onClick={handleAddMapping}>
          添加映射
        </Button>
      </Space>

      <Table
        columns={columns}
        dataSource={tables}
        rowKey="tableName"
        pagination={false}
        size="middle"
        scroll={{ y: 400 }}
        locale={{ emptyText: <Empty description="未发现数据表" /> }}
      />

      {mappings.filter((m) => m.classIri).length > 0 && (
        <div style={{ marginTop: 16, padding: 12, background: '#f6f8fa', borderRadius: 6 }}>
          <Text strong>已配置映射 ({mappings.filter((m) => m.classIri).length})</Text>
          <div style={{ marginTop: 8 }}>
            {mappings
              .filter((m) => m.classIri)
              .map((m) => (
                <Tag key={m.tableName} color="blue" style={{ marginBottom: 4 }}>
                  {m.tableName} <SwapOutlined style={{ margin: '0 4px' }} /> {m.classLabel || m.classIri?.split('#').pop()}
                </Tag>
              ))}
          </div>
        </div>
      )}

      <div style={{ marginTop: 24, textAlign: 'right' }}>
        <Space>
          <Button onClick={handleSave} loading={saving} disabled={!mappings.filter((m) => m.classIri).length}>
            保存映射
          </Button>
          <Button type="primary" onClick={handleNext}>
            下一步：数据映射配置
          </Button>
        </Space>
      </div>

      {/* AI 自动推荐映射对话框 */}
      <Modal
        title={
          <Space>
            <RobotOutlined />
            <span>AI 自动表→类映射</span>
          </Space>
        }
        open={aiDialogOpen}
        onCancel={handleCloseAiDialog}
        width={900}
        footer={
          <Space>
            {streamDone && (
              <Button
                type="primary"
                icon={<CheckCircleOutlined />}
                onClick={handleAiSaveMappings}
              >
                保存到映射表
              </Button>
            )}
            <Button onClick={handleCloseAiDialog}>
              {streamDone ? '关闭' : '取消'}
            </Button>
          </Space>
        }
        destroyOnClose={false}
      >
        <Spin spinning={aiDialogLoading}>
          {/* 模型选择 */}
          <div style={{ marginBottom: 16 }}>
            <div style={{ marginBottom: 8 }}>
              <Text strong>选择映射模型</Text>
              <span style={{ color: '#ff4d4f' }}> *</span>
            </div>
            <Select
              style={{ width: '100%' }}
              placeholder="选择用于表→类映射的 AI 模型"
              value={selectedModelKey || undefined}
              onChange={setSelectedModelKey}
              disabled={streaming}
              allowClear
              showSearch
              optionFilterProp="label"
              notFoundContent={providers.length === 0 ? '暂无可用模型，请先在模型管理中配置' : '无匹配模型'}
              options={providers.flatMap(p =>
                (p.models || []).map(m => ({
                  value: `${p.id}::${m.modelId}`,
                  label: `${m.name || m.modelId} · ${p.name}`,
                })),
              )}
            />
          </div>

          {/* 系统提示词 */}
          <div style={{ marginBottom: 16 }}>
            <div style={{ marginBottom: 8 }}>
              <Text strong>系统提示词 (System Prompt)</Text>
              <Tooltip title="该提示词将作为大模型的系统指令，影响映射结果的准确性和风格">
                <SwapOutlined style={{ marginLeft: 8, color: '#999' }} />
              </Tooltip>
            </div>
            <Input.TextArea
              value={systemPrompt}
              onChange={e => setSystemPrompt(e.target.value)}
              rows={2}
              disabled={streaming}
              placeholder="输入系统提示词..."
            />
          </div>

          {/* 用户提示词预览 */}
          {userPromptPreview && (
            <div style={{ marginBottom: 16 }}>
              <div style={{ marginBottom: 8 }}>
                <Text strong>用户提示词 (User Prompt)</Text>
                <Tooltip title="系统自动生成，您可以根据需要修改后再执行映射">
                  <SwapOutlined style={{ marginLeft: 8, color: '#999' }} />
                </Tooltip>
              </div>
              <Input.TextArea
                value={userPromptPreview}
                onChange={e => setUserPromptPreview(e.target.value)}
                rows={6}
                disabled={streaming}
                placeholder="等待加载用户提示词..."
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
              disabled={!selectedModelKey || streaming}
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
                maxHeight: 300,
                overflowY: 'auto',
                whiteSpace: 'pre-wrap',
                wordBreak: 'break-all',
              }}
            >
              {streamOutput}
              {streaming && <span style={{ color: '#888' }}>&#9608;</span>}
              <div ref={outputEndRef} />
            </div>
          )}

          {/* 映射结果预览 */}
          {aiResultMappings.length > 0 && (
            <div style={{ marginTop: 16 }}>
              <Text strong style={{ display: 'block', marginBottom: 8 }}>
                映射结果预览 ({aiResultMappings.length} 条)
              </Text>
              <Table
                dataSource={aiResultMappings}
                rowKey="tableName"
                pagination={false}
                size="small"
                scroll={{ y: 240 }}
                columns={[
                  {
                    title: '数据库表',
                    dataIndex: 'tableName',
                    key: 'tableName',
                    width: 180,
                    render: (v: string) => <Text strong>{v}</Text>,
                  },
                  {
                    title: '映射到本体类',
                    key: 'classIri',
                    render: (_: any, r: any) => (
                      <span>{r.classLabel || r.classIri?.split('#').pop()}</span>
                    ),
                  },
                  {
                    title: '置信度',
                    dataIndex: 'confidence',
                    key: 'confidence',
                    width: 100,
                    render: (v: number) => (
                      <Tag color={v >= 0.8 ? 'green' : v >= 0.5 ? 'orange' : 'red'}>
                        {(v * 100).toFixed(0)}%
                      </Tag>
                    ),
                  },
                  {
                    title: '匹配原因',
                    dataIndex: 'reason',
                    key: 'reason',
                    ellipsis: true,
                  },
                ]}
              />
            </div>
          )}
        </Spin>
      </Modal>
    </Spin>
  );
};

export default Step1DataSource;
