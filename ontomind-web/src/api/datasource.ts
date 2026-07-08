import client from './client';
import type {
  DataSource,
  CreateDataSourceRequest,
  PageResult,
  TableInfo,
  TableData,
  ApiResponse,
} from '@/types';

/**
 * 数据源管�?API
 */

/** 获取数据源列�?*/
export async function getDataSourceList(params: {
  page?: number;
  size?: number;
  keyword?: string;
  type?: string;
}): Promise<PageResult<DataSource>> {
  const res: any = await client.get('/datasources', { params });
  return res.data;
}

/** 获取数据源详�?*/
export async function getDataSource(id: string): Promise<DataSource> {
  const res: any = await client.get(`/datasources/${id}`);
  return res.data;
}

/** 创建数据�?*/
export async function createDataSource(data: CreateDataSourceRequest): Promise<DataSource> {
  const res: any = await client.post('/datasources', data);
  return res.data;
}

/** 更新数据�?*/
export async function updateDataSource(id: string, data: Partial<CreateDataSourceRequest>): Promise<DataSource> {
  const res: any = await client.put(`/datasources/${id}`, data);
  return res.data;
}

/** 删除数据�?*/
export async function deleteDataSource(id: string): Promise<void> {
  await client.delete(`/datasources/${id}`);
}

/** 测试数据源连�?*/
export async function testConnection(id: string): Promise<{ success: boolean; message: string }> {
  const res: any = await client.post(`/datasources/${id}/test-connection`);
  return res.data;
}

/** 发现数据源中的表 */
export async function discoverTables(id: string): Promise<TableInfo[]> {
  const res: any = await client.get(`/datasources/${id}/tables`);
  return res.data;
}

/** 查询表数�?*/
export async function queryTableData(id: string, tableName: string, page: number = 0, size: number = 10): Promise<TableData> {
  const res: any = await client.get(`/datasources/${id}/tables/${tableName}/data`, { params: { page, size } });
  return res.data;
}
