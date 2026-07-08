/**
 * 本体实例化相关类型定义
 */

/** 实例化任务 */
export interface InstantiationTask {
  id: string;
  tenantId: string;
  name: string;
  /** 本体实例化版本号，如 "1.0.0" */
  version: string;
  /** 加载模式: OVERWRITE(全量覆盖) / APPEND(增量追加) */
  loadMode: LoadMode;
  /** Jena TDB2 命名图名称 */
  jenaModelName: string;
  ontologyId: string;
  datasourceId: string;
  tableClassMapping: string;
  fieldPropertyMapping: string;
  reasoningConfig: string;
  previewInfo: string;
  resultInfo: string;
  errorLog: string;
  status: TaskStatus;
  currentStep: TaskStep;
  description: string;
  startedAt: string;
  completedAt: string;
  createdAt: string;
  updatedAt: string;
}

export type TaskStatus =
  | 'DRAFT'
  | 'MAPPING'
  | 'PREVIEWING'
  | 'LOADING'
  | 'REASONING'
  | 'COMPLETED'
  | 'FAILED'
  | 'ROLLED_BACK';

export type TaskStep =
  | 'DATA_SOURCE_SELECT'
  | 'DATA_MAPPING'
  | 'DATA_LOADING';

/** 加载模式 */
export type LoadMode = 'OVERWRITE' | 'APPEND';

/** 表→类映射项 */
export interface TableClassMapping {
  tableName: string;
  classIri: string;
  classLabel: string;
  confidence?: number;
  reason?: string;
}

/** 字段映射建议 */
export interface MappingSuggestion {
  tableName: string;
  classIri: string;
  classLabel: string;
  mappings: FieldMapping[];
}

/** 单个字段映射 */
export interface FieldMapping {
  column: string;
  columnType: string;
  columnComment: string;
  propertyIri: string;
  propertyLabel: string;
  dataType: string;
  transformRule: string;
  confidence: number;
  status: 'suggested' | 'confirmed' | 'modified' | 'removed';
}

/** 加载预览 */
export interface LoadPreview {
  tableStats: TableStatsItem[];
  schemaTriples: number;
  ttlTotalTriples: number;
  ttlIndividuals: number;
  swrlRuleCount: number;
  swrlRulesComplete: boolean;
  schemaLoaded: boolean;
  estimatedIndividuals: number;
  estimatedTriples: number;
  estimatedDataSize: string;
  estimatedDurationSeconds: number;
}

export interface TableStatsItem {
  tableName: string;
  classLabel: string;
  totalRows: number;
  fieldMappings: number;
}

/** 加载结果 */
export interface LoadResult {
  success: boolean;
  message: string;
  loadedRows: number;
  generatedIndividuals: number;
  /** TTL本体中已加载的个体数 */
  ttlIndividuals: number;
  /** 总个体数（TTL个体 + DB映射生成个体） */
  totalIndividuals: number;
  /** 本体类数量 */
  classCount: number;
  /** SWRL规则数量（从TDB2加载） */
  swrlRuleCount: number;
  generatedTriples: number;
  skippedRows: number;
  errorCount: number;
  durationMs: number;
  errors: LoadError[];
}

export interface LoadError {
  rowIndex: number;
  tableName: string;
  columnName: string;
  error: string;
  detail: string;
}

/** 数据源信息（含表列表） */
export interface DataSourceInfo {
  tables: TableDetail[];
}

export interface TableDetail {
  tableName: string;
  rowCount: number;
  columns: ColumnDetail[];
}

export interface ColumnDetail {
  name: string;
  type: string;
  nullable: boolean;
  comment: string;
}

/** 推理配置 */
export interface ReasoningConfig {
  reasoningMode: 'full' | 'incremental' | 'consistency_only';
  onFailure: 'block' | 'warn' | 'ignore';
}

/** 任务历史（含统计） */
export interface TaskHistoryItem {
  id: string;
  name: string;
  ontologyId: string;
  ontologyName: string;
  datasourceId: string;
  datasourceName: string;
  status: TaskStatus;
  loadedRows: number;
  generatedTriples: number;
  errorCount: number;
  durationMs: number;
  startedAt: string;
  completedAt: string;
  createdAt: string;
}

/** 任务状态中文映射 */
export const TaskStatusMap: Record<TaskStatus, { label: string; color: string }> = {
  DRAFT: { label: '草稿', color: 'default' },
  MAPPING: { label: '映射配置中', color: 'processing' },
  PREVIEWING: { label: '预览中', color: 'processing' },
  LOADING: { label: '加载中', color: 'processing' },
  REASONING: { label: '推理中', color: 'processing' },
  COMPLETED: { label: '已完成', color: 'success' },
  FAILED: { label: '失败', color: 'error' },
  ROLLED_BACK: { label: '已回滚', color: 'warning' },
};

/** 任务步骤中文映射 */
export const TaskStepMap: Record<TaskStep, { label: string; number: number }> = {
  DATA_SOURCE_SELECT: { label: '数据源选择', number: 1 },
  DATA_MAPPING: { label: '数据映射配置', number: 2 },
  DATA_LOADING: { label: '数据加载', number: 3 },
};
