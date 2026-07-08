import client from './client';

export interface ApiServiceConfig {
  id: string;
  tenantId?: string;
  name: string;
  ontologyId?: string;
  ontologyName?: string;
  baseUrl: string;
  apiType: 'sparql' | 'rest' | 'graphql';
  enabled: boolean;
  maxQueryLimit: number;
  timeout: number;
  authEnabled: boolean;
  authToken?: string;
  description?: string;
  createdAt: string;
  updatedAt?: string;
}

/** 获取所有 API 服务配置 */
export async function getApiServiceConfigs(): Promise<ApiServiceConfig[]> {
  const res = await client.get<any>('/api-service-configs');
  return res.data;
}

/** 创建 API 服务配置 */
export async function createApiServiceConfig(data: Partial<ApiServiceConfig>): Promise<ApiServiceConfig> {
  const res = await client.post<any>('/api-service-configs', data);
  return res.data;
}

/** 更新 API 服务配置 */
export async function updateApiServiceConfig(id: string, data: Partial<ApiServiceConfig>): Promise<ApiServiceConfig> {
  const res = await client.put<any>(`/api-service-configs/${id}`, data);
  return res.data;
}

/** 删除 API 服务配置 */
export async function deleteApiServiceConfig(id: string): Promise<void> {
  await client.delete(`/api-service-configs/${id}`);
}
