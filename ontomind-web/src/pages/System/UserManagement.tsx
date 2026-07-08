import React, { useState, useEffect, useCallback } from 'react';
import {
  Table, Button, Input, Space, Modal, Form, Select, Tag, message, Popconfirm, Tooltip,
} from 'antd';
import {
  PlusOutlined, SearchOutlined, ReloadOutlined, KeyOutlined,
} from '@ant-design/icons';
import { getUsers, createUser, updateUser, deleteUser, resetPassword } from '@/api/user';
import type { User, CreateUserRequest, UpdateUserRequest } from '@/types';

const ROLE_OPTIONS = [
  { value: 'admin', label: '管理员' },
  { value: 'data_engineer', label: '数据工程师' },
  { value: 'business_analyst', label: '业务分析师' },
  { value: 'domain_expert', label: '领域专家' },
  { value: 'viewer', label: '只读查看者' },
];

const STATUS_MAP: Record<string, { color: string; text: string }> = {
  active: { color: 'green', text: '正常' },
  disabled: { color: 'red', text: '禁用' },
  locked: { color: 'orange', text: '锁定' },
};

const UserManagement: React.FC = () => {
  const [users, setUsers] = useState<User[]>([]);
  const [loading, setLoading] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [pagination, setPagination] = useState({ current: 1, pageSize: 10, total: 0 });
  const [modalVisible, setModalVisible] = useState(false);
  const [editingUser, setEditingUser] = useState<User | null>(null);
  const [resetPwdVisible, setResetPwdVisible] = useState(false);
  const [resetPwdUser, setResetPwdUser] = useState<User | null>(null);
  const [form] = Form.useForm();
  const [resetPwdForm] = Form.useForm();

  const pageSizeRef = React.useRef(pagination.pageSize);

  const fetchData = useCallback(async (page: number, size: number) => {
    setLoading(true);
    try {
      const result = await getUsers({
        keyword: keyword || undefined,
        page: page,
        size,
        sortBy: 'createdAt',
        sortDir: 'desc',
      });
      setUsers(result.content);
      setPagination({ current: result.number + 1, pageSize: result.size, total: result.totalElements });
    } catch {
      // 错误已在拦截器中处理
    } finally {
      setLoading(false);
    }
  }, [keyword]);

  useEffect(() => {
    fetchData(0, pageSizeRef.current);
  }, [fetchData]);

  const handleSearch = () => {
    setPagination((prev) => ({ ...prev, current: 1 }));
    fetchData(0, pagination.pageSize);
  };

  const handleTableChange = (pag: any) => {
    fetchData(pag.current - 1, pag.pageSize);
  };

  const handleAdd = () => {
    setEditingUser(null);
    form.resetFields();
    setModalVisible(true);
  };

  const handleEdit = (record: User) => {
    setEditingUser(record);
    form.setFieldsValue({
      username: record.username,
      email: record.email,
      role: record.role,
      status: record.status,
    });
    setModalVisible(true);
  };

  const handleModalOk = async () => {
    try {
      const values = await form.validateFields();
      if (editingUser) {
        const updateData: UpdateUserRequest = {
          email: values.email,
          role: values.role,
          status: values.status,
        };
        await updateUser(editingUser.id, updateData);
        message.success('用户更新成功');
      } else {
        const createData: CreateUserRequest = {
          username: values.username,
          password: values.password,
          email: values.email,
          role: values.role,
        };
        await createUser(createData);
        message.success('用户创建成功');
      }
      setModalVisible(false);
      fetchData(0, pagination.pageSize);
    } catch {
      // 表单验证失败
    }
  };

  const handleDelete = async (id: string) => {
    try {
      await deleteUser(id);
      message.success('用户删除成功');
      fetchData(pagination.current - 1, pagination.pageSize);
    } catch {
      // 错误已在拦截器中处理
    }
  };

  const handleResetPwd = (record: User) => {
    setResetPwdUser(record);
    resetPwdForm.resetFields();
    setResetPwdVisible(true);
  };

  const handleResetPwdOk = async () => {
    try {
      const values = await resetPwdForm.validateFields();
      await resetPassword(resetPwdUser!.id, values.newPassword);
      message.success('密码重置成功');
      setResetPwdVisible(false);
    } catch {
      // 表单验证失败
    }
  };

  const columns = [
    {
      title: '用户名',
      dataIndex: 'username',
      key: 'username',
      width: 140,
    },
    {
      title: '邮箱',
      dataIndex: 'email',
      key: 'email',
      width: 200,
      render: (v: string) => v || '-',
    },
    {
      title: '角色',
      dataIndex: 'role',
      key: 'role',
      width: 120,
      render: (v: string) => {
        const option = ROLE_OPTIONS.find((o) => o.value === v);
        return option?.label || v;
      },
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 80,
      render: (v: string) => {
        const s = STATUS_MAP[v] || { color: 'default', text: v };
        return <Tag color={s.color}>{s.text}</Tag>;
      },
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 180,
      render: (v: string) => (v ? new Date(v).toLocaleString() : '-'),
    },
    {
      title: '操作',
      key: 'action',
      width: 220,
      render: (_: any, record: User) => (
        <Space size="small">
          <Tooltip title="编辑">
            <Button type="link" size="small" onClick={() => handleEdit(record)}>
              编辑
            </Button>
          </Tooltip>
          <Tooltip title="重置密码">
            <Button type="link" size="small" icon={<KeyOutlined />} onClick={() => handleResetPwd(record)}>
              重置密码
            </Button>
          </Tooltip>
          <Popconfirm
            title="确定删除此用户？"
            onConfirm={() => handleDelete(record.id)}
            okText="确定"
            cancelText="取消"
          >
            <Button type="link" size="small" danger>
              删除
            </Button>
          </Popconfirm>
        </Space>
      ),
    },
  ];

  return (
    <div>
      <div style={{ marginBottom: 16, display: 'flex', justifyContent: 'space-between' }}>
        <Space>
          <Input
            placeholder="搜索用户名/邮箱"
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            onPressEnter={handleSearch}
            style={{ width: 240 }}
            prefix={<SearchOutlined />}
            allowClear
          />
          <Button type="primary" icon={<SearchOutlined />} onClick={handleSearch}>
            搜索
          </Button>
          <Button icon={<ReloadOutlined />} onClick={() => { setKeyword(''); setPagination((p) => ({ ...p, current: 1 })); fetchData(0, pagination.pageSize); }}>
            重置
          </Button>
        </Space>
        <Button type="primary" icon={<PlusOutlined />} onClick={handleAdd}>
          新增用户
        </Button>
      </div>

      <Table
        rowKey="id"
        columns={columns}
        dataSource={users}
        loading={loading}
        pagination={{
          ...pagination,
          showSizeChanger: true,
          showTotal: (total) => `共 ${total} 条`,
        }}
        onChange={handleTableChange}
      />

      {/* 新增/编辑用户弹窗 */}
      <Modal
        title={editingUser ? '编辑用户' : '新增用户'}
        open={modalVisible}
        onOk={handleModalOk}
        onCancel={() => setModalVisible(false)}
        destroyOnClose
      >
        <Form form={form} layout="vertical" preserve={false}>
          <Form.Item name="username" label="用户名" rules={[{ required: true, message: '请输入用户名' }, { min: 2, max: 50, message: '用户名长度为2-50个字符' }]}>
            <Input disabled={!!editingUser} placeholder="请输入用户名" />
          </Form.Item>
          {!editingUser && (
            <Form.Item name="password" label="密码" rules={[{ required: true, message: '请输入密码' }, { min: 6, message: '密码至少6个字符' }]}>
              <Input.Password placeholder="请输入密码" />
            </Form.Item>
          )}
          <Form.Item name="email" label="邮箱" rules={[{ type: 'email', message: '邮箱格式不正确' }]}>
            <Input placeholder="请输入邮箱" />
          </Form.Item>
          <Form.Item name="role" label="角色" rules={[{ required: true, message: '请选择角色' }]}>
            <Select options={ROLE_OPTIONS} placeholder="请选择角色" />
          </Form.Item>
          {editingUser && (
            <Form.Item name="status" label="状态">
              <Select
                options={[
                  { value: 'active', label: '正常' },
                  { value: 'disabled', label: '禁用' },
                  { value: 'locked', label: '锁定' },
                ]}
                placeholder="请选择状态"
              />
            </Form.Item>
          )}
        </Form>
      </Modal>

      {/* 重置密码弹窗 */}
      <Modal
        title={`重置密码 - ${resetPwdUser?.username || ''}`}
        open={resetPwdVisible}
        onOk={handleResetPwdOk}
        onCancel={() => setResetPwdVisible(false)}
        destroyOnClose
      >
        <Form form={resetPwdForm} layout="vertical" preserve={false}>
          <Form.Item name="newPassword" label="新密码" rules={[{ required: true, message: '请输入新密码' }, { min: 6, message: '密码至少6个字符' }]}>
            <Input.Password placeholder="请输入新密码" />
          </Form.Item>
          <Form.Item name="confirmPassword" label="确认密码" dependencies={['newPassword']} rules={[
            { required: true, message: '请确认密码' },
            ({ getFieldValue }) => ({
              validator(_, value) {
                if (!value || getFieldValue('newPassword') === value) {
                  return Promise.resolve();
                }
                return Promise.reject(new Error('两次密码不一致'));
              },
            }),
          ]}>
            <Input.Password placeholder="请再次输入新密码" />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
};

export default UserManagement;
