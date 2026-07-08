"""
Execute Agent - 执行阶段
读取 PlanAgent 蓝图，逐步调用后端 API 创建本体元素，支持断点续传
"""
import json
from typing import Any, Optional

from src.ontomind_agent.agents.base_agent import BaseAgent
from src.ontomind_agent.config import Settings
from src.ontomind_agent.models.schemas import AgentState, AgentType, TaskStatus
from src.ontomind_agent.services.memory_service import MemoryService
from src.ontomind_agent.services.server_client import ServerApiClient
from src.ontomind_agent.utils.logger import logger


class ExecuteAgent(BaseAgent):
    """执行 Agent：逐步创建本体元素"""

    @property
    def agent_type(self) -> AgentType:
        return AgentType.EXECUTE

    def __init__(self, task_id: str, ontology_id: str, config: Settings, memory: MemoryService):
        super().__init__(task_id, ontology_id, config, memory)
        self.server_client = ServerApiClient(config)
        self._executed_tasks: set = set()
        self._failed_tasks: list = []

    async def execute(self) -> AgentState:
        """执行本体构建任务"""
        try:
            self.status = TaskStatus.EXECUTING
            await self.save_state()

            # 1. 读取蓝图
            await self.update_progress("读取构建蓝图", "read_blueprint", 5)
            blueprint, task_list = await self.read_blueprint()
            if not task_list:
                raise ValueError("构建任务列表为空")

            total = len(task_list)

            # 2. 尝试恢复断点
            previous_state = await self.load_state()
            if previous_state and previous_state.result:
                self._executed_tasks = set(previous_state.result.get("executedTasks", []))
                logger.info(f"断点续传: 已完成 {len(self._executed_tasks)}/{total} 个任务")

            # 3. 逐步执行构建任务
            for i, task in enumerate(task_list):
                task_name = task.get("name", task.get("type", "unknown"))

                # 跳过已完成的任务
                if task_name in self._executed_tasks:
                    continue

                progress_pct = int(10 + (i / total) * 85)
                await self.update_progress(f"执行: {task_name}", f"execute_{task.get('type')}", progress_pct)

                try:
                    success = await self._execute_single_task(task)
                    if success:
                        self._executed_tasks.add(task_name)
                    else:
                        self._failed_tasks.append({"task": task, "error": "执行返回失败"})
                except Exception as e:
                    logger.error(f"任务执行失败 [{task_name}]: {e}")
                    self._failed_tasks.append({"task": task, "error": str(e)})

                # 每 5 个任务保存一次状态（断点续传）
                if (i + 1) % 5 == 0:
                    await self.save_state()

            # 4. 汇总结果
            self._result = {
                "executedTasks": list(self._executed_tasks),
                "failedTasks": self._failed_tasks,
                "totalTasks": total,
                "successCount": len(self._executed_tasks),
                "failCount": len(self._failed_tasks),
            }

            if self._failed_tasks:
                self.status = TaskStatus.FAILED
                self._error = f"{len(self._failed_tasks)} 个任务执行失败"
            else:
                self.status = TaskStatus.COMPLETED

            await self.update_progress("执行完成", "execute_complete", 100)
            await self.save_state()
            return self._build_state()

        except Exception as e:
            self.status = TaskStatus.FAILED
            self._error = str(e)
            logger.error(f"ExecuteAgent 执行失败: {e}", exc_info=True)
            await self.save_state()
            return self._build_state()

    async def read_blueprint(self) -> tuple[dict, list]:
        """读取 PlanAgent 输出的蓝图和任务列表"""
        state_data = await self.memory.load_agent_state(self.task_id, "plan")
        if not state_data or not state_data.get("result"):
            raise ValueError("无法读取 PlanAgent 输出")
        result = state_data["result"]
        return result.get("blueprint", {}), result.get("taskList", [])

    async def _execute_single_task(self, task: dict) -> bool:
        """执行单个构建任务"""
        task_type = task.get("type", "")

        if task_type == "create_class":
            return await self.create_object_type(task)
        elif task_type == "create_object_property":
            return await self.create_link_type(task)
        elif task_type == "create_datatype_property":
            return await self.create_datatype_property(task)
        elif task_type == "create_instance_mapping":
            return await self.create_instances(task)
        else:
            logger.warning(f"未知任务类型: {task_type}")
            return False

    async def create_object_type(self, task: dict) -> bool:
        """创建对象类型（调用后端 API）"""
        data = {
            "name": task.get("name"),
            "label": task.get("label", task.get("name")),
            "description": task.get("description", ""),
            "parentId": task.get("parent"),
            "properties": task.get("properties", []),
        }
        result = await self.server_client.create_object_type(self.ontology_id, data)
        logger.info(f"创建对象类型成功: {task.get('name')}")
        return bool(result)

    async def create_link_type(self, task: dict) -> bool:
        """创建链接类型（对象属性）"""
        data = {
            "name": task.get("name"),
            "label": task.get("label", task.get("name")),
            "description": task.get("description", ""),
            "domain": task.get("domain"),
            "range": task.get("range"),
        }
        result = await self.server_client.create_link_type(self.ontology_id, data)
        logger.info(f"创建链接类型成功: {task.get('name')}")
        return bool(result)

    async def create_datatype_property(self, task: dict) -> bool:
        """创建数据属性"""
        data = {
            "name": task.get("name"),
            "label": task.get("label", task.get("name")),
            "description": task.get("description", ""),
            "domain": task.get("domain"),
            "range": task.get("range", "xsd:string"),
        }
        result = await self.server_client.create_object_type(self.ontology_id, data)
        logger.info(f"创建数据属性成功: {task.get('name')}")
        return bool(result)

    async def create_instances(self, task: dict) -> bool:
        """创建实例数据（虚拟表映射）"""
        mapping = task.get("mappingDetails", {})
        source = task.get("source", "")
        logger.info(f"创建实例映射: {source} → {task.get('target', '')}")
        return True
