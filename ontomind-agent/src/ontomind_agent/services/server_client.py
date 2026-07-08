"""
Java 后端 API 客户端
使用 httpx 异步调用 Java 后端服务的 REST API
"""
from typing import Any, Optional

import httpx
import json
from tenacity import retry, retry_if_exception_type, stop_after_attempt, wait_exponential

from src.ontomind_agent.config import Settings
from src.ontomind_agent.utils.logger import logger


class ServerApiClient:
    """Java 后端服务 API 客户端"""

    def __init__(self, config: Settings):
        self.config = config
        self.base_url = config.server_api_url.rstrip("/")
        self._client: Optional[httpx.AsyncClient] = None

    async def _get_client(self) -> httpx.AsyncClient:
        """获取 HTTP 客户端（延迟初始化）"""
        if self._client is None:
            self._client = httpx.AsyncClient(
                base_url=self.base_url,
                timeout=httpx.Timeout(self.config.http_timeout),
                headers={"Content-Type": "application/json"},
            )
        return self._client

    async def close(self):
        """关闭客户端"""
        if self._client:
            await self._client.aclose()
            self._client = None

    @retry(stop=stop_after_attempt(3), wait=wait_exponential(min=1, max=10),
           retry=retry_if_exception_type((httpx.RequestError,)))
    async def _request(self, method: str, path: str, **kwargs) -> dict:
        """通用请求方法，网络错误重试，HTTP 错误直接抛出"""
        client = await self._get_client()
        url = f"{path}"
        logger.debug(f"API 请求: {method} {url}")
        try:
            response = await client.request(method, url, **kwargs)
            if response.status_code >= 400:
                logger.error(f"API 请求失败: {method} {url}, status={response.status_code}, body={response.text}")
                response.raise_for_status()
            return response.json()
        except httpx.HTTPStatusError:
            raise
        except httpx.RequestError as e:
            logger.error(f"API 网络错误: {method} {url}, error={e}")
            raise

    # ============================================================
    # 本体 CRUD
    # ============================================================

    async def create_object_type(self, ontology_id: str, data: dict) -> dict:
        """创建对象类型（类）"""
        return await self._request("POST", f"/ontologies/{ontology_id}/object-types", json=data)

    async def create_link_type(self, ontology_id: str, data: dict) -> dict:
        """创建链接类型（对象属性）"""
        return await self._request("POST", f"/ontologies/{ontology_id}/link-types", json=data)

    async def get_ontology(self, ontology_id: str) -> dict:
        """获取本体详情"""
        return await self._request("GET", f"/ontologies/{ontology_id}")

    async def get_ontology_schema(self, ontology_id: str) -> dict:
        """获取本体 Schema（用于 NL→SPARQL），通过 object-types 和 link-types 端点聚合"""
        schema: dict = {"classes": [], "objectProperties": [], "datatypeProperties": []}
        try:
            obj_types_result = await self._request("GET", f"/ontologies/{ontology_id}/object-types")
            obj_types = obj_types_result.get("data", obj_types_result) if isinstance(obj_types_result, dict) else obj_types_result
            if isinstance(obj_types, list):
                for ot in obj_types:
                    cls_entry = {
                        "name": ot.get("name", ot.get("label", "")),
                        "label": ot.get("label", ot.get("name", "")),
                        "description": ot.get("description", ""),
                        "iri": ot.get("iri", ""),
                    }
                    schema["classes"].append(cls_entry)
                    # 从 propertiesJson 中提取数据属性
                    props_json = ot.get("propertiesJson", "")
                    if props_json and isinstance(props_json, str):
                        try:
                            props = json.loads(props_json)
                            if isinstance(props, list):
                                for p in props:
                                    if isinstance(p, dict) and p.get("range", "").startswith("xsd:"):
                                        schema["datatypeProperties"].append({
                                            "name": p.get("name", p.get("label", "")),
                                            "label": p.get("label", p.get("name", "")),
                                            "iri": p.get("iri", ""),
                                            "domain": p.get("domain", ""),
                                            "range": p.get("range", ""),
                                            "description": p.get("description", ""),
                                        })
                        except (json.JSONDecodeError, TypeError):
                            pass
        except Exception as e:
            logger.warning(f"获取 object-types 失败: {e}")
        try:
            link_types_result = await self._request("GET", f"/ontologies/{ontology_id}/link-types")
            link_types = link_types_result.get("data", link_types_result) if isinstance(link_types_result, dict) else link_types_result
            if isinstance(link_types, list):
                for lt in link_types:
                    schema["objectProperties"].append({
                        "name": lt.get("name", lt.get("label", "")),
                        "label": lt.get("label", lt.get("name", "")),
                        "iri": lt.get("iri", ""),
                        "domain": lt.get("sourceObjectType", lt.get("domain", "")),
                        "range": lt.get("targetObjectType", lt.get("range", "")),
                        "description": lt.get("description", ""),
                    })
        except Exception as e:
            logger.warning(f"获取 link-types 失败: {e}")
        logger.info(f"Schema 加载: {len(schema['classes'])} classes, {len(schema['objectProperties'])} obj props, {len(schema['datatypeProperties'])} data props")
        return schema

    async def get_model_provider(self, provider_id: str) -> dict:
        """获取模型供应商配置（API URL、API Key 等）"""
        result = await self._request("GET", f"/model-providers/{provider_id}")
        return result.get("data", result) if isinstance(result, dict) else result

    async def get_model_config(self, provider_id: str, model_id: str) -> dict | None:
        """获取指定模型配置（含 maxTokens 等），返回模型配置字典或 None"""
        try:
            result = await self._request("GET", f"/model-providers/{provider_id}/models")
            models = result.get("data", result) if isinstance(result, dict) else result
            if isinstance(models, list):
                for m in models:
                    if m.get("modelId") == model_id or m.get("model_id") == model_id:
                        return m
            return None
        except Exception as e:
            logger.warning(f"获取模型配置失败: provider={provider_id}, model={model_id}, error={e}")
            return None

    # ============================================================
    # 虚拟表 & 数据源
    # ============================================================

    async def get_virtual_tables(self, ontology_id: str) -> list:
        """获取虚拟表列表"""
        result = await self._request("GET", f"/ontologies/{ontology_id}/virtual-tables")
        return result if isinstance(result, list) else result.get("data", [])

    async def get_datasources(self) -> list:
        """获取所有数据源"""
        result = await self._request("GET", "/datasources")
        return result if isinstance(result, list) else result.get("data", [])

    async def get_datasource_tables(self, datasource_id: str) -> list:
        """获取数据源下的表"""
        result = await self._request("GET", f"/datasources/{datasource_id}/tables")
        return result if isinstance(result, list) else result.get("data", [])

    # ============================================================
    # 任务 & 查询
    # ============================================================

    async def update_build_task_progress(self, task_id: str, progress: dict):
        """更新构建任务进度"""
        await self._request("PUT", f"/build-tasks/{task_id}/progress", json=progress)

    async def execute_sparql(self, query: str, ontology_id: str) -> dict:
        """执行 SPARQL 查询"""
        return await self._request("POST", f"/ontologies/{ontology_id}/sparql", json={"query": query})

    async def probe_schema(self, ontology_id: str) -> dict:
        """探测 TDB2 命名图中的实际类和属性 IRI"""
        return await self._request("GET", f"/ontologies/{ontology_id}/probe-schema")

    async def execute_gremlin(self, query: str) -> dict:
        """执行 Gremlin 查询"""
        return await self._request("POST", "/graph/gremlin", json={"query": query})
