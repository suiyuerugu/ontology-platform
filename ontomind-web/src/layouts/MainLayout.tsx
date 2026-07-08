import React, { useState } from 'react';
import { Layout, Menu, theme } from 'antd';
import {
  DashboardOutlined,
  DatabaseOutlined,
  ApartmentOutlined,
  LogoutOutlined,
  FileOutlined,
  SettingFilled,
  ApiOutlined,
  MessageOutlined,
  ThunderboltOutlined,
  SearchOutlined,
  BulbOutlined,
  TeamOutlined,
  ControlOutlined,
  CloudServerOutlined,
  ClusterOutlined,
  AppstoreOutlined,
} from '@ant-design/icons';
import { Outlet, useLocation, useNavigate } from 'react-router-dom';
import { removeToken } from '@/utils/auth';

const { Sider, Content } = Layout;

const menuItems = [
  { key: '/dashboard', icon: <DashboardOutlined />, label: '快速指引' },
  {
    key: 'data-integration',
    icon: <ClusterOutlined />,
    label: '业务数据集成',
    children: [
      { key: '/datasource', icon: <DatabaseOutlined />, label: '结构化数据管理' },
      { key: '/unstructured-data', icon: <FileOutlined />, label: '非结构化数据管理' },
    ],
  },
  { key: '/ontology', icon: <ApartmentOutlined />, label: '本体模型管理' },
  {
    key: 'ontology-instantiation',
    icon: <ThunderboltOutlined />,
    label: '本体实例化',
    children: [
      { key: '/instantiation', icon: <ThunderboltOutlined />, label: '本体实例化管理' },
      { key: '/instantiation/data-browser', icon: <SearchOutlined />, label: '本体知识库管理' },
    ],
  },
  {
    key: 'ontology-app-service',
    icon: <AppstoreOutlined />,
    label: '本体应用服务',
    children: [
      { key: '/ontology-app/api-service', icon: <ApiOutlined />, label: '本体API应用' },
      { key: '/ontology-app/knowledge-service', icon: <MessageOutlined />, label: '本体知识服务' },
      { key: '/ontology-agent', icon: <BulbOutlined />, label: '本体智能体' },
    ],
  },
  {
    key: 'system-management',
    icon: <ControlOutlined />,
    label: '系统管理',
    children: [
      { key: '/model-management', icon: <SettingFilled />, label: '模型管理' },
      { key: '/system/users', icon: <TeamOutlined />, label: '用户管理' },
      { key: '/system/backup', icon: <CloudServerOutlined />, label: '备份管理' },
      { key: 'logout', icon: <LogoutOutlined />, label: '退出登录' },
    ],
  },
];

const MainLayout: React.FC = () => {
  const [collapsed, setCollapsed] = useState(false);
  const location = useLocation();
  const navigate = useNavigate();
  const {
    token: { colorBgContainer, borderRadiusLG },
  } = theme.useToken();

  const handleLogout = () => {
    removeToken();
    navigate('/login');
  };

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider collapsible collapsed={collapsed} onCollapse={setCollapsed}>
        <div style={{ height: 64, display: 'flex', alignItems: 'center', justifyContent: 'center', borderBottom: '1px solid rgba(255,255,255,0.1)' }}>
          <span style={{ color: '#fff', fontSize: collapsed ? 14 : 18, fontWeight: 700, whiteSpace: 'nowrap' }}>
            {collapsed ? 'O' : 'Ontology'}
          </span>
        </div>
        <Menu
          theme="dark"
          mode="inline"
          selectedKeys={[location.pathname]}
          defaultOpenKeys={['data-integration', 'ontology-instantiation', 'ontology-app-service', 'system-management']}
          items={menuItems}
          onClick={({ key }) => {
            if (key === 'logout') {
              handleLogout();
            } else {
              navigate(key);
            }
          }}
          style={{ borderInlineEnd: 0 }}
        />
      </Sider>
      <Layout>
        <Content style={{ margin: 24, padding: 24, background: colorBgContainer, borderRadius: borderRadiusLG, overflow: 'auto', minHeight: 280 }}>
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  );
};

export default MainLayout;
