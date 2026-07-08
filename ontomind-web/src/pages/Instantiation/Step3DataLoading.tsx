import React, { useState, useEffect, useCallback } from 'react';
import {
  Card, Button, Space, Statistic, Row, Col, message, Spin,
  Alert, Typography, Table, Tag, Progress, Select, Divider,
  Steps, Result, Descriptions, Tooltip, Modal, Radio,
} from 'antd';
import {
  EyeOutlined, ThunderboltOutlined, ArrowLeftOutlined,
  CheckCircleOutlined, CloseCircleOutlined, WarningOutlined,
  RollbackOutlined, FileTextOutlined,
} from '@ant-design/icons';
import {
  previewLoad, executeLoad, executeReasoning, rollbackLoad,
  getTask, getErrorLog,
} from '@/api/instantiation';
import type { LoadPreview, LoadResult, ReasoningConfig, LoadError } from '@/types/instantiation';

const { Text, Title } = Typography;

interface Step3Props {
  taskId: string;
  onPrev: () => void;
  onComplete: () => void;
}

type Phase = 'preview' | 'loading' | 'reasoning' | 'result' | 'error';

const Step3DataLoading: React.FC<Step3Props> = ({ taskId, onPrev, onComplete }) => {
  const [phase, setPhase] = useState<Phase>('preview');
  const [preview, setPreview] = useState<LoadPreview | null>(null);
  const [loadResult, setLoadResult] = useState<LoadResult | null>(null);
  const [reasoningResult, setReasoningResult] = useState<any>(null);
  const [taskInfo, setTaskInfo] = useState<any>(null);

  const [previewing, setPreviewing] = useState(false);
  const [loading, setLoading] = useState(false);
  const [reasoning, setReasoning] = useState(false);
  const [rollingBack, setRollingBack] = useState(false);

  const [reasoningMode, setReasoningMode] = useState<'full' | 'incremental' | 'consistency_only'>('full');
  const [onFailure, setOnFailure] = useState<'block' | 'warn' | 'ignore'>('warn');

  // 加载模式：全量覆盖 / 增量追加
  const [loadMode, setLoadMode] = useState<'OVERWRITE' | 'APPEND'>('OVERWRITE');

  const [errorLogVisible, setErrorLogVisible] = useState(false);
  const [errors, setErrors] = useState<LoadError[]>([]);
  const [previewError, setPreviewError] = useState(false);

  const handlePreview = useCallback(async () => {
    setPreviewing(true);
    setPreviewError(false);
    try {
      const data = await previewLoad(taskId);
      setPreview(data);
      // 获取任务详情，判断是否已有已完成的版本
      try {
        const task = await getTask(taskId);
        setTaskInfo(task);
        // 如果任务已有版本数据（重新加载），默认使用增量追加
        if (task.status === 'COMPLETED') {
          setLoadMode('APPEND');
        }
      } catch { /* ignore */ }
    } catch {
      message.error('获取预览信息失败，请返回上一步检查映射配置是否已正确保存');
      setPreviewError(true);
    }
    setPreviewing(false);
  }, [taskId]);

  useEffect(() => {
    handlePreview();
  }, [handlePreview]);

  const handleLoad = async () => {
    const modeLabel = loadMode === 'OVERWRITE' ? '全量覆盖' : '增量追加';
    const existingWarning = loadMode === 'OVERWRITE' && taskInfo?.status === 'COMPLETED'
      ? '\n\n注意：当前版本已存在数据，全量覆盖将清除现有数据。' : '';
    Modal.confirm({
      title: '确认加载数据',
      content: `加载模式：${modeLabel}\n将根据映射配置将结构化数据加载为RDF三元组并写入Jena知识图谱。${existingWarning}`,
      okText: '确认加载',
      cancelText: '取消',
      onOk: async () => {
        setLoading(true);
        setPhase('loading');
        try {
          const result = await executeLoad(taskId, loadMode);
          setLoadResult(result);
          if (result.success) {
            setPhase('reasoning');
            // 自动触发推理验证
            handleReasoning();
          } else {
            setPhase('error');
            if (result.errors) setErrors(result.errors);
            message.error(result.message || '加载失败');
          }
        } catch {
          setPhase('error');
          message.error('加载过程中发生异常');
        }
        setLoading(false);
      },
    });
  };

  const handleReasoning = async () => {
    setReasoning(true);
    try {
      const config: ReasoningConfig = { reasoningMode, onFailure };
      const result = await executeReasoning(taskId, config);
      setReasoningResult(result);

      if (result?.consistent === false) {
        if (onFailure === 'block') {
          message.warning('一致性检查失败，已阻止加载');
          setPhase('error');
        } else if (onFailure === 'warn') {
          message.warning('一致性检查存在告警，数据已保留');
          setPhase('result');
        } else {
          message.success('加载完成（一致性检查已忽略）');
          setPhase('result');
        }
      } else {
        message.success('加载完成，一致性检查通过');
        setPhase('result');
      }
    } catch {
      message.warning('推理验证失败，但数据已加载');
      setPhase('result');
    }
    setReasoning(false);
  };

  const handleRollback = async () => {
    Modal.confirm({
      title: '确认回滚',
      content: '回滚将撤销本次加载写入的所有三元组数据，确认继续？',
      okText: '确认回滚',
      cancelText: '取消',
      okButtonProps: { danger: true },
      onOk: async () => {
        setRollingBack(true);
        try {
          await rollbackLoad(taskId);
          message.success('回滚成功');
          setPhase('preview');
          setLoadResult(null);
          setReasoningResult(null);
          handlePreview();
        } catch {
          message.error('回滚失败');
        }
        setRollingBack(false);
      },
    });
  };

  const handleViewErrors = async () => {
    try {
      const data = await getErrorLog(taskId);
      setErrors(data || []);
      setErrorLogVisible(true);
    } catch {
      message.error('获取错误日志失败');
    }
  };

  const renderPhaseSteps = () => {
    const phaseMap: Record<Phase, number> = {
      preview: 0,
      loading: 1,
      reasoning: 2,
      result: 3,
      error: -1,
    };
    return (
      <Steps
        current={phaseMap[phase]}
        size="small"
        style={{ marginBottom: 24 }}
        items={[
          { title: '预览', icon: phaseMap[phase] > 0 ? <CheckCircleOutlined /> : <EyeOutlined /> },
          { title: '加载', icon: loading ? <Spin size="small" /> : phaseMap[phase] > 1 ? <CheckCircleOutlined /> : undefined },
          { title: '推理验证', icon: reasoning ? <Spin size="small" /> : phaseMap[phase] > 2 ? <CheckCircleOutlined /> : undefined },
          { title: '完成' },
        ]}
      />
    );
  };

  // ==================== 预览阶段 ====================
  const renderPreview = () => {
    if (previewing) {
      return <Card><div style={{ textAlign: 'center', padding: 60 }}><Spin size="large" tip="正在获取预览信息..." /></div></Card>;
    }
    if (previewError) {
      return (
        <Card>
          <Result
            status="warning"
            title="获取预览信息失败"
            subTitle="请返回上一步检查映射配置是否已正确保存，或尝试重新获取。"
          >
            <Space>
              <Button onClick={onPrev}>返回修改</Button>
              <Button type="primary" onClick={handlePreview}>重新获取</Button>
            </Space>
          </Result>
        </Card>
      );
    }
    if (!preview) {
      return <Card><Spin /></Card>;
    }
    return (
      <div>
        <Alert
          message="加载前预览"
          description="请确认以下映射信息无误后，选择加载模式并点击「确认加载」将数据写入Jena知识图谱。"
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
        />

        <Card title="加载模式" size="small" style={{ marginBottom: 16 }}>
          <Radio.Group
            value={loadMode}
            onChange={(e) => setLoadMode(e.target.value)}
            optionType="button"
            buttonStyle="solid"
          >
            <Radio.Button value="OVERWRITE">全量覆盖</Radio.Button>
            <Radio.Button value="APPEND">增量追加</Radio.Button>
          </Radio.Group>
          <div style={{ marginTop: 8 }}>
            {loadMode === 'OVERWRITE' ? (
              <Text type="secondary">
                <WarningOutlined style={{ color: '#faad14', marginRight: 4 }} />
                全量覆盖：将清除当前版本在Jena中的已有数据，重新写入新数据。
                {taskInfo?.status === 'COMPLETED' && (
                  <Text type="warning"> 当前版本已有数据，使用此模式将清除现有数据。</Text>
                )}
              </Text>
            ) : (
              <Text type="secondary">
                增量追加：在当前版本的现有数据基础上追加新数据，已有数据不会被修改。
              </Text>
            )}
          </div>
        </Card>

        <Row gutter={16} style={{ marginBottom: 16 }}>
          <Col span={3}>
            <Card>
              <Statistic
                title="TTL三元组"
                value={preview.ttlTotalTriples ?? 0}
                suffix="条"
              />
            </Card>
          </Col>
          <Col span={3}>
            <Card>
              <Statistic
                title="TTL个体"
                value={preview.ttlIndividuals ?? 0}
                suffix="个"
              />
            </Card>
          </Col>
          <Col span={3}>
            <Card>
              <Statistic
                title="TTL Schema"
                value={preview.schemaTriples ?? 0}
                suffix="条"
              />
            </Card>
          </Col>
          <Col span={3}>
            <Card>
              <Statistic
                title="SWRL规则"
                value={preview.swrlRuleCount ?? 0}
                suffix="条"
                valueStyle={preview.swrlRuleCount > 0 ? {} : { color: '#faad14' }}
              />
            </Card>
          </Col>
          <Col span={4}>
            <Card>
              <Statistic
                title={<span style={{ fontSize: 12 }}>预计总个体<br /><Text type="secondary" style={{ fontSize: 11 }}>TTL个体+DB映射</Text></span>}
                value={preview.estimatedIndividuals}
                suffix="个"
              />
            </Card>
          </Col>
          <Col span={4}>
            <Card>
              <Statistic
                title="预计总三元组"
                value={preview.estimatedTriples}
                suffix="条"
              />
            </Card>
          </Col>
          <Col span={2}>
            <Card>
              <Statistic
                title="数据量"
                value={preview.estimatedDataSize || '-'}
              />
            </Card>
          </Col>
          <Col span={2}>
            <Card>
              <Statistic
                title="耗时"
                value={preview.estimatedDurationSeconds}
                suffix="秒"
              />
            </Card>
          </Col>
        </Row>

        <Row gutter={16} style={{ marginBottom: 16 }}>
          <Col span={12}>
            <Card size="small">
              <Space>
                <Text strong>TTL文件状态：</Text>
                {preview.schemaLoaded ? (
                  <Tag color="success" icon={<CheckCircleOutlined />}>已就绪</Tag>
                ) : (
                  <Tag color="warning" icon={<WarningOutlined />}>未加载</Tag>
                )}
                <Divider type="vertical" />
                <Text strong>SWRL规则：</Text>
                {preview.swrlRuleCount > 0 ? (
                  preview.swrlRulesComplete ? (
                    <Tag color="success">{preview.swrlRuleCount} 条已加载（完整）</Tag>
                  ) : (
                    <Tooltip title="规则存在但body/head内容缺失，可能是TTL文件中SWRL语法格式问题导致解析不完整">
                      <Tag color="error">{preview.swrlRuleCount} 条已加载（不完整）</Tag>
                    </Tooltip>
                  )
                ) : (
                  <Tooltip title="TTL文件中未检测到SWRL规则，请检查TTL文件是否包含swrl:Imp规则定义">
                    <Tag color="warning">0 条未检测到</Tag>
                  </Tooltip>
                )}
              </Space>
            </Card>
          </Col>
        </Row>

        <Card title="表→类映射详情" size="small" style={{ marginBottom: 16 }}>
          <Table
            dataSource={preview.tableStats}
            rowKey="tableName"
            pagination={false}
            size="small"
            columns={[
              { title: '数据表', dataIndex: 'tableName', key: 'tableName' },
              { title: '映射类', dataIndex: 'classLabel', key: 'classLabel' },
              { title: '数据行数', dataIndex: 'totalRows', key: 'totalRows', render: (v: number) => v?.toLocaleString() },
              { title: '字段映射数', dataIndex: 'fieldMappings', key: 'fieldMappings' },
            ]}
          />
        </Card>

        <Card title="推理配置" size="small" style={{ marginBottom: 16 }}>
          <Row gutter={16}>
            <Col span={8}>
              <Text strong>推理模式</Text>
              <Select
                value={reasoningMode}
                onChange={setReasoningMode}
                style={{ width: '100%', marginTop: 4 }}
              >
                <Select.Option value="full">全量推理</Select.Option>
                <Select.Option value="incremental">增量推理</Select.Option>
                <Select.Option value="consistency_only">仅一致性验证</Select.Option>
              </Select>
            </Col>
            <Col span={8}>
              <Text strong>一致性检查失败时</Text>
              <Select
                value={onFailure}
                onChange={setOnFailure}
                style={{ width: '100%', marginTop: 4 }}
              >
                <Select.Option value="block">阻止加载</Select.Option>
                <Select.Option value="warn">告警保留</Select.Option>
                <Select.Option value="ignore">忽略</Select.Option>
              </Select>
            </Col>
          </Row>
        </Card>
      </div>
    );
  };

  // ==================== 加载中 ====================
  const renderLoading = () => (
    <div style={{ textAlign: 'center', padding: '60px 0' }}>
      <Spin size="large" />
      <div style={{ marginTop: 16 }}>
        <Title level={4}>正在加载数据...</Title>
        <Text type="secondary">将结构化数据转换为RDF三元组并写入知识图谱</Text>
      </div>
    </div>
  );

  // ==================== 推理中 ====================
  const renderReasoning = () => (
    <div style={{ textAlign: 'center', padding: '60px 0' }}>
      <Spin size="large" />
      <div style={{ marginTop: 16 }}>
        <Title level={4}>正在执行推理验证...</Title>
        <Text type="secondary">
          {reasoningMode === 'full' && '全量推理：基于Pellet进行OWL 2 DL完整推理'}
          {reasoningMode === 'incremental' && '增量推理：仅对新增数据进行推理'}
          {reasoningMode === 'consistency_only' && '仅进行一致性验证'}
        </Text>
      </div>
    </div>
  );

  // ==================== 完成结果 ====================
  const renderResult = () => {
    if (!loadResult) return null;
    const hasWarnings = reasoningResult?.consistent === false && onFailure === 'warn';
    return (
      <Result
        status={hasWarnings ? 'warning' : 'success'}
        title={hasWarnings ? '加载完成（存在一致性告警）' : '数据加载完成'}
        subTitle={loadResult.message}
      >
        <Row gutter={16} style={{ marginBottom: 24 }}>
          <Col span={3}>
            <Statistic title="加载行数" value={loadResult.loadedRows} />
          </Col>
          <Col span={4}>
            <Statistic
              title={<span>总个体<br/><Text type="secondary" style={{ fontSize: 11 }}>TTL{loadResult.ttlIndividuals ?? 0} + DB{loadResult.generatedIndividuals}</Text></span>}
              value={loadResult.totalIndividuals ?? (loadResult.ttlIndividuals ?? 0) + loadResult.generatedIndividuals}
            />
          </Col>
          <Col span={3}>
            <Statistic title="生成类" value={loadResult.classCount ?? 0} />
          </Col>
          <Col span={3}>
            <Statistic title="SWRL规则" value={loadResult.swrlRuleCount ?? 0} />
          </Col>
          <Col span={4}>
            <Statistic title="生成三元组" value={loadResult.generatedTriples} />
          </Col>
          <Col span={2}>
            <Statistic title="跳过行" value={loadResult.skippedRows} valueStyle={loadResult.skippedRows > 0 ? { color: '#faad14' } : {}} />
          </Col>
          <Col span={2}>
            <Statistic title="错误" value={loadResult.errorCount} valueStyle={loadResult.errorCount > 0 ? { color: '#ff4d4f' } : {}} />
          </Col>
          <Col span={3}>
            <Statistic title="耗时" value={(loadResult.durationMs / 1000).toFixed(1)} suffix="秒" />
          </Col>
        </Row>

        {reasoningResult && (
          <Card title="推理结果" size="small" style={{ marginBottom: 16, textAlign: 'left', maxWidth: 600, margin: '0 auto 16px' }}>
            <Descriptions column={1} size="small">
              <Descriptions.Item label="一致性">
                {reasoningResult.consistent
                  ? <Tag color="green" icon={<CheckCircleOutlined />}>通过</Tag>
                  : <Tag color="red" icon={<CloseCircleOutlined />}>不一致</Tag>
                }
              </Descriptions.Item>
              {reasoningResult.unsatisfiableClasses?.length > 0 && (
                <Descriptions.Item label="不可满足类">
                  {reasoningResult.unsatisfiableClasses.map((c: string, i: number) => (
                    <Tag key={i} color="red">{c}</Tag>
                  ))}
                </Descriptions.Item>
              )}
              {reasoningResult.inferredIndividuals > 0 && (
                <Descriptions.Item label="推理个体数">
                  {reasoningResult.inferredIndividuals}
                </Descriptions.Item>
              )}
              {reasoningResult.inferredTriples > 0 && (
                <Descriptions.Item label="推理三元组数">
                  {reasoningResult.inferredTriples}
                </Descriptions.Item>
              )}
            </Descriptions>
          </Card>
        )}

        <Space>
          {loadResult.errorCount > 0 && (
            <Button icon={<FileTextOutlined />} onClick={handleViewErrors}>
              查看错误日志 ({loadResult.errorCount})
            </Button>
          )}
          <Button danger icon={<RollbackOutlined />} onClick={handleRollback} loading={rollingBack}>
            回滚
          </Button>
        </Space>
      </Result>
    );
  };

  // ==================== 失败结果 ====================
  const renderError = () => (
    <Result
      status="error"
      title="加载失败"
      subTitle={loadResult?.message || '数据加载过程中发生错误'}
    >
      {loadResult && (
        <Row gutter={16} style={{ marginBottom: 16 }}>
          <Col span={4}>
            <Statistic title="成功加载" value={loadResult.loadedRows} valueStyle={{ color: '#52c41a' }} />
          </Col>
          <Col span={4}>
            <Statistic
              title={<span>总个体<br/><Text type="secondary" style={{ fontSize: 11 }}>TTL{loadResult.ttlIndividuals ?? 0} + DB{loadResult.generatedIndividuals}</Text></span>}
              value={loadResult.totalIndividuals ?? (loadResult.ttlIndividuals ?? 0) + loadResult.generatedIndividuals}
            />
          </Col>
          <Col span={4}>
            <Statistic title="生成三元组" value={loadResult.generatedTriples} />
          </Col>
          <Col span={4}>
            <Statistic title="跳过行数" value={loadResult.skippedRows} valueStyle={{ color: '#faad14' }} />
          </Col>
          <Col span={4}>
            <Statistic title="错误记录" value={loadResult.errorCount} valueStyle={{ color: '#ff4d4f' }} />
          </Col>
        </Row>
      )}
      <Space>
        {(loadResult?.errorCount ?? 0) > 0 && (
          <Button icon={<FileTextOutlined />} onClick={handleViewErrors}>
            查看错误日志
          </Button>
        )}
        <Button danger icon={<RollbackOutlined />} onClick={handleRollback} loading={rollingBack}>
          回滚
        </Button>
      </Space>
    </Result>
  );

  return (
    <div>
      {renderPhaseSteps()}

      {phase === 'preview' && renderPreview()}
      {phase === 'loading' && renderLoading()}
      {phase === 'reasoning' && renderReasoning()}
      {phase === 'result' && renderResult()}
      {phase === 'error' && renderError()}

      {/* 底部操作栏 */}
      <div style={{ marginTop: 24, display: 'flex', justifyContent: 'space-between' }}>
        <div>
          {phase !== 'loading' && phase !== 'reasoning' && (
            <Button icon={<ArrowLeftOutlined />} onClick={onPrev}>
              返回上一步
            </Button>
          )}
        </div>
        <div>
          {phase === 'preview' && preview && (
            <Button
              type="primary"
              size="large"
              icon={<ThunderboltOutlined />}
              onClick={handleLoad}
              loading={loading}
            >
              确认加载
            </Button>
          )}
          {phase === 'result' && (
            <Space>
              <Button type="primary" size="large" icon={<CheckCircleOutlined />} onClick={onComplete}>
                完成，返回列表
              </Button>
            </Space>
          )}
          {phase === 'error' && (
            <Space>
              <Button onClick={onPrev}>返回修改</Button>
              <Button type="primary" icon={<ThunderboltOutlined />} onClick={handleLoad}>重新加载</Button>
            </Space>
          )}
        </div>
      </div>

      {/* 错误日志弹窗 */}
      <Modal
        title="错误日志详情"
        open={errorLogVisible}
        onCancel={() => setErrorLogVisible(false)}
        footer={null}
        width={800}
      >
        <Table
          dataSource={errors}
          rowKey={(r, i) => `${r.rowIndex}_${i}`}
          pagination={{ pageSize: 10 }}
          size="small"
          scroll={{ y: 400 }}
          columns={[
            { title: '行号', dataIndex: 'rowIndex', key: 'rowIndex', width: 80 },
            { title: '表名', dataIndex: 'tableName', key: 'tableName', width: 140 },
            { title: '列名', dataIndex: 'columnName', key: 'columnName', width: 120 },
            { title: '错误信息', dataIndex: 'error', key: 'error' },
            { title: '详情', dataIndex: 'detail', key: 'detail', ellipsis: true },
          ]}
        />
      </Modal>
    </div>
  );
};

export default Step3DataLoading;
