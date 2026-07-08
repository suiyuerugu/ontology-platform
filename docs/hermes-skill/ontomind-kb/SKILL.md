---
name: ontomind-kb
description: 访问 OntoMind 本体知识库，执行 SPARQL 查询、获取本体结构、搜索概念、查看实例详情
version: 1.0.0
author: OntoMind Team
tags: [知识库, SPARQL, 本体, 语义查询]
---

# OntoMind 本体知识库技能

这个技能让 Hermes 能够访问 OntoMind 平台的本体知识库，执行语义查询和知识检索。

## 功能概述

通过 MCP (Model Context Protocol) 连接到 OntoMind Server，提供以下能力：

- 📊 **SPARQL 查询**: 执行复杂的语义查询
- 🗂️ **本体探索**: 查看知识库结构和层次
- 🔍 **概念搜索**: 快速定位相关概念
- 📋 **实例查询**: 获取具体数据实例

## 可用工具

### 1. `list_ontologies` - 列出本体

查看知识库中所有已加载的本体：

```text
查看有哪些本体可用
```

### 2. `get_ontology_schema` - 获取结构

获取指定本体的类和属性列表：

```text
获取本体 [ontology_id] 的结构
```

### 3. `sparql_query` - SPARQL 查询

执行 SPARQL 查询语句：

```text
在本体 [ontology_id] 中查询：所有产品及其价格
```

示例 SPARQL：
```sparql
PREFIX owl: <http://www.w3.org/2002/07/owl#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
SELECT ?product ?label ?price WHERE {
  ?product a :Product .
  ?product rdfs:label ?label .
  ?product :hasPrice ?price .
}
LIMIT 20
```

### 4. `search_concepts` - 搜索概念

按关键词搜索本体中的类：

```text
搜索与"产品"相关的概念
```

### 5. `get_class_hierarchy` - 类层次结构

获取指定类的父类和子类：

```text
查看类 :Product 的层次结构
```

### 6. `get_property_info` - 属性信息

获取属性的定义域、值域等详情：

```text
查看属性 :hasPrice 的详细信息
```

### 7. `get_individuals` - 实例列表

获取某个类的所有实例：

```text
列出本体中的所有产品实例
```

### 8. `get_individual_details` - 实例详情

查看某个实例的所有属性值：

```text
查看产品 [individual_iri] 的详细信息
```

### 9. `get_statistics` - 统计信息

获取本体的数据规模统计：

```text
统计本体 [ontology_id] 的数据量
```

## 使用流程

### 推荐工作流程

1. **探索阶段**
   - 首先使用 `list_ontologies` 了解可用的本体
   - 使用 `get_ontology_schema` 获取本体结构
   - 使用 `get_statistics` 了解数据规模

2. **查询阶段**
   - 使用 `search_concepts` 定位相关概念
   - 使用 `get_class_hierarchy` 理解类之间的关系
   - 使用 `get_property_info` 了解属性含义

3. **数据获取阶段**
   - 使用 `get_individuals` 获取实例列表
   - 使用 `get_individual_details` 查看实例详情
   - 使用 `sparql_query` 执行复杂查询

## 使用示例

### 示例 1: 了解知识库内容

```
用户: 帮我了解一下知识库有什么内容

Hermes:
1. 先调用 list_ontologies 查看本体列表
2. 对每个本体调用 get_statistics 获取统计
3. 汇总展示给用户
```

### 示例 2: 查询产品信息

```
用户: 查询所有电子产品及其价格

Hermes:
1. 先调用 get_ontology_schema 了解类结构
2. 确定电子产品类的 IRI
3. 构造 SPARQL 查询获取产品数据
4. 格式化结果展示给用户
```

### 示例 3: 搜索特定概念

```
用户: 有哪些与"订单"相关的概念？

Hermes:
1. 调用 search_concepts 搜索关键词"订单"
2. 展示匹配的类及其描述
3. 对相关类调用 get_class_hierarchy 展示层次
```

## 注意事项

1. **查询限制**: SPARQL 查询结果最多返回 1000 条
2. **只读操作**: 所有工具都是只读的，不会修改知识库
3. **IRI 格式**: 类和属性的 IRI 可以使用完整 URI 或前缀形式（如 `owl:Class`）
4. **本体 ID**: 需要确保本体已加载到知识库中

## 错误处理

如果遇到错误：

- **本体未加载**: 提示用户先导入本体数据
- **查询语法错误**: 检查 SPARQL 语法并建议修正
- **空结果**: 建议尝试放宽查询条件或检查本体结构

## 配置要求

需要在 Hermes 配置中添加 MCP Server 连接：

```yaml
mcpServers:
  ontomind-kb:
    url: http://localhost:8080/mcp
    # 如果启用了认证：
    # headers:
    #   X-API-Key: your-api-key
```