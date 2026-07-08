"""
Agent 状态持久化服务
使用 Redis 存储任务状态、进度和报告，支持断点续传
"""
import json
from typing import Any, Optional

import redis.asyncio as aioredis

from src.ontomind_agent.config import Settings
from src.ontomind_agent.utils.logger import logger


class MemoryService:
    """基于 Redis 的 Agent 状态管理"""

    def __init__(self, config: Settings):
        self.config = config
        self._redis: Optional[aioredis.Redis] = None

    async def _get_redis(self) -> aioredis.Redis:
        """获取 Redis 连接（延迟初始化）"""
        if self._redis is None:
            self._redis = aioredis.from_url(
                self.config.redis_url,
                encoding="utf-8",
                decode_responses=True,
            )
        return self._redis

    async def close(self):
        """关闭 Redis 连接"""
        if self._redis:
            await self._redis.close()
            self._redis = None

    def _state_key(self, task_id: str, agent_type: str) -> str:
        return f"ontomind:task:{task_id}:agent:{agent_type}:state"

    def _progress_key(self, task_id: str) -> str:
        return f"ontomind:task:{task_id}:progress"

    def _report_key(self, task_id: str) -> str:
        return f"ontomind:task:{task_id}:report"

    async def save_agent_state(self, task_id: str, agent_type: str, state: dict):
        """保存 Agent 状态"""
        r = await self._get_redis()
        key = self._state_key(task_id, agent_type)
        await r.set(key, json.dumps(state, ensure_ascii=False), ex=86400)  # 24h TTL
        logger.debug(f"Agent 状态已保存: {key}")

    async def load_agent_state(self, task_id: str, agent_type: str) -> Optional[dict]:
        """加载 Agent 状态"""
        r = await self._get_redis()
        key = self._state_key(task_id, agent_type)
        data = await r.get(key)
        if data:
            return json.loads(data)
        return None

    async def save_progress(self, task_id: str, progress: dict):
        """保存任务进度"""
        r = await self._get_redis()
        key = self._progress_key(task_id)
        await r.set(key, json.dumps(progress, ensure_ascii=False), ex=86400)

    async def get_progress(self, task_id: str) -> Optional[dict]:
        """获取任务进度"""
        r = await self._get_redis()
        data = await r.get(self._progress_key(task_id))
        if data:
            return json.loads(data)
        return None

    async def save_report(self, task_id: str, report: dict):
        """保存任务报告"""
        r = await self._get_redis()
        key = self._report_key(task_id)
        await r.set(key, json.dumps(report, ensure_ascii=False), ex=604800)  # 7天

    async def get_report(self, task_id: str) -> Optional[dict]:
        """获取任务报告"""
        r = await self._get_redis()
        data = await r.get(self._report_key(task_id))
        if data:
            return json.loads(data)
        return None

    async def delete_task(self, task_id: str):
        """删除任务所有相关数据"""
        r = await self._get_redis()
        keys = []
        async for key in r.scan_iter(f"ontomind:task:{task_id}:*"):
            keys.append(key)
        if keys:
            await r.delete(*keys)
            logger.info(f"已清理任务数据: {len(keys)} 个 key")
