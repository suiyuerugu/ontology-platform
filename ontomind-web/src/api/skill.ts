import client from './client';
import type {
  Skill,
  CreateSkillRequest,
  ExecuteSkillRequest,
  ExecuteSkillResult,
  PageResult,
  ApiResponse,
} from '@/types';

/**
 * Skill 管理 API
 */

/** 获取 Skill 列表 */
export async function getSkillList(params: {
  page?: number;
  size?: number;
  keyword?: string;
  status?: string;
}): Promise<PageResult<Skill>> {
  const res = await client.get<ApiResponse<PageResult<Skill>>>('/skills', { params });
  return res.data;
}

/** 获取 Skill 详情 */
export async function getSkill(id: string): Promise<Skill> {
  const res = await client.get<ApiResponse<Skill>>(`/skills/${id}`);
  return res.data;
}

/** 创建 Skill */
export async function createSkill(data: CreateSkillRequest): Promise<Skill> {
  const res = await client.post<ApiResponse<Skill>>('/skills', data);
  return res.data;
}

/** 更新 Skill */
export async function updateSkill(id: string, data: Partial<CreateSkillRequest>): Promise<Skill> {
  const res = await client.put<ApiResponse<Skill>>(`/skills/${id}`, data);
  return res.data;
}

/** 删除 Skill */
export async function deleteSkill(id: string): Promise<void> {
  await client.delete(`/skills/${id}`);
}

/** 执行 Skill */
export async function executeSkill(data: ExecuteSkillRequest): Promise<ExecuteSkillResult> {
  const res = await client.post<ApiResponse<ExecuteSkillResult>>('/skills/execute', data);
  return res.data;
}

/** 获取 Skill 执行结果（用于轮询） */
export async function getExecutionResult(executionId: string): Promise<ExecuteSkillResult> {
  const res = await client.get<ApiResponse<ExecuteSkillResult>>(`/skills/executions/${executionId}`);
  return res.data;
}
