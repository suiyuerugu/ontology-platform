import client from './client';
import type { NLQueryRequest, NLQueryResponse, QueryResult, ApiResponse } from '@/types';

/**
 * 查询 API
 */

/** 执行 SPARQL 查询 */
export async function sparqlQuery(query: string): Promise<QueryResult> {
  const res = await client.post<ApiResponse<QueryResult>>('/query/sparql', { query });
  return res.data;
}

/** 自然语言查询 */
export async function nlQuery(data: NLQueryRequest): Promise<NLQueryResponse> {
  const res = await client.post<ApiResponse<NLQueryResponse>>('/query/nl', data);
  return res.data;
}

/** 获取查询历史 */
export async function getQueryHistory(params: {
  page?: number;
  size?: number;
}): Promise<{ records: NLQueryResponse[]; total: number }> {
  const res = await client.get<ApiResponse<{ records: NLQueryResponse[]; total: number }>>('/query/history', { params });
  return res.data;
}
