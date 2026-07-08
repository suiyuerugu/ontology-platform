import { useEffect, useState } from 'react';
import {
  Card, Input, Button, Space, Typography, Table, Tag, Spin,
  Empty, List, message, Divider, Tooltip, Collapse,
} from 'antd';
import {
  SendOutlined, HistoryOutlined, RobotOutlined,
  CopyOutlined, CheckCircleOutlined, ClockCircleOutlined,
  DeleteOutlined,
} from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import ReactMarkdown from 'react-markdown';
import { nlQuery, getQueryHistory } from '@/api/query';
import { formatDateTime, formatDuration } from '@/utils/format';
import type { NLQueryResponse, QueryResult } from '@/types';

const { Title, Text, Paragraph } = Typography;
const { TextArea } = Input;

/**
 * 自然语言查询页面
 * 支持自然语言输入 → SPARQL 生成 → 结构化结果展示
 */
export default function NLQueryPage() {
  const [queryText, setQueryText] = useState('');
  const [loading, setLoading] = useState(false);
  const [result, setResult] = useState<NLQueryResponse | null>(null);
  const [history, setHistory] = useState<NLQueryResponse[]>([]);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [ontologyId, setOntologyId] = useState<string | undefined>('o1');

  // 折叠面板状态
  const [showSparql, setShowSparql] = useState(false);

  useEffect(() => {
    loadHistory();
  }, []);

  /** 加载查询历史 */
  const loadHistory = async () => {
    setHistoryLoading(true);
    try {
      const res = await getQueryHistory({ page: 1, size: 20 });
      setHistory(res.records || []);
    } catch {
      setHistory([
        {
          id: 'h1', query: '查询所有贷款金额超过100万的客户',
          sparql: 'PREFIX credit: <http://ontomind.org/credit/>\nSELECT ?customerName ?amount WHERE {\n  ?loan credit:hasBorrower ?customer .\n  ?customer credit:fullName ?customerName .\n  ?loan credit:amount ?amount .\n  FILTER(?amount > 1000000)\n}',
          answer: '共找到 3 位贷款金额超过100万的客户：张三（150万）、李四（230万）、王五（180万）。',
          results: {
            columns: ['customerName', 'amount'],
            rows: [
              { customerName: '张三', amount: 1500000 },
              { customerName: '李四', amount: 2300000 },
              { customerName: '王五', amount: 1800000 },
            ],
            total: 3,
          },
          duration: 1250, createdAt: '2026-04-01T17:30:00Z',
        },
        {
          id: 'h2', query: '统计每个客户的贷款笔数',
          sparql: 'PREFIX credit: <http://ontomind.org/credit/>\nSELECT ?customerName (COUNT(?loan) AS ?loanCount) WHERE {\n  ?loan credit:hasBorrower ?customer .\n  ?customer credit:fullName ?customerName .\n} GROUP BY ?customerName',
          answer: '共 5 位客户有贷款记录，其中张三 2 笔、李四 1 笔、王五 1 笔、赵六 3 笔、钱七 1 笔。',
          results: {
            columns: ['customerName', 'loanCount'],
            rows: [
              { customerName: '张三', loanCount: 2 },
              { customerName: '李四', loanCount: 1 },
              { customerName: '王五', loanCount: 1 },
              { customerName: '赵六', loanCount: 3 },
              { customerName: '钱七', loanCount: 1 },
            ],
            total: 5,
          },
          duration: 890, createdAt: '2026-04-01T17:00:00Z',
        },
      ]);
    } finally {
      setHistoryLoading(false);
    }
  };

  /** 执行查询 */
  const handleQuery = async () => {
    if (!queryText.trim()) {
      message.warning('请输入查询内容');
      return;
    }
    setLoading(true);
    setResult(null);
    setShowSparql(false);

    try {
      const res = await nlQuery({ query: queryText, ontologyId });
      setResult(res);
      // 刷新历史
      loadHistory();
    } catch {
      // 模拟结果
      setResult({
        id: `q_${Date.now()}`,
        query: queryText,
        sparql: 'PREFIX credit: <http://ontomind.org/credit/>\nSELECT ?customerName ?loanAmount WHERE {\n  ?loan credit:hasBorrower ?customer .\n  ?customer credit:fullName ?customerName .\n  ?loan credit:amount ?loanAmount .\n}',
        answer: `根据您的查询"${queryText}"，系统在知识图谱中找到了以下结果...`,
        results: {
          columns: ['customerName', 'loanAmount', 'status'],
          rows: [
            { customerName: '张三', loanAmount: 1500000, status: '还款中' },
            { customerName: '李四', loanAmount: 500000, status: '已结清' },
          ],
          total: 2,
        },
        duration: 1520,
        createdAt: new Date().toISOString(),
      });
      loadHistory();
    } finally {
      setLoading(false);
    }
  };

  /** 从历史中选择 */
  const handleHistoryClick = (item: NLQueryResponse) => {
    setQueryText(item.query);
    setResult(item);
    setShowSparql(false);
  };

  /** 复制 SPARQL */
  const copySparql = () => {
    if (result?.sparql) {
      navigator.clipboard.writeText(result.sparql).then(() => {
        message.success('SPARQL 已复制到剪贴板');
      });
    }
  };

  /** 结果表格列 */
  const resultColumns: ColumnsType<Record<string, unknown>> = (result?.results?.columns || []).map((col) => ({
    title: col,
    dataIndex: col,
    key: col,
    ellipsis: true,
  }));

  return (
    <div>
      <div style={{ marginBottom: 16 }}>
        <Title level={4} style={{ margin: 0 }}>自然语言查询</Title>
      </div>

      <div style={{ display: 'flex', gap: 16 }}>
        {/* 左侧：查询区域 */}
        <div style={{ flex: 1 }}>
          {/* 输入区域 */}
          <Card style={{ marginBottom: 16 }}>
            <div style={{ display: 'flex', gap: 12 }}>
              <TextArea
                value={queryText}
                onChange={(e) => setQueryText(e.target.value)}
                placeholder="请输入自然语言查询，如：查询所有贷款金额超过100万的客户"
                autoSize={{ minRows: 3, maxRows: 6 }}
                style={{ flex: 1 }}
                onPressEnter={(e) => {
                  if (!e.shiftKey) {
                    e.preventDefault();
                    handleQuery();
                  }
                }}
              />
              <Button
                type="primary"
                icon={<SendOutlined />}
                loading={loading}
                onClick={handleQuery}
                style={{ height: 'auto', alignSelf: 'flex-end' }}
              >
                查询
              </Button>
            </div>
            <div style={{ marginTop: 8, display: 'flex', gap: 8 }}>
              <Text type="secondary" style={{ fontSize: 12 }}>快捷示例：</Text>
              {['查询所有客户', '统计贷款总额', '查询高风险客户'].map((q) => (
                <Tag
                  key={q}
                  style={{ cursor: 'pointer' }}
                  onClick={() => setQueryText(q)}
                >
                  {q}
                </Tag>
              ))}
            </div>
          </Card>

          {/* 查询结果 */}
          {loading && (
            <Card>
              <div style={{ textAlign: 'center', padding: 40 }}>
                <Spin size="large" />
                <div style={{ marginTop: 16 }}>
                  <Space><RobotOutlined /><Text type="secondary">AI 正在理解您的查询并生成 SPARQL...</Text></Space>
                </div>
              </div>
            </Card>
          )}

          {!loading && result && (
            <Card style={{ marginBottom: 16 }}>
              {/* 自然语言答案 */}
              {result.answer && (
                <div style={{
                  padding: 16, marginBottom: 16, borderRadius: 8,
                  background: 'linear-gradient(135deg, #e6f4ff 0%, #f9f0ff 100%)',
                  border: '1px solid #d9e8ff',
                }}>
                  <Space style={{ marginBottom: 8 }}>
                    <RobotOutlined style={{ color: '#1677ff', fontSize: 16 }} />
                    <Text strong>AI 回答</Text>
                  </Space>
                  <div className="markdown-body">
                    <ReactMarkdown>{result.answer || ''}</ReactMarkdown>
                  </div>
                </div>
              )}

              {/* SPARQL 查询 */}
              {result.sparql && (
                <Collapse
                  ghost
                  activeKey={showSparql ? ['sparql'] : []}
                  onChange={() => setShowSparql(!showSparql)}
                  items={[{
                    key: 'sparql',
                    label: (
                      <Space>
                        <Text strong>生成的 SPARQL</Text>
                        <Button type="text" size="small" icon={<CopyOutlined />} onClick={(e) => { e.stopPropagation(); copySparql(); }}>
                          复制
                        </Button>
                      </Space>
                    ),
                    children: (
                      <pre style={{
                        background: '#f5f5f5', padding: 12, borderRadius: 6,
                        fontFamily: 'monospace', fontSize: 13, overflow: 'auto',
                        border: '1px solid #e8e8e8',
                      }}>
                        {result.sparql}
                      </pre>
                    ),
                  }]}
                />
              )}

              {/* 结构化结果 */}
              {result.results && result.results.total > 0 && (
                <div style={{ marginTop: 16 }}>
                  <Text strong>查询结果</Text>
                  <Text type="secondary" style={{ marginLeft: 8 }}>
                    （共 {result.results.total} 条，耗时 {formatDuration(result.duration)}）
                  </Text>
                  <Table
                    columns={resultColumns}
                    dataSource={result.results.rows.map((row, i) => ({ ...row, _key: i }))}
                    rowKey="_key"
                    pagination={{ pageSize: 10, showSizeChanger: true }}
                    size="small"
                    scroll={{ x: true }}
                    style={{ marginTop: 8 }}
                  />
                </div>
              )}

              {result.results && result.results.total === 0 && (
                <Empty description="查询结果为空" />
              )}
            </Card>
          )}

          {!loading && !result && (
            <Card>
              <Empty
                image={<RobotOutlined style={{ fontSize: 48, color: '#d9d9d9' }} />}
                description="输入自然语言查询，AI 将自动生成 SPARQL 并查询知识图谱"
              />
            </Card>
          )}
        </div>

        {/* 右侧：查询历史 */}
        <div style={{ width: 300, flexShrink: 0 }}>
          <Card
            title={
              <Space>
                <HistoryOutlined />
                <span>查询历史</span>
              </Space>
            }
            size="small"
            styles={{ body: { padding: '8px 0', maxHeight: 'calc(100vh - 200px)', overflow: 'auto' } }}
          >
            <Spin spinning={historyLoading}>
              {history.length > 0 ? (
                <List
                  dataSource={history}
                  renderItem={(item) => (
                    <List.Item
                      style={{ padding: '8px 16px', cursor: 'pointer' }}
                      onClick={() => handleHistoryClick(item)}
                      actions={[
                        <Tooltip title="查询时间" key="time">
                          <Text type="secondary" style={{ fontSize: 11 }}>
                            {formatDuration(item.duration)}
                          </Text>
                        </Tooltip>,
                      ]}
                    >
                      <Text ellipsis style={{ maxWidth: 180, fontSize: 13 }}>
                        {item.query}
                      </Text>
                    </List.Item>
                  )}
                />
              ) : (
                <Empty description="暂无查询记录" image={Empty.PRESENTED_IMAGE_SIMPLE} />
              )}
            </Spin>
          </Card>
        </div>
      </div>
    </div>
  );
}
