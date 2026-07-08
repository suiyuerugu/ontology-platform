"""智能体Trace事件模型定义"""

from enum import Enum
from typing import Optional, Any
from pydantic import BaseModel, Field
from datetime import datetime
import uuid


class TraceEventType(str, Enum):
    """Trace事件类型"""
    # 意图识别
    INTENT_START = "trace_intent_start"
    INTENT_RESULT = "trace_intent_result"

    # 任务规划
    PLAN_START = "trace_plan_start"
    PLAN_RESULT = "trace_plan_result"

    # 编排调度
    ORCHESTRATE_STEP = "trace_orchestrate_step"
    ORCHESTRATE_PHASE = "trace_orchestrate_phase"

    # 工具调用
    TOOL_START = "trace_tool_start"
    TOOL_INPUT = "trace_tool_input"
    TOOL_OUTPUT = "trace_tool_output"
    TOOL_END = "trace_tool_end"
    TOOL_ERROR = "trace_tool_error"

    # Skill调用
    SKILL_START = "trace_skill_start"
    SKILL_INPUT = "trace_skill_input"
    SKILL_OUTPUT = "trace_skill_output"
    SKILL_END = "trace_skill_end"
    SKILL_ERROR = "trace_skill_error"

    # MCP调用
    MCP_START = "trace_mcp_start"
    MCP_INPUT = "trace_mcp_input"
    MCP_OUTPUT = "trace_mcp_output"
    MCP_END = "trace_mcp_end"
    MCP_ERROR = "trace_mcp_error"

    # LLM调用
    LLM_START = "trace_llm_start"
    LLM_INPUT = "trace_llm_input"
    LLM_OUTPUT_CHUNK = "trace_llm_output_chunk"
    LLM_OUTPUT_END = "trace_llm_output_end"
    LLM_ERROR = "trace_llm_error"

    # 通用
    THINKING = "trace_thinking"
    PROGRESS = "trace_progress"


class TraceLevel(str, Enum):
    """Trace详细级别"""
    MINIMAL = "minimal"      # 仅关键节点
    NORMAL = "normal"        # 标准详情
    VERBOSE = "verbose"      # 完整详情（含输入输出）


class TraceEvent(BaseModel):
    """Trace事件结构"""
    # 基础字段
    event_id: str = Field(default_factory=lambda: f"trace_{uuid.uuid4().hex[:8]}", description="事件唯一ID")
    event_type: TraceEventType = Field(..., description="事件类型")
    timestamp: str = Field(default_factory=lambda: datetime.now().isoformat(), description="时间戳")

    # 层级关系
    parent_id: Optional[str] = Field(None, description="父事件ID，用于嵌套展示")
    depth: int = Field(0, description="嵌套深度，0为顶层")

    # 核心内容
    name: str = Field(..., description="事件名称/标识")
    status: str = Field("pending", description="状态: pending/running/success/failed")
    message: Optional[str] = Field(None, description="人类可读的描述信息")

    # 详细数据（可选）
    data: Optional[dict[str, Any]] = Field(None, description="结构化详细数据")
    input_data: Optional[Any] = Field(None, description="输入数据")
    output_data: Optional[Any] = Field(None, description="输出数据")

    # 性能指标
    duration_ms: Optional[int] = Field(None, description="执行耗时（毫秒）")

    # 元数据
    metadata: Optional[dict[str, Any]] = Field(None, description="额外元数据")

    # 展示控制
    collapsible: bool = Field(True, description="是否可折叠")
    collapsed: bool = Field(True, description="默认是否折叠")
    category: str = Field("general", description="分类标签，用于过滤")


class TraceConfig(BaseModel):
    """Trace配置"""
    enabled: bool = Field(True, description="是否启用trace")
    level: TraceLevel = Field(TraceLevel.NORMAL, description="详细级别")
    categories: list[str] = Field(
        default_factory=lambda: ["intent", "plan", "orchestrate", "tool", "skill", "mcp", "llm"],
        description="启用的trace类别"
    )
    max_depth: int = Field(5, description="最大嵌套深度")
    include_input: bool = Field(True, description="是否包含输入数据")
    include_output: bool = Field(False, description="是否包含输出数据（数据量可能很大）")
    include_timing: bool = Field(True, description="是否包含耗时统计")

    def should_trace(self, category: str) -> bool:
        """检查是否应该追踪指定类别"""
        return self.enabled and category in self.categories


def create_trace_event(
    event_type: TraceEventType,
    name: str,
    category: str = "general",
    status: str = "pending",
    message: Optional[str] = None,
    data: Optional[dict] = None,
    parent_id: Optional[str] = None,
    depth: int = 0,
    duration_ms: Optional[int] = None,
) -> TraceEvent:
    """创建Trace事件的便捷函数"""
    return TraceEvent(
        event_type=event_type,
        name=name,
        category=category,
        status=status,
        message=message,
        data=data,
        parent_id=parent_id,
        depth=depth,
        duration_ms=duration_ms,
    )
