# MCP Server 使用指南

本文档介绍如何配置和使用 OntoMind MCP Server，让 Hermes 等智能体访问本体知识库。

## 概述

MCP (Model Context Protocol) 是一个标准化的协议，用于 AI 智能体与外部工具/数据源的交互。OntoMind MCP Server 提供了对本体知识库的访问能力。

## 架构

```
┌─────────────────┐      MCP Protocol       ┌─────────────────────┐
│  Hermes 智能体   │ ◄──────────────────────► │  OntoMind MCP Server │
│  (MCP Client)   │      HTTP / SSE          │  (MCP Server)        │
└─────────────────┘                           └──────────┬──────────┘
                                                         │
                                                         ▼
                                              ┌─────────────────────┐
                                              │  Jena TDB2 Store    │
                                              │  (本体知识库)        │
                                              └─────────────────────┘
```

## 服务器配置

### application.yml 配置

```yaml
# MCP Server 配置
mcp:
  server:
    name: ontomind-knowledge-base
    version: 1.0.0
    description: OntoMind 本体知识库 MCP Server
    protocol-version: 2024-11-05

  # 安全配置（可选）
  security:
    enabled: false          # 是否启用 API Key 认证
    api-key: ""             # API Key（启用认证时必须设置）
    header-name: X-API-Key  # API Key Header 名称
    allowed-origins:
      - "*"

  # 工具配置
  tools:
    sparql-enabled: true    # 是否启用 SPARQL 查询
    sparql-max-limit: 1000  # SPARQL 结果最大限制
    query-timeout-ms: 30000 # 查询超时时间
    disabled-tools: []      # 禁用的工具列表
```

### 启用认证

生产环境建议启用 API Key 认证：

```yaml
mcp:
  security:
    enabled: true
    api-key: ${MCP_API_KEY:your-secure-api-key}
    header-name: X-API-Key
```

## API 端点

| 端点 | 方法 | 描述 |
|------|------|------|
| `/mcp/initialize` | POST | 初始化握手 |
| `/mcp/ping` | GET | 连接检查 |
| `/mcp/health` | GET | 健康状态 |
| `/mcp/tools/list` | GET | 列出可用工具 |
| `/mcp/tools/call` | POST | 调用工具 |
| `/mcp/tools/call-stream` | POST | 流式工具调用 (SSE) |
| `/mcp/resources/list` | GET | 列出可用资源 |
| `/mcp/resources/read` | GET/POST | 读取资源内容 |

## 可用工具

### 1. sparql_query

执行 SPARQL 查询。

**参数**:
- `ontology_id` (必填): 本体 ID
- `query` (必填): SPARQL 查询语句
- `limit` (可选): 结果数量限制，默认 100，最大 1000

**示例**:
```json
{
  "name": "sparql_query",
  "arguments": {
    "ontology_id": "1",
    "query": "SELECT ?s ?p ?o WHERE { ?s ?p ?o } LIMIT 10",
    "limit": 10
  }
}
```

### 2. get_ontology_schema

获取本体的类和属性列表。

**参数**:
- `ontology_id` (必填): 本体 ID

### 3. search_concepts

搜索本体中的概念。

**参数**:
- `ontology_id` (必填): 本体 ID
- `keyword` (必填): 搜索关键词
- `limit` (可选): 结果数量限制

### 4. get_class_hierarchy

获取类的层次结构。

**参数**:
- `ontology_id` (必填): 本体 ID
- `class_iri` (必填): 类的 IRI

### 5. get_property_info

获取属性的详细信息。

**参数**:
- `ontology_id` (必填): 本体 ID
- `property_iri` (必填): 属性的 IRI

### 6. list_ontologies

列出所有已加载的本体。

**参数**: 无

### 7. get_individuals

获取类的实例列表。

**参数**:
- `ontology_id` (必填): 本体 ID
- `class_iri` (必填): 类的 IRI
- `offset` (可选): 偏移量，默认 0
- `limit` (可选): 结果数量，默认 20

### 8. get_individual_details

获取实例的详细信息。

**参数**:
- `ontology_id` (必填): 本体 ID
- `individual_iri` (必填): 实例的 IRI

### 9. get_statistics

获取本体的统计信息。

**参数**:
- `ontology_id` (必填): 本体 ID

## Hermes 配置

### 方式一：配置文件

在 Hermes 配置目录创建或编辑配置文件：

**位置**: `~/.hermes/config.yaml` 或项目配置

```yaml
mcpServers:
  ontomind-kb:
    type: http
    url: http://localhost:8080/mcp
    description: "OntoMind 本体知识库"
    headers:
      Content-Type: application/json
      # 启用认证时添加：
      # X-API-Key: your-api-key
```

### 方式二：环境变量

```bash
export HERMES_MCP_SERVER_ONTOMIND_URL=http://localhost:8080/mcp
export HERMES_MCP_SERVER_ONTOMIND_API_KEY=your-api-key
```

### 方式三：启动参数

```bash
hermes --mcp-server ontomind-kb,http://localhost:8080/mcp
```

## 安装 Hermes Skill

将技能目录复制到 Hermes skills 目录：

```bash
# 创建技能目录
mkdir -p ~/.hermes/skills/ontomind-kb

# 复制 SKILL.md
cp docs/hermes-skill/ontomind-kb/SKILL.md ~/.hermes/skills/ontomind-kb/
```

## 测试 MCP Server

### 使用 curl 测试

```bash
# 初始化
curl -X POST http://localhost:8080/mcp/initialize \
  -H "Content-Type: application/json" \
  -d '{"protocolVersion": "2024-11-05", "clientInfo": {"name": "test", "version": "1.0"}}'

# 健康检查
curl http://localhost:8080/mcp/health

# 列出工具
curl http://localhost:8080/mcp/tools/list

# 列出本体
curl -X POST http://localhost:8080/mcp/tools/call \
  -H "Content-Type: application/json" \
  -d '{"name": "list_ontologies", "arguments": {}}'

# SPARQL 查询
curl -X POST http://localhost:8080/mcp/tools/call \
  -H "Content-Type: application/json" \
  -d '{
    "name": "sparql_query",
    "arguments": {
      "ontology_id": "1",
      "query": "SELECT * WHERE { ?s a <http://www.w3.org/2002/07/owl#Class> } LIMIT 5"
    }
  }'
```

### 启用认证时测试

```bash
curl -X POST http://localhost:8080/mcp/tools/call \
  -H "Content-Type: application/json" \
  -H "X-API-Key: your-api-key" \
  -d '{"name": "list_ontologies", "arguments": {}}'
```

## 常见问题

### Q: 本体未加载

**错误**: `本体未加载: xxx`

**解决**: 确保本体已通过 OntoMind 管理界面导入并加载到 TDB2。

### Q: SPARQL 查询返回空结果

**可能原因**:
1. 本体中确实没有匹配的数据
2. SPARQL 语法错误
3. IRI 前缀未正确使用

**解决**:
1. 使用 `get_ontology_schema` 查看本体结构
2. 检查 SPARQL 语法
3. 使用完整 IRI 或确保前缀正确

### Q: 连接超时

**解决**:
1. 检查 OntoMind Server 是否运行
2. 检查网络连接和防火墙设置
3. 增加超时时间配置

### Q: 认证失败

**错误**: `Unauthorized`

**解决**:
1. 检查 API Key 是否正确
2. 检查 Header 名称是否匹配（默认 `X-API-Key`）
3. 确认 MCP 安全配置已启用

## 性能优化建议

1. **使用 limit 限制结果数量**: 避免查询返回过多数据
2. **合理使用 SPARQL**: 复杂查询可能导致性能问题
3. **缓存本体结构**: 频繁使用时可以缓存 schema 结果
4. **分页获取实例**: 大量实例时使用 offset/limit 分页

## 安全建议

1. **生产环境启用认证**: 设置强 API Key
2. **限制 CORS 来源**: 不要使用 `*`，指定允许的来源
3. **使用 HTTPS**: 生产环境使用 SSL/TLS
4. **定期轮换 API Key**: 保持密钥安全

## 版本兼容性

| MCP 协议版本 | 支持状态 |
|-------------|---------|
| 2024-11-05 | ✅ 支持 |
| 2024-10-07 | ⚠️ 部分支持 |
| 更早版本 | ❌ 不支持 |

## 更新日志

### v1.0.0 (2024-01)
- 初始版本
- 支持 9 个核心工具
- 支持 API Key 认证
- 支持 SSE 流式响应
