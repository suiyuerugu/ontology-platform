import { useEffect, useState } from 'react';
import { Table, Button, Modal, Form, Input, Select, Tag, Space, message, Popconfirm, Typography, Card, List, Spin, Layout, Descriptions } from 'antd';
import { PlusOutlined, LinkOutlined, EyeOutlined, DeleteOutlined, EditOutlined, DatabaseOutlined, TableOutlined, CloseOutlined } from '@ant-design/icons';
import client from '@/api/client';
import { discoverTables, queryTableData } from '@/api/datasource';
import type { DataSource, TableInfo, TableData } from '@/types';

const { Title, Text } = Typography;
const { Sider, Content } = Layout;

const DataSourcePage: React.FC = () => {
  // 数据源列表状态
  const [data, setData] = useState<DataSource[]>([]);
  const [loading, setLoading] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);
  const [editModalOpen, setEditModalOpen] = useState(false);
  const [editingDataSource, setEditingDataSource] = useState<DataSource | null>(null);
  const [form] = Form.useForm();
  const [editForm] = Form.useForm();
  const [testing, setTesting] = useState<string | null>(null);

  // 结构化数据浏览状态
  const [browseOpen, setBrowseOpen] = useState(false);
  const [browseDataSourceId, setBrowseDataSourceId] = useState<string | null>(null);
  const [browseDataSourceName, setBrowseDataSourceName] = useState('');
  const [tables, setTables] = useState<TableInfo[]>([]);
  const [selectedTable, setSelectedTable] = useState<string | null>(null);
  const [loadingTables, setLoadingTables] = useState(false);
  const [tableData, setTableData] = useState<TableData | null>(null);
  const [loadingData, setLoadingData] = useState(false);

  useEffect(() => { loadData(); }, []);

  const loadData = async () => {
    setLoading(true);
    try {
      const res: any = await client.get('/datasources');
      setData(res.data || []);
    } catch { /* */ }
    setLoading(false);
  };

  // ===== 数据源 CRUD =====

  const handleCreate = async (values: any) => {
    try {
      await client.post('/datasources', { ...values, configJson: JSON.stringify(values.config || {}) });
      message.success('创建成功');
      setModalOpen(false);
      form.resetFields();
      loadData();
    } catch { /* */ }
  };

  const handleEdit = (record: DataSource) => {
    setEditingDataSource(record);
    try {
      const config = record.configJson ? JSON.parse(record.configJson) : {};
      editForm.setFieldsValue({
        name: record.name,
        type: record.type,
        config: {
          host: config.host || '',
          port: config.port || '',
          database: config.database || '',
          username: config.username || '',
          password: config.password || '',
          dbType: config.dbType || 'mysql',
        },
      });
      setEditModalOpen(true);
    } catch (e) {
      message.error('配置解析失败');
    }
  };

  const handleUpdate = async (values: any) => {
    if (!editingDataSource) return;
    try {
      await client.put(`/datasources/${editingDataSource.id}`, {
        name: values.name,
        configJson: JSON.stringify(values.config || {}),
      });
      message.success('更新成功');
      setEditModalOpen(false);
      editForm.resetFields();
      setEditingDataSource(null);
      loadData();
    } catch { /* */ }
  };

  const handleTest = async (id: string) => {
    setTesting(id);
    try {
      const res: any = await client.post(`/datasources/${id}/test-connection`);
      if (res.data?.connected) {
        message.success(res.data?.message || '连接成功');
        loadData();
      } else {
        message.error(res.data?.message || '连接失败');
        loadData();
      }
    } catch { /* handled by interceptor */ }
    setTesting(null);
  };

  const handleDelete = async (id: string) => {
    try {
      await client.delete(`/datasources/${id}`);
      message.success('删除成功');
      loadData();
    } catch { /* */ }
  };

  // ===== 结构化数据浏览 =====

  const handleBrowse = async (record: DataSource) => {
    setBrowseDataSourceId(record.id);
    setBrowseDataSourceName(record.name);
    setBrowseOpen(true);
    setSelectedTable(null);
    setTableData(null);
    setLoadingTables(true);
    try {
      const tableList = await discoverTables(record.id);
      setTables(tableList || []);
    } catch {
      message.error('加载表列表失败');
    } finally {
      setLoadingTables(false);
    }
  };

  const handleTableSelect = async (tableName: string) => {
    setSelectedTable(tableName);
    setTableData(null);
    setLoadingData(true);
    try {
      const data = await queryTableData(browseDataSourceId!, tableName, 0, 20);
      setTableData(data);
    } catch {
      message.error('加载表数据失败');
    } finally {
      setLoadingData(false);
    }
  };

  const handleCloseBrowse = () => {
    setBrowseOpen(false);
    setBrowseDataSourceId(null);
    setTables([]);
    setSelectedTable(null);
    setTableData(null);
  };

  const selectedTableInfo = tables.find(t => t.tableName === selectedTable);

  // ===== 渲染 =====

  const columns = [
    { title: '名称', dataIndex: 'name', key: 'name' },
    { title: '类型', dataIndex: 'type', key: 'type', render: (t: string) => <Tag>{t.toUpperCase()}</Tag> },
    { title: '状态', dataIndex: 'status', key: 'status', render: (s: string) => {
      const map: Record<string, { color: string; text: string }> = {
        connected: { color: 'green', text: '已连接' },
        disconnected: { color: 'default', text: '未连接' },
        error: { color: 'red', text: '连接异常' },
      };
      const info = map[s] || { color: 'default', text: s };
      return <Tag color={info.color}>{info.text}</Tag>;
    }},
    { title: '创建时间', dataIndex: 'createdAt', key: 'createdAt' },
    {
      title: '操作', key: 'action', render: (_: any, record: DataSource) => (
        <Space>
          <Button size="small" icon={<EyeOutlined />} onClick={() => handleBrowse(record)}>浏览数据</Button>
          <Button size="small" icon={<LinkOutlined />} loading={testing === record.id} onClick={() => handleTest(record.id)}>测试</Button>
          <Button size="small" icon={<EditOutlined />} onClick={() => handleEdit(record)}>编辑</Button>
          <Popconfirm title="确认删除？" onConfirm={() => handleDelete(record.id)}>
            <Button size="small" danger icon={<DeleteOutlined />}>删除</Button>
          </Popconfirm>
        </Space>
      ),
    },
  ];

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 16 }}>
        <Title level={4} style={{ margin: 0 }}>结构化数据管理</Title>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => setModalOpen(true)}>添加数据源</Button>
      </div>
      <Table dataSource={data} columns={columns} rowKey="id" loading={loading}
        pagination={{ showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50', '100'], pageSize: 20 }}
      />

      {/* ===== 添加数据源对话框 ===== */}
      <Modal title="添加数据源" open={modalOpen} onCancel={() => setModalOpen(false)} onOk={() => form.submit()} width={600}>
        <Form form={form} layout="vertical" onFinish={handleCreate}>
          <Form.Item name="name" label="名称" rules={[{ required: true }]}>
            <Input placeholder="例如：核心业务数据库" />
          </Form.Item>
          <Form.Item name="type" label="类型" rules={[{ required: true }]}>
            <Select options={[{ value: 'jdbc', label: 'JDBC 数据库' }, { value: 'rest', label: 'REST API' }, { value: 'file', label: '文件' }, { value: 'mq', label: '消息队列' }]} />
          </Form.Item>
          <Form.Item name={['config', 'dbType']} label="数据库类型" rules={[{ required: true }]}>
            <Select options={[{ value: 'mysql', label: 'MySQL' }, { value: 'postgresql', label: 'PostgreSQL' }]} defaultValue="mysql" />
          </Form.Item>
          <Form.Item name={['config', 'host']} label="主机">
            <Input placeholder="localhost" />
          </Form.Item>
          <Form.Item name={['config', 'port']} label="端口">
            <Input placeholder="3306" />
          </Form.Item>
          <Form.Item name={['config', 'database']} label="数据库">
            <Input placeholder="数据库名" />
          </Form.Item>
          <Form.Item name={['config', 'username']} label="用户名">
            <Input placeholder="root" />
          </Form.Item>
          <Form.Item name={['config', 'password']} label="密码">
            <Input.Password placeholder="******" />
          </Form.Item>
        </Form>
      </Modal>

      {/* ===== 编辑数据源对话框 ===== */}
      <Modal title="编辑数据源" open={editModalOpen} onCancel={() => { setEditModalOpen(false); editForm.resetFields(); setEditingDataSource(null); }} onOk={() => editForm.submit()} width={600}>
        <Form form={editForm} layout="vertical" onFinish={handleUpdate}>
          <Form.Item name="name" label="名称" rules={[{ required: true }]}>
            <Input placeholder="例如：核心业务数据库" />
          </Form.Item>
          <Form.Item name="type" label="类型">
            <Input disabled />
          </Form.Item>
          <Form.Item name={['config', 'dbType']} label="数据库类型" rules={[{ required: true }]}>
            <Select options={[{ value: 'mysql', label: 'MySQL' }, { value: 'postgresql', label: 'PostgreSQL' }]} />
          </Form.Item>
          <Form.Item name={['config', 'host']} label="主机">
            <Input placeholder="localhost" />
          </Form.Item>
          <Form.Item name={['config', 'port']} label="端口">
            <Input placeholder="3306" />
          </Form.Item>
          <Form.Item name={['config', 'database']} label="数据库">
            <Input placeholder="数据库名" />
          </Form.Item>
          <Form.Item name={['config', 'username']} label="用户名">
            <Input placeholder="root" />
          </Form.Item>
          <Form.Item name={['config', 'password']} label="密码">
            <Input.Password placeholder="******" />
          </Form.Item>
        </Form>
      </Modal>

      {/* ===== 结构化数据浏览（全屏抽屉） ===== */}
      <Modal
        title={
          <Space>
            <DatabaseOutlined />
            <span>结构化数据浏览 - {browseDataSourceName}</span>
          </Space>
        }
        open={browseOpen}
        onCancel={handleCloseBrowse}
        width={1200}
        footer={null}
        destroyOnClose
      >
        <Layout style={{ background: 'transparent', minHeight: 500 }}>
          {/* 左侧：表列表 */}
          <Sider width={280} style={{ background: 'transparent', paddingRight: 16 }}>
            <Card
              title={<Space><TableOutlined /><span>数据表列表</span></Space>}
              size="small"
              bodyStyle={{ maxHeight: 480, overflow: 'auto', padding: '4px 0' }}
            >
              {loadingTables ? (
                <div style={{ textAlign: 'center', padding: 24 }}><Spin tip="加载中..." /></div>
              ) : tables.length === 0 ? (
                <div style={{ textAlign: 'center', padding: 24 }}>
                  <Text type="secondary">未发现数据表</Text>
                </div>
              ) : (
                <List
                  dataSource={tables}
                  renderItem={(table) => (
                    <List.Item
                      style={{
                        cursor: 'pointer',
                        padding: '8px 12px',
                        borderRadius: 4,
                        backgroundColor: selectedTable === table.tableName ? '#e6f4ff' : 'transparent',
                        border: selectedTable === table.tableName ? '1px solid #1890ff' : '1px solid transparent',
                      }}
                      onClick={() => handleTableSelect(table.tableName)}
                    >
                      <List.Item.Meta
                        avatar={<TableOutlined style={{ color: '#1890ff' }} />}
                        title={
                          <Text strong style={{ fontSize: 13 }}>{table.tableName}</Text>
                        }
                        description={table.columns ? `${table.columns.length} 列` : '未知结构'}
                      />
                    </List.Item>
                  )}
                />
              )}
            </Card>
          </Sider>

          {/* 右侧：数据预览 + 表结构 */}
          <Content style={{ paddingLeft: 16 }}>
            {selectedTable ? (
              <>
                {/* 数据预览 */}
                <Card
                  title={
                    <Space>
                      <EyeOutlined />
                      <span>数据预览</span>
                      <Tag color="blue">{browseDataSourceName}</Tag>
                      <Tag color="green">{selectedTable}</Tag>
                    </Space>
                  }
                  size="small"
                  loading={loadingData}
                >
                  {tableData ? (
                    <>
                      <div style={{ marginBottom: 12 }}>
                        <Text type="secondary">共 {tableData.total} 行数据（预览前 {tableData.rows?.length || 0} 行）</Text>
                      </div>
                      <Table
                        dataSource={tableData.rows}
                        columns={(tableData.columns || []).map(col => ({
                          title: col,
                          dataIndex: col,
                          key: col,
                          ellipsis: true,
                        }))}
                        pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'] }}
                        size="small"
                        scroll={{ x: 'max-content' }}
                        rowKey={(_r: any, idx: number) => String(idx)}
                      />
                    </>
                  ) : !loadingData ? (
                    <div style={{ textAlign: 'center', padding: 24 }}>
                      <Text type="secondary">暂无数据</Text>
                    </div>
                  ) : null}
                </Card>

                {/* 表结构 */}
                {selectedTableInfo?.columns && (
                  <Card title="表结构" size="small" style={{ marginTop: 16 }}>
                    <Table
                      dataSource={selectedTableInfo.columns}
                      columns={[
                        { title: '列名', dataIndex: 'name', key: 'name' },
                        { title: '类型', dataIndex: 'type', key: 'type', width: 120 },
                        { title: '注释', dataIndex: 'comment', key: 'comment', ellipsis: true },
                      ]}
                      pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'] }}
                      size="small"
                      rowKey="name"
                    />
                  </Card>
                )}
              </>
            ) : (
              <div style={{ textAlign: 'center', padding: '80px 0' }}>
                <EyeOutlined style={{ fontSize: 48, color: '#d9d9d9', marginBottom: 16 }} />
                <div><Text type="secondary">请从左侧选择数据表以预览数据</Text></div>
              </div>
            )}
          </Content>
        </Layout>
      </Modal>
    </div>
  );
};

export default DataSourcePage;
