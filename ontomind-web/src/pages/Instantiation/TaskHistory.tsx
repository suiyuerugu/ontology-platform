import React, { useState, useEffect, useCallback } from 'react';
import {
  Table, Tag, Space, Button, message, Spin, Tooltip, Statistic, Row, Col, Card,
} from 'antd';
import {
  PlayCircleOutlined, DeleteOutlined, FileTextOutlined, ReloadOutlined,
} from '@ant-design/icons';
import { listTaskHistory, deleteTask } from '@/api/instantiation';
import { TaskStatusMap, type TaskHistoryItem, type TaskStatus } from '@/types/instantiation';

const { Text } = React;

interface TaskHistoryProps {
  onViewErrorLog: (taskId: string) => void;
  onResume: (task: any) => void;
}

const TaskHistory: React.FC<TaskHistoryProps> = ({ onViewErrorLog, onResume }) => {
  const [tasks, setTasks] = useState<TaskHistoryItem[]>([]);
  const [loading, setLoading] = useState(false);

  const fetchTasks = useCallback(async () => {
    setLoading(true);
    try {
      const data = await listTaskHistory();
      setTasks(data || []);
    } catch { /* handled */ }
    setLoading(false);
  }, []);

  useEffect(() => { fetchTasks(); }, [fetchTasks]);

  const handleDelete = async (id: string) => {
    try {
      await deleteTask(id);
      message.success('已删除');
      fetchTasks();
    } catch { /* handled */ }
  };

  const renderStatus = (status: TaskStatus) => {
    const info = TaskStatusMap[status];
    if (!info) return <Tag>{status}</Tag>;
    return <Tag color={info.color}>{info.label}</Tag>;
  };

  const columns = [
    {
      title: '实例化版本名称',
      dataIndex: 'name',
      key: 'name',
      width: 200,
      render: (name: string) => <Text strong>{name}</Text>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 120,
      render: (status: TaskStatus) => renderStatus(status),
    },
    {
      title: '本体',
      dataIndex: 'ontologyName',
      key: 'ontologyName',
      width: 150,
      ellipsis: true,
      render: (v: string) => v || '-',
    },
    {
      title: '数据源',
      dataIndex: 'datasourceName',
      key: 'datasourceName',
      width: 150,
      ellipsis: true,
      render: (v: string) => v || '-',
    },
    {
      title: '加载行数',
      dataIndex: 'loadedRows',
      key: 'loadedRows',
      width: 100,
      render: (v: number) => v != null ? v.toLocaleString() : '-',
    },
    {
      title: '三元组数',
      dataIndex: 'generatedTriples',
      key: 'generatedTriples',
      width: 100,
      render: (v: number) => v != null ? v.toLocaleString() : '-',
    },
    {
      title: '错误数',
      dataIndex: 'errorCount',
      key: 'errorCount',
      width: 80,
      render: (v: number) =>
        v > 0 ? <Text type="danger">{v}</Text> : <Text type="success">0</Text>,
    },
    {
      title: '耗时',
      dataIndex: 'durationMs',
      key: 'durationMs',
      width: 100,
      render: (v: number) => v != null ? `${(v / 1000).toFixed(1)}s` : '-',
    },
    {
      title: '执行时间',
      dataIndex: 'startedAt',
      key: 'startedAt',
      width: 170,
      render: (v: string) =>
        v ? new Date(v).toLocaleString('zh-CN') : '-',
    },
    {
      title: '操作',
      key: 'actions',
      width: 140,
      render: (_: any, record: TaskHistoryItem) => (
        <Space size={0}>
          <Tooltip title="继续/编辑">
            <Button
              type="link"
              size="small"
              icon={<PlayCircleOutlined />}
              onClick={() => onResume(record)}
            />
          </Tooltip>
          <Tooltip title="错误日志">
            <Button
              type="link"
              size="small"
              icon={<FileTextOutlined />}
              disabled={record.errorCount === 0 && record.status !== 'FAILED'}
              onClick={() => onViewErrorLog(record.id)}
            />
          </Tooltip>
          <Tooltip title="删除">
            <Button
              type="link"
              size="small"
              danger
              icon={<DeleteOutlined />}
              onClick={() => handleDelete(record.id)}
            />
          </Tooltip>
        </Space>
      ),
    },
  ];

  // 统计信息
  const totalTasks = tasks.length;
  const completedTasks = tasks.filter((t) => t.status === 'COMPLETED').length;
  const failedTasks = tasks.filter((t) => t.status === 'FAILED').length;
  const totalLoaded = tasks.reduce((sum, t) => sum + (t.loadedRows || 0), 0);
  const totalTriples = tasks.reduce((sum, t) => sum + (t.generatedTriples || 0), 0);

  return (
    <Spin spinning={loading}>
      <Row gutter={16} style={{ marginBottom: 16 }}>
        <Col span={4}>
          <Card size="small">
            <Statistic title="总任务" value={totalTasks} />
          </Card>
        </Col>
        <Col span={5}>
          <Card size="small">
            <Statistic
              title="已完成"
              value={completedTasks}
              valueStyle={{ color: '#52c41a' }}
            />
          </Card>
        </Col>
        <Col span={5}>
          <Card size="small">
            <Statistic
              title="失败"
              value={failedTasks}
              valueStyle={{ color: failedTasks > 0 ? '#ff4d4f' : undefined }}
            />
          </Card>
        </Col>
        <Col span={5}>
          <Card size="small">
            <Statistic title="总加载数据" value={totalLoaded.toLocaleString()} />
          </Card>
        </Col>
        <Col span={5}>
          <Card size="small">
            <Statistic title="总三元组" value={totalTriples.toLocaleString()} />
          </Card>
        </Col>
      </Row>

      <Table
        columns={columns}
        dataSource={tasks}
        rowKey="id"
        pagination={{ pageSize: 10, showTotal: (total) => `共 ${total} 条记录` }}
        size="middle"
        scroll={{ x: 1200 }}
      />
    </Spin>
  );
};

export default TaskHistory;
