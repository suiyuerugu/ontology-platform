"""
Init Agent - 初始化阶段
负责数据源发现、表结构分析、外键关联识别、实体候选生成和行业本体加载
"""
from typing import Any, Optional

from src.ontomind_agent.agents.base_agent import BaseAgent
from src.ontomind_agent.config import Settings
from src.ontomind_agent.models.schemas import AgentState, AgentType, TaskStatus
from src.ontomind_agent.services.memory_service import MemoryService
from src.ontomind_agent.services.server_client import ServerApiClient
from src.ontomind_agent.utils.logger import logger


class InitAgent(BaseAgent):
    """初始化 Agent：发现数据源和表结构，生成实体候选"""

    @property
    def agent_type(self) -> AgentType:
        return AgentType.INIT

    def __init__(self, task_id: str, ontology_id: str, config: Settings, memory: MemoryService):
        super().__init__(task_id, ontology_id, config, memory)
        self.server_client = ServerApiClient(config)

    async def execute(self) -> AgentState:
        """执行完整的初始化流程"""
        try:
            self.status = TaskStatus.INITIALIZING
            await self.save_state()

            # 1. 发现数据源
            await self.update_progress("发现数据源", "datasource_discovery", 10)
            datasources = await self.discover_datasources()
            logger.info(f"发现 {len(datasources)} 个数据源")

            # 2. 发现表结构
            await self.update_progress("分析表结构", "table_discovery", 30)
            all_tables = []
            for ds in datasources:
                tables = await self.discover_tables(ds["id"])
                all_tables.extend(tables)
            logger.info(f"发现 {len(all_tables)} 张表")

            # 3. 分析外键关联
            await self.update_progress("分析外键关联", "foreign_key_analysis", 50)
            fk_analysis = await self.analyze_foreign_keys(all_tables)
            logger.info(f"发现 {len(fk_analysis)} 个外键关联")

            # 4. 生成实体候选
            await self.update_progress("生成实体候选", "entity_generation", 70)
            entity_candidates = await self.generate_entity_candidates(all_tables)

            # 5. 加载行业本体
            await self.update_progress("加载行业本体", "industry_ontology", 90)
            industry_ontology = await self.load_industry_ontology("finance")

            # 构建初始化报告
            init_report = {
                "datasources": datasources,
                "tables": all_tables,
                "foreignKeyAnalysis": fk_analysis,
                "entityCandidates": entity_candidates,
                "industryOntology": industry_ontology,
                "statistics": {
                    "datasourceCount": len(datasources),
                    "tableCount": len(all_tables),
                    "fkCount": len(fk_analysis),
                    "entityCandidateCount": len(entity_candidates),
                },
            }

            self._result = init_report
            self.status = TaskStatus.COMPLETED
            await self.update_progress("初始化完成", "init_complete", 100)
            await self.save_state()

            return self._build_state()

        except Exception as e:
            self.status = TaskStatus.FAILED
            self._error = str(e)
            logger.error(f"InitAgent 执行失败: {e}", exc_info=True)
            await self.save_state()
            return self._build_state()

    async def discover_datasources(self) -> list[dict[str, Any]]:
        """发现所有数据源"""
        try:
            datasources = await self.server_client.get_datasources()
            return datasources
        except Exception as e:
            logger.warning(f"获取数据源失败，使用空列表: {e}")
            return []

    async def discover_tables(self, datasource_id: str) -> list[dict[str, Any]]:
        """发现指定数据源下的表结构"""
        try:
            tables = await self.server_client.get_datasource_tables(datasource_id)
            return tables
        except Exception as e:
            logger.warning(f"获取数据源 {datasource_id} 的表失败: {e}")
            return []

    async def analyze_foreign_keys(self, tables: list[dict]) -> list[dict[str, Any]]:
        """分析表间外键关联"""
        fk_list = []
        for table in tables:
            fks = table.get("foreignKeys", [])
            for fk in fks:
                fk_list.append({
                    "sourceTable": table.get("name", ""),
                    "sourceColumn": fk.get("column", ""),
                    "targetTable": fk.get("refTable", ""),
                    "targetColumn": fk.get("refColumn", ""),
                })
        # LLM 辅助验证和补充外键推断
        if tables:
            table_names = [t.get("name", "") for t in tables if t.get("name")]
            if len(table_names) > 1:
                hint = "\n".join(f"- {t.get('name')}: {[c.get('name') for c in t.get('columns', [])]}" for t in tables)
                try:
                    suggestions = await self.llm.chat_json(
                        model="deepseek",
                        prompt=f"分析以下数据库表结构，推断可能的表间关联关系（不限于已定义的外键）：\n{hint}\n\n"
                               f"输出JSON数组: [{{sourceTable, sourceColumn, targetTable, targetColumn, reason}}]",
                        temperature=0.3,
                    )
                    if isinstance(suggestions, list):
                        for s in suggestions:
                            if s not in fk_list:
                                fk_list.append(s)
                except Exception as e:
                    logger.warning(f"LLM 外键推断失败: {e}")
        return fk_list

    async def generate_entity_candidates(self, tables: list[dict]) -> list[dict[str, Any]]:
        """使用 LLM 从表结构生成实体候选"""
        if not tables:
            return []
        table_info = []
        for t in tables:
            table_info.append({
                "name": t.get("name"),
                "comment": t.get("comment", ""),
                "columns": [{"name": c.get("name"), "type": c.get("type"), "comment": c.get("comment", "")}
                           for c in t.get("columns", [])],
                "rowCount": t.get("rowCount"),
            })
        try:
            result = await self.llm.chat_json(
                model="deepseek",
                prompt=f"根据以下数据库表结构，推断每张表对应的本体实体类型：\n"
                       f"{self._json_serialize(table_info)}\n\n"
                       f"输出JSON数组: [{{tableName, entityName, entityType, description, keyProperties}}]",
                temperature=0.3,
            )
            return result if isinstance(result, list) else result.get("candidates", [])
        except Exception as e:
            logger.error(f"实体候选生成失败: {e}")
            return [{"tableName": t["name"], "entityName": t["name"], "entityType": t["name"],
                     "description": t.get("comment", ""), "keyProperties": []} for t in tables]

    async def load_industry_ontology(self, industry_type: str) -> dict[str, Any]:
        """加载行业参考本体（FIBO 金融/IOF 制造）"""
        industry_ontologies = {
            "finance": {
                "name": "FIBO",
                "description": "金融行业业务本体 (Financial Industry Business Ontology)",
                "keyClasses": ["FinancialInstrument", "LegalEntity", "Contract", "Party", "Account",
                               "Loan", "Collateral", "RiskAssessment"],
                "namespaces": {"fibo": "https://spec.edmcouncil.org/fibo/ontology/"},
            },
            "manufacturing": {
                "name": "IOF",
                "description": "工业本体基础 (Industrial Ontologies Foundry)",
                "keyClasses": ["ManufacturedProduct", "Material", "Process", "Equipment", "Organization"],
                "namespaces": {"iof": "https://spec.industrialontologies.org/ontology/"},
            },
        }
        result = industry_ontologies.get(industry_type, {
            "name": "Generic", "description": "通用本体", "keyClasses": [], "namespaces": {}
        })
        try:
            virtual_tables = await self.server_client.get_virtual_tables(self.ontology_id)
            result["existingVirtualTables"] = len(virtual_tables)
        except Exception:
            result["existingVirtualTables"] = 0
        return result

    @staticmethod
    def _json_serialize(obj: Any) -> str:
        """安全 JSON 序列化"""
        import json
        return json.dumps(obj, ensure_ascii=False, indent=2, default=str)
