import client from './client';
import { getToken } from '@/utils/auth';

/**
 * 本体实例化 API
 */

/** 创建实例化任务 */
export async function createTask(data: {
  name: string;
  ontologyId: string;
  datasourceId: string;
  description?: string;
  version?: string;
  loadMode?: string;
}): Promise<any> {
  const res: any = await client.post('/instantiation/tasks', data);
  return res.data;
}

/** 获取任务详情 */
export async function getTask(id: string): Promise<any> {
  const res: any = await client.get(`/instantiation/tasks/${id}`);
  return res.data;
}

/** 获取任务列表 */
export async function listTasks(tenantId: string = 'default'): Promise<any[]> {
  const res: any = await client.get('/instantiation/tasks', { params: { tenantId } });
  return res.data || [];
}

/** 更新任务 */
export async function updateTask(id: string, data: any): Promise<any> {
  const res: any = await client.put(`/instantiation/tasks/${id}`, data);
  return res.data;
}

/** 删除任务 */
export async function deleteTask(id: string): Promise<void> {
  await client.delete(`/instantiation/tasks/${id}`);
}

/** 获取数据源信息（表列表、行数等） */
export async function getDataSourceInfo(datasourceId: string): Promise<any> {
  const res: any = await client.get(`/instantiation/datasource/${datasourceId}/info`);
  return res.data;
}

/** 大模型自动推荐 表→类 映射（旧接口，同步） */
export async function suggestTableClassMapping(
  datasourceId: string,
  ontologyId: string,
): Promise<any[]> {
  const res: any = await client.post('/instantiation/suggest-table-class-mapping', null, {
    params: { datasourceId, ontologyId },
  });
  return res.data || [];
}

/** 获取表→类映射默认提示词 */
export async function getTableClassMappingPrompt(datasourceId: string, ontologyId: string): Promise<{
  prompt: string;
}> {
  const res: any = await client.get('/instantiation/suggest-table-class-mapping/prompt', {
    params: { datasourceId, ontologyId },
  });
  return res.data;
}

/** 创建表→类映射 SSE 流式连接 */
export function createTableClassMappingSSE(
  datasourceId: string,
  ontologyId: string,
  params: { providerId?: string; modelId?: string; customPrompt?: string; userPrompt?: string },
  handlers: {
    onEvent: (event: string, data: any) => void;
    onError: (error: any) => void;
    onComplete: () => void;
  },
): { close: () => void } {
  const abortController = new AbortController();
  const baseUrl = '/ontomind/api/v1';
  const query = new URLSearchParams({ datasourceId, ontologyId });
  if (params.providerId) query.append('providerId', params.providerId);
  if (params.modelId) query.append('modelId', params.modelId);
  const url = `${baseUrl}/instantiation/suggest-table-class-mapping-stream?${query.toString()}`;
  const bodyParts: Record<string, string> = {};
  if (params.customPrompt) bodyParts.customPrompt = params.customPrompt;
  if (params.userPrompt) bodyParts.userPrompt = params.userPrompt;
  const body = Object.keys(bodyParts).length > 0 ? JSON.stringify(bodyParts) : undefined;

  fetch(url, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${getToken()}`,
      Accept: 'text/event-stream',
      ...(body ? { 'Content-Type': 'application/json' } : {}),
    },
    body,
    signal: abortController.signal,
  }).then(async (response) => {
    if (!response.ok) {
      handlers.onError(new Error(`HTTP ${response.status}`));
      return;
    }
    const reader = response.body!.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    let eventName = '';
    let dataLines: string[] = [];
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split('\n');
      buffer = lines.pop() || '';
      for (const line of lines) {
        if (line.startsWith('event:')) {
          eventName = line.substring(6).trim();
        } else if (line.startsWith('data:')) {
          dataLines.push(line.substring(5).trim());
        } else if (line === '' && dataLines.length > 0) {
          const dataStr = dataLines.join('\n');
          try {
            handlers.onEvent(eventName, JSON.parse(dataStr));
          } catch {
            handlers.onEvent(eventName, dataStr);
          }
          eventName = '';
          dataLines = [];
        }
      }
    }
    // 流结束时，处理缓冲区中剩余的数据
    if (dataLines.length > 0) {
      const dataStr = dataLines.join('\n');
      try {
        handlers.onEvent(eventName, JSON.parse(dataStr));
      } catch {
        handlers.onEvent(eventName, dataStr);
      }
    }
    handlers.onComplete();
  }).catch((e: any) => {
    if (e.name !== 'AbortError') {
      handlers.onError(e);
    }
  });

  return {
    close: () => abortController.abort(),
  };
}

/** 保存表→类映射 */
export async function saveTableClassMapping(
  taskId: string,
  mappings: Array<{ tableName: string; classIri: string; classLabel: string }>,
): Promise<any> {
  const res: any = await client.post(`/instantiation/tasks/${taskId}/table-class-mapping`, mappings);
  return res.data;
}

/** 大模型自动推荐 字段→属性 映射 */
export async function suggestFieldPropertyMapping(taskId: string): Promise<any[]> {
  const res: any = await client.post(`/instantiation/tasks/${taskId}/suggest-field-mapping`);
  return res.data || [];
}

/** 获取字段→属性映射默认提示词 */
export async function getFieldMappingPrompt(taskId: string): Promise<{
  systemPrompt: string;
  userPromptPreview: string;
  totalTables: number;
}> {
  const res: any = await client.get(`/instantiation/tasks/${taskId}/suggest-field-mapping/prompt`);
  return res.data;
}

/** 创建字段→属性映射 SSE 流式连接 */
export function createFieldMappingSSE(
  taskId: string,
  params: { providerId?: string; modelId?: string; systemPrompt?: string },
  handlers: {
    onEvent: (event: string, data: any) => void;
    onError: (error: any) => void;
    onComplete: () => void;
  },
): { close: () => void } {
  const abortController = new AbortController();
  const baseUrl = '/ontomind/api/v1';
  const query = new URLSearchParams();
  if (params.providerId) query.append('providerId', params.providerId);
  if (params.modelId) query.append('modelId', params.modelId);
  if (params.systemPrompt) query.append('systemPrompt', params.systemPrompt);
  const url = `${baseUrl}/instantiation/tasks/${taskId}/suggest-field-mapping-stream?${query.toString()}`;

  fetch(url, {
    headers: {
      Authorization: `Bearer ${getToken()}`,
      Accept: 'text/event-stream',
    },
    signal: abortController.signal,
  }).then(async (response) => {
    if (!response.ok) {
      handlers.onError(new Error(`HTTP ${response.status}`));
      return;
    }
    const reader = response.body!.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    let eventName = '';
    let dataLines: string[] = [];
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split('\n');
      buffer = lines.pop() || '';
      for (const line of lines) {
        if (line.startsWith('event:')) {
          eventName = line.substring(6).trim();
        } else if (line.startsWith('data:')) {
          dataLines.push(line.substring(5).trim());
        } else if (line === '' && dataLines.length > 0) {
          const dataStr = dataLines.join('\n');
          try {
            handlers.onEvent(eventName, JSON.parse(dataStr));
          } catch {
            handlers.onEvent(eventName, dataStr);
          }
          eventName = '';
          dataLines = [];
        }
      }
    }
    // 流结束时，处理缓冲区中剩余的数据
    if (dataLines.length > 0) {
      const dataStr = dataLines.join('\n');
      try {
        handlers.onEvent(eventName, JSON.parse(dataStr));
      } catch {
        handlers.onEvent(eventName, dataStr);
      }
    }
    handlers.onComplete();
  }).catch((e: any) => {
    if (e.name !== 'AbortError') {
      handlers.onError(e);
    }
  });

  return {
    close: () => abortController.abort(),
  };
}

/** 保存字段→属性映射 */
export async function saveFieldPropertyMapping(
  taskId: string,
  suggestions: any[],
): Promise<any> {
  const res: any = await client.post(`/instantiation/tasks/${taskId}/field-property-mapping`, suggestions);
  return res.data;
}

/** 加载已保存的字段映射 */
export async function loadFieldPropertyMapping(taskId: string): Promise<any[]> {
  const res: any = await client.get(`/instantiation/tasks/${taskId}/field-property-mapping`);
  return res.data || [];
}

/** 加载前预览 */
export async function previewLoad(taskId: string): Promise<any> {
  const res: any = await client.post(`/instantiation/tasks/${taskId}/preview`);
  return res.data;
}

/** 确认加载 */
export async function executeLoad(taskId: string, loadMode?: string): Promise<any> {
  const params: any = {};
  if (loadMode) params.loadMode = loadMode;
  const res: any = await client.post(`/instantiation/tasks/${taskId}/load`, null, { params });
  return res.data;
}

/** 执行推理验证 */
export async function executeReasoning(
  taskId: string,
  reasoningConfig?: { reasoningMode: string; onFailure: string },
): Promise<any> {
  const res: any = await client.post(`/instantiation/tasks/${taskId}/reason`, reasoningConfig);
  return res.data;
}

/** 回滚加载 */
export async function rollbackLoad(taskId: string): Promise<void> {
  await client.post(`/instantiation/tasks/${taskId}/rollback`);
}

/** 获取任务错误日志 */
export async function getErrorLog(taskId: string): Promise<any[]> {
  const res: any = await client.get(`/instantiation/tasks/${taskId}/errors`);
  return res.data || [];
}

/** 获取任务历史列表（含错误概要） */
export async function listTaskHistory(tenantId: string = 'default'): Promise<any[]> {
  const res: any = await client.get('/instantiation/task-history', { params: { tenantId } });
  return res.data || [];
}

/** 获取指定本体下已完成的实例化版本列表 */
export async function listCompletedVersions(ontologyId: string): Promise<any[]> {
  const res: any = await client.get('/instantiation/versions', { params: { ontologyId } });
  return res.data || [];
}

/** 获取下一个版本号 */
export async function getNextVersion(ontologyId: string): Promise<{ nextVersion: string }> {
  const res: any = await client.get('/instantiation/next-version', { params: { ontologyId } });
  return res.data;
}
