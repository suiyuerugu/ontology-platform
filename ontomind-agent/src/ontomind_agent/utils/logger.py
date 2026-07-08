"""
OntoMind 日志配置
基于 loguru 的结构化日志
"""
import sys

from loguru import logger

from src.ontomind_agent.config import get_settings


def setup_logger():
    """配置日志"""
    settings = get_settings()
    # 移除默认 handler
    logger.remove()
    # 控制台输出 - 彩色格式
    logger.add(
        sys.stderr,
        level=settings.log_level,
        format=(
            "<green>{time:YYYY-MM-DD HH:mm:ss.SSS}</green> | "
            "<level>{level: <8}</level> | "
            "<cyan>{name}</cyan>:<cyan>{function}</cyan>:<cyan>{line}</cyan> | "
            "<level>{message}</level>"
        ),
        colorize=True,
    )
    # 文件输出 - JSON 格式便于日志分析
    logger.add(
        "logs/ontomind-agent_{time:YYYY-MM-DD}.log",
        level="DEBUG",
        format="{time:YYYY-MM-DD HH:mm:ss.SSS} | {level: <8} | {name}:{function}:{line} | {message}",
        rotation="00:00",  # 每天轮转
        retention="30 days",  # 保留 30 天
        compression="zip",  # 压缩旧日志
        encoding="utf-8",
    )
    return logger


# 初始化 logger 实例
logger = setup_logger()
