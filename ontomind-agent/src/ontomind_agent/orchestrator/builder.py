"""
构建任务编排器
管理 Init → Plan → Execute → Verify 四阶段流水线
支持任务取消、进度查询、报告生成
"""
import asyncio
import uuid
from typing import Any, Optional

from src.ontomind_agent.agents.execute_agent import ExecuteAgent
from src.ontomind_agent.agents.init_agent import InitAgent
from src.ontomind_agent.agents.plan_agent import PlanAgent
from src.ontomind_agent.agents.verify_agent import VerifyAgent
from src.ontomind_agent.config import Settings, get_settings
from src.ontomind_agent.models.schemas import BuildProgress, BuildTaskRequest, TaskStatus
from src.ontomind_agent.services.memory_service import MemoryService
from src.ontomind_agent.utils.logger import logger


class BuildOrchestrator:
    """本体构建任务编排器"""

    def __init__(self, config: Optional[Settings] = None):
        self.config = config or get_settings()
        self.memory = MemoryService(self.config)
        self._running_tasks: dict[str, asyncio.Task] = {}

    async def start_build(self, request: BuildTaskRequest) -> str:
        """
        启动一个构建任务

        Args:
            request: 构建任务请求

        Returns:
            任务 ID
        """
        task_id = str(uuid.uuid4())
        logger.info(f"启动构建任务: {task_id}, 本体: {request.ontologyId}")

        # 初始化进度
        progress = BuildProgress(total=4, completed=0, current="初始化", currentStep=0, percentage=0.0)
        await self.memory.save_progress(task_id, progress.model_dump())

        # 异步执行构建流水线
        task = asyncio.create_task(self.run_pipeline(task_id, request.ontologyId))
        self._running_tasks[task_id] = task

        return task_id

    async def run_pipeline(self, task_id: str, ontology_id: str):
        """
        执行完整的构建流水线: Init → Plan → Execute → Verify

        每个阶段独立运行，失败时记录错误但不中断后续阶段（Verify 除外）
        """
        try:
            logger.info(f"[Pipeline] 开始执行: task={task_id}, ontology={ontology_id}")

            # 阶段 1: Init
            logger.info(f"[Pipeline] 阶段 1/4: Init")
            init_agent = InitAgent(task_id, ontology_id, self.config, self.memory)
            init_state = await init_agent.execute()
            if init_state.status == TaskStatus.FAILED:
                logger.error(f"[Pipeline] Init 阶段失败: {init_state.error}")
                await self._save_pipeline_failure(task_id, "init", init_state.error)
                return

            # 阶段 2: Plan
            logger.info(f"[Pipeline] 阶段 2/4: Plan")
            plan_agent = PlanAgent(task_id, ontology_id, self.config, self.memory)
            plan_state = await plan_agent.execute()
            if plan_state.status == TaskStatus.FAILED:
                logger.error(f"[Pipeline] Plan 阶段失败: {plan_state.error}")
                await self._save_pipeline_failure(task_id, "plan", plan_state.error)
                return

            # 阶段 3: Execute
            logger.info(f"[Pipeline] 阶段 3/4: Execute")
            execute_agent = ExecuteAgent(task_id, ontology_id, self.config, self.memory)
            exec_state = await execute_agent.execute()
            if exec_state.status == TaskStatus.FAILED:
                logger.error(f"[Pipeline] Execute 阶段失败: {exec_state.error}")
                # Execute 失败仍然执行 Verify 来诊断问题

            # 阶段 4: Verify
            logger.info(f"[Pipeline] 阶段 4/4: Verify")
            verify_agent = VerifyAgent(task_id, ontology_id, self.config, self.memory)
            verify_state = await verify_agent.execute()
            if verify_state.result:
                await self.memory.save_report(task_id, verify_state.result)

            # 完成
            final_progress = BuildProgress(total=4, completed=4, current="完成", currentStep=4, percentage=100.0)
            await self.memory.save_progress(task_id, final_progress.model_dump())
            logger.info(f"[Pipeline] 完成: task={task_id}")

        except asyncio.CancelledError:
            logger.info(f"[Pipeline] 任务被取消: {task_id}")
            progress = BuildProgress(total=4, completed=0, current="已取消", currentStep=0, percentage=0.0)
            await self.memory.save_progress(task_id, progress.model_dump())
        except Exception as e:
            logger.error(f"[Pipeline] 未预期的错误: task={task_id}, error={e}", exc_info=True)
            await self._save_pipeline_failure(task_id, "pipeline", str(e))
        finally:
            self._running_tasks.pop(task_id, None)

    async def _save_pipeline_failure(self, task_id: str, stage: str, error: str):
        """保存流水线失败状态"""
        report = {"status": "failed", "failedStage": stage, "error": error}
        await self.memory.save_report(task_id, report)

    async def get_progress(self, task_id: str) -> Optional[BuildProgress]:
        """获取任务进度"""
        data = await self.memory.get_progress(task_id)
        if data:
            return BuildProgress(**data)
        return None

    async def cancel_build(self, task_id: str) -> bool:
        """取消构建任务"""
        task = self._running_tasks.get(task_id)
        if task and not task.done():
            task.cancel()
            logger.info(f"已取消任务: {task_id}")
            return True
        return False

    async def get_report(self, task_id: str) -> Optional[dict]:
        """获取任务报告"""
        return await self.memory.get_report(task_id)

    async def close(self):
        """关闭编排器，清理资源"""
        # 取消所有运行中的任务
        for task_id, task in self._running_tasks.items():
            if not task.done():
                task.cancel()
        self._running_tasks.clear()
        await self.memory.close()
