"""
OntoMind Agent 配置模块
使用 Pydantic Settings 管理所有服务配置
"""
import os
from functools import lru_cache

from pydantic import field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """服务配置类，支持从环境变量和 .env 文件读取"""

    # 数据库连接
    database_url: str = "postgresql://ontomind:ontomind123@localhost:5432/ontomind"

    # Redis 连接
    redis_url: str = "redis://localhost:6379/0"

    # 环境标识
    environment: str = "development"

    # Java 后端服务地址
    server_api_url: str = "http://localhost:8080/api/v1"

    # HugeGraph 图数据库地址（暂未启用，使用 Jena TDB2 + Pellet 进行语义推理）
    # hugegraph_url: str = "http://localhost:8080"

    # Milvus 向量数据库地址
    milvus_url: str = "http://localhost:19530"

    # DeepSeek API 密钥（用于本体抽取和推理）
    deepseek_api_key: str = ""

    # Qwen API 密钥（用于自然语言查询）
    qwen_api_key: str = ""

    # JWT 密钥
    jwt_secret: str = ""

    # 日志级别
    log_level: str = "INFO"

    # LLM 模型配置
    deepseek_model: str = "deepseek/deepseek-chat"
    deepseek_reasoner_model: str = "deepseek/deepseek-reasoner"
    qwen_model: str = "qwen/qwen-turbo"

    # 请求超时（秒）
    http_timeout: int = 60

    # Agent 配置
    max_retry_count: int = 3
    task_timeout: int = 3600  # 1小时超时

    # Hermes 智能体集成开关（生产环境建议关闭）
    hermes_enabled: bool = True

    # OntoMind MCP Server URL（用于 Hermes 技能连接）
    ontomind_mcp_url: str = "http://localhost:8080/mcp"

    cors_allowed_origins: str = ""
    cors_allowed_methods: str = "GET,POST,PUT,DELETE,OPTIONS"
    cors_allowed_headers: str = "*"
    cors_allow_credentials: bool = True

    @field_validator("jwt_secret")
    @classmethod
    def validate_jwt_secret(cls, v: str, info) -> str:
        """验证JWT密钥，生产环境必须配置"""
        # 从验证数据中获取environment字段
        data = info.data
        environment = data.get("environment", "development").lower() if isinstance(data, dict) else "development"

        if environment in ["prod", "production"]:
            if not v or v.strip() == "":
                raise ValueError("生产环境必须配置JWT_SECRET环境变量")
        elif not v or v.strip() == "":
            # 开发环境使用默认密钥
            return "ontomind-default-jwt-secret-key-for-development-only"
        return v

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        case_sensitive=False,
    )


@lru_cache
def get_settings() -> Settings:
    """获取全局配置单例"""
    return Settings()
