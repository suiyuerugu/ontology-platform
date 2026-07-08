"""
自然语言查询路由 - 基于 Agent 架构的本体知识问答
Agent 流程：意图识别 -> 任务规划 -> SPARQL 执行 -> 回答生成
支持流式输出（SSE）
"""
import json
import re
import time
from typing import Optional

import litellm
from fastapi import APIRouter, HTTPException
from fastapi.responses import StreamingResponse

from src.ontomind_agent.config import get_settings
from src.ontomind_agent.llm.prompts import (
    KBQA_ANSWER_GENERATION_PROMPT,
    KBQA_INTENT_PLAN_PROMPT,
    KBQA_INTENT_RECOGNITION_PROMPT,
    KBQA_SPARQL_PLANNING_PROMPT,
    NL_TO_SPARQL_PROMPT,
    ONTOLOGY_KBQA_SYSTEM_PROMPT,
)
from src.ontomind_agent.models.schemas import NLQueryRequest, NLQueryResponse
from src.ontomind_agent.models.trace import TraceEvent, TraceEventType, create_trace_event
from src.ontomind_agent.services.server_client import ServerApiClient
from src.ontomind_agent.utils.logger import logger

router = APIRouter()


# ============================================================
# 辅助函数
# ============================================================

def _extract_ontology_prefixes(schema: dict) -> str:
    """从 Schema 的 IRI 中自动提取本体前缀，生成 SPARQL PREFIX 声明"""
    prefixes = {}
    all_items = list(schema.get("classes", [])) + list(schema.get("objectProperties", [])) + list(schema.get("datatypeProperties", []))
    for item in all_items:
        iri = item.get("iri", "")
        if "#" in iri:
            base, local = iri.rsplit("#", 1)
            if base not in prefixes:
                prefixes[base] = local[:6].lower()  # 取本地名前几个字符做前缀名
        elif "/" in iri:
            base, local = iri.rsplit("/", 1)
            if base not in prefixes:
                prefixes[base] = local[:6].lower()

    # 同时从 TDB2 实际 IRI 中提取前缀
    for iri_str in list(schema.get("tdb2_actual_classes", [])) + list(schema.get("tdb2_actual_predicates", [])):
        if "#" in iri_str:
            base, local = iri_str.rsplit("#", 1)
            if base not in prefixes and local:
                prefixes[base] = "ont"
        elif "/" in iri_str:
            base, local = iri_str.rsplit("/", 1)
            if base not in prefixes and local:
                prefixes[base] = "ont"

    lines = []
    for base, prefix_name in prefixes.items():
        lines.append(f"PREFIX {prefix_name}: <{base}#>")
    return "\n".join(lines) if lines else ""


def _fix_sparql_with_schema(sparql: str, schema: dict) -> str:
    """后处理修正 SPARQL：将 LLM 错误使用的中文label/缩写name/IRI本地名替换为正确的完整 IRI。

    LLM 经常会把中文名（如 '产品名称'）或缩写英文名（如 'productName'）当作 SPARQL 本地名，
    但实际 IRI 是 http://example.org/ontology#hasProductName。
    此函数自动检测并替换，确保查询能命中数据。
    """
    import re as _re

    if not schema:
        return sparql

    # Step 1: 从 schema 构建 label/name/localName → IRI 映射
    ref_to_iri = {}
    for item in list(schema.get("classes", [])) + list(schema.get("objectProperties", [])) + list(schema.get("datatypeProperties", [])):
        iri = item.get("iri", "")
        if not iri:
            continue
        label = (item.get("label") or "").strip()
        name = (item.get("name") or "").strip()
        if label:
            ref_to_iri[label] = iri
            # 支持 "产品·产品名称" → 也添加 "产品名称" 作为别名（LLM 常省略前缀）
            if "·" in label or "." in label:
                short_label = label.split("·")[-1].split(".")[-1].strip()
                if short_label and short_label != label:
                    ref_to_iri[short_label] = iri
        if name and name != label:
            ref_to_iri[name] = iri
        # 也添加 IRI 本地名的映射（如 FinancialProduct），防止 LLM 大小写错误
        local_name = iri.rsplit("#", 1)[-1] if "#" in iri else iri.rsplit("/", 1)[-1]
        if local_name:
            ref_to_iri[local_name] = iri

    # Step 1.5: 从 TDB2 实际 IRI 构建映射（优先级高于数据库 schema）
    # 将 TDB2 中实际存在的本地名 → 完整 IRI，覆盖数据库 schema 中的映射
    tdb2_all_iris = list(schema.get("tdb2_actual_classes", [])) + list(schema.get("tdb2_actual_predicates", []))
    for iri_str in tdb2_all_iris:
        local_name = iri_str.rsplit("#", 1)[-1] if "#" in iri_str else iri_str.rsplit("/", 1)[-1]
        if local_name:
            ref_to_iri[local_name] = iri_str

    if not ref_to_iri:
        return sparql

    # Step 2: 按名称长度降序排列，优先匹配更长的名称（避免子串误替换）
    sorted_refs = sorted(ref_to_iri.items(), key=lambda x: -len(x[0]))

    # Step 3: 按字符串引号切分 SPARQL，只替换非字符串部分（保护 FILTER 中的字面量值）
    parts = _re.split(r'("(?:[^"\\]|\\.)*")', sparql)
    fixed = False
    fix_details = []

    for i in range(len(parts)):
        if i % 2 == 0:  # 非字符串部分才做替换
            original = parts[i]
            for ref, iri in sorted_refs:
                # 匹配 :ref 形式的前缀引用
                # 冒号前: 不能是字母/数字/下划线（排除 URI scheme 如 http:）
                # 冒号后: ref 本身，ref 后面不能紧跟字母/数字/下划线
                # 例如匹配 :产品名称, :productName, :现金管理产品, :起购/起办金额
                new_text = _re.sub(
                    r'(?<![a-zA-Z0-9_]):' + _re.escape(ref) + r'(?![a-zA-Z0-9_])',
                    f'<{iri}>',
                    parts[i],
                )
                if new_text != parts[i]:
                    fix_details.append(f":{ref} → <{iri}>")
                parts[i] = new_text
            if parts[i] != original:
                fixed = True

    if fixed:
        logger.info(f"[Agent] SPARQL 自动修正: {', '.join(fix_details)}")

    sparql = ''.join(parts)

    # Step 4: 剥离使用无实例数据对象属性的三元组模式
    sparql = _strip_forbidden_object_properties(sparql, schema)

    return sparql


def _strip_forbidden_object_properties(sparql: str, schema: dict) -> str:
    """剥离 SPARQL 中使用无实例数据对象属性的三元组模式。

    当对象属性在 TDB2 中没有实例三元组时，任何使用该属性的 SPARQL 模式
    永远无法匹配，导致整个查询返回 0 结果。此函数自动检测并移除这些模式。

    采用"检测-移除"策略：
    1. 检测 SPARQL 中是否使用了禁止属性
    2. 移除所有包含禁止属性的花括号块（FILTER EXISTS、OPTIONAL、子查询等）
    3. 移除直接使用禁止属性的三元组行
    4. 移除孤立的 FILTER 条件
    5. 清理 SELECT 中只由禁止属性引入的变量
    """
    import re as _re

    obj_without_data = schema.get("tdb2_obj_props_without_data", [])

    # Fallback: 如果后端未返回 tdb2_obj_props_without_data，从 schema 对象属性和 TDB2 实际谓词推导
    if not obj_without_data:
        obj_props_from_schema = set()
        for p in schema.get("objectProperties", []):
            iri = p.get("iri", "")
            if iri:
                obj_props_from_schema.add(iri)

        tdb2_preds = set(schema.get("tdb2_actual_predicates", []))
        # Schema中有定义但TDB2中不存在的对象属性 = 无实例数据
        obj_without_data = list(obj_props_from_schema - tdb2_preds)

    if not obj_without_data:
        return sparql

    # 构建禁止属性的匹配模式集合
    forbidden_iris = set()
    forbidden_local_names = set()
    for iri in obj_without_data:
        forbidden_iris.add(f"<{iri}>")
        local = iri.rsplit("#", 1)[-1] if "#" in iri else iri.rsplit("/", 1)[-1]
        forbidden_local_names.add(local)
        # 也记录前缀:localName 形式
        prefix_match = _re.search(rf'PREFIX\s+(\w+):\s*<{_re.escape(iri.rsplit("#", 1)[0] + "#")}>', sparql, _re.IGNORECASE)
        if prefix_match:
            forbidden_iris.add(f"{prefix_match.group(1)}:{local}")

    if not forbidden_iris and not forbidden_local_names:
        return sparql

    # 快速检查 SPARQL 中是否确实使用了禁止属性
    has_forbidden = any(fp in sparql for fp in forbidden_iris)
    if not has_forbidden:
        has_forbidden = any(f":{ln}" in sparql for ln in forbidden_local_names)
    if not has_forbidden:
        return sparql

    logger.info(f"[Agent] 检测到 SPARQL 使用了无实例数据的对象属性，开始剥离: "
                f"{[iri.rsplit('#', 1)[-1] if '#' in iri else iri for iri in obj_without_data]}")

    # === 策略：直接在 SPARQL 文本层面做替换 ===

    modified = sparql
    removal_count = 0

    # 1. 移除包含禁止属性的 FILTER EXISTS { ... } 块（支持嵌套花括号）
    #    例如: FILTER EXISTS { ?product settle:hasTargetCustomer ?customer . ?customer rdf:type settle:Importer . }
    filter_exists_pattern = _re.compile(
        r'FILTER\s+EXISTS\s*\{([^{}]*(?:\{[^{}]*\}[^{}]*)*)\}',
        _re.DOTALL | _re.IGNORECASE
    )
    for m in filter_exists_pattern.finditer(modified):
        block_content = m.group(0)
        if any(fp in block_content for fp in forbidden_iris) or any(f":{ln}" in block_content for ln in forbidden_local_names):
            modified = modified.replace(m.group(0), f"# [自动移除: FILTER EXISTS 使用了无实例数据的对象属性]", 1)
            removal_count += 1
            logger.info(f"[Agent] 移除 FILTER EXISTS 块: {m.group(0)[:120]}...")

    # 2. 移除包含禁止属性的 OPTIONAL { ... } 块
    optional_pattern = _re.compile(
        r'OPTIONAL\s*\{([^{}]*(?:\{[^{}]*\}[^{}]*)*)\}',
        _re.DOTALL | _re.IGNORECASE
    )
    for m in optional_pattern.finditer(modified):
        block_content = m.group(0)
        if any(fp in block_content for fp in forbidden_iris) or any(f":{ln}" in block_content for ln in forbidden_local_names):
            modified = modified.replace(m.group(0), f"# [自动移除: OPTIONAL 使用了无实例数据的对象属性]", 1)
            removal_count += 1
            logger.info(f"[Agent] 移除 OPTIONAL 块: {m.group(0)[:120]}...")

    # 3. 移除直接使用禁止属性的三元组行（?s <forbidden> ?o . 或 ?s prefix:localName ?o .）
    #    以及由此引入的连锁行（?o 作为主语的后续三元组）
    #    先找出所有禁止属性引入的"孤立变量"
    orphaned_vars = set()

    # 在修改后的 SPARQL 的 WHERE 内容中查找
    where_match = _re.search(r'\bWHERE\s*\{(.*)\}\s*(?:LIMIT|OFFSET|ORDER|GROUP|$)', modified, _re.DOTALL | _re.IGNORECASE)
    if not where_match:
        where_match = _re.search(r'\bWHERE\s*\{(.*)\}\s*$', modified, _re.DOTALL | _re.IGNORECASE)

    if where_match:
        where_content = where_match.group(1)

        # 3a. 找出禁止属性直接引入的变量
        for fp in forbidden_iris:
            for m in _re.finditer(rf'\?(\w+)\s+{_re.escape(fp)}\s+\?(\w+)', where_content):
                orphaned_vars.add(m.group(2))
        for ln in forbidden_local_names:
            for m in _re.finditer(rf'\?(\w+)\s+(?:\w+:)?{_re.escape(ln)}\s+\?(\w+)', where_content):
                orphaned_vars.add(m.group(2))

        # 3b. 传递性扩展
        changed = True
        iteration = 0
        while changed and iteration < 10:
            changed = False
            iteration += 1
            for m in _re.finditer(r'\?(\w+)\s+[\w:<>/#\.]+\s+\?(\w+)', where_content):
                if m.group(1) in orphaned_vars and m.group(2) not in orphaned_vars:
                    orphaned_vars.add(m.group(2))
                    changed = True

        # 3c. 逐行移除
        if orphaned_vars:
            lines = where_content.split('\n')
            kept_lines = []
            for line in lines:
                stripped = line.strip()

                # 跳过注释行和空行
                if not stripped or stripped.startswith('#'):
                    kept_lines.append(line)
                    continue

                # 检查是否直接使用禁止属性
                uses_forbidden = any(fp in stripped for fp in forbidden_iris)
                if not uses_forbidden:
                    uses_forbidden = any(f":{ln}" in stripped for ln in forbidden_local_names)

                if uses_forbidden:
                    removal_count += 1
                    logger.info(f"[Agent] 移除禁止属性行: {stripped[:100]}")
                    continue

                # 检查主语是否是孤立变量
                subj_match = _re.match(r'\s*\?(\w+)', stripped)
                if subj_match and subj_match.group(1) in orphaned_vars:
                    removal_count += 1
                    logger.info(f"[Agent] 移除孤立变量行: {stripped[:100]}")
                    continue

                # 检查 FILTER 是否引用了孤立变量
                if stripped.upper().startswith('FILTER') and not stripped.upper().startswith('FILTER EXISTS'):
                    filter_vars = set(_re.findall(r'\?(\w+)', stripped))
                    if filter_vars & orphaned_vars:
                        removal_count += 1
                        logger.info(f"[Agent] 移除引用孤立变量的 FILTER: {stripped[:100]}")
                        continue

                kept_lines.append(line)

            # 重新组装
            new_where_content = '\n'.join(kept_lines)
            new_where_content = _re.sub(r'\n{3,}', '\n\n', new_where_content)

            # 从 SELECT 中移除孤立变量
            select_match = _re.search(r'(SELECT\s+.*?)\s*WHERE', modified, _re.DOTALL | _re.IGNORECASE)
            if select_match:
                select_clause = select_match.group(1)
                select_prefix = modified[:select_match.start()]
                for var in orphaned_vars:
                    select_clause = _re.sub(rf'\s*\?{var}\b', '', select_clause)

                remaining_match = _re.search(r'\}\s*(LIMIT\s+\d+.*|OFFSET\s+\d+.*|ORDER\s+BY.*|$)', modified[where_match.start():], _re.DOTALL | _re.IGNORECASE)
                tail = ""
                if remaining_match:
                    tail_part = remaining_match.group(1).strip()
                    if tail_part:
                        tail = f"\n{tail_part}"

                modified = f"{select_prefix}{select_clause}\nWHERE {{\n{new_where_content}\n}}{tail}"

    if removal_count > 0:
        logger.info(f"[Agent] SPARQL 禁止对象属性剥离完成: 移除 {removal_count} 个模式, "
                    f"孤立变量: {orphaned_vars}")
    else:
        logger.info("[Agent] 检测到禁止属性但未能移除任何模式")

    return modified


def _generate_fallback_sparql(schema: dict) -> str:
    """生成兜底 SPARQL 查询：查询本体中业务类的所有实例概览"""
    # 优先使用 TDB2 实际 IRI
    tdb2_classes = schema.get("tdb2_actual_classes", [])
    tdb2_preds = schema.get("tdb2_actual_predicates", [])

    classes = schema.get("classes", [])
    # 确定 IRI 列表：优先用 TDB2 实际类 IRI（排除 owl/rdfs 等）
    target_iris = []
    if tdb2_classes:
        business_cls = [c for c in tdb2_classes
                        if "owl" not in c.lower() and "rdfs" not in c.lower() and "Resource" not in c]
        target_iris = business_cls[:5]  # 最多查5个类

    if not target_iris:
        if not classes:
            return ""
        for cls in classes:
            t_iri = cls.get("iri", "")
            name = cls.get("name", cls.get("localName", ""))
            if t_iri and not any(kw in name.lower() for kw in ("抽象", "abstract", "base")):
                target_iris.append(t_iri)
            if len(target_iris) >= 5:
                break
        if not target_iris and classes:
            target_iris = [classes[0].get("iri", "")]

    if not target_iris:
        return ""

    # 提取数据属性用于展示：优先用 TDB2 实际属性
    display_props = []

    if tdb2_preds:
        for p in tdb2_preds:
            p_lower = p.lower()
            if any(kw in p_lower for kw in ("name", "label", "productname", "methodname", "stagename")):
                display_props.append(p)
        if not display_props:
            display_props = tdb2_preds[:3]
    else:
        datatype_props = schema.get("datatypeProperties", [])
        for p in datatype_props:
            piri = p.get("iri", "")
            pname = p.get("name", p.get("localName", ""))
            if any(kw in pname.lower() for kw in ("名称", "name", "label", "标题", "备注")):
                display_props.append(piri)
        if not display_props and datatype_props:
            display_props = [p.get("iri", "") for p in datatype_props[:3]]

    # 提取前缀
    prefixes = _extract_ontology_prefixes(schema)

    # 构建属性绑定
    prop_bindings = ""
    prop_vars = ""
    for piri in display_props[:5]:
        local = piri.split("#")[-1] if "#" in piri else piri.split("/")[-1]
        # 变量名去除特殊字符
        safe_local = ''.join(c if c.isalnum() else '_' for c in local)
        prop_bindings += f"\n    OPTIONAL {{ ?instance <{piri}> ?{safe_local} . }}"
        prop_vars += f" ?{safe_local}"

    # 构建 VALUES 子句（支持多个类）
    values_clause = " ".join(f"<{iri}>" for iri in target_iris)

    # 注意：不使用 a/rdfs:subClassOf* 因为 TDB2 无推理支持
    # 使用 rdf:type 直接匹配实例类型
    sparql = f"""PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
{prefixes}
SELECT DISTINCT ?instance ?class{prop_vars}
WHERE {{
    ?instance a ?class .
    VALUES ?class {{ {values_clause} }}
    FILTER(!isBlank(?instance))
    OPTIONAL {{ ?class rdfs:label ?className . }}
{prop_bindings}
}}
LIMIT 20"""
    return sparql


def _check_intent_relevance(question: str, schema: dict) -> str:
    """检查用户问题是否与本体领域相关，当LLM误判为general_chat时用于二次校验。
    返回匹配到的关键词描述字符串，如果不相关返回空字符串。
    """
    if not schema or not question:
        return ""
    
    # 收集本体中所有类和属性的中文名/标签/本地名作为领域关键词
    domain_keywords = set()
    for cls in schema.get("classes", []):
        label = (cls.get("label") or "").strip()
        name = (cls.get("name") or "").strip()
        local_name = ""
        iri = cls.get("iri", "")
        if iri:
            local_name = iri.rsplit("#", 1)[-1] if "#" in iri else iri.rsplit("/", 1)[-1]
        for kw in [label, name, local_name]:
            if kw and len(kw) >= 2:
                domain_keywords.add(kw.lower())
    
    for prop in list(schema.get("objectProperties", [])) + list(schema.get("datatypeProperties", [])):
        label = (prop.get("label") or "").strip()
        name = (prop.get("name") or "").strip()
        # 对 label 按 "·" 或 "." 拆分，取最后部分
        for kw in [label, name]:
            if kw:
                if "·" in kw or "." in kw:
                    short = kw.split("·")[-1].split(".")[-1].strip()
                    if short and len(short) >= 2:
                        domain_keywords.add(short.lower())
                if len(kw) >= 2:
                    domain_keywords.add(kw.lower())
    
    # 从TDB2实际IRI中补充本地名
    for iri_str in list(schema.get("tdb2_actual_classes", [])) + list(schema.get("tdb2_actual_predicates", [])):
        local = iri_str.rsplit("#", 1)[-1] if "#" in iri_str else iri_str.rsplit("/", 1)[-1]
        if local and len(local) >= 2:
            domain_keywords.add(local.lower())
    
    # 通用的业务领域关键词（贸易金融本体常见术语）
    general_business_keywords = {
        "融资", "贷款", "信用证", "出口", "进口", "贸易", "结算", "应收账款",
        "付款", "承兑", "贴现", "买断", "福费廷", "押汇", "保函", "担保",
        "客户", "产品", "金额", "利率", "期限", "阶段", "方式", "追索",
        "银行", "开证", "议付", "托收", "汇款", "风险", "抵押", "质押",
    }
    domain_keywords.update(general_business_keywords)
    
    # 在用户问题中匹配关键词
    question_lower = question.lower()
    matched = []
    for kw in domain_keywords:
        if kw in question_lower:
            matched.append(kw)
    
    if matched:
        return f"匹配关键词: {', '.join(matched[:5])}"
    return ""


def _format_ontology_schema(schema: dict) -> str:
    """格式化本体 Schema 为可读文本（含完整 IRI，确保 LLM 能生成正确的 SPARQL）"""
    # 先提取前缀声明（综合数据库 schema 和 TDB2 实际 IRI）
    prefix_decl = _extract_ontology_prefixes(schema)
    # 补充 TDB2 实际 IRI 的前缀
    tdb2_classes = schema.get("tdb2_actual_classes", [])
    tdb2_preds = schema.get("tdb2_actual_predicates", [])
    tdb2_all_iris = tdb2_classes + tdb2_preds
    if tdb2_all_iris and not prefix_decl:
        # 从 TDB2 实际 IRI 推导前缀
        prefixes = {}
        for iri_str in tdb2_all_iris:
            if "#" in iri_str:
                base, local = iri_str.rsplit("#", 1)
                if base not in prefixes and local:
                    prefixes[base] = "ont"
            elif "/" in iri_str:
                base, local = iri_str.rsplit("/", 1)
                if base not in prefixes and local:
                    prefixes[base] = "ont"
        if prefixes:
            extra_lines = []
            for base, pname in prefixes.items():
                extra_lines.append(f"PREFIX {pname}: <{base}#>")
            prefix_decl = (prefix_decl + "\n" + "\n".join(extra_lines)).strip() if prefix_decl else "\n".join(extra_lines)

    parts = []

    if prefix_decl:
        parts.append("## SPARQL 前缀声明（生成 SPARQL 时请直接复制使用）\n" + prefix_decl)

    classes = schema.get("classes", [])
    if classes:
        class_lines = []
        for c in classes:
            iri = c.get("iri", "")
            label = c.get("label", "")
            name = c.get("name", "")
            desc = c.get("description", "")
            # IRI 放最前面，明确标出本地名
            if iri:
                local_name = iri.rsplit("#", 1)[-1] if "#" in iri else iri.rsplit("/", 1)[-1]
                line = f"  - `<{iri}>` (本地名: {local_name}, 中文名: {label})"
            else:
                line = f"  - {name} ({label})"
            if desc:
                line += f" — {desc}"
            class_lines.append(line)
        parts.append("## 类 (Classes)\n" + "\n".join(class_lines))

    obj_props = schema.get("objectProperties", [])
    if obj_props:
        prop_lines = []
        for p in obj_props:
            iri = p.get("iri", "")
            label = p.get("label", "")
            if iri:
                local_name = iri.rsplit("#", 1)[-1] if "#" in iri else iri.rsplit("/", 1)[-1]
                line = f"  - `<{iri}>` (本地名: {local_name}, 中文名: {label}): {p.get('domain', '')} → {p.get('range', '')}"
            else:
                line = f"  - {p.get('name', '')} ({label}): {p.get('domain', '')} → {p.get('range', '')}"
            prop_lines.append(line)
        parts.append("## 对象属性\n" + "\n".join(prop_lines))

    data_props = schema.get("datatypeProperties", [])
    if data_props:
        prop_lines = []
        for p in data_props:
            iri = p.get("iri", "")
            label = p.get("label", "")
            if iri:
                local_name = iri.rsplit("#", 1)[-1] if "#" in iri else iri.rsplit("/", 1)[-1]
                line = f"  - `<{iri}>` (本地名: {local_name}, 中文名: {label}): {p.get('domain', '')} [{p.get('range', '')}]"
            else:
                line = f"  - {p.get('name', '')} ({label}): {p.get('domain', '')} [{p.get('range', '')}]"
            prop_lines.append(line)
        parts.append("## 数据属性\n" + "\n".join(prop_lines))

    # ★ 关键补充：TDB2 知识图谱中实际存在的类和属性 IRI
    # 这是运行时从 TDB2 探测到的，优先级最高！
    if tdb2_classes or tdb2_preds:
        tdb2_lines = []
        tdb2_lines.append("⚠️ **以下是从知识图谱（TDB2）中实际探测到的类和属性 IRI，生成 SPARQL 时必须优先使用这些 IRI！**")
        tdb2_lines.append("")
        if tdb2_classes:
            tdb2_lines.append("### 实际存在的类（rdf:type）")
            for c in tdb2_classes:
                local = c.rsplit("#", 1)[-1] if "#" in c else c.rsplit("/", 1)[-1]
                tdb2_lines.append(f"  - `<{c}>` (本地名: {local})")
        if tdb2_preds:
            tdb2_lines.append("### 实际存在的业务属性")
            for p in tdb2_preds:
                local = p.rsplit("#", 1)[-1] if "#" in p else p.rsplit("/", 1)[-1]
                tdb2_lines.append(f"  - `<{p}>` (本地名: {local})")
        tdb2_lines.append("")
        tdb2_lines.append("⚠️ **如果上面的 Schema 定义中的 IRI 与这里的实际 IRI 不一致，必须以这里的实际 IRI 为准！**")

        # ★ 新增：标注对象属性是否有实例数据
        obj_with_data = schema.get("tdb2_obj_props_with_data", [])
        obj_without_data = schema.get("tdb2_obj_props_without_data", [])
        if obj_without_data:
            tdb2_lines.append("")
            tdb2_lines.append("🚫 **以下对象属性在知识图谱中只有 Schema 定义，没有任何实例三元组数据！在 SPARQL 查询中使用这些属性遍历将返回 0 结果，请勿在 WHERE 子句中用这些属性做路径遍历！**")
            for p in obj_without_data:
                local = p.rsplit("#", 1)[-1] if "#" in p else p.rsplit("/", 1)[-1]
                tdb2_lines.append(f"  - ❌ `<{p}>` (本地名: {local}) — 无实例数据，禁止用于 SPARQL 遍历")
            tdb2_lines.append("")
            tdb2_lines.append("💡 **替代方案：对于上述无实例数据的对象属性，请改用对应的数据属性（DatatypeProperty）通过 FILTER 匹配字面量值。**")
            tdb2_lines.append("例如：不要用 `?product <...hasTargetCustomer> ?customer . ?customer rdf:type :Importer`，")
            tdb2_lines.append("而应直接查询 `?product rdf:type :FinancingProduct` 并用数据属性（如 productName、productCategory、relatedSettlement）的 FILTER 条件筛选。")
        if obj_with_data:
            tdb2_lines.append("")
            tdb2_lines.append("✅ **以下对象属性在知识图谱中有实例三元组数据，可以安全用于 SPARQL 遍历：**")
            for p in obj_with_data:
                local = p.rsplit("#", 1)[-1] if "#" in p else p.rsplit("/", 1)[-1]
                tdb2_lines.append(f"  - ✅ `<{p}>` (本地名: {local}) — 有实例数据")

        # ★ 新增：数据属性的实际采样值，帮助 LLM 了解真实数据词汇
        data_prop_samples = schema.get("tdb2_data_prop_samples", {})
        if data_prop_samples:
            tdb2_lines.append("")
            tdb2_lines.append("📋 **数据属性实际存储值采样（生成 FILTER 条件时请参考这些真实值，使用同义词/模糊匹配覆盖语义相近的词）：**")
            for prop_iri, values in data_prop_samples.items():
                local = prop_iri.rsplit("#", 1)[-1] if "#" in prop_iri else prop_iri.rsplit("/", 1)[-1]
                vals_str = ", ".join(f'"{v}"' for v in values[:5])
                tdb2_lines.append(f"  - `{local}` 实际值示例: [{vals_str}]")

        parts.append("## ★ TDB2 知识图谱实际数据结构（最高优先级）\n" + "\n".join(tdb2_lines))

    return "\n\n".join(parts) if parts else json.dumps(schema, ensure_ascii=False, indent=2)


def _format_ontology_summary(schema: dict) -> str:
    """生成本体简要摘要（用于意图识别），包含类和属性的详细标签帮助 LLM 判断相关性"""
    classes = schema.get("classes", [])
    obj_props = schema.get("objectProperties", [])
    data_props = schema.get("datatypeProperties", [])
    tdb2_classes = schema.get("tdb2_actual_classes", [])
    tdb2_preds = schema.get("tdb2_actual_predicates", [])
    summary = f"本体包含 {len(classes)} 个类、{len(obj_props)} 个对象属性、{len(data_props)} 个数据属性"
    if tdb2_classes:
        summary += f"，TDB2 实际存在 {len(tdb2_classes)} 个类"
    summary += "。\n"
    if classes:
        class_descs = []
        for c in classes[:20]:
            label = c.get("label", c.get("name", ""))
            comment = c.get("comment", "") or c.get("description", "")
            if comment and len(comment) > 80:
                comment = comment[:80] + "..."
            if comment:
                class_descs.append(f"{label}({comment})")
            else:
                class_descs.append(label)
        summary += f"主要类: {', '.join(class_descs)}"
    if tdb2_classes:
        # 补充 TDB2 实际类名
        tdb2_local_names = []
        for c in tdb2_classes[:20]:
            local = c.rsplit("#", 1)[-1] if "#" in c else c.rsplit("/", 1)[-1]
            if "owl" not in c.lower() and "rdfs" not in c.lower() and "Resource" not in c:
                tdb2_local_names.append(local)
        if tdb2_local_names:
            summary += f"\nTDB2 实际类: {', '.join(tdb2_local_names)}"
    if data_props:
        prop_labels = [p.get("label", p.get("name", "")) for p in data_props[:15]]
        summary += f"\n数据属性: {', '.join(prop_labels)}"
    if tdb2_preds:
        tdb2_pred_names = []
        for p in tdb2_preds[:15]:
            local = p.rsplit("#", 1)[-1] if "#" in p else p.rsplit("/", 1)[-1]
            tdb2_pred_names.append(local)
        summary += f"\nTDB2 实际属性: {', '.join(tdb2_pred_names)}"
    return summary


def _format_chat_history(messages: list) -> str:
    """格式化对话历史"""
    if not messages:
        return "（无历史对话）"
    lines = []
    for msg in messages[-6:]:  # 保留最近6条
        role = "用户" if msg.get("role") == "user" else "助手"
        content = msg.get("content", "")
        if len(content) > 200:
            content = content[:200] + "..."
        lines.append(f"{role}: {content}")
    return "\n".join(lines)


def _sse_event(data: dict) -> str:
    """构造 SSE 事件"""
    return f"data: {json.dumps(data, ensure_ascii=False)}\n\n"


def _parse_model_key(model_key: str) -> tuple:
    """解析 providerId::modelId 格式，返回 (provider_id, model_id)"""
    if "::" in model_key:
        parts = model_key.split("::", 1)
        return parts[0].strip(), parts[1].strip()
    return None, model_key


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


async def _resolve_llm_params(model_key: str, client: ServerApiClient) -> dict:
    """根据 model_key 解析 LLM 调用参数 (model, api_key, api_base, max_tokens)"""
    config = get_settings()
    provider_id, model_id = _parse_model_key(model_key)

    if provider_id:
        # 从 Java 后端获取 provider 配置
        try:
            provider = await client.get_model_provider(provider_id)
            provider_type = provider.get("type", "CUSTOM")
            api_url = provider.get("apiUrl", "").rstrip("/")
            api_key = provider.get("apiKey", "")

            # 智能处理 api_url：去掉末尾的 /chat/completions，保留用户配置的版本号
            # 智谱: https://open.bigmodel.cn/api/paas/v4
            # DeepSeek: https://api.deepseek.com/v1
            # Qwen: https://dashscope.aliyuncs.com/compatible-mode/v1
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
                logger.info(f"从模型配置读取 max_tokens={max_tokens}: model={model_id}")

            logger.info(f"解析模型: provider={provider.get('name')}, type={provider_type}, model={litellm_model}, base={api_base}, max_tokens={max_tokens}")
            return {"model": litellm_model, "api_key": api_key, "api_base": api_base, "max_tokens": max_tokens}
        except Exception as e:
            logger.warning(f"获取 provider 配置失败: {e}, 回退到默认模型")

    # 回退到默认配置
    return {"model": config.deepseek_model, "api_key": config.deepseek_api_key, "api_base": None, "max_tokens": None}


# ============================================================
# Agent 核心流程
# ============================================================

async def _agent_intent_recognition(
    question: str, schema: dict, chat_history: list, llm_params: dict
) -> dict:
    """Step 1: 意图识别"""
    start_time = time.time()

    ontology_summary = _format_ontology_summary(schema)
    history_text = _format_chat_history(chat_history)
    prompt = KBQA_INTENT_RECOGNITION_PROMPT.format(
        ontology_summary=ontology_summary,
        chat_history=history_text,
        user_input=question,
    )
    result = await _call_llm_json(llm_params, prompt=prompt, temperature=0.1)
    intent = result.get("intent", "general_chat")
    confidence = result.get("confidence", 0.5)
    reasoning = result.get("reasoning", "")
    rewritten = result.get("rewritten_question", question)

    # ★ 意图二次校验：当LLM误判为 general_chat 但问题涉及本体领域时，修正为 sparql_query
    if intent == "general_chat":
        corrected = _check_intent_relevance(question, schema)
        if corrected:
            intent = "sparql_query"
            confidence = max(confidence, 0.7)
            reasoning = f"[自动修正] LLM判断为general_chat，但问题涉及本体领域({corrected})，修正为sparql_query"
            logger.info(f"[Agent] 意图自动修正: general_chat -> sparql_query (匹配: {corrected})")

    duration_ms = int((time.time() - start_time) * 1000)
    logger.info(f"[Agent] 意图识别: intent={intent}, confidence={confidence}, rewritten={rewritten}, 耗时={duration_ms}ms")
    return {
        "intent": intent,
        "confidence": confidence,
        "reasoning": reasoning,
        "rewritten_question": rewritten or question,
    }


async def _agent_task_planning(
    question: str, schema: dict, intent_result: dict, llm_params: dict
) -> dict:
    """Step 2: 任务规划 - 根据意图生成查询计划"""
    start_time = time.time()
    intent = intent_result["intent"]
    question_to_use = intent_result["rewritten_question"]

    # 非查询类意图，直接返回概念解释或结构分析的 prompt 信息
    if intent == "concept_explain":
        schema_text = _format_ontology_schema(schema)
        return {
            "plan": "concept_explain",
            "steps": [],
            "explanation": "基于本体 Schema 进行概念解释",
            "ontology_schema": schema_text,
        }
    elif intent == "structure_analysis":
        schema_text = _format_ontology_schema(schema)
        return {
            "plan": "structure_analysis",
            "steps": [],
            "explanation": "基于本体 Schema 进行结构分析",
            "ontology_schema": schema_text,
        }
    elif intent == "general_chat":
        return {
            "plan": "general_chat",
            "steps": [],
            "explanation": "一般性对话，不涉及 SPARQL 查询",
        }

    # SPARQL 查询意图：生成查询计划
    schema_text = _format_ontology_schema(schema)
    intent_analysis = f"意图: {intent}, 置信度: {intent_result['confidence']}, 理由: {intent_result['reasoning']}"

    prompt = KBQA_SPARQL_PLANNING_PROMPT.format(
        ontology_schema=schema_text,
        question=question_to_use,
        intent_analysis=intent_analysis,
    )
    result = await _call_llm_json(llm_params, prompt=prompt, temperature=0.2)
    plan = result.get("plan", "single_step")
    steps = result.get("steps", [])
    explanation = result.get("explanation", "")

    duration_ms = int((time.time() - start_time) * 1000)
    logger.info(f"[Agent] 任务规划: plan={plan}, steps={len(steps)}, 耗时={duration_ms}ms")
    return {"plan": plan, "steps": steps, "explanation": explanation}


async def _agent_intent_and_plan(
    question: str, schema: dict, chat_history: list, llm_params: dict
) -> tuple:
    """合并意图识别+任务规划为单次LLM调用（流式接口专用，减少等待时间）"""
    start_time = time.time()

    ontology_summary = _format_ontology_summary(schema)
    schema_text = _format_ontology_schema(schema)
    history_text = _format_chat_history(chat_history)

    prompt = KBQA_INTENT_PLAN_PROMPT.format(
        ontology_summary=ontology_summary,
        ontology_schema=schema_text,
        chat_history=history_text,
        user_input=question,
    )
    result = await _call_llm_json(llm_params, prompt=prompt, temperature=0.1)

    # 解析意图
    intent = result.get("intent", "general_chat")
    confidence = result.get("confidence", 0.5)
    reasoning = result.get("reasoning", "")
    rewritten = result.get("rewritten_question", question)

    # ★ 意图二次校验：当LLM误判为 general_chat 但问题涉及本体领域时，修正为 sparql_query
    if intent == "general_chat":
        corrected = _check_intent_relevance(question, schema)
        if corrected:
            intent = "sparql_query"
            confidence = max(confidence, 0.7)
            reasoning = f"[自动修正] LLM判断为general_chat，但问题涉及本体领域({corrected})，修正为sparql_query"
            rewritten = rewritten or question
            logger.info(f"[Agent] 意图自动修正: general_chat -> sparql_query (匹配: {corrected})")

    intent_result = {
        "intent": intent,
        "confidence": confidence,
        "rewritten_question": rewritten or question,
    }

    # 解析规划
    if intent in ("concept_explain", "structure_analysis", "general_chat"):
        plan = {
            "plan": intent,
            "steps": [],
            "explanation": result.get("explanation", ""),
            "ontology_schema": schema_text,
        }
    else:
        # SPARQL 查询意图
        steps = result.get("steps", [])

        # ★ 如果意图被修正为 sparql_query，但LLM原始返回中没有steps（因为误判为general_chat），
        # 需要重新调用LLM生成SPARQL查询计划
        if not steps and intent == "sparql_query":
            logger.info("[Agent] 意图被修正为sparql_query，但无查询步骤，重新生成SPARQL计划...")
            intent_analysis = f"意图: sparql_query, 置信度: {confidence}, 理由: {reasoning}"
            plan_prompt = KBQA_SPARQL_PLANNING_PROMPT.format(
                ontology_schema=schema_text,
                question=rewritten or question,
                intent_analysis=intent_analysis,
            )
            plan_result = await _call_llm_json(llm_params, prompt=plan_prompt, temperature=0.2)
            steps = plan_result.get("steps", [])
            plan_explanation = plan_result.get("explanation", result.get("explanation", ""))
        else:
            plan_explanation = result.get("explanation", "")

        plan = {
            "plan": result.get("plan", "multi_step"),
            "steps": steps,
            "explanation": plan_explanation,
        }

    duration_ms = int((time.time() - start_time) * 1000)
    logger.info(f"[Agent] 意图+规划(合并): intent={intent}, plan={plan.get('plan')}, steps={len(plan.get('steps', []))}, 耗时={duration_ms}ms")
    return intent_result, plan


async def _agent_execute_queries(
    client: ServerApiClient, ontology_id: str, plan: dict, schema: dict = None
) -> list:
    """Step 3: 渐进式执行 SPARQL 查询（精确 -> 放宽 -> 兜底，有结果即停止）"""
    results = []
    steps = plan.get("steps", [])
    total_bindings = 0

    for i, step in enumerate(steps):
        sparql = step.get("sparql", "")
        description = step.get("description", f"步骤{i+1}")
        if not sparql:
            continue

        # 如果前面的查询已经有足够结果，跳过后续放宽查询
        if total_bindings > 0 and step.get("purpose") in ("relaxed_match", "fallback_browse"):
            logger.info(f"[Agent] 跳过查询 {i+1}（已有 {total_bindings} 条结果）: {description}")
            continue

        logger.info(f"[Agent] 执行查询 {i+1}/{len(steps)}: {description}")
        try:
            # 自动修正 SPARQL 中的中文label/缩写name → 正确IRI
            sparql = _fix_sparql_with_schema(sparql, schema)
            query_result = await client.execute_sparql(sparql, ontology_id)
            data = query_result.get("data", query_result) if isinstance(query_result, dict) else query_result
            # 兼容 Result<T> 包装
            if isinstance(data, dict) and "data" in data:
                data = data["data"]
            bindings = data.get("bindings", data.get("results", [])) if isinstance(data, dict) else []
            count = len(bindings) if isinstance(bindings, list) else 0
            total_bindings += count

            step_result = {
                "step": i + 1,
                "description": description,
                "sparql": sparql,
                "purpose": step.get("purpose", ""),
                "success": True,
                "result_count": count,
                "results": bindings if isinstance(bindings, list) else [],
            }
        except Exception as e:
            logger.warning(f"[Agent] 查询失败: {description}, error={e}")
            step_result = {
                "step": i + 1,
                "description": description,
                "sparql": sparql,
                "purpose": step.get("purpose", ""),
                "success": False,
                "error": str(e),
                "results": [],
            }
        results.append(step_result)

    logger.info(f"[Agent] 查询执行完成: 共 {total_bindings} 条结果, 执行了 {len(results)} 步")
    return results


async def _call_llm_json(llm_params: dict, prompt: str = None, messages: list = None, temperature: float = 0.3) -> dict:
    """调用 LLM 并解析 JSON 返回"""
    start_time = time.time()
    model = llm_params.get("model", "unknown")

    import re as _re
    text = await _call_llm_chat(llm_params, prompt=prompt, messages=messages, temperature=temperature)
    if not text:
        logger.warning(f"[Agent] LLM返回空内容, model={llm_params.get('model')}")
        return {}
    # 处理 deepseek-reasoner 等推理模型的 <think/> 标签输出
    # 推理模型可能输出 <think reasoning_content>...</think\n>实际JSON
    think_pattern = _re.compile(r'<think[^>]*>[\s\S]*?</think\s*>', _re.IGNORECASE)
    text_cleaned = think_pattern.sub('', text).strip()
    if text_cleaned:
        text = text_cleaned
    # 尝试直接解析
    try:
        result = json.loads(text)
        duration_ms = int((time.time() - start_time) * 1000)
        logger.info(f"[Agent] LLM JSON解析成功, model={model}, 耗时={duration_ms}ms")
        return result
    except (json.JSONDecodeError, ValueError):
        pass
    # 尝试提取 markdown 代码块中的 JSON
    m = _re.search(r'```(?:json)?\s*([\s\S]*?)```', text)
    if m:
        try:
            result = json.loads(m.group(1).strip())
            duration_ms = int((time.time() - start_time) * 1000)
            logger.info(f"[Agent] LLM JSON解析成功(从代码块), model={model}, 耗时={duration_ms}ms")
            return result
        except (json.JSONDecodeError, ValueError):
            pass
    # 尝试提取文本中最后一个完整的 JSON 对象 {...}
    brace_count = 0
    last_start = -1
    for i, ch in enumerate(text):
        if ch == '{':
            if brace_count == 0:
                last_start = i
            brace_count += 1
        elif ch == '}':
            brace_count -= 1
            if brace_count == 0 and last_start >= 0:
                candidate = text[last_start:i+1]
                try:
                    result = json.loads(candidate)
                    duration_ms = int((time.time() - start_time) * 1000)
                    logger.info(f"[Agent] LLM JSON解析成功(提取对象), model={model}, 耗时={duration_ms}ms")
                    return result
                except (json.JSONDecodeError, ValueError):
                    last_start = -1
    duration_ms = int((time.time() - start_time) * 1000)
    logger.warning(f"[Agent] LLM JSON解析失败, model={llm_params.get('model')}, text[:200]={text[:200]}, 耗时={duration_ms}ms")
    return {}


async def _call_llm_chat(llm_params: dict, prompt: str = None, messages: list = None, temperature: float = 0.7, max_tokens: int = None) -> str:
    """调用 LLM 非流式接口，max_tokens 优先使用 llm_params 中的值（即模型管理页面配置的值）"""
    start_time = time.time()
    model = llm_params.get("model", "unknown")

    # max_tokens 优先级：调用方显式传入 > llm_params 中的值（模型管理页面配置） > 不传（由模型自行决定）
    effective_max_tokens = max_tokens or llm_params.get("max_tokens")
    if messages is None:
        messages = [{"role": "user", "content": prompt or ""}]
    kwargs = {
        "model": llm_params["model"],
        "messages": messages,
        "temperature": temperature,
        "timeout": 900,
    }
    if effective_max_tokens:
        kwargs["max_tokens"] = effective_max_tokens
    if llm_params.get("api_key"):
        kwargs["api_key"] = llm_params["api_key"]
    if llm_params.get("api_base"):
        kwargs["api_base"] = llm_params["api_base"]
    try:
        response = await litellm.acompletion(**kwargs)
        content = response.choices[0].message.content or ""
        duration_ms = int((time.time() - start_time) * 1000)
        logger.info(f"[Agent] LLM调用成功, model={model}, 返回{len(content)}字符, 耗时={duration_ms}ms")
        return content
    except litellm.BadRequestError as e:
        # 如果 litellm 不认识 provider 前缀（如 zhipu/），自动改用 openai/ 前缀重试
        if "NOT provided" in str(e) and llm_params.get("api_base"):
            model_id = kwargs["model"].split("/", 1)[-1] if "/" in kwargs["model"] else kwargs["model"]
            fallback_model = f"openai/{model_id}"
            logger.warning(f"[Agent] litellm 不支持 {kwargs['model']}，自动降级为 {fallback_model} (api_base={llm_params.get('api_base')})")
            kwargs["model"] = fallback_model
            response = await litellm.acompletion(**kwargs)
            content = response.choices[0].message.content or ""
            duration_ms = int((time.time() - start_time) * 1000)
            logger.info(f"[Agent] LLM调用成功(fallback), model={fallback_model}, 返回{len(content)}字符, 耗时={duration_ms}ms")
            return content
        duration_ms = int((time.time() - start_time) * 1000)
        logger.error(f"[Agent] LLM调用失败, model={model}, error={e}, 耗时={duration_ms}ms")
        raise


async def _call_llm_stream(llm_params: dict, messages: list = None, prompt: str = None,
                            temperature: float = 0.7, max_tokens: int = None):
    """调用 LLM 流式接口，max_tokens 优先使用 llm_params 中的值（即模型管理页面配置的值）"""
    # max_tokens 优先级：调用方显式传入 > llm_params 中的值（模型管理页面配置） > 不传（由模型自行决定）
    effective_max_tokens = max_tokens or llm_params.get("max_tokens")
    if messages is None:
        messages = [{"role": "user", "content": prompt or ""}]
    kwargs = {
        "model": llm_params["model"],
        "messages": messages,
        "temperature": temperature,
        "timeout": 900,
        "stream": True,
    }
    if effective_max_tokens:
        kwargs["max_tokens"] = effective_max_tokens
    if llm_params.get("api_key"):
        kwargs["api_key"] = llm_params["api_key"]
    if llm_params.get("api_base"):
        kwargs["api_base"] = llm_params["api_base"]

    # 如果 litellm 不认识 provider 前缀（如 zhipu/），自动改用 openai/ 前缀
    model_to_use = kwargs["model"]
    need_fallback = False
    try:
        response = await litellm.acompletion(**kwargs)
    except litellm.BadRequestError as e:
        if "NOT provided" in str(e) and llm_params.get("api_base"):
            model_id = kwargs["model"].split("/", 1)[-1] if "/" in kwargs["model"] else kwargs["model"]
            fallback_model = f"openai/{model_id}"
            logger.warning(f"[Agent] litellm 不支持 {kwargs['model']}，自动降级为 {fallback_model} (api_base={llm_params.get('api_base')})")
            kwargs["model"] = fallback_model
            model_to_use = fallback_model
            need_fallback = True
            response = await litellm.acompletion(**kwargs)
        else:
            raise

    finish_reason = None
    async for chunk in response:
        delta = chunk.choices[0].delta
        if chunk.choices[0].finish_reason:
            finish_reason = chunk.choices[0].finish_reason
        if delta.content:
            yield delta.content
    if finish_reason == "length":
        logger.warning(f"LLM 流式输出被截断(max_tokens={max_tokens}): model={model_to_use}")


async def _agent_generate_answer(
    question: str, intent_result: dict, plan: dict,
    query_results: list, llm_params: dict
) -> str:
    """Step 4: 生成最终回答"""
    prompt = KBQA_ANSWER_GENERATION_PROMPT.format(
        question=question,
        intent=json.dumps(intent_result, ensure_ascii=False),
        query_process=json.dumps({"plan": plan, "executions": query_results}, ensure_ascii=False, indent=2),
        results=json.dumps(query_results, ensure_ascii=False, indent=2) if query_results else "无查询结果",
    )
    answer = await _call_llm_chat(llm_params, prompt=prompt, temperature=0.5)
    return answer.strip()


async def _agent_direct_answer(
    question: str, intent_result: dict, plan: dict, llm_params: dict
) -> str:
    """对于非 SPARQL 查询意图，直接由 LLM 基于本体 Schema 回答"""
    schema_text = plan.get("ontology_schema", "")
    intent = intent_result["intent"]
    question_to_use = intent_result["rewritten_question"]

    if intent == "concept_explain":
        prompt = f"请基于以下本体 Schema，解释用户的问题。\n\n## 本体 Schema\n{schema_text}\n\n## 用户问题\n{question_to_use}\n\n请给出详细的概念解释。"
    elif intent == "structure_analysis":
        prompt = f"请基于以下本体 Schema，分析回答用户的问题。\n\n## 本体 Schema\n{schema_text}\n\n## 用户问题\n{question_to_use}\n\n请给出本体结构分析。"
    else:
        # general_chat 等其他意图：如果有本体 Schema，也带上以提供领域知识
        if schema_text:
            prompt = f"""你是一个专业助手，请回答用户的问题。以下是当前本体知识库的 Schema 信息，如果问题与本体领域相关，请结合本体知识回答。

## 本体 Schema
{schema_text}

## 用户问题
{question_to_use}"""
        else:
            prompt = question_to_use

    answer = await _call_llm_chat(llm_params, prompt=prompt, temperature=0.5)
    return answer.strip()


# ============================================================
# API 端点
# ============================================================

@router.post("/query/nl", response_model=NLQueryResponse)
async def natural_language_query(request: NLQueryRequest):
    """
    自然语言查询（非流式，兼容旧接口）
    """
    try:
        config = get_settings()
        client = ServerApiClient(config)
        model_key = request.model if hasattr(request, 'model') and request.model else "qwen"
        chat_history = request.messages if hasattr(request, 'messages') and request.messages else []

        # 解析模型参数
        llm_params = await _resolve_llm_params(model_key, client)

        # 获取本体 Schema + TDB2 实际数据结构
        schema = {}
        try:
            schema = await client.get_ontology_schema(request.ontologyId)
            # 同时探测 TDB2 中的实际类和属性 IRI
            try:
                probe_data = await client.probe_schema(request.ontologyId)
                probe = probe_data.get("data", probe_data) if isinstance(probe_data, dict) else probe_data
                if isinstance(probe, dict) and "data" in probe:
                    probe = probe["data"]
                if isinstance(probe, dict):
                    schema["tdb2_actual_classes"] = probe.get("classes", [])
                    schema["tdb2_actual_predicates"] = probe.get("businessPredicates", [])
                    schema["tdb2_model"] = probe.get("model", "")
            except Exception as probe_err:
                logger.warning(f"[Agent] TDB2 探测失败（非致命）: {probe_err}")
        except Exception as e:
            logger.warning(f"获取本体 Schema 失败: {e}")

        # Agent 流程
        intent_result = await _agent_intent_recognition(request.question, schema, chat_history, llm_params)
        plan = await _agent_task_planning(request.question, schema, intent_result, llm_params)

        sparql_query = ""
        query_results = []

        if intent_result["intent"] == "sparql_query" and plan.get("steps"):
            query_results = await _agent_execute_queries(client, request.ontologyId, plan, schema)
            if query_results:
                # 取第一个有结果的查询的 SPARQL 语句
                first_with_result = next((r for r in query_results if r.get("result_count", 0) > 0), query_results[0])
                sparql_query = first_with_result.get("sparql", "")
            # 保留完整的 query_results（含空结果），让 LLM 基于所有查询做推理

        if intent_result["intent"] == "sparql_query":
            answer = await _agent_generate_answer(request.question, intent_result, plan, query_results, llm_params)
        else:
            answer = await _agent_direct_answer(request.question, intent_result, plan, llm_params)

        has_results = any(r.get("result_count", 0) > 0 for r in query_results) if query_results else False
        confidence = 0.8 if has_results else 0.5

        return NLQueryResponse(
            answer=answer,
            sparqlQuery=sparql_query or None,
            results=query_results[0].get("results", []) if query_results and query_results[0].get("result_count", 0) > 0 else None,
            confidence=confidence,
        )

    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"自然语言查询失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"自然语言查询失败: {str(e)}")


@router.post("/query/nl-stream")
async def natural_language_query_stream(request: dict):
    """
    Agent 流式本体知识问答（SSE）
    请求体:
    - question: 用户问题
    - ontologyId: 本体 ID
    - model: LLM 模型 key（格式: providerId::modelId）
    - messages: 对话历史 [{"role": "user|assistant", "content": "..."}]
    """
    try:
        question = request.get("question", "").strip()
        ontology_id = request.get("ontologyId", "")
        model_key = request.get("model", "qwen")
        chat_history = request.get("messages", [])

        if not question:
            raise HTTPException(status_code=400, detail="问题不能为空")
        if not ontology_id:
            raise HTTPException(status_code=400, detail="ontologyId 不能为空")

        config = get_settings()
        client = ServerApiClient(config)

        async def generate():
            try:
                # 0. 解析模型参数并发送开始信号
                llm_params = await _resolve_llm_params(model_key, client)
                yield _sse_event({"type": "start", "model": llm_params["model"]})

                # trace事件收集列表
                collected_trace_events: list[TraceEvent] = []

                def trace_emitter(event: TraceEvent):
                    """收集trace事件并发送SSE"""
                    collected_trace_events.append(event)
                    # 通过 _sse_event 发送trace事件
                    return _sse_event({"type": "trace", "event": event.model_dump()})

                # 1. 获取本体 Schema + 探测 TDB2 实际数据结构
                yield _sse_event({"type": "step", "step": "schema_loading", "message": "正在加载本体 Schema..."})
                schema = {}
                try:
                    schema = await client.get_ontology_schema(ontology_id)
                    # 同时探测 TDB2 中的实际类和属性 IRI，补充到 schema 中
                    try:
                        probe_data = await client.probe_schema(ontology_id)
                        probe = probe_data.get("data", probe_data) if isinstance(probe_data, dict) else probe_data
                        if isinstance(probe, dict) and "data" in probe:
                            probe = probe["data"]
                        if isinstance(probe, dict):
                            schema["tdb2_actual_classes"] = probe.get("classes", [])
                            schema["tdb2_actual_predicates"] = probe.get("businessPredicates", [])
                            schema["tdb2_model"] = probe.get("model", "")
                            schema["tdb2_obj_props_with_data"] = probe.get("objectPropertiesWithData", [])
                            schema["tdb2_obj_props_without_data"] = probe.get("objectPropertiesWithoutData", [])
                            schema["tdb2_data_prop_samples"] = probe.get("dataPropertySamples", {})
                            logger.info(f"[Agent] TDB2 探测: {len(probe.get('classes', []))} 个实际类, "
                                        f"{len(probe.get('businessPredicates', []))} 个业务属性, "
                                        f"对象属性: {len(probe.get('objectPropertiesWithData', []))}有数据/"
                                        f"{len(probe.get('objectPropertiesWithoutData', []))}无数据, "
                                        f"数据属性采样: {len(probe.get('dataPropertySamples', {}))}个")
                    except Exception as probe_err:
                        logger.warning(f"[Agent] TDB2 探测失败（非致命）: {probe_err}")

                    msg = f"Schema 加载完成: {len(schema.get('classes', []))} 个类"
                    if schema.get("tdb2_actual_classes"):
                        msg += f", TDB2 实际 {len(schema['tdb2_actual_classes'])} 个类"
                    yield _sse_event({"type": "step_done", "step": "schema_loading", "success": True,
                                       "message": msg})
                except Exception as e:
                    logger.warning(f"获取本体 Schema 失败: {e}")
                    yield _sse_event({"type": "step_done", "step": "schema_loading", "success": False,
                                       "message": f"Schema 加载失败: {e}"})

                # 2. 意图识别 + 任务规划（合并为一次LLM调用，减少等待）
                yield _sse_event({"type": "step", "step": "intent_plan", "message": "正在分析意图并规划查询策略..."})

                # 发送意图识别开始trace事件
                yield _sse_event({
                    "type": "trace",
                    "event": create_trace_event(
                        TraceEventType.INTENT_START, "意图识别与规划",
                        category="intent", status="running",
                        message="正在分析用户意图并规划查询策略..."
                    ).model_dump()
                })

                intent_result, plan = await _agent_intent_and_plan(
                    question, schema, chat_history, llm_params
                )

                # 发送意图识别结果trace事件
                yield _sse_event({
                    "type": "trace",
                    "event": create_trace_event(
                        TraceEventType.INTENT_RESULT, "意图识别结果",
                        category="intent", status="success",
                        message=f"意图: {intent_result['intent']}, 置信度: {intent_result['confidence']:.2f}",
                        data={"intent": intent_result['intent'], "confidence": intent_result['confidence']}
                    ).model_dump()
                })

                # 发送任务规划结果trace事件
                yield _sse_event({
                    "type": "trace",
                    "event": create_trace_event(
                        TraceEventType.PLAN_RESULT, "任务规划结果",
                        category="plan", status="success",
                        message=f"规划类型: {plan.get('plan')}, 步骤数: {len(plan.get('steps', []))}",
                        data={"plan": plan.get('plan'), "steps_count": len(plan.get('steps', []))}
                    ).model_dump()
                })

                intent_msg = f"意图: {intent_result['intent']}"
                if plan.get("explanation"):
                    intent_msg += f" — {plan['explanation']}"
                yield _sse_event({
                    "type": "step_done", "step": "intent_plan", "success": True,
                    "data": {"intent": intent_result, "plan": plan.get("plan"), "explanation": plan.get("explanation")},
                    "message": intent_msg,
                })

                # 3. 执行查询（渐进式：精确 -> 放宽 -> 兜底，有结果即停止）
                query_results = []
                sparql_query = ""
                total_bindings = 0
                is_sparql_intent = intent_result["intent"] == "sparql_query" and plan.get("steps")
                # 低置信度兜底：当意图非 sparql_query 且置信度 < 0.7 时，强制尝试一次兜底查询
                is_low_confidence_fallback = (
                    not is_sparql_intent
                    and intent_result["confidence"] < 0.7
                )
                if is_sparql_intent:
                    for i, step in enumerate(plan["steps"]):
                        sparql = step.get("sparql", "")
                        if not sparql:
                            continue
                        purpose = step.get("purpose", "")
                        desc = step.get("description", f"查询 {i+1}")

                        # 已有结果时跳过放宽/兜底查询
                        if total_bindings > 0 and purpose in ("relaxed_match", "fallback_browse"):
                            continue

                        yield _sse_event({"type": "step", "step": f"query_{i+1}", "message": f"正在执行: {desc}..."})

                        try:
                            # 自动修正 SPARQL 中的中文label/缩写name → 正确IRI
                            sparql = _fix_sparql_with_schema(sparql, schema)
                            logger.info(f"[Agent] 查询{i+1} SPARQL (修正后):\n{sparql}")
                            query_result = await client.execute_sparql(sparql, ontology_id)
                            data = query_result.get("data", query_result) if isinstance(query_result, dict) else query_result
                            if isinstance(data, dict) and "data" in data:
                                data = data["data"]
                            bindings = data.get("bindings", data.get("results", [])) if isinstance(data, dict) else []
                            count = len(bindings) if isinstance(bindings, list) else 0
                            total_bindings += count

                            query_results.append({
                                "step": i + 1, "description": desc, "sparql": sparql,
                                "purpose": purpose,
                                "success": True, "result_count": count, "results": bindings if isinstance(bindings, list) else [],
                            })
                            sparql_query = sparql
                            yield _sse_event({"type": "step_done", "step": f"query_{i+1}", "success": True,
                                               "data": {"sparql": sparql, "result_count": count},
                                               "message": f"查询完成: {count} 条结果"})
                        except Exception as e:
                            query_results.append({
                                "step": i + 1, "description": desc, "sparql": sparql,
                                "purpose": purpose,
                                "success": False, "error": str(e), "results": [],
                            })
                            yield _sse_event({"type": "step_done", "step": f"query_{i+1}", "success": False,
                                               "message": f"查询失败: {e}"})

                    # 3c. 全部 SPARQL 查询返回 0 结果时：用已缓存的 TDB2 实际 IRI 构建兜底查询
                    if total_bindings == 0 and is_sparql_intent:
                        actual_classes = schema.get("tdb2_actual_classes", [])
                        actual_preds = schema.get("tdb2_actual_predicates", [])

                        if actual_classes and actual_preds:
                            yield _sse_event({"type": "step", "step": "schema_probe",
                                               "message": "所有查询返回 0 结果，正在用 TDB2 实际数据结构构建兜底查询..."})
                            try:
                                # 找到业务类（排除 owl/rdfs/Resource 等）
                                business_classes = [c for c in actual_classes
                                                    if "owl" not in c.lower()
                                                    and "rdfs" not in c.lower()
                                                    and "Resource" not in c]
                                if business_classes:
                                    # 从实际属性中找到关键属性
                                    name_pred = None
                                    desc_preds = []
                                    for p in actual_preds:
                                        p_lower = p.lower()
                                        if any(kw in p_lower for kw in ("name", "label", "名称", "productname", "hasProductName")):
                                            name_pred = p
                                        elif any(kw in p_lower for kw in ("category", "分类", "remark", "备注", "client", "客户", "phase", "阶段", "settlement", "结算", "description", "描述", "special", "特殊", "applicable", "适用")):
                                            desc_preds.append(p)

                                    # 构建兜底查询：获取所有业务类的实例及关键属性
                                    prop_optionals = ""
                                    prop_vars = ""
                                    for idx, dp in enumerate(desc_preds[:6]):
                                        local_name = dp.split("#")[-1] if "#" in dp else dp.split("/")[-1]
                                        prop_optionals += f"\n    OPTIONAL {{ ?instance <{dp}> ?{local_name} }}"
                                        prop_vars += f" ?{local_name}"

                                    if len(business_classes) <= 5:
                                        values_clause = " ".join(f"<{c}>" for c in business_classes)
                                        probe_sparql = (
                                            f"SELECT DISTINCT ?instance ?class ?name{prop_vars} WHERE {{\n"
                                            f"  ?instance a ?class .\n"
                                            f"  VALUES ?class {{ {values_clause} }}\n"
                                            f"  FILTER(!isBlank(?instance))\n"
                                            f"  OPTIONAL {{ ?instance rdfs:label ?name }}\n"
                                            f"  {f'OPTIONAL {{ ?instance <{name_pred}> ?name }}' if name_pred else ''}"
                                            f"{prop_optionals}\n"
                                            f"}} LIMIT 30"
                                        )
                                    else:
                                        probe_sparql = (
                                            f"SELECT DISTINCT ?instance ?class ?name{prop_vars} WHERE {{\n"
                                            f"  ?instance a <{business_classes[0]}> .\n"
                                            f"  FILTER(!isBlank(?instance))\n"
                                            f"  OPTIONAL {{ ?instance rdfs:label ?name }}\n"
                                            f"  {f'OPTIONAL {{ ?instance <{name_pred}> ?name }}' if name_pred else ''}"
                                            f"{prop_optionals}\n"
                                            f"}} LIMIT 30"
                                        )

                                    try:
                                        probe_query_result = await client.execute_sparql(probe_sparql, ontology_id)
                                        pdata = probe_query_result.get("data", probe_query_result) if isinstance(probe_query_result, dict) else probe_query_result
                                        if isinstance(pdata, dict) and "data" in pdata:
                                            pdata = pdata["data"]
                                        pbindings = pdata.get("bindings", pdata.get("results", [])) if isinstance(pdata, dict) else []
                                        pcount = len(pbindings) if isinstance(pbindings, list) else 0

                                        if pcount > 0:
                                            total_bindings = pcount
                                            query_results.append({
                                                "step": len(plan.get("steps", [])) + 1,
                                                "description": "TDB2 Schema 兜底查询",
                                                "sparql": probe_sparql,
                                                "purpose": "probe_fallback",
                                                "success": True, "result_count": pcount,
                                                "results": pbindings,
                                                "probe_info": {
                                                    "actual_classes": business_classes[:10],
                                                    "actual_predicates": actual_preds[:20],
                                                },
                                            })
                                            sparql_query = probe_sparql
                                            logger.info(f"[Agent] 兜底查询成功: {pcount} 条结果")

                                        yield _sse_event({
                                            "type": "step_done", "step": "schema_probe", "success": True,
                                            "data": {"actual_classes": business_classes[:10],
                                                    "actual_predicates": actual_preds[:20],
                                                    "probe_result_count": pcount},
                                            "message": f"探测到 {len(business_classes)} 个业务类、{len(actual_preds)} 个业务属性，兜底查询: {pcount} 条结果"
                                        })
                                    except Exception as probe_ex:
                                        logger.warning(f"[Agent] 兜底查询执行失败: {probe_ex}")
                                        yield _sse_event({"type": "step_done", "step": "schema_probe", "success": False,
                                                           "message": f"兜底查询失败: {probe_ex}"})
                                else:
                                    yield _sse_event({"type": "step_done", "step": "schema_probe", "success": True,
                                                       "message": "命名图中无业务类（可能仅含 TBox 定义）"})
                            except Exception as probe_err:
                                logger.warning(f"[Agent] Schema Probe 失败: {probe_err}")
                                yield _sse_event({"type": "step_done", "step": "schema_probe", "success": False,
                                                   "message": f"Schema 探测失败: {probe_err}"})
                        else:
                            # 没有缓存的 TDB2 数据，尝试实时探测
                            yield _sse_event({"type": "step", "step": "schema_probe",
                                               "message": "所有查询返回 0 结果，正在探测 TDB2 中的实际数据结构..."})
                            try:
                                probe_data = await client.probe_schema(ontology_id)
                                probe = probe_data.get("data", probe_data) if isinstance(probe_data, dict) else probe_data
                                if isinstance(probe, dict) and "data" in probe:
                                    probe = probe["data"]

                                actual_classes = probe.get("classes", []) if isinstance(probe, dict) else []
                                actual_preds = probe.get("businessPredicates", []) if isinstance(probe, dict) else []

                                business_classes = [c for c in actual_classes
                                                    if "owl" not in c.lower()
                                                    and "rdfs" not in c.lower()
                                                    and "Resource" not in c]

                                if business_classes and actual_preds:
                                    name_pred = None
                                    desc_preds = []
                                    for p in actual_preds:
                                        p_lower = p.lower()
                                        if any(kw in p_lower for kw in ("name", "label", "productname", "hasProductName")):
                                            name_pred = p
                                        elif any(kw in p_lower for kw in ("category", "分类", "client", "客户", "phase", "阶段", "settlement", "结算", "applicable", "适用")):
                                            desc_preds.append(p)

                                    prop_optionals = ""
                                    prop_vars = ""
                                    for dp in desc_preds[:6]:
                                        local_name = dp.split("#")[-1] if "#" in dp else dp.split("/")[-1]
                                        prop_optionals += f"\n    OPTIONAL {{ ?instance <{dp}> ?{local_name} }}"
                                        prop_vars += f" ?{local_name}"

                                    values_clause = " ".join(f"<{c}>" for c in business_classes[:5])
                                    probe_sparql = (
                                        f"SELECT DISTINCT ?instance ?class ?name{prop_vars} WHERE {{\n"
                                        f"  ?instance a ?class .\n"
                                        f"  VALUES ?class {{ {values_clause} }}\n"
                                        f"  FILTER(!isBlank(?instance))\n"
                                        f"  OPTIONAL {{ ?instance rdfs:label ?name }}\n"
                                        f"  {f'OPTIONAL {{ ?instance <{name_pred}> ?name }}' if name_pred else ''}"
                                        f"{prop_optionals}\n"
                                        f"}} LIMIT 30"
                                    )

                                    probe_query_result = await client.execute_sparql(probe_sparql, ontology_id)
                                    pdata = probe_query_result.get("data", probe_query_result) if isinstance(probe_query_result, dict) else probe_query_result
                                    if isinstance(pdata, dict) and "data" in pdata:
                                        pdata = pdata["data"]
                                    pbindings = pdata.get("bindings", pdata.get("results", [])) if isinstance(pdata, dict) else []
                                    pcount = len(pbindings) if isinstance(pbindings, list) else 0

                                    if pcount > 0:
                                        total_bindings = pcount
                                        query_results.append({
                                            "step": len(plan.get("steps", [])) + 1,
                                            "description": "TDB2 实时探测兜底查询",
                                            "sparql": probe_sparql,
                                            "purpose": "probe_fallback",
                                            "success": True, "result_count": pcount,
                                            "results": pbindings,
                                        })
                                        sparql_query = probe_sparql

                                    yield _sse_event({
                                        "type": "step_done", "step": "schema_probe", "success": True,
                                        "data": {"actual_classes": business_classes[:10],
                                                "probe_result_count": pcount},
                                        "message": f"探测到 {len(business_classes)} 个业务类，兜底查询: {pcount} 条结果"
                                    })
                                else:
                                    yield _sse_event({"type": "step_done", "step": "schema_probe", "success": True,
                                                       "message": "探测完成：命名图中无业务数据"})
                            except Exception as probe_err:
                                logger.warning(f"[Agent] Schema Probe 失败: {probe_err}")
                                yield _sse_event({"type": "step_done", "step": "schema_probe", "success": False,
                                                   "message": f"Schema 探测失败: {probe_err}"})

                # 3b. 低置信度兜底：意图非 sparql_query 时，自动尝试查询本体中核心类的实例
                elif is_low_confidence_fallback:
                    logger.info(f"[Agent] 低置信度兜底: intent={intent_result['intent']}, confidence={intent_result['confidence']}，尝试兜底查询")
                    yield _sse_event({"type": "step", "step": "query_fallback", "message": "正在尝试查询本体知识库..."})
                    try:
                        # 生成兜底 SPARQL：查询本体中所有类的实例概览
                        fallback_sparql = _generate_fallback_sparql(schema)
                        if fallback_sparql:
                            fallback_sparql = _fix_sparql_with_schema(fallback_sparql, schema)
                            query_result = await client.execute_sparql(fallback_sparql, ontology_id)
                            data = query_result.get("data", query_result) if isinstance(query_result, dict) else query_result
                            if isinstance(data, dict) and "data" in data:
                                data = data["data"]
                            bindings = data.get("bindings", data.get("results", [])) if isinstance(data, dict) else []
                            count = len(bindings) if isinstance(bindings, list) else 0
                            if count > 0:
                                total_bindings = count
                                query_results.append({
                                    "step": 0, "description": "兜底查询",
                                    "sparql": fallback_sparql, "purpose": "fallback_browse",
                                    "success": True, "result_count": count, "results": bindings,
                                })
                                sparql_query = fallback_sparql
                            yield _sse_event({"type": "step_done", "step": "query_fallback", "success": True,
                                               "data": {"sparql": fallback_sparql, "result_count": count},
                                               "message": f"兜底查询完成: {count} 条结果"})
                        else:
                            yield _sse_event({"type": "step_done", "step": "query_fallback", "success": True,
                                               "message": "无可用兜底查询"})
                    except Exception as e:
                        logger.warning(f"[Agent] 兜底查询失败: {e}")
                        yield _sse_event({"type": "step_done", "step": "query_fallback", "success": False,
                                           "message": f"兜底查询失败: {e}"})

                # 5. 生成回答（流式）
                yield _sse_event({"type": "step", "step": "answer_generation", "message": "正在生成回答..."})

                if intent_result["intent"] == "sparql_query" or (query_results and any(r.get("result_count", 0) > 0 for r in query_results)):
                    # SPARQL 查询意图，或有兜底查询结果时：用完整的推理回答生成
                    intent_analysis = json.dumps(intent_result, ensure_ascii=False)
                    query_process = json.dumps({"plan": plan, "executions": query_results}, ensure_ascii=False, indent=2)
                    results_text = json.dumps(query_results, ensure_ascii=False, indent=2) if query_results else "无查询结果"

                    prompt = KBQA_ANSWER_GENERATION_PROMPT.format(
                        question=question, intent=intent_analysis,
                        query_process=query_process, results=results_text,
                    )
                    messages = [
                        {"role": "system", "content": ONTOLOGY_KBQA_SYSTEM_PROMPT},
                        {"role": "user", "content": prompt},
                    ]
                    if chat_history:
                        history_msgs = []
                        for msg in chat_history[-6:]:
                            if msg.get("role") in ("user", "assistant"):
                                history_msgs.append({"role": msg["role"], "content": msg["content"][:500]})
                        messages = history_msgs + messages

                    async for content in _call_llm_stream(
                        llm_params, messages=messages, temperature=0.5,
                    ):
                        yield _sse_event({"type": "content", "content": content})
                else:
                    answer = await _agent_direct_answer(question, intent_result, plan, llm_params)
                    yield _sse_event({"type": "content", "content": answer})

                yield _sse_event({"type": "step_done", "step": "answer_generation", "success": True})

                # 6. 完成
                yield _sse_event({
                    "type": "done",
                    "data": {
                        "intent": intent_result["intent"],
                        "sparqlQuery": sparql_query or None,
                        "confidence": 0.8 if query_results else 0.5,
                    },
                })

            except Exception as e:
                logger.error(f"Agent 流式查询异常: {e}", exc_info=True)
                yield _sse_event({"type": "error", "message": f"查询失败: {str(e)}"})

        return StreamingResponse(generate(), media_type="text/event-stream")

    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"自然语言查询失败: {e}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"自然语言查询失败: {str(e)}")
