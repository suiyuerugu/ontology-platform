import client from './client';
import type { LoginRequest, LoginResponse, RegisterRequest, UserInfo, ApiResponse } from '@/types';

/**
 * 认证相关 API
 */

/** 用户登录 */
export async function login(data: LoginRequest): Promise<LoginResponse> {
  const res = await client.post<ApiResponse<LoginResponse>>('/auth/login', data);
  return res.data;
}

/** 用户注册 */
export async function register(data: RegisterRequest): Promise<void> {
  await client.post<ApiResponse>('/auth/register', data);
}

/** 获取当前用户信息 */
export async function getCurrentUser(): Promise<UserInfo> {
  const res = await client.get<ApiResponse<UserInfo>>('/auth/me');
  return res.data;
}

/** 刷新 Token */
export async function refreshToken(token: string): Promise<LoginResponse> {
  const res = await client.post<ApiResponse<LoginResponse>>('/auth/refresh', { refreshToken: token });
  return res.data;
}

/** 修改密码 */
export async function changePassword(oldPassword: string, newPassword: string): Promise<void> {
  await client.put<ApiResponse>('/auth/password', { oldPassword, newPassword });
}
