"""
智能推理路由
提供 LLM 驱动的推断能力：Schema 推断、实体提取、关系提取、规则提取
"""
import json
from typing import Optional
from fastapi import APIRouter, HTTPException, Request
from fastapi.responses import StreamingResponse

from src.ontomind_agent.config import get_settings
from src.ontomind_agent.llm.gateway import LLMGateway
from src.ontomind_agent.llm.prompts import ONTOLOGY_EXTRACTION_SYSTEM_PROMPT
from src.ontomind_agent.models.schemas import (
    EntityExtractionResult,
    RelationExtractionRequest,
    RuleExtractionRequest,
    RuleExtractionResult,
    SchemaInferRequest,
    SchemaInferResponse,
    SchemaMapping,
)
from src.ontomind_agent.services.server_client import ServerApiClient
from src.ontomind_agent.utils.logger import logger

router = APIRouter()


def _get_llm() -> LLMGateway:
    return LLMGateway(get_settings())


def _get_server_client() -> ServerApiClient:
    return ServerApiClient(get_settings())



def _provider_type_to_litellm_prefix(provider_type: str) -> str:
    """将 Java ProviderType 映射为 litellm 模型前缀

    注意：所有 OpenAI 兼容 API（DEEPSEEK、ZHIPU、CUSTOM）都使用 openai/ 前缀，
    通过 api_base 参数指定实际的 API 地址，确保用户配置的 URL 被正确使用。
    """
    mapping = {
        "DEEPSEEK": "openai/",  # DeepSeek API 是 OpenAI 兼容的，使用 openai/ 前缀确保 api_base 生效
        "QWEN": "openai/",      # 通义千问 API 也是 OpenAI 兼容的
        "OPENAI": "openai/",
        "ZHIPU": "openai/",     # 智谱 API 是 OpenAI 兼容的
        "CUSTOM": "openai/",
    }
    return mapping.get(provider_type.upper(), "openai/")


# 模型上下文窗口限制（输入+输出总和）
MODEL_CONTEXT_LIMITS = {
    "deepseek": 131072,
    "openai": 128000,
    "zhipu": 131072,
    "qwen": 131072,
    "custom": 131072,
}

# 模型单次输出上限（API层面的限制）
# 注意：这与上下文窗口是不同的概念！
# 参考：
# - DeepSeek-V3.1 思考模型: 输出上限 64K tokens
# - 智谱 GLM-5: 输出上限 128K tokens（GLM-5.1）
# - Qwen: 输出上限约 8K-16K
# - OpenAI GPT-4: 输出上限 4096
MODEL_OUTPUT_LIMITS = {
    "deepseek": 65536,  # DeepSeek-V3.1 思考模型输出上限 64K tokens
    "openai": 4096,
    "zhipu": 131072,    # 智谱 GLM-5 系列输出上限可达 128K tokens
    "qwen": 16384,
    "custom": 16384,
}


def _calculate_effective_max_tokens(
    model_key: str,
    configured_max_tokens: Optional[int],
    estimated_input_tokens: int,
    default_output_ratio: float = 0.8,
    min_output_tokens: int = 8192,
) -> int:
    """
    计算有效的 max_tokens，综合考虑三个限制：
    1. 模型配置中的 max_tokens（用户在模型管理页面配置的值）
    2. 模型 API 的输出上限（output_limit，不同模型厂商有不同限制）
    3. 可用输出空间（available_output_tokens，取决于输入长度）

    返回：有效的 max_tokens 值
    """
    model_lower = model_key.lower()

    # 获取模型限制
    # 注意：model_key 格式可能是 "openai/glm-5.1"（智谱用 OpenAI 兼容前缀）
    # 所以需要先检查模型名称本身，再检查前缀
    # 优先级：zhipu/glm > deepseek > qwen > openai > custom
    context_limit = 131072  # 默认上下文限制
    output_limit = 16384    # 默认输出限制

    # 特殊处理：智谱 GLM 系列（使用 openai/ 前缀但实际是智谱）
    if "glm" in model_lower or "zhipu" in model_lower:
        context_limit = MODEL_CONTEXT_LIMITS.get("zhipu", 131072)
        output_limit = MODEL_OUTPUT_LIMITS.get("zhipu", 131072)
        logger.info(f"识别为智谱GLM模型: model={model_key}, output_limit={output_limit}")
    elif "deepseek" in model_lower:
        context_limit = MODEL_CONTEXT_LIMITS.get("deepseek", 131072)
        output_limit = MODEL_OUTPUT_LIMITS.get("deepseek", 65536)
        logger.info(f"识别为DeepSeek模型: model={model_key}, output_limit={output_limit}")
    elif "qwen" in model_lower:
        context_limit = MODEL_CONTEXT_LIMITS.get("qwen", 131072)
        output_limit = MODEL_OUTPUT_LIMITS.get("qwen", 16384)
        logger.info(f"识别为Qwen模型: model={model_key}, output_limit={output_limit}")
    elif "gpt" in model_lower or "openai" in model_lower:
        context_limit = MODEL_CONTEXT_LIMITS.get("openai", 128000)
        output_limit = MODEL_OUTPUT_LIMITS.get("openai", 4096)
        logger.info(f"识别为OpenAI模型: model={model_key}, output_limit={output_limit}")
    else:
        logger.info(f"未识别模型类型，使用默认值: model={model_key}, output_limit={output_limit}")

    # 计算可用输出空间
    available_output_tokens = context_limit - estimated_input_tokens - 1000  # 预留1000 tokens缓冲
    if available_output_tokens <= 0:
        logger.error(f"输入({estimated_input_tokens})超过上下文限制({context_limit})，可用输出空间={available_output_tokens}，无法处理")
        return min_output_tokens  # 返回最小值，调用方应该在上游检查并拒绝

    # 确定基准值
    if configured_max_tokens is not None:
        base_max_tokens = configured_max_tokens
        logger.info(f"模型配置 max_tokens: {configured_max_tokens}")
    else:
        base_max_tokens = max(min_output_tokens, int(available_output_tokens * default_output_ratio))
        logger.info(f"模型未配置 max_tokens，动态计算: {base_max_tokens}")

    # 三重限制校验
    # 第一重：不能超过可用空间
    if base_max_tokens > available_output_tokens and available_output_tokens > 0:
        logger.warning(f"基准值({base_max_tokens})超过可用空间({available_output_tokens})，调整")
        max_tokens = available_output_tokens
    else:
        max_tokens = base_max_tokens

    # 第二重：不能超过模型 API 输出上限
    if max_tokens > output_limit:
        logger.warning(f"计算值({max_tokens})超过模型API输出上限({output_limit})，调整")
        max_tokens = output_limit

    logger.info(f"最终 max_tokens={max_tokens} (配置={configured_max_tokens}, API上限={output_limit}, 可用空间={available_output_tokens}, 上下文={context_limit})")
    return max_tokens


async def _resolve_llm_params(provider_id: str, model_id: str, client: ServerApiClient) -> dict:
    """根据 provider_id + model_id 解析 LLM 调用参数 (model, api_key, api_base, max_tokens)"""
    config = get_settings()

    if provider_id and model_id:
        try:
            provider = await client.get_model_provider(provider_id)
            provider_type = provider.get("type", "CUSTOM")
            api_url = provider.get("apiUrl", "").rstrip("/")
            api_key = provider.get("apiKey", "")

            # 调试日志：打印获取到的 provider 配置
            logger.info(f"获取到 provider 配置: id={provider_id}, type={provider_type}, apiUrl={api_url}, apiKey={'***' + api_key[-4:] if len(api_key) > 4 else '(empty)'}")

            # 智能处理 api_url：去掉末尾的 /chat/completions，保留版本号
            api_url_cleaned = api_url.rstrip("/")
            if api_url_cleaned.endswith("/chat/completions"):
                api_url_cleaned = api_url_cleaned[:-len("/chat/completions")]
            api_base = api_url_cleaned if api_url_cleaned else None

            litellm_model = _provider_type_to_litellm_prefix(provider_type) + model_id

            # 从模型配置中读取 max_tokens（始终以模型管理页面配置为准）
            max_tokens = None
            model_config = await client.get_model_config(provider_id, model_id)
            if model_config and model_config.get("maxTokens"):
                max_tokens = int(model_config["maxTokens"])
                logger.info(f"从模型配置读取 max_tokens={max_tokens}: provider={provider.get('name')}, model={model_id}")

            logger.info(f"解析模型(本体提取): provider={provider.get('name')}, type={provider_type}, model={litellm_model}, base={api_base}, max_tokens={max_tokens}")
            return {"model": litellm_model, "api_key": api_key, "api_base": api_base, "max_tokens": max_tokens}
        except Exception as e:
            logger.error(f"获取 provider 配置失败: provider_id={provider_id}, model_id={model_id}, error={e}", exc_info=True)
            # 回退到默认配置，但记录详细错误日志便于排查
            logger.warning(f"回退到默认模型配置(deepseek)，原因: {str(e)}")

    # 回退到默认配置
    if not provider_id or not model_id:
        logger.warning(f"provider_id={provider_id} 或 model_id={model_id} 为空，回退到默认模型配置(deepseek)")
    default_api_key = config.deepseek_api_key
    if not default_api_key:
        logger.error("默认模型 API Key (DEEPSEEK_API_KEY) 未配置，LLM调用将失败")
    return {"model": config.deepseek_model, "api_key": default_api_key, "api_base": None, "max_tokens": None}


@router.post("/infer-schema", response_model=SchemaInferResponse)
async def infer_schema(request: SchemaInferRequest):
    """
    LLM 推断 Schema
    分析虚拟表结构，推荐到本体的映射关系
    """
    try:
        client = _get_server_client()
        llm = _get_llm()

        # 获取虚拟表结构
        tables = await client.get_virtual_tables(request.ontologyId or "")
        if not tables:
            raise HTTPException(status_code=404, detail="未找到关联的虚拟表")

        # 获取本体上下文
        ontology_schema = {}
        if request.ontologyId:
            try:
                ontology_schema = await client.get_ontology_schema(request.ontologyId)
            except Exception:
                pass

        # LLM 推断映射
        ontology_context = str(ontology_schema) if ontology_schema else None
        mappings = await llm.infer_schema_mapping(tables[0] if tables else {}, ontology_context)

        schema_mappings = [
            SchemaMapping(
                column=m.get("column", ""),
                suggestedType=m.get("suggestedType", ""),
                suggestedProperty=m.get("suggestedProperty"),
                confidence=m.get("confidence", 0.0),
                reason=m.get("reason"),
            )
            for m in mappings
        ]

        return SchemaInferResponse(
            suggestedMappings=schema_mappings,
            reviewRequired=any(m.confidence < 0.7 for m in schema_mappings),
        )
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"Schema 推断失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Schema 推断失败: {str(e)}")


@router.post("/extract-entities", response_model=EntityExtractionResult)
async def extract_entities(request: Request):
    """
    从文本中提取实体
    支持指定本体 ID 约束提取范围和 Schema 提示限定实体类型
    """
    try:
        body_data = await request.json()
        text = body_data.get("text", "")
        schema_hint = body_data.get("schemaHint")
        ontology_id = body_data.get("ontologyId")

        llm = _get_llm()

        if not text:
            raise HTTPException(status_code=400, detail="text 参数不能为空")

        # 获取 Schema 提示
        hint = schema_hint
        if not hint and ontology_id:
            try:
                client = _get_server_client()
                schema = await client.get_ontology_schema(ontology_id)
                classes = schema.get("classes", [])
                hint = "预定义类型: " + ", ".join(c.get("name", "") for c in classes) if classes else None
            except Exception:
                pass

        entities = await llm.extract_entities(text, hint)
        return EntityExtractionResult(entities=entities)
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"实体提取失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"实体提取失败: {str(e)}")


@router.post("/extract-relations", response_model=EntityExtractionResult)
async def extract_relations(request: RelationExtractionRequest):
    """
    从文本中提取关系三元组
    可传入已知的实体列表以提高准确性
    """
    try:
        llm = _get_llm()
        relations = await llm.extract_relations(request.text, request.entities)
        return EntityExtractionResult(relations=relations)
    except Exception as e:
        logger.error(f"关系提取失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"关系提取失败: {str(e)}")


@router.post("/extract-rules", response_model=RuleExtractionResult)
async def extract_rules(request: RuleExtractionRequest):
    """
    从业务文档中提取规则
    支持传入本体上下文以引导规则形式化
    """
    try:
        llm = _get_llm()

        # 获取本体上下文
        ontology_context = request.ontologyContext
        if not ontology_context:
            try:
                client = _get_server_client()
                schema = await client.get_ontology_schema("")
                ontology_context = str(schema)
            except Exception:
                ontology_context = None

        rules = await llm.extract_rules(request.text, ontology_context)
        return RuleExtractionResult(rules=rules)
    except Exception as e:
        logger.error(f"规则提取失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"规则提取失败: {str(e)}")


@router.post("/extract-ontology")
async def extract_ontology_from_markdown(request: Request):
    """
    从 Markdown 文档中提取本体模型（W3C OWL2）
    调用 LLM 自动提取：本体类、对象属性、数据属性、业务规则
    生成符合 W3C OWL2 标准的 TTL 内容
    """
    try:
        raw_body = await request.body()
        if not raw_body:
            logger.error("收到本体提取请求但 body 为空，可能 HTTP 协议协商导致 body 丢失")
            raise HTTPException(status_code=400, detail="请求 body 为空，请检查后端到 Agent 的 HTTP 连接配置（确保使用 HTTP/1.1）")
        try:
            body_data = json.loads(raw_body)
        except json.JSONDecodeError as e:
            logger.error(f"请求 body JSON 解析失败: {e}, raw_body[:200]={raw_body[:200]}")
            raise HTTPException(status_code=400, detail=f"请求 body JSON 解析失败: {str(e)}")
        markdown = body_data.get("markdown", "")
        filename = body_data.get("filename", "")
        provider_id = body_data.get("provider_id", "")
        model_id = body_data.get("model_id", "")
        custom_system_prompt = body_data.get("system_prompt", "")

        if not markdown:
            raise HTTPException(status_code=400, detail="markdown 参数不能为空")

        llm = _get_llm()
        client = _get_server_client()
        # 解析 LLM 参数：使用 provider 的 apiUrl 和 apiKey
        try:
            llm_params = await _resolve_llm_params(provider_id, model_id, client)
        except Exception as e:
            logger.error(f"解析LLM参数失败: provider_id={provider_id}, model_id={model_id}, error={e}", exc_info=True)
            raise HTTPException(status_code=500, detail=f"获取AI模型配置失败(请检查模型供应商配置): {str(e)}")

        model_key = llm_params["model"]
        max_tokens = llm_params.get("max_tokens")

        # 校验 API Key
        api_key = llm_params.get("api_key", "")
        if not api_key:
            logger.error(f"API Key 为空: provider_id={provider_id}, model_id={model_id}")
            raise HTTPException(status_code=500, detail="AI模型API Key未配置，请在模型管理页面配置供应商的API Key")

        logger.info(f"开始提取本体: filename={filename}, model={model_key}, max_tokens={max_tokens}, markdown_len={len(markdown)}")

        # 构建 LLM 提示词：用户自定义提示词作为 user_prompt 的补充指令
        if custom_system_prompt:
            user_prompt = f"{custom_system_prompt}\n\n请从以下 Markdown 文档中提取本体模型：\n\n文件名: {filename}\n\n---\n{markdown}\n---"
        else:
            user_prompt = f"请从以下 Markdown 文档中提取本体模型：\n\n文件名: {filename}\n\n---\n{markdown}\n---"
        messages = [{"role": "system", "content": ONTOLOGY_EXTRACTION_SYSTEM_PROMPT}, {"role": "user", "content": user_prompt}]

        result = await llm.chat(
            model=model_key,
            messages=messages,
            temperature=0.3,
            max_tokens=max_tokens,
            api_key=llm_params["api_key"],
            api_base=llm_params["api_base"],
        )

        # 解析 LLM 返回的 JSON
        if isinstance(result, str):
            result = llm._parse_json(result)

        # 校验：检查每个类是否都有数据属性，检查 SWRL 规则是否定义了涉及的类和数据属性
        if result and isinstance(result, dict):
            classes = result.get('classes', [])
            data_properties = result.get('dataProperties', [])
            rules = result.get('rules', [])
            class_iris = {cls.get('iri', '') for cls in classes if cls.get('iri')}
            dp_iris = {dp.get('iri', '') for dp in data_properties if dp.get('iri')}
            # 检查每个类是否都有数据属性
            classes_with_data_prop = set()
            for dp in data_properties:
                domain = dp.get('domain', '')
                if domain:
                    classes_with_data_prop.add(domain)
            for cls in classes:
                cls_iri = cls.get('iri', '')
                if cls_iri and cls_iri not in classes_with_data_prop:
                    logger.warning(f"类 '{cls_iri}' 没有定义数据属性，建议补充")
            # 检查 SWRL 规则是否定义了涉及的类和数据属性
            for rule in rules:
                rule_name = rule.get('name', '未命名规则')
                involved_classes = rule.get('involvedClasses', [])
                involved_dp = rule.get('involvedDataProperties', [])
                if not involved_classes:
                    logger.warning(f"SWRL规则 '{rule_name}' 未定义 involvedClasses，建议补充涉及的类")
                else:
                    for cls_iri in involved_classes:
                        if cls_iri not in class_iris:
                            logger.warning(f"SWRL规则 '{rule_name}' 引用了未定义的类: {cls_iri}")
                if not involved_dp:
                    logger.warning(f"SWRL规则 '{rule_name}' 未定义 involvedDataProperties，建议补充涉及的数据属性")
                else:
                    for dp_iri in involved_dp:
                        if dp_iri not in dp_iris:
                            logger.warning(f"SWRL规则 '{rule_name}' 引用了未定义的数据属性: {dp_iri}")

        return result
    except json.JSONDecodeError as e:
        logger.error(f"LLM 返回结果解析失败: {e}")
        raise HTTPException(status_code=500, detail=f"本体提取结果解析失败: {str(e)}")
    except Exception as e:
        logger.error(f"本体提取失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"本体提取失败: {str(e)}")


@router.post("/extract-ontology-stream")
async def extract_ontology_stream(request: Request):
    """
    流式从 Markdown 文档中提取本体模型（W3C OWL2）
    实时返回 LLM 生成的每个内容片段，最终返回解析后的结构化结果
    """
    try:
        # 直接从 Request 对象解析 JSON body
        raw_body = await request.body()
        if not raw_body:
            logger.error("收到流式本体提取请求但 body 为空，可能 HTTP 协议协商导致 body 丢失")
            raise HTTPException(status_code=400, detail="请求 body 为空，请检查后端到 Agent 的 HTTP 连接配置（确保使用 HTTP/1.1）")
        try:
            body_data = json.loads(raw_body)
        except json.JSONDecodeError as e:
            logger.error(f"请求 body JSON 解析失败: {e}, raw_body[:200]={raw_body[:200]}")
            raise HTTPException(status_code=400, detail=f"请求 body JSON 解析失败: {str(e)}")
        markdown = body_data.get("markdown", "")
        filename = body_data.get("filename", "")
        provider_id = body_data.get("provider_id", "")
        model_id = body_data.get("model_id", "")
        custom_system_prompt = body_data.get("system_prompt", "")

        logger.info(f"收到流式本体提取请求: filename={filename}, provider_id={provider_id}, model_id={model_id}, markdown_len={len(markdown)}")

        if not markdown:
            raise HTTPException(status_code=400, detail="markdown 参数不能为空")

        if not provider_id or not model_id:
            logger.warning(f"provider_id 或 model_id 为空: provider_id={provider_id}, model_id={model_id}，将使用默认模型配置")

        llm = _get_llm()
        client = _get_server_client()

        # 解析 LLM 参数：使用 provider 的 apiUrl 和 apiKey
        try:
            llm_params = await _resolve_llm_params(provider_id, model_id, client)
        except Exception as e:
            logger.error(f"解析LLM参数失败: provider_id={provider_id}, model_id={model_id}, error={e}", exc_info=True)
            raise HTTPException(status_code=500, detail=f"获取AI模型配置失败(请检查模型供应商配置): {str(e)}")

        model_key = llm_params["model"]
        model_max_tokens = llm_params.get("max_tokens")

        # 校验 API Key
        api_key = llm_params.get("api_key", "")
        if not api_key:
            logger.error(f"API Key 为空: provider_id={provider_id}, model_id={model_id}")
            raise HTTPException(status_code=500, detail="AI模型API Key未配置，请在模型管理页面配置供应商的API Key")

        # 构建 LLM 提示词：用户自定义提示词作为 user_prompt 的补充指令
        if custom_system_prompt:
            user_prompt = f"{custom_system_prompt}\n\n请从以下 Markdown 文档中提取本体模型：\n\n文件名: {filename}\n\n---\n{markdown}\n---"
        else:
            user_prompt = f"请从以下 Markdown 文档中提取本体模型：\n\n文件名: {filename}\n\n---\n{markdown}\n---"
        messages = [{"role": "system", "content": ONTOLOGY_EXTRACTION_SYSTEM_PROMPT}, {"role": "user", "content": user_prompt}]

        # 计算总 token 估算
        total_chars = len(ONTOLOGY_EXTRACTION_SYSTEM_PROMPT) + len(user_prompt)
        estimated_input_tokens = total_chars // 4
        logger.info(f"开始流式提取本体: filename={filename}, model={model_key}, max_tokens={model_max_tokens}, markdown_len={len(markdown)}, estimated_input_tokens={estimated_input_tokens}")

        # 检查是否超出上下文限制
        model_lower = model_key.lower()
        context_limit = MODEL_CONTEXT_LIMITS.get("zhipu" if "zhipu" in model_lower or "glm" in model_lower else
                                                  "deepseek" if "deepseek" in model_lower else
                                                  "openai" if "openai" in model_lower or "gpt" in model_lower else
                                                  "qwen" if "qwen" in model_lower else "custom", 131072)

        if estimated_input_tokens > context_limit - 1000:
            error_msg = f"文件内容超出模型上下文限制。文件约 {estimated_input_tokens} tokens，但模型上限仅 {context_limit} tokens。请将大文件拆分为多个小文件后分别提取。"
            logger.error(error_msg)

            async def generate_error():
                yield f"data: {json.dumps({'error': True, 'message': error_msg}, ensure_ascii=False)}\n\n"
            return StreamingResponse(generate_error(), media_type="text/event-stream")

        # 计算有效的 max_tokens（与 file-to-markdown-stream 相同逻辑）
        max_tokens = _calculate_effective_max_tokens(
            model_key=model_key,
            configured_max_tokens=model_max_tokens,
            estimated_input_tokens=estimated_input_tokens,
        )

        async def generate():
            full_text = ""
            try:
                async for content in llm.chat_stream(
                    model=model_key,
                    messages=messages,
                    temperature=0.3,
                    max_tokens=max_tokens,
                    api_key=llm_params["api_key"],
                    api_base=llm_params["api_base"],
                ):
                    full_text += content
                    yield f"data: {json.dumps({'content': content}, ensure_ascii=False)}\n\n"

                logger.info(f"流式提取完成: total_len={len(full_text)}")

                # 检测是否因 max_tokens 限制导致输出被截断
                truncated = getattr(llm, '_truncated', False)
                if truncated:
                    logger.warning(f"流式本体提取输出被截断: total_len={len(full_text)}")
            except Exception as e:
                logger.error(f"LLM 流式调用异常: model={model_key}, error={e}", exc_info=True)
                error_msg = str(e)
                if "timeout" in error_msg.lower():
                    error_msg = f"大模型响应超时: {error_msg}"
                yield f"data: {json.dumps({'error': True, 'message': error_msg}, ensure_ascii=False)}\n\n"
                return

            # 流式完成后，解析完整的 JSON 结果
            try:
                result = llm._parse_json(full_text)
                # 判断解析是否成功：至少要有 name 字段或 classes 数组
                is_valid = (result and isinstance(result, dict)
                            and (result.get('name') or result.get('classes') or result.get('ttlContent')))
                if not is_valid:
                    logger.warning(f"JSON解析结果无效: keys={list(result.keys()) if result else 'None'}, raw_len={len(full_text)}")
                    yield f"data: {json.dumps({'done': True, 'result': result, 'raw_text': full_text}, ensure_ascii=False)}\n\n"
                else:
                    # 确保所有字段都有默认值
                    safe_result = {
                        'name': result.get('name', ''),
                        'description': result.get('description', ''),
                        'classes': result.get('classes', []),
                        'objectProperties': result.get('objectProperties', []),
                        'dataProperties': result.get('dataProperties', []),
                        'rules': result.get('rules', []),
                        'ttlContent': result.get('ttlContent', ''),
                    }
                    # 校验：检查每个类是否都有数据属性，检查 SWRL 规则是否定义了涉及的类和数据属性
                    class_iris = {cls.get('iri', '') for cls in safe_result['classes'] if cls.get('iri')}
                    dp_iris = {dp.get('iri', '') for dp in safe_result['dataProperties'] if dp.get('iri')}
                    classes_with_data_prop = set()
                    for dp in safe_result['dataProperties']:
                        domain = dp.get('domain', '')
                        if domain:
                            classes_with_data_prop.add(domain)
                    for cls in safe_result['classes']:
                        cls_iri = cls.get('iri', '')
                        if cls_iri and cls_iri not in classes_with_data_prop:
                            logger.warning(f"类 '{cls_iri}' 没有定义数据属性，建议补充")
                    for rule in safe_result['rules']:
                        rule_name = rule.get('name', '未命名规则')
                        involved_classes = rule.get('involvedClasses', [])
                        involved_dp = rule.get('involvedDataProperties', [])
                        if not involved_classes:
                            logger.warning(f"SWRL规则 '{rule_name}' 未定义 involvedClasses，建议补充涉及的类")
                        else:
                            for cls_iri in involved_classes:
                                if cls_iri not in class_iris:
                                    logger.warning(f"SWRL规则 '{rule_name}' 引用了未定义的类: {cls_iri}")
                        if not involved_dp:
                            logger.warning(f"SWRL规则 '{rule_name}' 未定义 involvedDataProperties，建议补充涉及的数据属性")
                        else:
                            for dp_iri in involved_dp:
                                if dp_iri not in dp_iris:
                                    logger.warning(f"SWRL规则 '{rule_name}' 引用了未定义的数据属性: {dp_iri}")
                    logger.info(f"本体提取成功: classes={len(safe_result['classes'])}, "
                               f"objProps={len(safe_result['objectProperties'])}, "
                               f"dataProps={len(safe_result['dataProperties'])}, "
                               f"rules={len(safe_result['rules'])}")
                    yield f"data: {json.dumps({'done': True, 'result': safe_result}, ensure_ascii=False)}\n\n"
            except Exception as e:
                logger.error(f"解析提取结果失败: {e}")
                yield f"data: {json.dumps({'done': True, 'result': {}, 'raw_text': full_text, 'parse_error': str(e)}, ensure_ascii=False)}\n\n"

        return StreamingResponse(generate(), media_type="text/event-stream")
    except Exception as e:
        logger.error(f"本体提取流式失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"本体提取失败: {str(e)}")


FILE_TO_MARKDOWN_SYSTEM_PROMPT = (
    "你是专业的格式转换助手，擅长将Word、Excel、PDF、HTML等格式文件内容精准转换为Markdown格式：\n"
    "Word转换：完整还原标题层级、段落格式、列表样式、加粗/斜体等文本格式，表格按Markdown语法重构，图片保留原描述并标注占位提示；\n"
    "Excel转换：将工作表数据转为Markdown表格，保留单元格合并、数值格式，多工作表按「工作表名+表格」结构呈现；\n"
    "PDF转换：提取可编辑文本，还原排版逻辑，图片、图表标注清晰，扫描件OCR识别后按上述规则转换；\n"
    "HTML转换：剥离冗余代码，保留核心文本、标题、列表、表格结构，转换为简洁Markdown格式。"
    "转换需遵循Markdown通用语法，确保内容准确、格式规范、可读性强，无遗漏关键信息"
)


@router.post("/file-to-markdown-stream")
async def file_to_markdown_stream(request: Request):
    """
    流式将文件内容（Word/Excel/PDF/HTML 等的文本提取结果）转换为 Markdown 格式
    实时返回 LLM 生成的每个内容片段
    """
    try:
        # 直接从 Request 对象解析 JSON body
        raw_body = await request.body()
        if not raw_body:
            logger.error("收到文件转Markdown请求但 body 为空，可能 HTTP 协议协商导致 body 丢失")
            raise HTTPException(status_code=400, detail="请求 body 为空，请检查后端到 Agent 的 HTTP 连接配置（确保使用 HTTP/1.1）")
        try:
            body_data = json.loads(raw_body)
        except json.JSONDecodeError as e:
            logger.error(f"请求 body JSON 解析失败: {e}, raw_body[:200]={raw_body[:200]}")
            raise HTTPException(status_code=400, detail=f"请求 body JSON 解析失败: {str(e)}")
        file_content = body_data.get("file_content", "")
        filename = body_data.get("filename", "")
        provider_id = body_data.get("provider_id", "")
        model_id = body_data.get("model_id", "")
        custom_system_prompt = body_data.get("system_prompt", "")

        if not file_content:
            raise HTTPException(status_code=400, detail="file_content 参数不能为空")

        llm = _get_llm()
        client = _get_server_client()
        # 检查文件内容大小，超过 100,000 字符时给出警告（大多数模型上下文限制约 128K tokens）
        content_len = len(file_content)
        logger.info(f"文件转Markdown: filename={filename}, content_len={content_len}")
        if content_len > 100000:
            logger.warning(f"文件内容较大({content_len}字符)，可能超出模型上下文限制，建议拆分文件")
        if content_len > 500000:
            logger.error(f"文件内容过大({content_len}字符)，约 {content_len // 4} tokens，远超模型上下文限制")

        # 解析 LLM 参数：使用 provider 的 apiUrl 和 apiKey
        try:
            llm_params = await _resolve_llm_params(provider_id, model_id, client)
        except Exception as e:
            logger.error(f"解析LLM参数失败: provider_id={provider_id}, model_id={model_id}, error={e}", exc_info=True)
            raise HTTPException(status_code=500, detail=f"获取AI模型配置失败(请检查模型供应商配置): {str(e)}")

        model_key = llm_params["model"]
        model_max_tokens = llm_params.get("max_tokens")  # 模型配置中的 max_tokens

        # 校验 API Key
        api_key = llm_params.get("api_key", "")
        if not api_key:
            logger.error(f"API Key 为空: provider_id={provider_id}, model_id={model_id}")
            raise HTTPException(status_code=500, detail="AI模型API Key未配置，请在模型管理页面配置供应商的API Key")

        logger.info(f"LLM参数解析完成: model_key={model_key}, model_max_tokens={model_max_tokens}")

        system_prompt = custom_system_prompt.strip() if custom_system_prompt else FILE_TO_MARKDOWN_SYSTEM_PROMPT
        # 日志记录使用的提示词（前200字符），便于调试
        logger.info(f"使用系统提示词: {system_prompt[:200]}... (总长度: {len(system_prompt)})")
        user_prompt = f"请将以下文件内容转换为Markdown格式：\n\n文件名: {filename}\n\n---\n{file_content}\n---"
        messages = [{"role": "system", "content": system_prompt}, {"role": "user", "content": user_prompt}]

        # 计算总 token 估算（粗略估算：1 token ≈ 4 字符）
        total_chars = len(system_prompt) + len(user_prompt)
        estimated_input_tokens = total_chars // 4
        logger.info(f"请求估算: total_chars={total_chars}, estimated_input_tokens={estimated_input_tokens}")

        # 检查是否超出上下文限制
        model_lower = model_key.lower()
        context_limit = MODEL_CONTEXT_LIMITS.get("zhipu" if "zhipu" in model_lower or "glm" in model_lower else
                                                  "deepseek" if "deepseek" in model_lower else
                                                  "openai" if "openai" in model_lower or "gpt" in model_lower else
                                                  "qwen" if "qwen" in model_lower else "custom", 131072)

        if estimated_input_tokens > context_limit - 1000:
            # 输入已超过上下文限制
            error_msg = f"文件内容超出模型上下文限制。文件约 {estimated_input_tokens} tokens，但模型上限仅 {context_limit} tokens。请将大文件拆分为多个小文件后分别转换。"
            logger.error(error_msg)

            async def generate_error():
                yield f"data: {json.dumps({'error': True, 'message': error_msg}, ensure_ascii=False)}\n\n"
            return StreamingResponse(generate_error(), media_type="text/event-stream")

        # 计算有效的 max_tokens（使用通用函数）
        max_tokens = _calculate_effective_max_tokens(
            model_key=model_key,
            configured_max_tokens=model_max_tokens,
            estimated_input_tokens=estimated_input_tokens,
        )

        logger.info(f"开始文件转Markdown: filename={filename}, model={model_key}, max_tokens={max_tokens}, estimated_input={estimated_input_tokens}")

        async def generate():
            full_text = ""
            try:
                async for content in llm.chat_stream(
                    model=model_key,
                    messages=messages,
                    temperature=0.3,
                    max_tokens=max_tokens,
                    api_key=llm_params["api_key"],
                    api_base=llm_params["api_base"],
                ):
                    full_text += content
                    yield f"data: {json.dumps({'content': content}, ensure_ascii=False)}\n\n"

                # 检测是否因 max_tokens 限制导致输出被截断
                truncated = getattr(llm, '_truncated', False)
                if truncated:
                    logger.warning(f"文件转Markdown输出被截断: filename={filename}, total_len={len(full_text)}")
                    yield f"data: {json.dumps({'warning': True, 'message': '模型输出达到上限，部分内容可能未完全生成。建议将大文件拆分为多个小文件后分别转换。'}, ensure_ascii=False)}\n\n"

                logger.info(f"文件转Markdown完成: filename={filename}, total_len={len(full_text)}, truncated={truncated}")
                yield f"data: {json.dumps({'done': True, 'markdown': full_text, 'truncated': truncated}, ensure_ascii=False)}\n\n"
            except Exception as e:
                logger.error(f"LLM 流式调用异常(file-to-md): model={model_key}, error={e}", exc_info=True)
                error_msg = str(e)
                if "timeout" in error_msg.lower():
                    error_msg = f"大模型响应超时: {error_msg}"
                elif "closed" in error_msg.lower() or "connection" in error_msg.lower():
                    error_msg = f"AI模型连接中断，请检查API地址和密钥是否正确: {error_msg}"
                elif "api_key" in error_msg.lower() or "auth" in error_msg.lower() or "401" in error_msg:
                    error_msg = "AI模型API密钥无效，请检查模型配置"
                elif "rate" in error_msg.lower() or "429" in error_msg:
                    error_msg = "AI模型请求频率超限，请稍后重试"
                elif "context" in error_msg.lower() or "token" in error_msg.lower() or "length" in error_msg.lower():
                    error_msg = f"文件内容超出模型上下文长度限制，请将大文件拆分后分别转换（输入约 {estimated_input_tokens} tokens）"
                yield f"data: {json.dumps({'error': True, 'message': error_msg}, ensure_ascii=False)}\n\n"

        return StreamingResponse(generate(), media_type="text/event-stream")
    except Exception as e:
        logger.error(f"文件转Markdown流式失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"文件转Markdown失败: {str(e)}")
