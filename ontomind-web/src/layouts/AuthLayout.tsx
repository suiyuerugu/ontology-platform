import { Outlet } from 'react-router-dom';
import { Layout } from 'antd';

/**
 * 认证布局组件
 * 用于登录/注册页面，居中展示
 */
export default function AuthLayout() {
  return (
    <Layout
      style={{
        minHeight: '100vh',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        background: 'linear-gradient(135deg, #667eea 0%, #764ba2 100%)',
      }}
    >
      <Outlet />
    </Layout>
  );
}
