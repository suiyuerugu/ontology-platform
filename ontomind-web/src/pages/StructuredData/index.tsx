import { useState, useEffect } from 'react';
import { Layout, Card, List, Table, Tag, Button, Spin, message, Typography, Select, Space } from 'antd';
import { DatabaseOutlined, TableOutlined, EyeOutlined } from '@ant-design/icons';
import client from '@/api/client';
import { discoverTables, queryTableData } from '@/api/datasource';
import type { DataSource, TableInfo, TableData } from '@/types';

const { Sider, Content } = Layout;
const { Title, Text } = Typography;


const StructuredDataPage: React.FC = () => {
  // 数据源相关状态
  const [dataSources, setDataSources] = useState<DataSource[]>([]);
  const [selectedDataSourceId, setSelectedDataSourceId] = useState<string | null>(null);
  const [loadingDataSources, setLoadingDataSources] = useState(false);

  // 表相关状态
  const [tables, setTables] = useState<TableInfo[]>([]);
  const [selectedTable, setSelectedTable] = useState<string | null>(null);
  const [loadingTables, setLoadingTables] = useState(false);

  // 数据预览状态
  const [tableData, setTableData] = useState<TableData | null>(null);
  const [loadingData, setLoadingData] = useState(false);

  // 加载数据源列表
  const loadDataSources = async () => {
    setLoadingDataSources(true);
    try {
      const res: any = await client.get('/datasources');
      setDataSources(res.data || []);
      if (res.data?.length > 0 && !selectedDataSourceId) {
        // 默认选择第一个数据源
        setSelectedDataSourceId(res.data[0].id);
      }
    } catch (err) {
      message.error('加载数据源失败');
    } finally {
      setLoadingDataSources(false);
    }
  };

  // 加载数据源的表
  const loadTables = async (dataSourceId: string) => {
    setLoadingTables(true);
    setTables([]);
    setSelectedTable(null);
    setTableData(null);

    try {
      const tables = await discoverTables(dataSourceId);
      setTables(tables || []);
    } catch (err) {
      message.error('加载表列表失败');
    } finally {
      setLoadingTables(false);
    }
  };

  // 加载表数据
  const loadTableData = async (dataSourceId: string, tableName: string) => {
    setLoadingData(true);
    try {
      const data = await queryTableData(dataSourceId, tableName, 0, 10);
      setTableData(data);
    } catch (err) {
      message.error('加载表数据失败');
    } finally {
      setLoadingData(false);
    }
  };

  // 初始化加载数据源
  useEffect(() => {
    loadDataSources();
  }, []);

  // 当选择的数据源变化时，加载表
  useEffect(() => {
    if (selectedDataSourceId) {
      loadTables(selectedDataSourceId);
    }
  }, [selectedDataSourceId]);

  // 当选择的表变化时，加载数据
  useEffect(() => {
    if (selectedDataSourceId && selectedTable) {
      loadTableData(selectedDataSourceId, selectedTable);
    }
  }, [selectedDataSourceId, selectedTable]);

  // 处理数据源选择
  const handleDataSourceSelect = (dataSourceId: string) => {
    setSelectedDataSourceId(dataSourceId);
  };

  // 处理表选择
  const handleTableSelect = (tableName: string) => {
    setSelectedTable(tableName);
  };

  // 获取选中的数据源
  const selectedDataSource = dataSources.find(ds => ds.id === selectedDataSourceId);

  return (
    <div>
      <div style={{ marginBottom: 16 }}>
        <Title level={4}>结构化数据管理</Title>
        <Text type="secondary">管理数据库连接，预览表结构及数据</Text>
      </div>

      <Layout style={{ background: 'transparent', minHeight: 'calc(100vh - 180px)' }}>
        {/* 左侧边栏：数据源列表 */}
        <Sider width={300} style={{ background: 'transparent', paddingRight: 16 }}>
          <Card
            title={
              <Space>
                <DatabaseOutlined />
                <span>数据源列表</span>
              </Space>
            }
            size="small"
            loading={loadingDataSources}
          >
            <List
              dataSource={dataSources}
              renderItem={(dataSource) => (
                <List.Item
                  style={{
                    cursor: 'pointer',
                    padding: '8px 12px',
                    borderRadius: 4,
                    backgroundColor: selectedDataSourceId === dataSource.id ? '#f0f7ff' : 'transparent',
                    border: selectedDataSourceId === dataSource.id ? '1px solid #1890ff' : '1px solid transparent',
                  }}
                  onClick={() => handleDataSourceSelect(dataSource.id)}
                >
                  <List.Item.Meta
                    title={
                      <Space>
                        <Text strong>{dataSource.name}</Text>
                        <Tag color={dataSource.status === 'connected' ? 'green' : dataSource.status === 'error' ? 'red' : 'default'}>
                          {dataSource.status}
                        </Tag>
                      </Space>
                    }
                    description={`${dataSource.type.toUpperCase()} · ${new Date(dataSource.createdAt).toLocaleDateString()}`}
                  />
                </List.Item>
              )}
            />
          </Card>

          {/* 表列表 */}
          <Card
            title={
              <Space>
                <TableOutlined />
                <span>数据表</span>
                {selectedDataSource && (
                  <Tag color="blue">{selectedDataSource.name}</Tag>
                )}
              </Space>
            }
            size="small"
            style={{ marginTop: 16 }}
            loading={loadingTables}
          >
            {selectedDataSource ? (
              <List
                dataSource={tables}
                renderItem={(table) => (
                  <List.Item
                    style={{
                      cursor: 'pointer',
                      padding: '8px 12px',
                      borderRadius: 4,
                      backgroundColor: selectedTable === table.tableName ? '#f0f7ff' : 'transparent',
                      border: selectedTable === table.tableName ? '1px solid #1890ff' : '1px solid transparent',
                    }}
                    onClick={() => handleTableSelect(table.tableName)}
                  >
                    <List.Item.Meta
                      title={
                        <Space>
                          <Text strong>{table.tableName}</Text>
                          <EyeOutlined style={{ color: '#1890ff' }} />
                        </Space>
                      }
                      description={table.columns ? `${table.columns.length} 列` : '未知结构'}
                    />
                  </List.Item>
                )}
              />
            ) : (
              <div style={{ textAlign: 'center', padding: 16 }}>
                <Text type="secondary">请选择数据源</Text>
              </div>
            )}
          </Card>
        </Sider>

        {/* 右侧内容区：数据预览 */}
        <Content style={{ paddingLeft: 16 }}>
          <Card
            title={
              <Space>
                <EyeOutlined />
                <span>数据预览</span>
                {selectedTable && (
                  <>
                    <Tag color="blue">{selectedDataSource?.name}</Tag>
                    <Tag color="green">{selectedTable}</Tag>
                  </>
                )}
              </Space>
            }
            loading={loadingData}
          >
            {tableData ? (
              <>
                <div style={{ marginBottom: 16 }}>
                  <Space>
                    <Text strong>共 {tableData.total} 行数据</Text>
                    <Button size="small" type="primary">导出数据</Button>
                    <Button size="small">刷新</Button>
                  </Space>
                </div>
                <Table
                  dataSource={tableData.rows}
                  columns={tableData.columns.map(col => ({
                    title: col,
                    dataIndex: col,
                    key: col,
                  }))}
                  pagination={{ pageSize: 10 }}
                  size="small"
                  scroll={{ x: 'max-content' }}
                />
              </>
            ) : (
              <div style={{ textAlign: 'center', padding: 48 }}>
                {selectedTable ? (
                  <Spin tip="加载数据中..." />
                ) : (
                  <>
                    <EyeOutlined style={{ fontSize: 48, color: '#d9d9d9', marginBottom: 16 }} />
                    <div>
                      <Text type="secondary">选择数据表以预览数据</Text>
                    </div>
                  </>
                )}
              </div>
            )}
          </Card>

          {/* 表结构信息 */}
          {selectedTable && (
            <Card
              title="表结构"
              size="small"
              style={{ marginTop: 16 }}
            >
              {tables.find(t => t.tableName === selectedTable)?.columns ? (
                <Table
                  dataSource={tables.find(t => t.tableName === selectedTable)?.columns || []}
                  columns={[
                    { title: '列名', dataIndex: 'name', key: 'name' },
                    { title: '类型', dataIndex: 'type', key: 'type' },
                    { title: '可空', dataIndex: 'nullable', key: 'nullable', render: (nullable) => nullable ? '是' : '否' },
                    { title: '注释', dataIndex: 'comment', key: 'comment' },
                  ]}
                  pagination={false}
                  size="small"
                />
              ) : (
                <Text type="secondary">未获取到表结构信息</Text>
              )}
            </Card>
          )}
        </Content>
      </Layout>
    </div>
  );
};

export default StructuredDataPage;