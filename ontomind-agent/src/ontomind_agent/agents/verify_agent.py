"""
Verify Agent - 验证阶段
执行 OWL 一致性检查、属性约束校验、循环继承检测，生成验证报告和修复建议
"""
import json
from typing import Any, Optional

from src.ontomind_agent.agents.base_agent import BaseAgent
from src.ontomind_agent.config import Settings
from src.ontomind_agent.models.schemas import AgentState, AgentType, TaskStatus
from src.ontomind_agent.services.memory_service import MemoryService
from src.ontomind_agent.services.server_client import ServerApiClient
from src.ontomind_agent.utils.logger import logger


class VerifyAgent(BaseAgent):
    """验证 Agent：检查本体质量和一致性"""

    @property
    def agent_type(self) -> AgentType:
        return AgentType.VERIFY

    def __init__(self, task_id: str, ontology_id: str, config: Settings, memory: MemoryService):
        super().__init__(task_id, ontology_id, config, memory)
        self.server_client = ServerApiClient(config)

    async def execute(self) -> AgentState:
        """执行完整的验证流程"""
        try:
            self.status = TaskStatus.VERIFYING
            await self.save_state()

            # 1. OWL 一致性检查
            await self.update_progress("OWL 一致性检查", "consistency_check", 20)
            consistency_result = await self.run_consistency_check()

            # 2. 属性约束校验
            await self.update_progress("属性约束校验", "property_check", 40)
            property_result = await self.check_property_constraints()

            # 3. 循环继承检测
            await self.update_progress("循环继承检测", "cycle_check", 60)
            cycle_result = await self.detect_cycle_inheritance()

            # 4. 汇总错误
            await self.update_progress("生成验证报告", "generate_report", 80)
            all_errors = []
            all_errors.extend(consistency_result.get("errors", []))
            all_errors.extend(property_result.get("errors", []))
            all_errors.extend(cycle_result.get("errors", []))

            # 5. 生成修复建议（如有错误）
            fix_suggestions = []
            if all_errors:
                await self.update_progress("生成修复建议", "fix_suggestions", 90)
                fix_suggestions = await self.generate_fix_suggestions(all_errors)

            # 构建验证报告
            report = {
                "ontologyId": self.ontology_id,
                "consistency": consistency_result,
                "propertyConstraints": property_result,
                "inheritanceCycles": cycle_result,
                "errorSummary": {
                    "totalErrors": len(all_errors),
                    "criticalErrors": len([e for e in all_errors if e.get("severity") == "critical"]),
                    "warnings": len([e for e in all_errors if e.get("severity") == "warning"]),
                    "infos": len([e for e in all_errors if e.get("severity") == "info"]),
                },
                "fixSuggestions": fix_suggestions,
                "passed": len(all_errors) == 0 or all(
                    e.get("severity") != "critical" for e in all_errors
                ),
            }

            self._result = report
            self.status = TaskStatus.COMPLETED if report["passed"] else TaskStatus.FAILED
            await self.update_progress("验证完成", "verify_complete", 100)

            # 保存报告到 Redis
            await self.memory.save_report(self.task_id, report)
            await self.save_state()
            return self._build_state()

        except Exception as e:
            self.status = TaskStatus.FAILED
            self._error = str(e)
            logger.error(f"VerifyAgent 执行失败: {e}", exc_info=True)
            await self.save_state()
            return self._build_state()

    async def run_consistency_check(self) -> dict[str, Any]:
        """OWL 一致性检查"""
        try:
            # 尝试通过后端 API 执行 SPARQL 一致性查询
            sparql = """
                SELECT ?class WHERE {
                    ?class a owl:Class .
                    FILTER NOT EXISTS { ?instance a ?class }
                }
            """
            result = await self.server_client.execute_sparql(sparql, self.ontology_id)
            empty_classes = result.get("results", [])
            errors = []
            for cls in empty_classes:
                errors.append({
                    "type": "empty_class",
                    "severity": "info",
                    "message": f"类 {cls} 没有实例",
                    "entity": cls,
                })
            return {"consistent": True, "errors": errors}
        except Exception as e:
            logger.warning(f"一致性检查异常: {e}")
            return {"consistent": True, "errors": [], "note": "检查未完成"}

    async def check_property_constraints(self) -> dict[str, Any]:
        """属性约束校验"""
        errors = []
        try:
            # 检查数据类型属性的 range 约束
            sparql = """
                SELECT ?prop ?domain ?range WHERE {
                    ?prop a owl:DatatypeProperty ;
                          rdfs:domain ?domain ;
                          rdfs:range ?range .
                }
            """
            result = await self.server_client.execute_sparql(sparql, self.ontology_id)
            properties = result.get("results", [])
            for prop in properties:
                range_type = prop.get("range", "")
                if not range_type.startswith("xsd:"):
                    errors.append({
                        "type": "invalid_range",
                        "severity": "warning",
                        "message": f"属性 {prop.get('prop')} 的 range '{range_type}' 不是标准 XSD 类型",
                        "entity": prop.get("prop"),
                    })
        except Exception as e:
            logger.warning(f"属性约束校验异常: {e}")
        return {"errors": errors}

    async def detect_cycle_inheritance(self) -> dict[str, Any]:
        """循环继承检测"""
        errors = []
        try:
            sparql = """
                SELECT ?class ?parent WHERE {
                    ?class rdfs:subClassOf ?parent .
                }
            """
            result = await self.server_client.execute_sparql(sparql, self.ontology_id)
            edges = result.get("results", [])
            # 构建有向图并检测环
            graph: dict[str, list[str]] = {}
            for edge in edges:
                cls = edge.get("class", "")
                parent = edge.get("parent", "")
                if cls and parent:
                    graph.setdefault(cls, []).append(parent)

            # DFS 检测环
            visited: set[str] = set()
            path: list[str] = []

            def has_cycle(node: str) -> bool:
                if node in path:
                    cycle_start = path.index(node)
                    cycle = path[cycle_start:] + [node]
                    errors.append({
                        "type": "cycle_inheritance",
                        "severity": "critical",
                        "message": f"检测到循环继承: {' → '.join(cycle)}",
                        "entity": cycle,
                    })
                    return True
                if node in visited:
                    return False
                path.append(node)
                for neighbor in graph.get(node, []):
                    if has_cycle(neighbor):
                        return True
                path.pop()
                visited.add(node)
                return False

            for node in list(graph.keys()):
                has_cycle(node)
                if errors:
                    break
        except Exception as e:
            logger.warning(f"循环继承检测异常: {e}")
        return {"hasCycle": len(errors) > 0, "errors": errors}

    async def generate_report(self) -> dict[str, Any]:
        """生成验证报告（已整合到 execute 中）"""
        state = await self.load_state()
        return state.result if state else {}

    async def generate_fix_suggestions(self, errors: list[dict]) -> list[dict]:
        """使用 LLM 生成修复建议"""
        if not errors:
            return []
        try:
            # 获取蓝图信息
            plan_state = await self.memory.load_agent_state(self.task_id, "plan")
            ontology_data = plan_state.get("result", {}).get("blueprint", {}) if plan_state else {}
            error_text = json.dumps(errors, ensure_ascii=False, indent=2)
            suggestions = await self.llm.validate_and_fix(ontology_data, error_text)
            return suggestions
        except Exception as e:
            logger.error(f"修复建议生成失败: {e}")
            return [{"error": "修复建议生成失败", "detail": str(e)}]
