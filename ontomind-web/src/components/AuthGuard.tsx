import { Navigate } from 'react-router-dom';
import { isAuthenticated } from '@/utils/auth';

/**
 * 路由守卫组件
 * 包裹需要认证的路由，未登录时跳转到登录页
 */
export default function AuthGuard({ children }: { children: React.ReactNode }) {
  if (!isAuthenticated()) {
    return <Navigate to="/login" replace />;
  }

  return <>{children}</>;
}
