"""
OntoMind Agent 数据模型
Pydantic v2 模型定义，用于请求/响应和内部数据结构
"""
from __future__ import annotations

from enum import Enum
from typing import Any, Optional

from pydantic import BaseModel, Field


# ============================================================
# 枚举类型
# ============================================================

class TaskStatus(str, Enum):
    """构建任务状态"""
    PENDING = "pending"
    INITIALIZING = "initializing"
    PLANNING = "planning"
    EXECUTING = "executing"
    VERIFYING = "verifying"
    COMPLETED = "completed"
    FAILED = "failed"
    CANCELLED = "cancelled"


class AgentType(str, Enum):
    """Agent 类型"""
    INIT = "init"
    PLAN = "plan"
    EXECUTE = "execute"
    VERIFY = "verify"


# ============================================================
# 构建任务相关模型
# ============================================================

class BuildTaskRequest(BaseModel):
    """本体构建任务请求"""
    ontologyId: str = Field(..., description="本体 ID")
    name: str = Field(..., description="构建任务名称")
    sources: list[dict[str, Any]] = Field(
        default_factory=list,
        description="数据源列表，每个包含 type 和 config"
    )
    options: dict[str, Any] = Field(
        default_factory=dict,
        description="构建选项，如 industry, language, extractionDepth 等"
    )

    model_config = {"json_schema_extra": {
        "examples": [{
            "ontologyId": "onto-123456",
            "name": "银行信贷风控本体构建",
            "sources": [{"type": "jdbc", "config": {"datasourceId": "ds-001"}}],
            "options": {"industry": "finance", "language": "zh"}
        }]
    }}


class BuildTaskResponse(BaseModel):
    """本体构建任务响应"""
    taskId: str = Field(..., description="任务 ID")
    status: TaskStatus = Field(..., description="任务状态")
    progress: BuildProgress = Field(default_factory=lambda: BuildProgress(), description="任务进度")


class BuildProgress(BaseModel):
    """构建任务进度"""
    total: int = Field(0, description="总步骤数")
    completed: int = Field(0, description="已完成步骤数")
    current: str = Field("", description="当前步骤名称")
    currentStep: int = Field(0, description="当前步骤序号")
    percentage: float = Field(0.0, description="完成百分比 0-100")


# ============================================================
# 自然语言查询相关模型
# ============================================================

class NLQueryRequest(BaseModel):
    """自然语言查询请求"""
    question: str = Field(..., description="自然语言问题", min_length=1)
    ontologyId: str = Field(..., description="本体 ID")
    model: Optional[str] = Field(None, description="LLM 模型 key（格式: providerId::modelId）")
    messages: Optional[list[dict[str, str]]] = Field(None, description="对话历史")

    model_config = {"json_schema_extra": {
        "examples": [{
            "question": "哪些客户的风险评级为高？",
            "ontologyId": "onto-123456",
            "model": "provider1::deepseek-chat",
            "messages": [{"role": "user", "content": "什么是风险评级？"}, {"role": "assistant", "content": "风险评级是..."}]
        }]
    }}


class NLQueryResponse(BaseModel):
    """自然语言查询响应"""
    answer: str = Field(..., description="自然语言回答")
    sparqlQuery: Optional[str] = Field(None, description="生成的 SPARQL 查询")
    results: Optional[list[dict[str, Any]]] = Field(None, description="查询结果")
    confidence: float = Field(0.0, description="置信度 0-1")


# ============================================================
# Schema 推断相关模型
# ============================================================

class SchemaInferRequest(BaseModel):
    """Schema 推断请求"""
    virtualTableId: str = Field(..., description="虚拟表 ID")
    llmModel: Optional[str] = Field(None, description="使用的 LLM 模型")
    ontologyId: Optional[str] = Field(None, description="关联本体 ID")


class SchemaMapping(BaseModel):
    """单个字段映射建议"""
    column: str = Field(..., description="源表列名")
    suggestedType: str = Field(..., description="建议的本体类型")
    suggestedProperty: Optional[str] = Field(None, description="建议的属性名")
    confidence: float = Field(0.0, description="置信度")
    reason: Optional[str] = Field(None, description="推断理由")


class SchemaInferResponse(BaseModel):
    """Schema 推断响应"""
    suggestedMappings: list[SchemaMapping] = Field(
        default_factory=list, description="建议的映射列表"
    )
    reviewRequired: bool = Field(False, description="是否需要人工审核")


# ============================================================
# 实体/关系/规则提取模型
# ============================================================

class EntityExtractionRequest(BaseModel):
    """实体提取请求"""
    text: str = Field(..., description="待提取的文本")
    ontologyId: Optional[str] = Field(None, description="本体 ID，用于约束提取范围")
    schemaHint: Optional[str] = Field(None, description="Schema 提示，限定实体类型")


class RelationExtractionRequest(BaseModel):
    """关系提取请求"""
    text: str = Field(..., description="待提取的文本")
    entities: list[dict[str, str]] = Field(
        default_factory=list, description="已知的实体列表"
    )


class RuleExtractionRequest(BaseModel):
    """规则提取请求"""
    text: str = Field(..., description="业务规则文本")
    ontologyContext: Optional[str] = Field(None, description="本体上下文")


class EntityExtractionResult(BaseModel):
    """实体提取结果"""
    entities: list[dict[str, Any]] = Field(default_factory=list, description="提取的实体列表")
    relations: list[dict[str, Any]] = Field(default_factory=list, description="提取的关系列表")
    triples: list[dict[str, str]] = Field(default_factory=list, description="提取的三元组列表")


class RuleExtractionResult(BaseModel):
    """规则提取结果"""
    rules: list[dict[str, Any]] = Field(default_factory=list, description="提取的规则列表")
    confidence: float = Field(0.0, description="整体置信度")


# ============================================================
# Agent 状态模型
# ============================================================

class AgentState(BaseModel):
    """Agent 执行状态"""
    taskId: str = Field(..., description="任务 ID")
    agentType: AgentType = Field(..., description="Agent 类型")
    status: TaskStatus = Field(TaskStatus.PENDING, description="任务状态")
    progress: BuildProgress = Field(default_factory=lambda: BuildProgress(), description="进度")
    result: Optional[dict[str, Any]] = Field(None, description="Agent 执行结果")
    error: Optional[str] = Field(None, description="错误信息")


# ============================================================
# 数据源相关模型
# ============================================================

class DatasourceInfo(BaseModel):
    """数据源信息"""
    id: str = Field(..., description="数据源 ID")
    name: str = Field(..., description="数据源名称")
    type: str = Field(..., description="数据源类型: jdbc/api/file")
    config: dict[str, Any] = Field(default_factory=dict, description="数据源配置")


class TableInfo(BaseModel):
    """表信息"""
    name: str = Field(..., description="表名")
    columns: list[dict[str, str]] = Field(
        default_factory=list, description="列信息列表 [{name, type, comment}]"
    )
    rowCount: Optional[int] = Field(None, description="行数估算")
    comment: Optional[str] = Field(None, description="表注释")
    foreignKeys: list[dict[str, str]] = Field(
        default_factory=list, description="外键关系 [{column, refTable, refColumn}]"
    )
