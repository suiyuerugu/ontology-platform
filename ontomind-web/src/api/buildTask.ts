import client from './client';
import type {
  BuildTask,
  CreateBuildTaskRequest,
  PageResult,
  ValidationReport,
  ApiResponse,
} from '@/types';

/**
 * 构建任务 API
 */

/** 获取构建任务列表 */
export async function getBuildTaskList(params: {
  page?: number;
  size?: number;
  keyword?: string;
  status?: string;
}): Promise<PageResult<BuildTask>> {
  const res = await client.get<ApiResponse<PageResult<BuildTask>>>('/build-tasks', { params });
  return res.data;
}

/** 获取构建任务详情 */
export async function getBuildTask(id: string): Promise<BuildTask> {
  const res = await client.get<ApiResponse<BuildTask>>(`/build-tasks/${id}`);
  return res.data;
}

/** 创建构建任务 */
export async function createBuildTask(data: CreateBuildTaskRequest): Promise<BuildTask> {
  const res = await client.post<ApiResponse<BuildTask>>('/build-tasks', data);
  return res.data;
}

/** 获取构建进度（SSE 或轮询） */
export async function getBuildProgress(id: string): Promise<BuildTask> {
  const res = await client.get<ApiResponse<BuildTask>>(`/build-tasks/${id}/progress`);
  return res.data;
}

/** 取消构建任务 */
export async function cancelBuildTask(id: string): Promise<void> {
  await client.post(`/build-tasks/${id}/cancel`);
}

/** 获取构建报告 */
export async function getBuildReport(id: string): Promise<ValidationReport> {
  const res = await client.get<ApiResponse<ValidationReport>>(`/build-tasks/${id}/report`);
  return res.data;
}
