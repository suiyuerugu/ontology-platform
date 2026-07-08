"""
HugeGraph 图存储服务（暂未启用）

当前系统使用 Jena TDB2 + Pellet 进行语义推理，HugeGraph 预留用于未来图遍历/图算法场景：
- 多跳关联查询（3+跳）
- 图中心度/影响力分析
- 基于图结构的相似度推荐
- 影响链路追踪

如需启用，取消 config.py 中 hugegraph_url 的注释，并启动 HugeGraph 容器。
"""
from typing import Any, Optional

import httpx

from src.ontomind_agent.config import Settings
from src.ontomind_agent.utils.logger import logger


class GraphService:
    """HugeGraph 图数据库服务"""

    def __init__(self, config: Settings):
        self.config = config
        self.base_url = config.hugegraph_url.rstrip("/")
        self.graph_name = "ontomind"
        self._client: Optional[httpx.AsyncClient] = None

    async def _get_client(self) -> httpx.AsyncClient:
        if self._client is None:
            self._client = httpx.AsyncClient(
                base_url=self.base_url,
                timeout=httpx.Timeout(30),
                headers={"Content-Type": "application/json"},
            )
        return self._client

    async def close(self):
        if self._client:
            await self._client.aclose()
            self._client = None

    async def _request(self, method: str, path: str, **kwargs) -> dict:
        """通用请求"""
        client = await self._get_client()
        url = f"/graphs/{self.graph_name}{path}"
        try:
            response = await client.request(method, url, **kwargs)
            response.raise_for_status()
            return response.json()
        except httpx.HTTPError as e:
            logger.error(f"HugeGraph 请求失败: {method} {url}, error={e}")
            raise

    async def create_vertex(self, label: str, properties: dict) -> dict:
        """创建顶点"""
        data = {"label": label, "properties": properties}
        return await self._request("POST", "/vertices", json=data)

    async def create_edge(
        self, label: str, source_id: str, target_id: str, properties: Optional[dict] = None
    ) -> dict:
        """创建边"""
        data = {
            "label": label,
            "outV": source_id,
            "inV": target_id,
            "properties": properties or {},
        }
        return await self._request("POST", "/edges", json=data)

    async def query_vertices(self, label: str, conditions: Optional[dict] = None) -> list:
        """查询顶点"""
        params = {"label": label}
        if conditions:
            for k, v in conditions.items():
                params[f"properties.{k}"] = v
        result = await self._request("GET", "/vertices", params=params)
        return result.get("vertices", [])

    async def query_edges(self, label: str, conditions: Optional[dict] = None) -> list:
        """查询边"""
        params = {"label": label}
        if conditions:
            for k, v in conditions.items():
                params[f"properties.{k}"] = v
        result = await self._request("GET", "/edges", params=params)
        return result.get("edges", [])

    async def execute_gremlin(self, query: str) -> dict:
        """执行 Gremlin 查询"""
        return await self._request("POST", "/gremlin", json={"gremlin": query})

    async def get_vertex(self, vertex_id: str) -> dict:
        """获取单个顶点"""
        return await self._request("GET", f"/vertices/{vertex_id}")

    async def delete_vertex(self, vertex_id: str) -> dict:
        """删除顶点"""
        return await self._request("DELETE", f"/vertices/{vertex_id}")
