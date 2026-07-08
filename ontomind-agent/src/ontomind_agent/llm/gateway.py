"""
OntoMind LLM 网关 - 封装 LiteLLM，提供统一的 LLM 调用接口
"""
import json
import re
from typing import Any, Optional

import litellm
from tenacity import retry, retry_if_exception_type, stop_after_attempt, wait_exponential

from src.ontomind_agent.config import Settings
from src.ontomind_agent.llm.prompts import (
    ENTITY_EXTRACTION_PROMPT,
    NL_TO_SPARQL_PROMPT,
    ONTOLOGY_BLUEPRINT_PROMPT,
    RELATION_EXTRACTION_PROMPT,
    RULE_EXTRACTION_PROMPT,
    SCHEMA_INFER_PROMPT,
    VALIDATION_FIX_PROMPT,
)
from src.ontomind_agent.utils.logger import logger


class LLMGateway:
    """LLM 统一网关"""

    def __init__(self, config: Settings):
        self.config = config
        # litellm 配置：允许自定义 base_url，不丢弃未知参数
        litellm.drop_params = False  # 改为 False，确保自定义参数不被丢弃
        litellm.set_verbose = True   # 开启详细日志便于调试
        self._model_map = {
            "deepseek": config.deepseek_model,
            "deepseek-reasoner": config.deepseek_reasoner_model,
            "qwen": config.qwen_model,
        }

    def _get_model(self, name: str) -> str:
        return self._model_map.get(name, name)

    def _get_api_key(self, model_name: str) -> str:
        if "qwen" in model_name.lower():
            return self.config.qwen_api_key
        return self.config.deepseek_api_key

    @retry(retry=retry_if_exception_type(Exception), stop=stop_after_attempt(3),
           wait=wait_exponential(multiplier=1, min=2, max=30),
           before_sleep=lambda rs: logger.warning(f"LLM 重试 ({rs.attempt_number}/3)"))
    async def chat(self, model: str = "deepseek", messages: Optional[list] = None,
                   prompt: Optional[str] = None, temperature: float = 0.7,
                   max_tokens: Optional[int] = None, api_key: Optional[str] = None,
                   api_base: Optional[str] = None, **kwargs) -> str:
        """通用 LLM 对话接口，max_tokens 为 None 时不传（由模型自行决定）"""
        full_model = self._get_model(model)
        llm_api_key = api_key if api_key is not None else self._get_api_key(model)
        if messages is None:
            messages = [{"role": "user", "content": prompt or ""}]
        try:
            call_kwargs = dict(model=full_model, messages=messages, temperature=temperature,
                               api_key=llm_api_key, timeout=900)
            if max_tokens is not None:
                call_kwargs["max_tokens"] = max_tokens
            if api_base:
                # litellm 新版本使用 base_url，旧版本使用 api_base，同时传递以确保兼容
                call_kwargs["api_base"] = api_base
                call_kwargs["base_url"] = api_base
                logger.info(f"LLM 调用配置: model={full_model}, api_base={api_base}")
            call_kwargs.update(kwargs)
            response = await litellm.acompletion(**call_kwargs)
            return response.choices[0].message.content or ""
        except Exception as e:
            logger.error(f"LLM 调用失败: model={full_model}, api_base={api_base}, error={e}")
            raise

    async def chat_stream(self, model: str = "deepseek", messages: Optional[list] = None,
                          prompt: Optional[str] = None, temperature: float = 0.7,
                          max_tokens: Optional[int] = None, api_key: Optional[str] = None,
                          api_base: Optional[str] = None, **kwargs):
        """流式 LLM 对话接口，max_tokens 为 None 时不传（由模型自行决定）"""
        full_model = self._get_model(model)
        llm_api_key = api_key if api_key is not None else self._get_api_key(model)
        if messages is None:
            messages = [{"role": "user", "content": prompt or ""}]
        finish_reason = None
        self._truncated = False
        try:
            call_kwargs = dict(model=full_model, messages=messages, temperature=temperature,
                               api_key=llm_api_key, stream=True, timeout=900)
            if max_tokens is not None:
                call_kwargs["max_tokens"] = max_tokens
            if api_base:
                # litellm 新版本使用 base_url，旧版本使用 api_base，同时传递以确保兼容
                call_kwargs["api_base"] = api_base
                call_kwargs["base_url"] = api_base
                logger.info(f"LLM 流式调用配置: model={full_model}, api_base={api_base}, api_key_len={len(llm_api_key) if llm_api_key else 0}")
            else:
                logger.info(f"LLM 流式调用配置: model={full_model}, api_base=None (使用默认)")
            call_kwargs.update(kwargs)
            logger.info(f"litellm.acompletion 调用参数: model={full_model}, api_base={call_kwargs.get('api_base')}, base_url={call_kwargs.get('base_url')}")
            response = await litellm.acompletion(**call_kwargs)
            async for chunk in response:
                delta = chunk.choices[0].delta
                if chunk.choices[0].finish_reason:
                    finish_reason = chunk.choices[0].finish_reason
                if delta.content:
                    yield delta.content
        except Exception as e:
            import traceback
            logger.error(f"LLM 流式调用失败: model={full_model}, api_base={api_base}, error={e}")
            logger.error(f"LLM 流式调用失败堆栈: {traceback.format_exc()}")
            # 记录更多调试信息
            logger.error(f"请求参数: model={full_model}, api_key_len={len(llm_api_key) if llm_api_key else 0}, stream=True")
            if api_base:
                logger.error(f"自定义API地址: {api_base}")
            raise
        if finish_reason == "length":
            logger.warning(f"LLM 流式输出被截断(max_tokens={max_tokens}): model={full_model}")
            self._truncated = True
        self._last_finish_reason = finish_reason

    async def chat_json(self, model: str = "deepseek", messages: Optional[list] = None,
                        prompt: Optional[str] = None, temperature: float = 0.3) -> dict:
        """LLM 对话并自动解析 JSON"""
        text = await self.chat(model=model, messages=messages, prompt=prompt, temperature=temperature)
        return self._parse_json(text)

    def _parse_json(self, text: str) -> dict:
        """从响应中提取 JSON，兼容 markdown 包裹、尾部逗号、截断等常见 LLM 输出问题"""
        if not text:
            return {}

        def _try_load(s):
            try:
                return json.loads(s)
            except (json.JSONDecodeError, ValueError):
                return None

        def _fix_trailing_commas(s):
            return re.sub(r',\s*([}\]])', r'\1', s)

        def _try_fix_truncated_json(s):
            """尝试修复被截断的 JSON：补全缺失的闭合括号、引号和字符串值"""
            fixed = s.rstrip()
            # 移除末尾不完整的键值对（如 {"key": "val 或 {"key": [{"iri": ）
            while fixed and fixed[-1] not in ('}', ']', '"', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
                                                'e', 'E', '.', 'l', 'd', 't', 'n', 'f', ' '):
                # 回退到上一个逗号或开括号
                last_comma = fixed.rfind(',')
                last_brace = fixed.rfind('{')
                last_bracket = fixed.rfind('[')
                cut = max(last_comma, last_brace, last_bracket)
                if cut <= 0:
                    break
                fixed = fixed[:cut + 1] if cut == last_comma else fixed[:cut]

            # 统计未闭合的括号和引号
            stack = []
            in_string = False
            escape = False
            for ch in fixed:
                if escape:
                    escape = False
                    continue
                if ch == '\\' and in_string:
                    escape = True
                    continue
                if ch == '"' and not in_string:
                    in_string = True
                elif ch == '"' and in_string:
                    in_string = False
                elif not in_string:
                    if ch in ('{', '['):
                        stack.append(ch)
                    elif ch == '}' and stack and stack[-1] == '{':
                        stack.pop()
                    elif ch == ']' and stack and stack[-1] == '[':
                        stack.pop()

            # 如果字符串未闭合，尝试补全
            if in_string:
                fixed += '"'

            # 补全缺失的闭合括号（从内到外）
            while stack:
                ch = stack.pop()
                fixed += '}' if ch == '{' else ']'

            return fixed

        # 1. 直接解析
        result = _try_load(text) or _try_load(_fix_trailing_commas(text))
        if result:
            return result

        # 2. 尝试最后一个 markdown 代码块（贪婪匹配，避免内部嵌套 ``` 干扰）
        last_block = re.search(r"```(?:json|JSON)?\s*\n?([\s\S]*)\n?```$", text)
        if last_block:
            block_text = last_block.group(1).strip()
            result = _try_load(block_text) or _try_load(_fix_trailing_commas(block_text))
            if result:
                return result

        # 3. 尝试所有 markdown 代码块
        matches = re.findall(r"```(?:json|JSON)?\s*\n?(.*?)\n?```", text, re.DOTALL)
        for m in matches:
            block_text = m.strip()
            result = _try_load(block_text) or _try_load(_fix_trailing_commas(block_text))
            if result:
                return result

        # 4. 尝试 { } 区间
        s, e = text.find("{"), text.rfind("}")
        if s != -1 and e > s:
            section = text[s:e + 1]
            result = _try_load(section) or _try_load(_fix_trailing_commas(section))
            if result:
                return result

        # 5. 尝试修复截断的 JSON（LLM max_tokens 用尽导致）
        s, e = text.find("{"), text.rfind("}")
        if s != -1:
            # 使用到文本末尾（可能没有闭合的 }）
            truncated_section = text[s:]
            fixed = _try_fix_truncated_json(truncated_section)
            if fixed != truncated_section:  # 有修复
                result = _try_load(fixed) or _try_load(_fix_trailing_commas(fixed))
                if result:
                    logger.info("成功修复截断的 JSON")
                    return result

        # 6. 最后尝试：去掉所有非JSON文本，只取 { 到最后一个 } 或文本末尾
        all_braces = list(re.finditer(r'\{', text))
        if all_braces:
            for start_match in reversed(all_braces):
                candidate = text[start_match.start():]
                end_pos = candidate.rfind('}')
                if end_pos > 0:
                    candidate = candidate[:end_pos + 1]
                result = _try_load(candidate) or _try_load(_fix_trailing_commas(candidate))
                if result and isinstance(result, dict) and len(result) > 1:
                    return result
                # 尝试修复截断
                fixed = _try_fix_truncated_json(candidate)
                result = _try_load(fixed) or _try_load(_fix_trailing_commas(fixed))
                if result and isinstance(result, dict) and len(result) > 1:
                    return result

        logger.warning(f"JSON 解析失败: {text[:200]}")
        return {}

    async def extract_entities(self, text: str, schema_hint: Optional[str] = None) -> list:
        """从文本中提取实体"""
        hint = f"## 预定义实体类型\n{schema_hint}" if schema_hint else ""
        prompt = ENTITY_EXTRACTION_PROMPT.format(schema_hint=hint, text=text)
        result = await self.chat_json(model="deepseek", prompt=prompt, temperature=0.3)
        entities = result if isinstance(result, list) else result.get("entities", [])
        logger.info(f"实体提取完成: {len(entities)} 个实体")
        return entities

    async def extract_relations(self, text: str, entities: list) -> list:
        """从文本中提取关系三元组"""
        prompt = RELATION_EXTRACTION_PROMPT.format(
            entities=json.dumps(entities, ensure_ascii=False, indent=2), text=text)
        result = await self.chat_json(model="deepseek", prompt=prompt, temperature=0.3)
        relations = result if isinstance(result, list) else result.get("relations", [])
        logger.info(f"关系提取完成: {len(relations)} 条关系")
        return relations

    async def extract_rules(self, text: str, ontology_context: Optional[str] = None) -> list:
        """从业务文档提取规则"""
        ctx = ontology_context or "暂无本体上下文"
        prompt = RULE_EXTRACTION_PROMPT.format(ontology_context=ctx, text=text)
        result = await self.chat_json(model="deepseek-reasoner", prompt=prompt, temperature=0.3)
        rules = result if isinstance(result, list) else result.get("rules", [])
        logger.info(f"规则提取完成: {len(rules)} 条规则")
        return rules

    async def infer_schema_mapping(self, table_schema: dict, ontology_context: Optional[str] = None) -> list:
        """推断虚拟表到本体的映射"""
        ctx = ontology_context or "暂无本体上下文"
        prompt = SCHEMA_INFER_PROMPT.format(ontology_context=ctx, table_schema=json.dumps(table_schema, ensure_ascii=False, indent=2))
        result = await self.chat_json(model="deepseek", prompt=prompt, temperature=0.3)
        mappings = result if isinstance(result, list) else result.get("mappings", [])
        logger.info(f"Schema 推断完成: {len(mappings)} 条映射")
        return mappings

    async def nl_to_sparql(self, question: str, ontology_schema: str) -> dict:
        """自然语言转 SPARQL"""
        prompt = NL_TO_SPARQL_PROMPT.format(question=question, ontology_schema=ontology_schema)
        result = await self.chat_json(model="qwen", prompt=prompt, temperature=0.3)
        logger.info(f"NL→SPARQL 转换完成")
        return result

    async def generate_ontology_blueprint(self, init_report: dict) -> dict:
        """生成本体蓝图"""
        prompt = ONTOLOGY_BLUEPRINT_PROMPT.format(init_report=json.dumps(init_report, ensure_ascii=False, indent=2))
        result = await self.chat_json(model="deepseek", prompt=prompt, temperature=0.5)
        logger.info(f"本体蓝图生成完成")
        return result

    async def validate_and_fix(self, ontology_data: dict, error_report: str) -> list:
        """验证并修复本体错误"""
        prompt = VALIDATION_FIX_PROMPT.format(
            ontology_data=json.dumps(ontology_data, ensure_ascii=False, indent=2),
            error_report=error_report)
        result = await self.chat_json(model="deepseek-reasoner", prompt=prompt, temperature=0.3)
        fixes = result if isinstance(result, list) else result.get("fixes", [])
        logger.info(f"修复建议生成完成: {len(fixes)} 条建议")
        return fixes
