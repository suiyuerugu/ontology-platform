"""Trace工具函数和上下文管理器"""

import time
import json
import uuid
from contextlib import asynccontextmanager
from typing import AsyncGenerator, Callable, Optional, Any
from datetime import datetime

from ..models.trace import (
    TraceEvent,
    TraceEventType,
    TraceConfig,
    TraceLevel,
)


class TraceContext:
    """Trace上下文管理器，用于追踪代码块的执行"""

    _stack: list['TraceContext'] = []

    def __init__(
        self,
        event_type: TraceEventType,
        name: str,
        config: TraceConfig,
        emitter: Callable[[TraceEvent], None],
        category: str = "general",
        data: Optional[dict] = None,
        parent: Optional['TraceContext'] = None,
    ):
        self.event_id = f"trace_{uuid.uuid4().hex[:8]}"
        self.event_type = event_type
        self.name = name
        self.config = config
        self.emitter = emitter
        self.category = category
        self.data = data or {}
        self.parent = parent
        self.start_time: Optional[float] = None
        self.depth = len(self._stack)
        self._children: list[TraceEvent] = []

    def __enter__(self):
        self._stack.append(self)
        self.start_time = time.time()

        # 发送开始事件
        event = TraceEvent(
            event_id=self.event_id,
            event_type=self.event_type,
            parent_id=self.parent.event_id if self.parent else None,
            depth=self.depth,
            name=self.name,
            status="running",
            category=self.category,
            data=self.data,
        )
        self.emitter(event)
        return self

    def __exit__(self, exc_type, exc_val, exc_tb):
        self._stack.pop()

        end_time = time.time()
        duration_ms = int((end_time - self.start_time) * 1000) if self.start_time else None

        status = "failed" if exc_type else "success"
        message = str(exc_val) if exc_val else None

        # 发送结束事件
        event = TraceEvent(
            event_id=self.event_id,
            event_type=self.event_type,
            parent_id=self.parent.event_id if self.parent else None,
            depth=self.depth,
            name=self.name,
            status=status,
            message=message,
            duration_ms=duration_ms,
            category=self.category,
        )
        self.emitter(event)
        return False  # 不抑制异常

    def emit_child(self, event: TraceEvent):
        """发送子事件"""
        event.parent_id = self.event_id
        event.depth = self.depth + 1
        self.emitter(event)


@asynccontextmanager
async def trace_span(
    event_type: TraceEventType,
    name: str,
    config: TraceConfig,
    emitter: Callable[[TraceEvent], None],
    category: str = "general",
    data: Optional[dict] = None,
    input_data: Optional[Any] = None,
) -> AsyncGenerator[TraceContext, None]:
    """异步Trace span上下文管理器"""
    if not config.should_trace(category):
        yield None
        return

    ctx = TraceContext(
        event_type=event_type,
        name=name,
        config=config,
        emitter=emitter,
        category=category,
        data=data,
    )

    with ctx:
        # 发送输入数据事件
        if input_data is not None and config.include_input:
            ctx.emit_child(TraceEvent(
                event_id=f"{ctx.event_id}_input",
                event_type=event_type,
                name=f"{name}.input",
                input_data=_truncate_data(input_data, config),
                category=category,
                depth=ctx.depth + 1,
            ))

        try:
            yield ctx
        except Exception as e:
            ctx.emit_child(TraceEvent(
                event_id=f"{ctx.event_id}_error",
                event_type=TraceEventType.LLM_ERROR if category == "llm" else TraceEventType.TOOL_ERROR,
                name=f"{name}.error",
                message=str(e)[:500],  # 截断错误信息
                category=category,
                status="failed",
                depth=ctx.depth + 1,
            ))
            raise


def _truncate_data(data: Any, config: TraceConfig, max_length: int = 2000) -> Any:
    """截断数据以避免过大"""
    if config.level == TraceLevel.VERBOSE:
        return data

    if isinstance(data, str):
        if len(data) > max_length:
            return data[:max_length] + f"... (truncated, {len(data)} chars total)"
        return data

    if isinstance(data, (dict, list)):
        json_str = json.dumps(data, ensure_ascii=False)
        if len(json_str) > max_length:
            return f"[Data too large: {len(json_str)} chars]"
        return data

    return data


def emit_trace_event(
    emitter: Optional[Callable[[TraceEvent], None]],
    event_type: TraceEventType,
    name: str,
    category: str = "general",
    status: str = "pending",
    message: Optional[str] = None,
    data: Optional[dict] = None,
    parent_id: Optional[str] = None,
    depth: int = 0,
    duration_ms: Optional[int] = None,
):
    """发送Trace事件的便捷函数"""
    if emitter is None:
        return

    event = TraceEvent(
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
    emitter(event)


def format_trace_sse(event: TraceEvent) -> str:
    """将Trace事件格式化为SSE数据"""
    return f"data: {json.dumps({'type': 'trace', 'event': event.model_dump()}, ensure_ascii=False)}\n\n"


class TraceEmitter:
    """Trace事件发射器，用于批量发送事件"""

    def __init__(self, send_func: Callable[[str], None], config: TraceConfig):
        self.send_func = send_func
        self.config = config
        self._buffer: list[TraceEvent] = []
        self._last_send = time.time()

    def emit(self, event: TraceEvent):
        """发送事件（立即发送）"""
        if not self.config.enabled:
            return
        self.send_func(format_trace_sse(event))

    def buffer_emit(self, event: TraceEvent):
        """缓冲发送事件"""
        if not self.config.enabled:
            return
        self._buffer.append(event)
        # 每100ms或5个事件发送一次
        now = time.time()
        if len(self._buffer) >= 5 or (now - self._last_send) > 0.1:
            self.flush()

    def flush(self):
        """刷新缓冲区"""
        if not self._buffer:
            return
        for event in self._buffer:
            self.send_func(format_trace_sse(event))
        self._buffer.clear()
        self._last_send = time.time()
