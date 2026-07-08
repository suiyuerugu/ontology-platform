import React, { useState, useEffect } from 'react';
import { Modal, Table, Tag, Space, Button, Empty, Spin, Typography, Descriptions } from 'antd';
import { DownloadOutlined, ReloadOutlined } from '@ant-design/icons';
import { getErrorLog } from '@/api/instantiation';
import type { LoadError } from '@/types/instantiation';

const { Text } = Typography;

interface ErrorLogModalProps {
  visible: boolean;
  taskId: string;
  onClose: () => void;
}

const ErrorLogModal: React.FC<ErrorLogModalProps> = ({ visible, taskId, onClose }) => {
  const [errors, setErrors] = useState<LoadError[]>([]);
  const [loading, setLoading] = useState(false);
  const [selectedError, setSelectedError] = useState<LoadError | null>(null);

  useEffect(() => {
    if (visible && taskId) {
      fetchErrors();
    } else {
      setErrors([]);
      setSelectedError(null);
    }
  }, [visible, taskId]);

  const fetchErrors = async () => {
    setLoading(true);
    try {
      const data = await getErrorLog(taskId);
      setErrors(data || []);
    } catch {
      setErrors([]);
    }
    setLoading(false);
  };

  const handleExport = () => {
    if (errors.length === 0) return;
    const header = '行号\t表名\t列名\t错误类型\t错误详情\n';
    const rows = errors.map((e) =>
      `${e.rowIndex}\t${e.tableName}\t${e.columnName || '-'}\t${e.error}\t${e.detail || ''}`
    ).join('\n');
    const blob = new Blob(['\uFEFF' + header + rows], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `error_log_${taskId}.txt`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const columns = [
    {
      title: '行号',
      dataIndex: 'rowIndex',
      key: 'rowIndex',
      width: 80,
      render: (v: number) => <Text code>{v}</Text>,
    },
    {
      title: '表名',
      dataIndex: 'tableName',
      key: 'tableName',
      width: 160,
    },
    {
      title: '列名',
      dataIndex: 'columnName',
      key: 'columnName',
      width: 120,
      render: (v: string) => v || <Text type="secondary">-</Text>,
    },
    {
      title: '错误类型',
      dataIndex: 'error',
      key: 'error',
      width: 180,
      render: (v: string) => <Tag color="red">{v}</Tag>,
    },
    {
      title: '错误详情',
      dataIndex: 'detail',
      key: 'detail',
      ellipsis: true,
      render: (v: string) => <Text type="secondary">{v || '-'}</Text>,
    },
  ];

  return (
    <Modal
      title={
        <Space>
          <span>错误日志</span>
          {errors.length > 0 && <Tag color="red">{errors.length} 条错误</Tag>}
        </Space>
      }
      open={visible}
      onCancel={onClose}
      footer={null}
      width={900}
    >
      <Spin spinning={loading}>
        {errors.length === 0 && !loading ? (
          <Empty description="暂无错误记录" />
        ) : (
          <>
            <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between' }}>
              <Space>
                <Button size="small" icon={<ReloadOutlined />} onClick={fetchErrors}>
                  刷新
                </Button>
              </Space>
              <Button size="small" icon={<DownloadOutlined />} onClick={handleExport} disabled={errors.length === 0}>
                导出日志
              </Button>
            </div>
            <Table
              columns={columns}
              dataSource={errors}
              rowKey={(r, i) => `${r.rowIndex}_${i}`}
              pagination={{ pageSize: 10, showTotal: (total) => `共 ${total} 条` }}
              size="small"
              scroll={{ y: 400 }}
              onRow={(record) => ({
                onClick: () => setSelectedError(record),
                style: {
                  cursor: 'pointer',
                  background: selectedError === record ? '#e6f4ff' : undefined,
                },
              })}
            />
            {selectedError && (
              <Descriptions
                size="small"
                bordered
                column={1}
                style={{ marginTop: 12 }}
                title="错误详情"
              >
                <Descriptions.Item label="行号">{selectedError.rowIndex}</Descriptions.Item>
                <Descriptions.Item label="表名">{selectedError.tableName}</Descriptions.Item>
                <Descriptions.Item label="列名">{selectedError.columnName || '-'}</Descriptions.Item>
                <Descriptions.Item label="错误类型">
                  <Tag color="red">{selectedError.error}</Tag>
                </Descriptions.Item>
                <Descriptions.Item label="错误详情">{selectedError.detail || '-'}</Descriptions.Item>
              </Descriptions>
            )}
          </>
        )}
      </Spin>
    </Modal>
  );
};

export default ErrorLogModal;
