/** API 统一响应 */
export interface Result<T> {
  code: number;
  message: string;
  data: T;
  timestamp: string;
}

/** 兼容别名 */
export type ApiResponse<T> = Result<T>;

/** 分页结果 */
export interface PageResult<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

/** 数据源 */
export interface DataSource {
  id: string;
  tenantId: string;
  name: string;
  type: 'jdbc' | 'rest' | 'file' | 'mq';
  configJson: string;
  status: 'connected' | 'disconnected' | 'error';
  lastConnectedAt?: string;
  createdAt: string;
  updatedAt: string;
}

/** 本体 */
export interface Ontology {
  id: string;
  tenantId: string;
  name: string;
  description: string;
  version: string;
  versionName?: string;
  industryOntology: 'fibo' | 'iof' | 'custom' | 'none';
  status: 'draft' | 'active' | 'deprecated';
  classCount: number;
  propertyCount: number;
  ttlPath?: string;
  ttlContent?: string;
  extractedAt?: string;
  instantiated?: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface CreateOntologyRequest {
  name: string;
  description?: string;
  industryOntology?: 'fibo' | 'iof' | 'custom' | 'none';
}

/** 对象类型 */
export interface ObjectType {
  id: string;
  ontologyId: string;
  iri: string;
  label: string;
  parentIri?: string;
  description?: string;
  properties?: ObjectProperty[];
  propertiesJson?: string;
  positionJson?: string;
  createdAt: string;
}

export interface CreateObjectTypeRequest {
  ontologyId: string;
  iri: string;
  label: string;
  parentIri?: string;
  description?: string;
}

/** 对象属性 */
export interface ObjectProperty {
  iri: string;
  label: string;
  dataType: string;
  description?: string;
}

/** 链接类型 */
export interface LinkType {
  id: string;
  ontologyId: string;
  iri: string;
  label: string;
  sourceType?: string;
  targetType?: string;
  description?: string;
  createdAt: string;
}

export interface CreateLinkTypeRequest {
  ontologyId: string;
  iri: string;
  label: string;
  sourceType?: string;
  targetType?: string;
  description?: string;
}

/** 本体提取结果（LLM 从 Markdown 提取） */
export interface OntologyExtractionResult {
  name: string;
  description: string;
  classes: ExtractedClass[];
  objectProperties: ExtractedProperty[];
  dataProperties: ExtractedProperty[];
  rules: ExtractedRule[];
  ttlContent: string;
}

export interface ExtractedClass {
  iri: string;
  label: string;
  parentIri?: string;
  description?: string;
}

export interface ExtractedProperty {
  iri: string;
  label: string;
  domain?: string;
  range?: string;
  description?: string;
}

export interface ExtractedRule {
  name: string;
  condition: string;
  action: string;
  swrlRule?: string;
  involvedClasses?: string[];
  involvedDataProperties?: string[];
  description?: string;
}

/** SPARQL 查询结果 */
export interface SparqlQueryResult {
  variables: string[];
  bindings: Record<string, { type: string; value: string }>[];
}

/** 验证报告 */
export interface ValidationReport {
  valid: boolean;
  errors: ValidationIssue[];
  warnings: ValidationIssue[];
}

export interface ValidationIssue {
  type: string;
  message: string;
  source?: string;
}

/** 模型供应商 */
export interface ModelProvider {
  id: string;
  name: string;
  type: 'deepseek' | 'qwen' | 'openai' | 'zhipu' | 'custom';
  apiUrl: string;
  apiKey: string;
  status: 'active' | 'inactive';
  models: ModelConfig[];
  createdAt: string;
  updatedAt: string;
}

export interface CreateModelProviderRequest {
  name: string;
  type: 'deepseek' | 'qwen' | 'openai' | 'zhipu' | 'custom';
  apiUrl: string;
  apiKey: string;
}

/** 模型配置 */
export interface ModelConfig {
  id: string;
  providerId: string;
  modelId: string;
  name: string;
  maxTokens: number;
  temperature: number;
  capabilities: string; // JSON 字符串数组，如 '["ontology_extraction","chat"]'
  createdAt: string;
}

export interface CreateModelConfigRequest {
  providerId: string;
  modelId: string;
  name: string;
  maxTokens?: number;
  temperature?: number;
  capabilities?: string; // JSON 字符串数组
}

/** 业务规则 */
export interface BusinessRule {
  id: string;
  ontologyId: string;
  name: string;
  type: 'condition' | 'event' | 'temporal' | 'composite';
  priority: 'critical' | 'high' | 'medium' | 'low';
  conditionJson: string;
  actionJson: string;
  source?: string;
  confidence: number;
  status: 'draft' | 'active' | 'deprecated';
  createdAt: string;
  updatedAt: string;
}

export interface CreateRuleRequest {
  ontologyId: string;
  name: string;
  type: 'condition' | 'event' | 'temporal' | 'composite';
  priority: 'critical' | 'high' | 'medium' | 'low';
  conditionJson: string;
  actionJson: string;
  source?: string;
  confidence?: number;
}

/** Skill */
export interface Skill {
  id: string;
  ontologyId: string;
  name: string;
  description: string;
  version: string;
  executionMode: 'ai_agent' | 'api_call' | 'human';
  status: 'draft' | 'active' | 'deprecated';
  createdAt: string;
}

/** 构建任务 */
export interface BuildTask {
  id: string;
  ontologyId: string;
  name: string;
  status: 'pending' | 'running' | 'completed' | 'failed' | 'cancelled';
  progressJson: string;
  sourcesJson: string;
  estimatedMinutes: number;
  startedAt?: string;
  completedAt?: string;
  createdAt: string;
}

/** 表信息 */
export interface TableInfo {
  tableName: string;
  columns?: Array<{ name: string; type: string; nullable?: boolean; comment?: string }>;
  primaryKey?: string[];
  foreignKeys?: Array<{ column: string; targetTable: string; targetColumn: string }>;
}

/** 表数据 */
export interface TableData {
  rows: Record<string, any>[];
  total: number;
  columns: string[];
}

/** 用户信息 */
export interface User {
  id: string;
  username: string;
  email?: string;
  role: string;
  tenantId?: string;
  status: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface CreateUserRequest {
  username: string;
  password: string;
  email?: string;
  role: string;
  tenantId?: string;
}

export interface UpdateUserRequest {
  email?: string;
  role?: string;
  status?: string;
  tenantId?: string;
}

export interface ResetPasswordRequest {
  newPassword: string;
}
