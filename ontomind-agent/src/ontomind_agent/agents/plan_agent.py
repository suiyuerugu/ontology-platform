"""
Plan Agent - 规划阶段
读取 InitAgent 报告，使用 LLM 生成本体蓝图和任务分解
"""
import json
from typing import Any, Optional

from src.ontomind_agent.agents.base_agent import BaseAgent
from src.ontomind_agent.config import Settings
from src.ontomind_agent.models.schemas import AgentState, AgentType, TaskStatus
from src.ontomind_agent.services.memory_service import MemoryService
from src.ontomind_agent.utils.logger import logger


class PlanAgent(BaseAgent):
    """规划 Agent：生成本体蓝图和构建任务清单"""

    @property
    def agent_type(self) -> AgentType:
        return AgentType.PLAN

    async def execute(self) -> AgentState:
        """执行完整的规划流程"""
        try:
            self.status = TaskStatus.PLANNING
            await self.save_state()

            # 1. 读取 InitAgent 输出
            await self.update_progress("读取初始化报告", "read_init_report", 10)
            init_report = await self.read_init_report()
            if not init_report:
                raise ValueError("无法读取 InitAgent 的输出，请确保 InitAgent 已完成")

            # 2. 生成本体蓝图
            await self.update_progress("生成本体蓝图", "generate_blueprint", 50)
            blueprint = await self.generate_blueprint(init_report)

            # 3. 分解构建任务
            await self.update_progress("分解构建任务", "decompose_tasks", 80)
            task_list = self.decompose_tasks(blueprint)

            # 构建输出
            self._result = {
                "blueprint": blueprint,
                "taskList": task_list,
                "statistics": {
                    "classCount": len(blueprint.get("classes", [])),
                    "objectPropertyCount": len(blueprint.get("objectProperties", [])),
                    "datatypePropertyCount": len(blueprint.get("datatypeProperties", [])),
                    "taskCount": len(task_list),
                },
            }

            self.status = TaskStatus.COMPLETED
            await self.update_progress("规划完成", "plan_complete", 100)
            await self.save_state()
            return self._build_state()

        except Exception as e:
            self.status = TaskStatus.FAILED
            self._error = str(e)
            logger.error(f"PlanAgent 执行失败: {e}", exc_info=True)
            await self.save_state()
            return self._build_state()

    async def read_init_report(self) -> Optional[dict[str, Any]]:
        """从 Redis 读取 InitAgent 的输出"""
        state_data = await self.memory.load_agent_state(self.task_id, "init")
        if state_data and state_data.get("result"):
            return state_data["result"]
        logger.warning("未找到 InitAgent 输出")
        return None

    async def generate_blueprint(self, init_report: dict) -> dict:
        """使用 LLM 生成本体蓝图"""
        blueprint = await self.llm.generate_ontology_blueprint(init_report)
        if not blueprint:
            raise ValueError("LLM 未返回有效的本体蓝图")
        # 验证蓝图基本结构
        required_keys = ["classes", "objectProperties", "datatypeProperties"]
        for key in required_keys:
            if key not in blueprint:
                blueprint[key] = []
                logger.warning(f"蓝图缺少 {key} 字段，已初始化为空列表")
        return blueprint

    @staticmethod
    def decompose_tasks(blueprint: dict) -> list[dict[str, Any]]:
        """将蓝图分解为可执行的构建任务列表"""
        tasks = []

        # 1. 创建类任务
        for cls in blueprint.get("classes", []):
            tasks.append({
                "type": "create_class",
                "name": cls.get("name", ""),
                "label": cls.get("label", ""),
                "description": cls.get("description", ""),
                "parent": cls.get("parent"),
                "properties": cls.get("properties", []),
                "status": "pending",
            })

        # 2. 创建对象属性任务
        for prop in blueprint.get("objectProperties", []):
            tasks.append({
                "type": "create_object_property",
                "name": prop.get("name", ""),
                "label": prop.get("label", ""),
                "domain": prop.get("domain", ""),
                "range": prop.get("range", ""),
                "description": prop.get("description", ""),
                "status": "pending",
            })

        # 3. 创建数据属性任务
        for prop in blueprint.get("datatypeProperties", []):
            tasks.append({
                "type": "create_datatype_property",
                "name": prop.get("name", ""),
                "label": prop.get("label", ""),
                "domain": prop.get("domain", ""),
                "range": prop.get("range", "xsd:string"),
                "description": prop.get("description", ""),
                "status": "pending",
            })

        # 4. 实例映射任务
        for mapping in blueprint.get("instanceMappings", []):
            tasks.append({
                "type": "create_instance_mapping",
                "source": mapping.get("source", ""),
                "target": mapping.get("target", ""),
                "mappingDetails": mapping,
                "status": "pending",
            })

        logger.info(f"任务分解完成: 共 {len(tasks)} 个构建任务")
        return tasks
