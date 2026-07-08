import React, { useState, useEffect, useCallback, useRef } from 'react';
import {
  Table, Button, Space, Tag, message, Empty, Spin,
  Alert, Typography, Select, Tooltip, Popconfirm,
  Modal, Input,
} from 'antd';
import {
  RobotOutlined, SaveOutlined, ThunderboltOutlined,
  SwapOutlined, PlusOutlined, CheckCircleOutlined,
  CloseCircleOutlined, DeleteOutlined, ArrowLeftOutlined,
} from '@ant-design/icons';
import {
  getDataSourceInfo, getTask,
  getTableClassMappingPrompt, createTableClassMappingSSE,
  createFieldMappingSSE,
  saveFieldPropertyMapping, loadFieldPropertyMapping,
  saveTableClassMapping,
} from '@/api/instantiation';
import { getObjectTypes } from '@/api/ontology';
import { getActiveProviders } from '@/api/model';
import type { ModelProvider } from '@/types';

const { Text } = Typography;
const { Option } = Select;

interface StepProps {
  taskId: string;
  ontologyId: string;
  datasourceId: string;
  onStepComplete: () => void;
}

interface TableInfo {
  tableName: string;
  columns: Array<{ name: string; type: string; comment: string }>;
}

interface ClassInfo {
  iri: string;
  label: string;
  properties: Array<{ iri: string; label: string }>;
}

/** 单条映射记录 */
interface MappingRow {
  id: string;
  classIri: string;
  classLabel: string;
  propertyIri: string;
  propertyLabel: string;
  tableName: string;
  columnName: string;
  confidence: number;
  reason: string;
  source: string;
}

const StepDataMapping: React.FC<StepProps> = ({ taskId, ontologyId, datasourceId, onStepComplete }) => {
  const [tables, setTables] = useState<TableInfo[]>([]);
  const [classes, setClasses] = useState<ClassInfo[]>([]);
  const [rows, setRows] = useState<MappingRow[]>([]);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [initialLoaded, setInitialLoaded] = useState(false);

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
  const [aiResultRows, setAiResultRows] = useState<MappingRow[]>([]);
  const [fieldMappingStatus, setFieldMappingStatus] = useState<string>('');
  const sseRef = useRef<{ close: () => void } | null>(null);
  const fieldSseRef = useRef<{ close: () => void } | null>(null);
  const outputEndRef = useRef<HTMLDivElement>(null);

  let rowIdCounter = useRef(0);
  const nextId = () => `row_${++rowIdCounter.current}_${Date.now()}`;

  // ==================== 数据加载 ====================

  const fetchData = useCallback(async () => {
    setLoading(true);
    try {
      const [dsInfo, ontoClasses] = await Promise.all([
        getDataSourceInfo(datasourceId),
        getObjectTypes(ontologyId),
      ]);
      const tableList = dsInfo?.tables || [];
      setTables(tableList.map((t: any) => ({ ...t })));
      setClasses(
        (ontoClasses || []).map((c: any) => {
          let properties: Array<{ iri: string; label: string }> = [];
          // propertiesJson 可能是字符串或已解析的数组
          let propsData = c.properties || c.propertiesJson || [];
          if (typeof propsData === 'string') {
            try { propsData = JSON.parse(propsData); } catch { propsData = []; }
          }
          if (Array.isArray(propsData)) {
            properties = propsData.map((p: any) => ({
              iri: p.iri || String(p),
              label: p.label || p.iri?.split('#').pop() || String(p),
            }));
          }
          return {
            iri: c.iri,
            label: c.label || c.iri?.split('#').pop() || c.iri?.split('/').pop() || '',
            properties,
          };
        })
      );
    } catch {
      message.error('获取数据源信息失败');
    }
    setLoading(false);
  }, [datasourceId, ontologyId]);

  const loadSavedMappings = useCallback(async () => {
    try {
      const task = await getTask(taskId);

      // 尝试加载字段映射（合并后的格式）
      if (task.fieldPropertyMapping) {
        const parsed = JSON.parse(task.fieldPropertyMapping);
        if (Array.isArray(parsed) && parsed.length > 0) {
          // 如果是 MappingSuggestion[] 格式，展开为 MappingRow[]
          if (parsed[0]?.mappings) {
            const flat: MappingRow[] = [];
            parsed.forEach((s: any) => {
              (s.mappings || []).forEach((m: any) => {
                flat.push({
                  id: nextId(),
                  classIri: s.classIri || '',
                  classLabel: s.classLabel || '',
                  propertyIri: m.propertyIri || '',
                  propertyLabel: m.propertyLabel || '',
                  tableName: s.tableName || m.tableName || '',
                  columnName: m.column || '',
                  confidence: m.confidence || 0,
                  reason: m.reason || '',
                  source: m.status === 'removed' ? '已删除' : '已保存',
                });
              });
            });
            if (flat.length > 0) {
              setRows(flat);
              setInitialLoaded(true);
              return;
            }
          }
          // 如果是扁平 MappingRow 格式直接使用
          if (parsed[0]?.classIri || parsed[0]?.tableName) {
            setRows(parsed.map((r: any) => ({ ...r, id: r.id || nextId() })));
            setInitialLoaded(true);
            return;
          }
        }
      }

      // 回退：加载表→类映射
      if (task.tableClassMapping) {
        const parsed = JSON.parse(task.tableClassMapping);
        if (Array.isArray(parsed) && parsed.length > 0) {
          setRows(parsed.map((m: any) => ({
            id: nextId(),
            classIri: m.classIri || '',
            classLabel: m.classLabel || '',
            propertyIri: '',
            propertyLabel: '',
            tableName: m.tableName || '',
            columnName: '',
            confidence: m.confidence || 0,
            reason: m.reason || '',
            source: m.reason || '已保存',
          })));
          setInitialLoaded(true);
        }
      }
    } catch { /* ignore */ }
  }, [taskId]);

  useEffect(() => {
    fetchData();
    loadSavedMappings();
  }, [fetchData, loadSavedMappings]);

  // ==================== AI 对话框处理 ====================

  const handleOpenAiDialog = async () => {
    setAiDialogOpen(true);
    setAiDialogLoading(true);
    setStreamOutput('');
    setStreamDone(false);
    setStreaming(false);
    setAiResultRows([]);

    try {
      const [providerList, promptInfo] = await Promise.all([
        getActiveProviders(),
        getTableClassMappingPrompt(datasourceId, ontologyId),
      ]);
      setProviders(providerList);
      const defaultSystemPrompt = '你是本体工程专家，擅长数据库表结构与本体模型的语义映射。请严格按照要求的JSON格式输出，不要输出多余内容。所有输出必须是合法JSON。思考推理要简短精炼，不要逐字段展开分析，直接根据语义对应关系快速判断并输出JSON结果。';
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
    setAiResultRows([]);

    const conn = createTableClassMappingSSE(datasourceId, ontologyId, {
      providerId,
      modelId,
      customPrompt: systemPrompt,
      userPrompt: userPromptPreview,
    }, {
      onEvent: (event: string, data: any) => {
        if (event === 'chunk') {
          setStreamOutput(prev => prev + (data?.content || ''));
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
            const formatted: MappingRow[] = result.map((item: any) => ({
              id: nextId(),
              classIri: item.classIri || '',
              classLabel: item.classLabel || '',
              propertyIri: item.propertyIri || '',
              propertyLabel: item.propertyLabel || '',
              tableName: item.tableName || '',
              columnName: item.columnName || item.column || '',
              confidence: parseFloat(item.confidence) || 0,
              reason: item.reason || '',
              source: 'AI推荐',
            }));
            setAiResultRows(formatted);
            message.success(`AI 推荐了 ${formatted.length} 条映射，请确认后保存`);
          } else if (data?.parseError) {
            setStreamOutput(prev => prev + `\n解析失败: ${data.parseError}\n`);
            message.error('AI 返回结果解析失败');
          }
        } else if (event === 'done') {
          setStreamDone(true);
          setStreaming(false);
          message.success('AI 映射完成');
        }
      },
      onError: (err: any) => {
        setStreaming(false);
        setStreamOutput(prev => prev + `\n连接错误: ${err?.message || '未知'}\n`);
        message.error('AI 映射过程中出错');
      },
      onComplete: () => {
        setStreaming(false);
        // 兜底：如果 done 事件未被触发，也标记为完成
        setStreamDone(prev => {
          if (!prev) {
            setStreamOutput(o => o + '\n\n[流结束]');
          }
          return true;
        });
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

  const handleAiSaveMappings = () => {
    if (aiResultRows.length === 0) {
      message.warning('暂无有效的映射结果可保存');
      return;
    }
    // 1. 清除旧的AI推荐数据，保留人工添加的数据，再追加新的AI结果
    setRows(prev => {
      const manualRows = prev.filter(r => r.source !== 'AI推荐');
      return [...manualRows, ...aiResultRows];
    });
    handleCloseAiDialog();

    // 2. 自动触发字段→属性映射（后台流式执行）
    const [providerId, modelId] = selectedModelKey.split('::');
    if (providerId && modelId) {
      triggerFieldMapping(providerId, modelId);
    }
  };

  const triggerFieldMapping = (providerId: string, modelId: string) => {
    // 先保存表→类映射到后端（字段映射接口需要先有表→类映射）
    const tableClassMappings = [...new Map(
      aiResultRows.filter(r => r.classIri && r.tableName)
        .map(r => [r.tableName, { tableName: r.tableName, classIri: r.classIri, classLabel: r.classLabel }])
    ).values()];

    saveTableClassMapping(taskId, tableClassMappings).then(() => {
      setFieldMappingStatus('正在自动生成字段映射...');
      message.info('正在自动生成字段→属性映射...');

      const conn = createFieldMappingSSE(taskId, { providerId, modelId }, {
        onEvent: (event: string, data: any) => {
          if (event === 'result') {
            const suggestions = data?.suggestions || [];
            if (Array.isArray(suggestions) && suggestions.length > 0) {
              // 将字段映射结果展开为行并追加
              const fieldRows: MappingRow[] = [];
              suggestions.forEach((s: any) => {
                if (s.mappings && Array.isArray(s.mappings)) {
                  s.mappings.forEach((fm: any) => {
                    if (fm.propertyIri || fm.column) {
                      fieldRows.push({
                        id: nextId(),
                        classIri: s.classIri || '',
                        classLabel: s.classLabel || '',
                        propertyIri: fm.propertyIri || '',
                        propertyLabel: fm.propertyLabel || '',
                        tableName: s.tableName || '',
                        columnName: fm.column || '',
                        confidence: fm.confidence || 0,
                        reason: fm.reason || '',
                        source: 'AI推荐',
                      });
                    }
                  });
                }
              });
              if (fieldRows.length > 0) {
                setRows(prev => {
                  const manualRows = prev.filter(r => r.source !== 'AI推荐');
                  return [...manualRows, ...fieldRows];
                });
                message.success(`已生成 ${fieldRows.length} 条字段→属性映射`);
              }
            }
          } else if (event === 'done') {
            setFieldMappingStatus('');
          } else if (event === 'error') {
            setFieldMappingStatus('');
            console.warn('字段映射失败:', data);
          } else if (event === 'status' || event === 'chunk') {
            // 流式进度
          }
        },
        onError: (err: any) => {
          setFieldMappingStatus('');
          console.warn('字段映射失败:', err);
        },
        onComplete: () => {
          setFieldMappingStatus('');
        },
      });
      fieldSseRef.current = conn;
    }).catch(() => {
      setFieldMappingStatus('');
    });
  };

  useEffect(() => {
    outputEndRef.current?.scrollIntoView({ behavior: 'instant' });
  }, [streamOutput]);

  // ==================== 手动操作 ====================

  const handleAddRow = () => {
    setRows(prev => [...prev, {
      id: nextId(),
      classIri: '',
      classLabel: '',
      propertyIri: '',
      propertyLabel: '',
      tableName: '',
      columnName: '',
      confidence: 0,
      reason: '',
      source: '手动',
    }]);
  };

  const handleDeleteRow = (id: string) => {
    setRows(prev => prev.filter(r => r.id !== id));
  };

  const handleUpdateRow = (id: string, updates: Partial<MappingRow>) => {
    setRows(prev => prev.map(r => r.id === id ? { ...r, ...updates } : r));
  };

  // ==================== 保存 & 下一步 ====================

  const handleSave = async () => {
    const validRows = rows.filter(r => r.classIri && r.tableName);
    if (validRows.length === 0) {
      message.warning('请至少配置一条有效映射（本体类和对应表不能为空）');
      return;
    }
    setSaving(true);
    try {
      // 同时保存表→类映射和字段映射
      const tableClassMappings = [...new Map(
        validRows.map(r => [r.tableName, { tableName: r.tableName, classIri: r.classIri, classLabel: r.classLabel }])
      ).values()];

      await saveTableClassMapping(taskId, tableClassMappings);

      // 按表分组的 MappingSuggestion 格式
      const grouped: Record<string, any> = {};
      validRows.forEach(r => {
        if (!grouped[r.tableName]) {
          grouped[r.tableName] = {
            tableName: r.tableName,
            classIri: r.classIri,
            classLabel: r.classLabel,
            mappings: [],
          };
        }
        grouped[r.tableName].mappings.push({
          column: r.columnName || '',
          columnType: '',
          columnComment: '',
          propertyIri: r.propertyIri || '',
          propertyLabel: r.propertyLabel || '',
          dataType: '',
          transformRule: '',
          confidence: r.confidence || 0,
          reason: r.reason || '',
          status: 'confirmed',
        });
      });

      await saveFieldPropertyMapping(taskId, Object.values(grouped));
      message.success(`已保存 ${validRows.length} 条映射配置`);
    } catch {
      message.error('保存失败');
    }
    setSaving(false);
  };

  const handleNext = async () => {
    const validRows = rows.filter(r => r.classIri && r.tableName);
    if (validRows.length === 0) {
      message.warning('请至少配置一条有效映射（本体类和对应表不能为空）');
      return;
    }
    setSaving(true);
    try {
      // 自动保存
      const tableClassMappings = [...new Map(
        validRows.map(r => [r.tableName, { tableName: r.tableName, classIri: r.classIri, classLabel: r.classLabel }])
      ).values()];

      await saveTableClassMapping(taskId, tableClassMappings);

      const grouped: Record<string, any> = {};
      validRows.forEach(r => {
        if (!grouped[r.tableName]) {
          grouped[r.tableName] = {
            tableName: r.tableName,
            classIri: r.classIri,
            classLabel: r.classLabel,
            mappings: [],
          };
        }
        grouped[r.tableName].mappings.push({
          column: r.columnName || '',
          columnType: '',
          columnComment: '',
          propertyIri: r.propertyIri || '',
          propertyLabel: r.propertyLabel || '',
          dataType: '',
          transformRule: '',
          confidence: r.confidence || 0,
          reason: r.reason || '',
          status: 'confirmed',
        });
      });

      await saveFieldPropertyMapping(taskId, Object.values(grouped));
      onStepComplete();
    } catch {
      message.error('保存失败，无法进入下一步');
    }
    setSaving(false);
  };

  // ==================== 辅助 ====================

  const getConfidenceColor = (conf: number) => {
    if (conf >= 0.8) return 'green';
    if (conf >= 0.5) return 'orange';
    return 'red';
  };

  const getColumnOptions = (tableName: string) => {
    const table = tables.find(t => t.tableName === tableName);
    return table?.columns || [];
  };

  const getPropertyOptions = (classIri: string) => {
    const cls = classes.find(c => c.iri === classIri);
    return cls?.properties || [];
  };

  // ==================== 表格列定义 ====================

  const columns = [
    {
      title: '本体类',
      key: 'classIri',
      width: 200,
      render: (_: any, record: MappingRow) => (
        <Select
          placeholder="选择本体类"
          value={record.classIri || undefined}
          onChange={(val) => {
            const cls = classes.find(c => c.iri === val);
            handleUpdateRow(record.id, {
              classIri: val,
              classLabel: cls?.label || '',
              propertyIri: '',
              propertyLabel: '',
            });
          }}
          style={{ width: '100%' }}
          showSearch
          optionFilterProp="children"
          allowClear
        >
          {classes.map(c => (
            <Option key={c.iri} value={c.iri}>
              {c.label || c.iri?.split('#').pop()}
            </Option>
          ))}
        </Select>
      ),
    },
    {
      title: '数据属性',
      key: 'propertyIri',
      width: 180,
      render: (_: any, record: MappingRow) => {
        const props = getPropertyOptions(record.classIri);
        return (
          <Select
            placeholder={record.classIri ? '选择属性' : '请先选择本体类'}
            value={record.propertyIri || undefined}
            onChange={(val) => {
              const prop = props.find(p => p.iri === val);
              handleUpdateRow(record.id, { propertyIri: val, propertyLabel: prop?.label || '' });
            }}
            style={{ width: '100%' }}
            showSearch
            optionFilterProp="children"
            allowClear
            disabled={!record.classIri}
          >
            {props.map(p => (
              <Option key={p.iri} value={p.iri}>
                {p.label || p.iri?.split('#').pop()}
              </Option>
            ))}
          </Select>
        );
      },
    },
    {
      title: '对应表',
      key: 'tableName',
      width: 180,
      render: (_: any, record: MappingRow) => (
        <Select
          placeholder="选择数据表"
          value={record.tableName || undefined}
          onChange={(val) => handleUpdateRow(record.id, { tableName: val, columnName: '' })}
          style={{ width: '100%' }}
          showSearch
          optionFilterProp="children"
          allowClear
        >
          {tables.map(t => (
            <Option key={t.tableName} value={t.tableName}>
              {t.tableName}
            </Option>
          ))}
        </Select>
      ),
    },
    {
      title: '对应表列',
      key: 'columnName',
      width: 160,
      render: (_: any, record: MappingRow) => {
        const cols = getColumnOptions(record.tableName);
        return (
          <Select
            placeholder={record.tableName ? '选择列' : '请先选择表'}
            value={record.columnName || undefined}
            onChange={(val) => handleUpdateRow(record.id, { columnName: val })}
            style={{ width: '100%' }}
            showSearch
            optionFilterProp="children"
            allowClear
            disabled={!record.tableName}
          >
            {cols.map(c => (
              <Option key={c.name} value={c.name}>
                {c.name} {c.comment ? `(${c.comment})` : `(${c.type})`}
              </Option>
            ))}
          </Select>
        );
      },
    },
    {
      title: '置信度',
      key: 'confidence',
      width: 90,
      render: (_: any, record: MappingRow) => {
        if (!record.confidence) return '-';
        return (
          <Tag color={getConfidenceColor(record.confidence)}>
            {(record.confidence * 100).toFixed(0)}%
          </Tag>
        );
      },
    },
    {
      title: '置信度评估说明',
      key: 'reason',
      width: 220,
      ellipsis: { showTitle: true },
      render: (_: any, record: MappingRow) => {
        if (!record.reason) return '-';
        return (
          <Tooltip title={record.reason}>
            <Text type="secondary" style={{ fontSize: 12 }}>{record.reason}</Text>
          </Tooltip>
        );
      },
    },
    {
      title: '来源',
      key: 'source',
      width: 80,
      render: (_: any, record: MappingRow) => {
        if (!record.source) return '-';
        return record.source.includes('手动')
          ? <Tag color="blue">手动</Tag>
          : <Tag color="purple">AI</Tag>;
      },
    },
    {
      title: '操作',
      key: 'action',
      width: 60,
      render: (_: any, record: MappingRow) => (
        <Popconfirm title="确认删除？" onConfirm={() => handleDeleteRow(record.id)}>
          <Button type="link" size="small" danger icon={<DeleteOutlined />} />
        </Popconfirm>
      ),
    },
  ];

  return (
    <Spin spinning={loading}>
      <Alert
        message="数据映射配置"
        description="配置数据库表/列与本体类/属性之间的映射关系。可使用AI自动推荐，也可手动添加。"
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
        <Button icon={<PlusOutlined />} onClick={handleAddRow}>
          手动添加
        </Button>
        <Button
          icon={<SaveOutlined />}
          loading={saving}
          onClick={handleSave}
          disabled={rows.filter(r => r.classIri && r.tableName).length === 0}
        >
          保存映射
        </Button>
      </Space>

      {rows.filter(r => r.classIri && r.tableName).length > 0 && (
        <div style={{ marginBottom: 8 }}>
          <Text type="secondary">
            已配置 <Text strong>{rows.filter(r => r.classIri && r.tableName).length}</Text> 条映射
          </Text>
        </div>
      )}

      <Table
        columns={columns}
        dataSource={rows}
        rowKey="id"
        pagination={false}
        size="middle"
        scroll={{ y: 450 }}
        locale={{ emptyText: <Empty description="暂无映射配置，请点击「AI自动推荐映射」或「手动添加」" /> }}
      />

      <div style={{ marginTop: 24, display: 'flex', justifyContent: 'flex-end' }}>
        <Button type="primary" onClick={handleNext} loading={saving} disabled={rows.filter(r => r.classIri && r.tableName).length === 0}>
          下一步：数据加载
        </Button>
      </div>

      {/* AI 自动推荐映射对话框 */}
      <Modal
        title={
          <Space>
            <RobotOutlined />
            <span>AI 自动映射</span>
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
              placeholder="选择用于映射的 AI 模型"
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
              <Tooltip title="该提示词将作为大模型的系统指令">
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

          {/* 用户提示词 */}
          {userPromptPreview && (
            <div style={{ marginBottom: 16 }}>
              <div style={{ marginBottom: 8 }}>
                <Text strong>用户提示词 (User Prompt)</Text>
                <Tooltip title="系统自动生成，可根据需要修改">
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
          {aiResultRows.length > 0 && (
            <div style={{ marginTop: 16 }}>
              <Text strong style={{ display: 'block', marginBottom: 8 }}>
                映射结果预览 ({aiResultRows.length} 条)
              </Text>
              <Table
                dataSource={aiResultRows}
                rowKey="id"
                pagination={false}
                size="small"
                scroll={{ y: 240 }}
                columns={[
                  {
                    title: '本体类',
                    dataIndex: 'classLabel',
                    key: 'classLabel',
                    width: 150,
                    render: (v: string) => <Text strong>{v || '-'}</Text>,
                  },
                  {
                    title: '数据属性',
                    dataIndex: 'propertyLabel',
                    key: 'propertyLabel',
                    width: 120,
                    render: (v: string) => v || '-',
                  },
                  {
                    title: '对应表',
                    dataIndex: 'tableName',
                    key: 'tableName',
                    width: 150,
                  },
                  {
                    title: '对应表列',
                    dataIndex: 'columnName',
                    key: 'columnName',
                    width: 120,
                    render: (v: string) => v || '-',
                  },
                  {
                    title: '置信度',
                    dataIndex: 'confidence',
                    key: 'confidence',
                    width: 80,
                    render: (v: number) => v ? (
                      <Tag color={v >= 0.8 ? 'green' : v >= 0.5 ? 'orange' : 'red'}>
                        {(v * 100).toFixed(0)}%
                      </Tag>
                    ) : '-',
                  },
                  {
                    title: '评估说明',
                    dataIndex: 'reason',
                    key: 'reason',
                    width: 180,
                    ellipsis: { showTitle: true },
                    render: (v: string) => v ? (
                      <Tooltip title={v}>
                        <Text type="secondary" style={{ fontSize: 12 }}>{v}</Text>
                      </Tooltip>
                    ) : '-',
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

export default StepDataMapping;
