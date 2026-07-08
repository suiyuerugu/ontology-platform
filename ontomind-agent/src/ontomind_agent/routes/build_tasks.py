"""
构建任务路由
处理本体构建任务的创建、状态查询、进度获取、取消和报告
"""
from fastapi import APIRouter, HTTPException

from src.ontomind_agent.models.schemas import BuildTaskRequest, BuildTaskResponse, BuildProgress, TaskStatus
from src.ontomind_agent.orchestrator.builder import BuildOrchestrator
from src.ontomind_agent.utils.logger import logger

router = APIRouter()

# 全局编排器实例
_orchestrator: BuildOrchestrator | None = None


def get_orchestrator() -> BuildOrchestrator:
    """获取编排器单例"""
    global _orchestrator
    if _orchestrator is None:
        _orchestrator = BuildOrchestrator()
    return _orchestrator


@router.post("/build-tasks", response_model=BuildTaskResponse)
async def create_build_task(request: BuildTaskRequest):
    """
    触发本体构建任务
    启动 Init → Plan → Execute → Verify 四阶段流水线
    """
    try:
        orchestrator = get_orchestrator()
        task_id = await orchestrator.start_build(request)
        logger.info(f"构建任务已创建: {task_id}")
        return BuildTaskResponse(
            taskId=task_id,
            status=TaskStatus.PENDING,
            progress=BuildProgress(total=4, completed=0, current="初始化中", currentStep=0, percentage=0.0),
        )
    except Exception as e:
        logger.error(f"创建构建任务失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"创建构建任务失败: {str(e)}")


@router.get("/build-tasks/{task_id}", response_model=BuildTaskResponse)
async def get_build_task(task_id: str):
    """获取构建任务状态"""
    try:
        orchestrator = get_orchestrator()
        progress = await orchestrator.get_progress(task_id)
        if progress is None:
            raise HTTPException(status_code=404, detail=f"任务 {task_id} 不存在")
        return BuildTaskResponse(
            taskId=task_id,
            status=TaskStatus.COMPLETED if progress.percentage >= 100 else TaskStatus.PENDING,
            progress=progress,
        )
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"获取任务状态失败: {e}")
        raise HTTPException(status_code=500, detail=f"获取任务状态失败: {str(e)}")


@router.get("/build-tasks/{task_id}/progress", response_model=BuildProgress)
async def get_build_progress(task_id: str):
    """获取构建任务进度"""
    try:
        orchestrator = get_orchestrator()
        progress = await orchestrator.get_progress(task_id)
        if progress is None:
            raise HTTPException(status_code=404, detail=f"任务 {task_id} 不存在")
        return progress
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"获取进度失败: {e}")
        raise HTTPException(status_code=500, detail=f"获取进度失败: {str(e)}")


@router.post("/build-tasks/{task_id}/cancel")
async def cancel_build_task(task_id: str):
    """取消构建任务"""
    try:
        orchestrator = get_orchestrator()
        success = await orchestrator.cancel_build(task_id)
        if not success:
            raise HTTPException(status_code=404, detail=f"任务 {task_id} 不存在或已完成")
        return {"taskId": task_id, "status": "cancelled"}
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"取消任务失败: {e}")
        raise HTTPException(status_code=500, detail=f"取消任务失败: {str(e)}")


@router.get("/build-tasks/{task_id}/report")
async def get_build_report(task_id: str):
    """获取构建任务报告"""
    try:
        orchestrator = get_orchestrator()
        report = await orchestrator.get_report(task_id)
        if report is None:
            raise HTTPException(status_code=404, detail=f"任务 {task_id} 的报告不存在")
        return report
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"获取报告失败: {e}")
        raise HTTPException(status_code=500, detail=f"获取报告失败: {str(e)}")
