"""
Agent 基类
定义所有 Agent 的公共接口和基础行为
"""
from abc import ABC, abstractmethod
from typing import Optional

from src.ontomind_agent.config import Settings
from src.ontomind_agent.llm.gateway import LLMGateway
from src.ontomind_agent.models.schemas import AgentState, AgentType, BuildProgress, TaskStatus
from src.ontomind_agent.services.memory_service import MemoryService
from src.ontomind_agent.utils.logger import logger


class BaseAgent(ABC):
    """Agent 抽象基类，定义公共生命周期"""

    def __init__(self, task_id: str, ontology_id: str, config: Settings, memory: MemoryService):
        self.task_id = task_id
        self.ontology_id = ontology_id
        self.config = config
        self.llm = LLMGateway(config)
        self.memory = memory
        self.progress = 0
        self.status: TaskStatus = TaskStatus.PENDING
        self._result: Optional[dict] = None
        self._error: Optional[str] = None

    @property
    @abstractmethod
    def agent_type(self) -> AgentType:
        """返回 Agent 类型"""
        ...

    @abstractmethod
    async def execute(self) -> AgentState:
        """执行 Agent 主逻辑，返回最终状态"""
        ...

    async def update_progress(self, current: str, step: str, progress: int):
        """更新任务进度并持久化"""
        self.progress = progress
        bp = BuildProgress(total=100, completed=progress, current=current, currentStep=progress, percentage=float(progress))
        self.status = TaskStatus(progress) if progress < 100 else TaskStatus.COMPLETED
        await self.memory.save_progress(self.task_id, bp.model_dump())
        logger.info(f"[{self.agent_type.value}] 进度更新: {current} ({progress}%)")

    async def save_state(self):
        """保存 Agent 当前状态到 Redis"""
        state = AgentState(
            taskId=self.task_id,
            agentType=self.agent_type,
            status=self.status,
            progress=BuildProgress(percentage=float(self.progress)),
            result=self._result,
            error=self._error,
        )
        await self.memory.save_agent_state(self.task_id, self.agent_type.value, state.model_dump())
        logger.debug(f"[{self.agent_type.value}] 状态已保存")

    async def load_state(self) -> Optional[AgentState]:
        """从 Redis 加载 Agent 状态"""
        data = await self.memory.load_agent_state(self.task_id, self.agent_type.value)
        if data:
            state = AgentState(**data)
            self.progress = state.progress.percentage
            self.status = state.status
            self._result = state.result
            self._error = state.error
            logger.info(f"[{self.agent_type.value}] 状态已恢复: {self.status.value} ({self.progress}%)")
            return state
        return None

    def _build_state(self) -> AgentState:
        """构建当前状态对象"""
        return AgentState(
            taskId=self.task_id,
            agentType=self.agent_type,
            status=self.status,
            progress=BuildProgress(percentage=float(self.progress)),
            result=self._result,
            error=self._error,
        )
