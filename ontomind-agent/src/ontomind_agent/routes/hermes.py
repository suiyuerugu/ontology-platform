"""
Hermes 智能体路由
通过本地 Hermes CLI 实现自然语言交互
v3: 支持技能（skills）参数
v4: 支持任务取消、思维链展示、流式输出
v5: 支持从平台模型管理选择模型
"""
import asyncio
import json
import os
import re
import shutil
import subprocess
import uuid
from typing import Optional, List, AsyncGenerator

from fastapi import APIRouter, HTTPException
from fastapi.responses import StreamingResponse
from pydantic import BaseModel

from src.ontomind_agent.utils.logger import logger
from src.ontomind_agent.services.server_client import ServerApiClient
from src.ontomind_agent.config import get_settings


def _find_hermes_path() -> Optional[str]:
    """查找 Hermes CLI 的完整路径"""
    return shutil.which("hermes")


def _parse_model_key(model_key: str) -> tuple:
    """解析 providerId::modelId 格式，返回 (provider_id, model_id)"""
    if "::" in model_key:
        parts = model_key.split("::", 1)
        return parts[0].strip(), parts[1].strip()
    return None, model_key


async def _resolve_model_config(model_key: str) -> dict:
    """从平台模型管理解析模型配置

    Args:
        model_key: 格式为 "providerId::modelId"

    Returns:
        dict: 包含 model, api_key, api_base 的配置
    """
    if not model_key:
        return {}

    provider_id, model_id = _parse_model_key(model_key)
    if not provider_id:
        logger.warning(f"无效的 model_key 格式: {model_key}")
        return {}

    try:
        config = get_settings()
        client = ServerApiClient(config)

        # 获取 provider 配置
        provider = await client.get_model_provider(provider_id)
        provider_type = provider.get("type", "CUSTOM")
        api_url = provider.get("apiUrl", "").rstrip("/")
        api_key = provider.get("apiKey", "")

        # 清理 API URL
        if api_url.endswith("/chat/completions"):
            api_url = api_url[:-len("/chat/completions")]

        # Hermes CLI 使用 OpenAI 兼容格式
        # 模型名称直接使用 model_id（如 deepseek-chat）
        result = {
            "model": model_id,
            "api_key": api_key,
            "api_base": api_url,
            "provider_type": provider_type,
        }

        logger.info(f"解析 Hermes 模型配置: provider={provider.get('name')}, model={model_id}, base={api_url}")
        return result

    except Exception as e:
        logger.error(f"获取模型配置失败: {e}")
        return {}



def _write_hermes_config(model_config: Optional[dict] = None) -> str:
    """动态写入 Hermes 配置文件，支持自定义模型提供商和 MCP Server

    Args:
        model_config: 模型配置（model, api_key, api_base, provider_type）

    Returns:
        str: Hermes 配置目录路径
    """
    home_dir = os.path.expanduser("~")
    hermes_dir = os.path.join(home_dir, ".hermes")
    config_path = os.path.join(hermes_dir, "config.yaml")

    # 确保 .hermes 目录存在
    os.makedirs(hermes_dir, exist_ok=True)

    # 获取后端服务地址（用于 MCP Server）
    settings = get_settings()
    # 优先使用配置的 MCP URL，否则从 server_api_url 推断
    if settings.ontomind_mcp_url:
        mcp_server_url = settings.ontomind_mcp_url
    else:
        # 从 server_api_url 提取主机地址，如 http://localhost:8080/api/v1 -> http://localhost:8080
        server_base = settings.server_api_url.rsplit('/api', 1)[0] if '/api' in settings.server_api_url else "http://localhost:8080"
        mcp_server_url = f"{server_base}/mcp"

    # 构建 YAML 配置
    if model_config and model_config.get("api_key"):
        # 使用自定义 provider 配置
        config_content = f"""model:
  provider: custom
  model: {model_config.get('model', 'gpt-4o-mini')}
  base_url: {model_config.get('api_base', 'https://api.openai.com/v1')}
  api_key: {model_config.get('api_key', '')}

# OntoMind 本体知识库 MCP Server
mcpServers:
  ontomind-kb:
    type: http
    url: {mcp_server_url}
    description: "OntoMind 本体知识库 - 提供语义查询和知识检索能力"
    timeout: 30000

max_turns: 90
"""
        logger.info(f"写入 Hermes 自定义配置: model={model_config.get('model')}, base={model_config.get('api_base')}, mcp={mcp_server_url}")
    else:
        # 使用默认配置（不设置 provider，让 Hermes 自动检测）
        config_content = f"""model:

# OntoMind 本体知识库 MCP Server
mcpServers:
  ontomind-kb:
    type: http
    url: {mcp_server_url}
    description: "OntoMind 本体知识库 - 提供语义查询和知识检索能力"
    timeout: 30000

max_turns: 90
"""
        logger.info(f"写入 Hermes 默认配置, mcp={mcp_server_url}")

    with open(config_path, 'w', encoding='utf-8') as f:
        f.write(config_content)

    return hermes_dir


def _get_hermes_env(ontology_ids: Optional[List[str]] = None, model_config: Optional[dict] = None) -> dict:
    """获取 Hermes CLI 环境变量配置

    Args:
        ontology_ids: 可选的本体ID列表，用于知识库查询技能
        model_config: 可选的模型配置（api_key, api_base, model 等）
    """
    env = os.environ.copy()
    # 设置 UTF-8 编码
    env["PYTHONIOENCODING"] = "utf-8"
    env["PYTHONUTF8"] = "1"
    # 禁用 prompt_toolkit 的高级功能（非交互式终端）
    env["PROMPT_TOOLKIT_NO_CPR"] = "1"
    env["TERM"] = "dumb"
    env["NO_COLOR"] = "1"
    # 禁用 Hermes checkpoint
    env["HERMES_CHECKPOINTS_ENABLED"] = "false"
    # 设置 OntoMind 相关环境变量（用于本体知识库查询技能）
    env["ONTOMIND_AGENT_URL"] = os.environ.get("ONTOMIND_AGENT_URL", "http://localhost:8000")
    if ontology_ids:
        # 多个本体ID用逗号分隔
        env["ONTOMIND_ONTOLOGY_IDS"] = ",".join(ontology_ids)
        # 保持向后兼容：ONTOMIND_ONTOLOGY_ID 存储第一个ID
        env["ONTOMIND_ONTOLOGY_ID"] = ontology_ids[0]
    # 设置模型相关环境变量（Hermes 通过 OPENAI_API_KEY / OPENAI_API_BASE 读取）
    if model_config:
        api_key = model_config.get("api_key", "")
        api_base = model_config.get("api_base", "")
        if api_key:
            env["OPENAI_API_KEY"] = api_key
        if api_base:
            env["OPENAI_API_BASE"] = api_base
            env["OPENAI_BASE_URL"] = api_base
    return env

router = APIRouter()

# 会话存储（内存中，进程重启后清空）
_sessions: dict[str, list[dict]] = {}

# 正在运行的任务存储：task_id -> { process, cancelled, session_id }
_running_tasks: dict[str, dict] = {}

# Hermes CLI 可用性缓存
_hermes_available: Optional[bool] = None


def _is_hermes_available() -> bool:
    """检查 Hermes CLI 是否可用（带缓存）"""
    global _hermes_available
    if _hermes_available is None:
        _hermes_available = shutil.which("hermes") is not None
    return _hermes_available



class HermesChatRequest(BaseModel):
    message: str
    session_id: Optional[str] = None
    """可选：传入上一次返回的 session_id 以恢复上下文"""
    skills: Optional[List[str]] = None
    """可选：要加载的技能列表"""
    ontology_ids: Optional[List[str]] = None
    """可选：本体ID列表，用于知识库查询技能"""
    model: Optional[str] = None
    """可选：模型选择，格式为 providerId::modelId，从平台模型管理中选择"""


class HermesChatResponse(BaseModel):
    reply: str
    session_id: str


class HermesSkill(BaseModel):
    name: str
    category: str
    source: str
    description: Optional[str] = None


def parse_skills_from_message(message: str) -> tuple[str, List[str]]:
    """从消息中解析技能调用

    支持格式：
    - 使用【xxx】技能：
    - 使用【xxx,yyy】技能：

    返回：(清理后的消息, 技能列表)
    """
    # 匹配 "使用【xxx】技能：" 格式
    pattern = r'使用【([^】]+)】技能[：:]'
    match = re.search(pattern, message)

    if match:
        skills_str = match.group(1)
        # 支持逗号分隔的多个技能
        skills = [s.strip() for s in skills_str.split(',') if s.strip()]
        # 移除技能标记行
        cleaned_message = re.sub(pattern, '', message, count=1).strip()
        return cleaned_message, skills

    return message, []


def _run_hermes_sync(cmd: list[str], timeout: int = 120, ontology_ids: Optional[List[str]] = None, model_config: Optional[dict] = None) -> tuple[str, str, int]:
    """同步调用 Hermes CLI

    Args:
        cmd: Hermes CLI 命令
        timeout: 超时时间（秒）
        ontology_ids: 可选的本体ID列表，用于知识库查询技能
        model_config: 可选的模型配置（api_key, api_base, model 等）
    """
    hermes_path = _find_hermes_path()
    if not hermes_path:
        raise RuntimeError("未找到 Hermes CLI，请确认已安装并添加到 PATH")

    # 动态写入 Hermes 配置文件（支持自定义模型提供商）
    _write_hermes_config(model_config)

    # 获取环境变量配置
    env = _get_hermes_env(ontology_ids, model_config)

    # 设置工作目录
    home_dir = os.path.expanduser("~")
    work_dir = home_dir if os.path.isdir(home_dir) else "/tmp"

    logger.info(f"Hermes CLI 执行: cmd={' '.join(cmd)}, cwd={work_dir}")

    try:
        result = subprocess.run(
            cmd,
            capture_output=True,
            timeout=timeout,
            env=env,
            cwd=work_dir,
        )

        stdout = result.stdout.decode('utf-8', errors='replace').strip() if result.stdout else ''
        stderr = result.stderr.decode('utf-8', errors='replace').strip() if result.stderr else ''
        returncode = result.returncode

        logger.info(f"Hermes CLI 结果: returncode={returncode}, stdout_len={len(stdout)}, stderr_len={len(stderr)}")

        if stderr:
            logger.warning(f"Hermes CLI stderr: {stderr[:500]}")
            # 将完整 stderr 写入调试文件（便于排查截断的 traceback）
            try:
                debug_path = os.path.join(os.path.dirname(__file__), '..', '..', 'hermes_stderr_debug.txt')
                with open(debug_path, 'w', encoding='utf-8') as f:
                    f.write(f"CMD: {' '.join(cmd)}\nRC: {returncode}\nSTDERR:\n{stderr}\n\nSTDOUT:\n{stdout}\n")
            except Exception:
                pass

        return stdout, stderr, returncode

    except subprocess.TimeoutExpired as e:
        logger.error(f"Hermes CLI 超时: {timeout}s")
        raise RuntimeError(f"Hermes 调用超时（{timeout}秒）")
    except Exception as e:
        logger.error(f"subprocess.run 异常: {e}")
        raise


def _run_hermes_streaming(task_id: str, cmd: list[str], timeout: int = 300, ontology_ids: Optional[List[str]] = None, model_config: Optional[dict] = None) -> subprocess.Popen:
    """启动 Hermes CLI 进程用于流式输出

    Args:
        task_id: 任务ID
        cmd: Hermes CLI 命令
        timeout: 超时时间（秒）
        ontology_ids: 可选的本体ID列表，用于知识库查询技能
        model_config: 可选的模型配置（api_key, api_base, model 等）
    """
    hermes_path = _find_hermes_path()
    if not hermes_path:
        raise RuntimeError("未找到 Hermes CLI，请确认已安装并添加到 PATH")

    # 动态写入 Hermes 配置文件（支持自定义模型提供商）
    _write_hermes_config(model_config)

    # 获取环境变量配置
    env = _get_hermes_env(ontology_ids, model_config)
    work_dir = os.path.expanduser("~")

    logger.info(f"Hermes CLI 流式执行: task_id={task_id}, cmd={' '.join(cmd)}, ontology_ids={ontology_ids}, model={model_config.get('model') if model_config else 'default'}")

    # 使用 Popen 进行流式输出
    process = subprocess.Popen(
        cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        env=env,
        cwd=work_dir,
        text=True,
        encoding='utf-8',
        errors='replace',
    )

    return process


async def _stream_hermes_output(
    task_id: str,
    process: subprocess.Popen,
    session_id: str
) -> AsyncGenerator[str, None]:
    """流式读取 Hermes 输出并解析思维链"""
    output_buffer = []
    in_thinking = False

    def read_line():
        """同步读取一行"""
        try:
            return process.stdout.readline()
        except:
            return None

    try:
        while True:
            # 检查任务是否被取消
            if task_id in _running_tasks and _running_tasks[task_id].get("cancelled"):
                logger.info(f"任务 {task_id} 被取消，终止进程")
                process.terminate()
                try:
                    process.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill()
                yield json.dumps({"type": "cancelled", "message": "任务已取消"}, ensure_ascii=False) + "\n"
                return

            # 异步读取输出行
            line = await asyncio.get_event_loop().run_in_executor(None, read_line)

            if not line:
                # 检查进程是否结束
                if process.poll() is not None:
                    break
                await asyncio.sleep(0.1)
                continue

            line = line.rstrip('\n\r')
            if not line.strip():
                continue

            # 解析思维链标记（Hermes 使用特定的标记）
            # 思维链通常在 <thinking>...</thinking> 或特定格式中
            line_lower = line.lower()
            if "<thinking>" in line_lower or "🤔" in line or "[thinking]" in line_lower:
                in_thinking = True
                yield json.dumps({
                    "type": "thinking",
                    "content": line,
                    "status": "thinking"
                }, ensure_ascii=False) + "\n"
            elif "</thinking>" in line_lower or "[/thinking]" in line_lower:
                in_thinking = False
                yield json.dumps({
                    "type": "thinking",
                    "content": line,
                    "status": "thinking_end"
                }, ensure_ascii=False) + "\n"
            elif in_thinking:
                yield json.dumps({
                    "type": "thinking",
                    "content": line,
                    "status": "thinking"
                }, ensure_ascii=False) + "\n"
            elif line.startswith("session_id:"):
                # 提取 session_id
                hermes_session_id = line.split(":", 1)[1].strip()
                yield json.dumps({
                    "type": "session_id",
                    "session_id": hermes_session_id
                }, ensure_ascii=False) + "\n"
            else:
                # 普通输出
                output_buffer.append(line)
                yield json.dumps({
                    "type": "content",
                    "content": line
                }, ensure_ascii=False) + "\n"

    except Exception as e:
        logger.error(f"流式输出异常: {e}")
        yield json.dumps({"type": "error", "message": str(e)}, ensure_ascii=False) + "\n"
    finally:
        # 清理任务记录
        if task_id in _running_tasks:
            del _running_tasks[task_id]

        # 如果进程还在运行，确保终止
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                process.kill()

        # 发送完成事件
        final_output = "\n".join(output_buffer)
        yield json.dumps({
            "type": "done",
            "content": final_output,
            "session_id": session_id
        }, ensure_ascii=False) + "\n"


async def _call_hermes_cli(query: str, resume_session: Optional[str] = None, skills: Optional[List[str]] = None, ontology_ids: Optional[List[str]] = None, model_config: Optional[dict] = None) -> tuple[str, Optional[str]]:
    """调用本地 Hermes CLI 进行单次对话

    Args:
        query: 用户查询
        resume_session: 恢复的会话ID
        skills: 要加载的技能列表
        ontology_ids: 本体ID列表，用于知识库查询技能
        model_config: 模型配置（从平台模型管理解析）

    注意：Hermes 的 --resume 参数在非交互式终端下会崩溃，
    因此不使用 --resume。上下文由前端管理。
    """
    # --yolo: 自动批准工具调用（避免非交互式模式下审批超时）
    # -t terminal,web: 限制工具集
    cmd = ["hermes", "chat", "-q", query, "-Q", "--yolo", "-t", "terminal,web"]

    # 如果有模型配置，添加 -m 参数
    if model_config and model_config.get("model"):
        cmd.extend(["-m", model_config["model"]])
        logger.info(f"Hermes CLI 使用模型: {model_config['model']}")

    # 如果有 ontology_ids，自动添加 ontomind-kb 技能
    final_skills = list(skills) if skills else []
    if ontology_ids and "ontomind-kb" not in final_skills:
        final_skills.append("ontomind-kb")

    # 添加技能参数
    if final_skills:
        skills_str = ",".join(final_skills)
        cmd.extend(["-s", skills_str])
        logger.info(f"Hermes CLI 调用: query={query[:50]}..., skills={skills_str}, ontology_ids={ontology_ids}, model={model_config.get('model') if model_config else 'default'}")
    else:
        logger.info(f"Hermes CLI 调用: query={query[:50]}..., model={model_config.get('model') if model_config else 'default'}")

    try:
        output, err_output, returncode = await asyncio.get_event_loop().run_in_executor(
            None, lambda: _run_hermes_sync(cmd, timeout=120, ontology_ids=ontology_ids, model_config=model_config)
        )
    except RuntimeError:
        raise
    except Exception as e:
        logger.error(f"Hermes CLI 执行异常: {e}")
        raise RuntimeError(f"Hermes CLI 执行失败: {str(e)}")

    # Hermes CLI 有时返回 rc=1 但实际上有有效输出（可能是 pyenv 的干扰输出）
    # 只要有 session_id，就认为调用成功
    hermes_session_id = None
    lines = output.rsplit("\n", 5) if output else []
    for line in lines:
        stripped = line.strip()
        if stripped.startswith("session_id:"):
            hermes_session_id = stripped.split(":", 1)[1].strip()
            # 移除 session_id 行，保留实际回复内容
            output = output[:output.rfind(line)].strip()
            break

    # 如果找到 session_id，说明 Hermes 执行成功，忽略 returncode
    if hermes_session_id:
        logger.info(f"Hermes CLI 成功: session_id={hermes_session_id}, reply_len={len(output)}")
        return output, hermes_session_id

    # 没有 session_id 的情况
    if returncode != 0:
        # 检查 stdout 中是否有 Hermes 的有效回复内容（排除 traceback）
        # 有效输出的判断：非空且不完全是 traceback
        has_valid_output = output and not output.startswith("Traceback") and len(output) > 10
        if has_valid_output:
            logger.warning(f"Hermes CLI 返回非零但有有效输出(rc={returncode}): {output[:200]}")
            return output, None

        # stderr 中可能有有用的错误信息
        error_msg = err_output[:500] if err_output else f"返回码={returncode}，无有效输出"
        # 截断过长的错误信息，保留尾部（最有用的错误信息在 traceback 尾部）
        if len(error_msg) > 300:
            error_msg = "..." + error_msg[-300:]
        logger.error(f"Hermes CLI 真正失败: rc={returncode}, stderr={err_output[:500] if err_output else '(空)'}, stdout={output[:200] if output else '(空)'}")
        raise RuntimeError(f"Hermes 调用失败: {error_msg}")

    # returncode == 0 但没有 session_id，返回原始输出
    logger.warning(f"Hermes CLI 返回成功但无 session_id: output={output[:200] if output else '(空)'}")
    return output, None


@router.post("/chat", response_model=HermesChatResponse)
async def hermes_chat(req: HermesChatRequest):
    """
    与 Hermes 智能体对话
    - 前端可传入 session_id 恢复上下文
    - 支持通过 skills 参数或消息格式 "使用【xxx】技能：" 加载技能
    - 支持传入 ontology_ids 启用本体知识库查询技能（支持多个知识库）
    - 支持传入 model 选择平台模型管理中配置的模型
    - 返回 Hermes 回复和新的 session_id
    - 必须从前端选择模型，不从其他来源读取模型配置
    - Hermes CLI 必须可用
    """
    if not req.message.strip():
        raise HTTPException(status_code=400, detail="消息不能为空")

    # 检查 Hermes CLI 是否可用
    if not _is_hermes_available():
        raise HTTPException(status_code=503, detail="Hermes CLI 不可用，请检查服务配置")

    session_id = req.session_id or str(uuid.uuid4())

    # 解析模型配置：必须从前端传递的 model 参数读取
    if not req.model:
        raise HTTPException(status_code=400, detail="请先选择模型")

    model_config = await _resolve_model_config(req.model)
    if not model_config or not model_config.get("api_key"):
        raise HTTPException(status_code=400, detail=f"模型配置无效: {req.model}，请检查模型管理中的配置")

    logger.info(f"使用用户选择的模型: {model_config.get('model')}, provider_type={model_config.get('provider_type')}")

    # 解析消息中的技能
    cleaned_message, parsed_skills = parse_skills_from_message(req.message)

    # 合并显式传入的技能和消息中解析的技能
    all_skills = list(set((req.skills or []) + parsed_skills))

    # 如果有技能，使用清理后的消息；否则使用原始消息
    final_message = cleaned_message if parsed_skills else req.message

    # 当使用技能但没有具体消息内容时，传递默认任务描述
    if all_skills and not final_message.strip():
        final_message = "请根据技能定义开始执行任务"

    # 内存中保存会话历史
    if session_id not in _sessions:
        _sessions[session_id] = []

    _sessions[session_id].append({"role": "user", "content": req.message})

    try:
        reply, hermes_session_id = await _call_hermes_cli(
            final_message,
            req.session_id,
            all_skills if all_skills else None,
            req.ontology_ids,
            model_config,
        )
    except RuntimeError as e:
        logger.error(f"Hermes 调用异常: {e}")
        raise HTTPException(status_code=500, detail=str(e))
    except Exception as e:
        logger.error(f"Hermes 未知异常: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Hermes 调用失败: {str(e)}")

    _sessions[session_id].append({"role": "assistant", "content": reply})

    return HermesChatResponse(
        reply=reply,
        session_id=hermes_session_id or session_id,
    )




@router.get("/sessions/{session_id}")
async def get_session(session_id: str):
    """获取会话历史"""
    if session_id not in _sessions:
        raise HTTPException(status_code=404, detail="会话不存在")
    return {"session_id": session_id, "messages": _sessions[session_id]}


@router.delete("/sessions/{session_id}")
async def delete_session(session_id: str):
    """删除会话"""
    _sessions.pop(session_id, None)
    return {"ok": True}


async def _get_first_active_model_config() -> Optional[dict]:
    """获取平台第一个活跃模型提供商的配置（用于初始化 Hermes 默认模型）"""
    try:
        config = get_settings()
        client = ServerApiClient(config)
        result = await client._request("GET", "/model-providers")
        providers = result.get("data", result) if isinstance(result, dict) else result

        if not isinstance(providers, list):
            return None

        for provider in providers:
            status = provider.get("status", "").upper()
            if status != "ACTIVE":
                continue

            api_url = provider.get("apiUrl", "").rstrip("/")
            api_key = provider.get("apiKey", "")
            provider_id = provider.get("id", "")

            if not api_key:
                continue

            # 清理 API URL
            if api_url.endswith("/chat/completions"):
                api_url = api_url[:-len("/chat/completions")]

            # 获取该 provider 的第一个模型
            models_result = await client._request("GET", f"/model-providers/{provider_id}/models")
            models = models_result.get("data", models_result) if isinstance(models_result, dict) else models_result

            if isinstance(models, list) and len(models) > 0:
                first_model = models[0]
                model_id = first_model.get("modelId", first_model.get("model_id", ""))

                logger.info(f"获取默认模型配置: provider={provider.get('name')}, model={model_id}")
                return {
                    "model": model_id,
                    "api_key": api_key,
                    "api_base": api_url,
                    "provider_type": provider.get("type", "CUSTOM"),
                }

        return None

    except Exception as e:
        logger.error(f"获取默认模型配置失败: {e}")
        return None


# Hermes 是否已初始化默认模型
_hermes_initialized = False


async def _init_hermes_default_model() -> bool:
    """初始化 Hermes 默认模型配置（从平台模型管理读取）"""
    global _hermes_initialized

    if _hermes_initialized:
        return True

    if not _is_hermes_available():
        logger.warning("Hermes CLI 未安装，跳过默认模型初始化")
        return False

    model_config = await _get_first_active_model_config()
    if not model_config:
        logger.warning("未找到活跃的模型提供商，无法初始化 Hermes 默认模型")
        return False

    # 写入 Hermes 配置文件
    _write_hermes_config(model_config)
    _hermes_initialized = True
    logger.info(f"Hermes 默认模型已初始化: {model_config.get('model')}")
    return True


@router.get("/status")
async def hermes_status():
    """检查 Hermes 是否可用

    只有两种状态：
    - 可用：Hermes CLI 已安装 且 平台有活跃的模型提供商
    - 不可用：否则
    """
    # 检查平台模型管理是否有活跃的模型提供商
    model_config = await _get_first_active_model_config()
    if not model_config:
        return {
            "available": False,
            "error": "平台模型管理中没有活跃的模型提供商，请先在「模型管理」中配置模型"
        }

    # 检查 Hermes CLI 是否可用
    if not _is_hermes_available():
        return {
            "available": False,
            "error": "Hermes CLI 未安装，请检查 Docker 构建配置"
        }

    # 初始化 Hermes 默认模型（首次调用时执行）
    await _init_hermes_default_model()

    # 检查 Hermes CLI 版本
    try:
        output, _, returncode = await asyncio.get_event_loop().run_in_executor(
            None, lambda: _run_hermes_sync(["hermes", "--version"], timeout=10)
        )
        if returncode != 0:
            return {
                "available": False,
                "error": "Hermes CLI 执行失败，请检查安装"
            }
        return {
            "available": True,
            "version": output
        }
    except FileNotFoundError:
        return {
            "available": False,
            "error": "未找到 Hermes CLI"
        }
    except subprocess.TimeoutExpired:
        return {
            "available": False,
            "error": "Hermes CLI 响应超时"
        }
    except Exception as e:
        return {
            "available": False,
            "error": f"Hermes CLI 异常: {str(e)}"
        }


def _parse_skill_markdown(file_path: str) -> Optional[dict]:
    """解析 SKILL.md 文件，提取元数据"""
    try:
        with open(file_path, 'r', encoding='utf-8') as f:
            content = f.read()

        # 解析 YAML frontmatter
        if content.startswith('---'):
            parts = content.split('---', 2)
            if len(parts) >= 3:
                frontmatter = parts[1].strip()
                # 简单解析 YAML
                metadata = {}
                for line in frontmatter.split('\n'):
                    if ':' in line:
                        key, value = line.split(':', 1)
                        metadata[key.strip()] = value.strip().strip('"').strip("'")

                return {
                    'name': metadata.get('name', ''),
                    'description': metadata.get('description', ''),
                }
        return None
    except Exception as e:
        logger.warning(f"解析技能文件失败 {file_path}: {e}")
        return None


def _fetch_hermes_skills_via_cli() -> List[HermesSkill]:
    """通过 Hermes CLI 获取已安装的技能列表"""
    skills = []
    try:
        # 检查 hermes 是否可用
        if not shutil.which("hermes"):
            logger.warning("未找到 Hermes CLI，跳过 CLI 技能获取")
            return skills

        # 调用 hermes skills list 命令
        result = subprocess.run(
            ["hermes", "skills", "list"],
            capture_output=True,
            text=True,
            timeout=30,
        )

        if result.returncode != 0:
            logger.warning(f"Hermes skills list 命令失败: {result.stderr}")
            return skills

        output = result.stdout
        # 解析表格格式的输出
        # 格式: | Name | Category | Source | Trust |
        lines = output.strip().split('\n')
        in_table = False
        for line in lines:
            line = line.strip()
            # 检测表格开始
            if '| Name' in line or '| name' in line:
                in_table = True
                continue
            # 跳过分隔行
            if in_table and '|---' in line:
                continue
            # 跳过统计行
            if 'hub-installed' in line or 'builtin' in line.lower():
                if '|' not in line or 'hub-installed' in line:
                    continue
            # 解析数据行
            if in_table and line.startswith('|') and line.endswith('|'):
                parts = [p.strip() for p in line.split('|')]
                if len(parts) >= 5:
                    name = parts[1]
                    category = parts[2] if parts[2] else "其他"
                    source = parts[3] if parts[3] else "builtin"
                    if name and name != "Name":
                        skills.append(HermesSkill(
                            name=name,
                            category=category,
                            source=source,
                            description=f"Hermes {category} 技能 ({source})",
                        ))

        logger.info(f"通过 Hermes CLI 获取到 {len(skills)} 个技能")
    except subprocess.TimeoutExpired:
        logger.warning("Hermes skills list 命令超时")
    except Exception as e:
        logger.warning(f"获取 Hermes CLI 技能失败: {e}")

    return skills


async def _fetch_mcp_tools_from_server() -> List[HermesSkill]:
    """从 Java 后端获取 MCP 工具列表作为 Hermes 技能"""
    skills = []
    try:
        config = get_settings()
        # MCP 端点在 Java 后端根路径下（不是 /api/v1）
        mcp_base_url = config.server_api_url.replace("/api/v1", "")
        client = ServerApiClient(config)
        # 临时修改 base_url 用于 MCP 调用
        original_base_url = client.base_url
        client.base_url = mcp_base_url

        # 获取 MCP 工具列表
        http_client = await client._get_client()
        response = await http_client.get("/mcp/tools/list")
        if response.status_code == 200:
            data = response.json()
            tools = data.get("tools", [])
            for tool in tools:
                skill_name = tool.get("name", "")
                if skill_name:
                    skills.append(HermesSkill(
                        name=skill_name,
                        category="MCP工具",
                        source="mcp_server",
                        description=tool.get("description", ""),
                    ))
            logger.info(f"从 MCP Server 获取到 {len(skills)} 个工具")

        # 恢复原始 base_url
        client.base_url = original_base_url
    except Exception as e:
        logger.warning(f"获取 MCP 工具失败: {e}")

    return skills


def _scan_hermes_skills_from_disk() -> List[HermesSkill]:
    """从磁盘扫描 Hermes 技能（按名称去重，相同名称只保留一个）"""
    skills = []
    seen_names = set()  # 用于去重

    # Hermes skills 路径（Linux）
    skills_paths = [
        os.path.expanduser("~/.local/share/hermes/skills"),                     # Linux
    ]
    skills_dir = None
    for path in skills_paths:
        if os.path.exists(path):
            skills_dir = path
            break

    if skills_dir is None:
        logger.warning("Hermes skills 目录不存在")
        return skills

    logger.info(f"扫描 Hermes skills 目录: {skills_dir}")

    # 遍历目录结构: skills/{category}/{skill_name}/SKILL.md
    try:
        for category_name in os.listdir(skills_dir):
            if category_name.startswith('.'):
                continue

            category_path = os.path.join(skills_dir, category_name)
            if not os.path.isdir(category_path):
                continue

            # 检查是否是技能目录（直接包含 SKILL.md）
            skill_md = os.path.join(category_path, 'SKILL.md')
            if os.path.exists(skill_md):
                metadata = _parse_skill_markdown(skill_md)
                if metadata and metadata.get('name'):
                    skill_name = metadata['name']
                    # 去重：如果已存在同名技能，跳过
                    if skill_name not in seen_names:
                        seen_names.add(skill_name)
                        skills.append(HermesSkill(
                            name=skill_name,
                            category=category_name,
                            source='builtin',
                            description=metadata.get('description', ''),
                        ))
                    else:
                        logger.debug(f"跳过重复技能: {skill_name} (目录: {category_name})")
                continue

            # 否则遍历子目录
            for sub_skill_name in os.listdir(category_path):
                if sub_skill_name.startswith('.'):
                    continue

                skill_path = os.path.join(category_path, sub_skill_name)
                if not os.path.isdir(skill_path):
                    continue

                skill_md = os.path.join(skill_path, 'SKILL.md')
                if os.path.exists(skill_md):
                    metadata = _parse_skill_markdown(skill_md)
                    if metadata and metadata.get('name'):
                        skill_name = metadata['name']
                        # 去重：如果已存在同名技能，跳过
                        if skill_name not in seen_names:
                            seen_names.add(skill_name)
                            skills.append(HermesSkill(
                                name=skill_name,
                                category=category_name,
                                source='builtin',
                                description=metadata.get('description', ''),
                            ))
                        else:
                            logger.debug(f"跳过重复技能: {skill_name} (目录: {category_name}/{sub_skill_name})")
    except Exception as e:
        logger.error(f"扫描技能目录失败: {e}")

    logger.info(f"扫描完成，共发现 {len(skills)} 个唯一技能")
    return skills


@router.get("/skills", response_model=List[HermesSkill])
async def hermes_skills():
    """获取 Hermes 技能列表（合并 CLI + MCP Server 工具）"""
    skills = []
    seen_names = set()  # 用于去重

    try:
        # 1. 通过 Hermes CLI 获取已安装技能（同步，优先级最高）
        cli_skills = await asyncio.get_event_loop().run_in_executor(
            None, _fetch_hermes_skills_via_cli
        )
        for skill in cli_skills:
            if skill.name not in seen_names:
                seen_names.add(skill.name)
                skills.append(skill)
        logger.info(f"通过 Hermes CLI 获取到 {len(cli_skills)} 个技能")
    except Exception as e:
        logger.warning(f"获取 Hermes CLI 技能失败: {e}")

    try:
        # 2. 从 MCP Server 获取工具（异步）
        mcp_skills = await _fetch_mcp_tools_from_server()
        for skill in mcp_skills:
            if skill.name not in seen_names:
                seen_names.add(skill.name)
                skills.append(skill)
        logger.info(f"从 MCP Server 获取到 {len(mcp_skills)} 个工具")
    except Exception as e:
        logger.warning(f"获取 MCP 工具失败: {e}")

    try:
        # 3. 从磁盘扫描 Hermes 技能（同步，作为备份）
        disk_skills = _scan_hermes_skills_from_disk()
        for skill in disk_skills:
            if skill.name not in seen_names:
                seen_names.add(skill.name)
                skills.append(skill)
        logger.info(f"从磁盘扫描到 {len(disk_skills)} 个技能")
    except Exception as e:
        logger.warning(f"扫描磁盘技能失败: {e}")

    logger.info(f"合并后共 {len(skills)} 个 Hermes 技能")
    return skills


class HermesStreamRequest(BaseModel):
    message: str
    session_id: Optional[str] = None
    skills: Optional[List[str]] = None
    ontology_ids: Optional[List[str]] = None
    """可选：本体ID列表，用于知识库查询技能"""
    model: Optional[str] = None
    """可选：模型选择，格式为 providerId::modelId，从平台模型管理中选择"""


@router.post("/chat/stream")
async def hermes_chat_stream(req: HermesStreamRequest):
    """
    流式与 Hermes 智能体对话
    - 返回 SSE 流，包含思维链、内容、状态等事件
    - 支持通过 task_id 取消任务
    - 支持传入 ontology_ids 启用本体知识库查询技能（支持多个知识库）
    - 支持传入 model 选择平台模型管理中配置的模型
    - 必须从前端选择模型，不从其他来源读取模型配置
    - Hermes CLI 必须可用
    """
    if not req.message.strip():
        raise HTTPException(status_code=400, detail="消息不能为空")

    # 检查 Hermes CLI 是否可用
    if not _is_hermes_available():
        raise HTTPException(status_code=503, detail="Hermes CLI 不可用，请检查服务配置")

    session_id = req.session_id or str(uuid.uuid4())
    task_id = str(uuid.uuid4())

    # 解析模型配置：必须从前端传递的 model 参数读取
    if not req.model:
        raise HTTPException(status_code=400, detail="请先选择模型")

    model_config = await _resolve_model_config(req.model)
    if not model_config or not model_config.get("api_key"):
        raise HTTPException(status_code=400, detail=f"模型配置无效: {req.model}，请检查模型管理中的配置")

    logger.info(f"使用用户选择的模型: {model_config.get('model')}, provider_type={model_config.get('provider_type')}")

    # 解析消息中的技能
    cleaned_message, parsed_skills = parse_skills_from_message(req.message)
    all_skills = list(set((req.skills or []) + parsed_skills))
    final_message = cleaned_message if parsed_skills else req.message

    if all_skills and not final_message.strip():
        final_message = "请根据技能定义开始执行任务"

    # 如果有 ontology_ids，自动添加 ontomind-kb 技能
    if req.ontology_ids and "ontomind-kb" not in all_skills:
        all_skills.append("ontomind-kb")

    # 内存中保存会话历史
    if session_id not in _sessions:
        _sessions[session_id] = []
    _sessions[session_id].append({"role": "user", "content": req.message})

    # 构建 Hermes 命令
    cmd = ["hermes", "chat", "-q", final_message, "-Q", "--yolo", "-t", "terminal,web"]
    if all_skills:
        cmd.extend(["-s", ",".join(all_skills)])
    # 添加模型参数
    if model_config and model_config.get("model"):
        cmd.extend(["-m", model_config["model"]])

    # 启动进程（传递 ontology_ids 和 model_config 用于设置环境变量）
    try:
        process = _run_hermes_streaming(task_id, cmd, ontology_ids=req.ontology_ids, model_config=model_config)
    except RuntimeError as e:
        raise HTTPException(status_code=500, detail=f"Hermes 进程启动失败: {str(e)}")

    # 记录运行中的任务
    _running_tasks[task_id] = {
        "process": process,
        "cancelled": False,
        "session_id": session_id,
    }

    # 返回 SSE 流
    async def event_generator():
        full_content = []
        hermes_session_id = None

        async for event in _stream_hermes_output(task_id, process, session_id):
            yield event

            # 解析事件内容
            try:
                data = json.loads(event.strip())
                if data.get("type") == "content":
                    full_content.append(data.get("content", ""))
                elif data.get("type") == "session_id":
                    hermes_session_id = data.get("session_id")
                elif data.get("type") == "done":
                    # 保存到会话历史
                    final_reply = "\n".join(full_content)
                    if session_id in _sessions:
                        _sessions[session_id].append({
                            "role": "assistant",
                            "content": final_reply
                        })
            except json.JSONDecodeError:
                pass

    return StreamingResponse(
        event_generator(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Task-Id": task_id,
        }
    )



@router.post("/cancel/{task_id}")
async def cancel_task(task_id: str):
    """
    取消正在运行的 Hermes 任务
    """
    if task_id not in _running_tasks:
        raise HTTPException(status_code=404, detail="任务不存在或已结束")

    task_info = _running_tasks[task_id]
    task_info["cancelled"] = True

    # 尝试终止进程
    process = task_info.get("process")
    if process and process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            process.kill()

    logger.info(f"任务 {task_id} 已标记为取消")
    return {"ok": True, "message": "任务已取消", "task_id": task_id}


@router.get("/tasks")
async def list_running_tasks():
    """列出所有正在运行的任务"""
    return {
        "tasks": [
            {
                "task_id": tid,
                "session_id": info.get("session_id"),
                "cancelled": info.get("cancelled", False)
            }
            for tid, info in _running_tasks.items()
        ]
    }
