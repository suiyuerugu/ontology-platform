import client from './client';
import type { User, CreateUserRequest, UpdateUserRequest, ApiResponse, PageResult } from '@/types';

/**
 * 用户管理 API
 */

/** 获取用户列表 */
export async function getUsers(params: {
  keyword?: string;
  page?: number;
  size?: number;
  sortBy?: string;
  sortDir?: string;
}): Promise<PageResult<User>> {
  const res = await client.get<ApiResponse<PageResult<User>>>('/users', { params });
  return res.data;
}

/** 获取用户详情 */
export async function getUserById(id: string): Promise<User> {
  const res = await client.get<ApiResponse<User>>(`/users/${id}`);
  return res.data;
}

/** 创建用户 */
export async function createUser(data: CreateUserRequest): Promise<User> {
  const res = await client.post<ApiResponse<User>>('/users', data);
  return res.data;
}

/** 更新用户 */
export async function updateUser(id: string, data: UpdateUserRequest): Promise<User> {
  const res = await client.put<ApiResponse<User>>(`/users/${id}`, data);
  return res.data;
}

/** 删除用户 */
export async function deleteUser(id: string): Promise<void> {
  await client.delete(`/users/${id}`);
}

/** 重置密码 */
export async function resetPassword(id: string, newPassword: string): Promise<void> {
  await client.put(`/users/${id}/reset-password`, { newPassword });
}
