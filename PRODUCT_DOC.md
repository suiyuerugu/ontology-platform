# OntoMind 产品文档

> **AI-Native 企业本体建模平台** — 基于大模型的自动化本体构建与知识管理

---

## 目录

1. [产品概述](#1-产品概述)
2. [核心价值](#2-核心价值)
3. [技术架构](#3-技术架构)
4. [项目启动指南](#4-项目启动指南)
5. [主要功能与演示方法](#5-主要功能与演示方法)
6. [API 参考](#6-api-参考)
7. [部署运维](#7-部署运维)
8. [常见问题](#8-常见问题)

---

## 1. 产品概述

### 1.1 什么是 OntoMind

OntoMind 是一个 **AI-Native 企业本体建模平台**，遵循 **W3C OWL 2 标准**，提供从数据接入、本体建模、知识存储到应用交互的全链路能力。平台通过多 Agent 协作（Init → Plan → Execute → Verify）自动执行本体构建流程，支持实体抽取、关系发现、规则提取、自然语言查询等智能任务。

### 1.2 适用场景

| 场景 | 说明 |
|------|------|
| **企业知识图谱构建** | 将分散在多个数据库、文档中的结构化/非结构化数据，自动构建为统一的企业知识图谱 |
| **金融风控本体建模** | 基于 FIBO 等行业标准，快速构建信贷、风控、合规等领域的本体模型 |
| **数据治理与语义集成** | 将异构数据源通过本体进行语义映射，实现跨系统的数据联合查询 |
| **AI 智能问答** | 基于知识图谱提供自然语言查询能力（NL2SPARQL），支持中文问答 |
| **AI Agent 工具调用** | 通过 MCP 协议为 LLM Agent 提供知识图谱访问能力 |

---

## 2. 核心价值

### 2.1 降低本体建模门槛

传统本体建模需要领域专家和知识工程师手动设计类、属性、关系，一个中型本体（100+ 类）耗时 **2-4 周**。OntoMind 通过 LLM Agent 将这一过程自动化：

- **智能实体发现**：从数据库表结构、文档内容中自动识别候选实体
- **关系自动推断**：利用 LLM 分析外键约束、列名语义，自动发现实体间关系
- **行业本体复用**：内置 FIBO（金融）、IOF（制造）等行业标准本体，可快速适配

### 2.2 全链路闭环

```
数据接入 → 本体建模 → 知识存储 → 语义推理 → 应用交互
   ↓           ↓          ↓          ↓          ↓
 JDBC/API    Agent        TDB2     HermiT/       NL查询/
 /文件      自动构建     三元组    Openllet     MCP服务
```

### 2.3 多 Agent 协作流水线

OntoMind 的构建过程由 4 个专用 Agent 协作完成，而非单一 LLM 调用：

| 阶段 | Agent | 职责 | 核心能力 |
|------|-------|------|---------|
| **Init** | InitAgent | 数据源发现与结构分析 | 自动发现数据源、分析表结构、外键推断、实体候选生成 |
| **Plan** | PlanAgent | 构建计划生成 | 基于初始化报告，制定最佳的本体构建计划 |
| **Execute** | ExecuteAgent | 本体构建执行 | 执行实体创建、属性定义、关系建立、OWL 文件生成 |
| **Verify** | VerifyAgent | 质量验证 | 一致性检查、完整性评估、推理验证、生成验证报告 |

每个阶段的状态通过 Redis 持久化，支持断点恢复和进度查询。

### 2.4 MCP 协议原生支持

OntoMind 内置 **Model Context Protocol (MCP) Server**，提供 9 个标准工具让 AI Agent 直接访问本体知识库：

- `sparql_query` — 执行 SPARQL 语义查询
- `get_ontology_schema` — 获取本体类/属性结构
- `search_concepts` — 按关键词搜索概念
- `get_class_hierarchy` — 查看类层次结构
- `get_property_info` — 查看属性详情
- `list_ontologies` — 列出所有本体
- `get_individuals` — 获取类实例列表
- `get_individual_details` — 获取实例详情
- `get_statistics` — 获取本体统计信息

这使得 OntoMind 可以与 Claude、Hermes 等 AI 智能体无缝集成，成为 AI 应用的知识底座。

### 2.5 虚拟表查询引擎

独创的 **虚拟表技术**，通过 SQL → SPARQL 编译，将传统 SQL 查询转换为语义查询，屏蔽了底层 RDF/OWL 的复杂性。用户无需学习 SPARQL，即可用熟悉的 SQL 语法查询知识图谱，并能进行跨多数据源的联合查询。

### 2.6 自然语言交互

内置 **NL2SPARQL** 引擎，支持中文自然语言查询：
- 用户输入自然语言问题 → LLM 生成 SPARQL → 执行查询 → 返回结构化结果
- 支持流式输出（SSE），实时显示推理过程
- 结合 AntV G6 进行图谱可视化展示

---

## 3. 技术架构

### 3.1 架构分层

```
┌──────────────────────────────────────────────────────────┐
│                    应用交互层                              │
│   React 18 + TypeScript + Vite + Ant Design 5 + AntV G6   │
├──────────────────────────────────────────────────────────┤
│                    服务网关层                              │
│   Nginx 反向代理 + Spring Security 6 + JWT 认证            │
├──────────────────────────────────────────────────────────┤
│                    Agent 智能层                            │
│   Python 3.11 + FastAPI + LiteLLM + LangChain             │
│   Init → Plan → Execute → Verify 四阶段流水线              │
├──────────────────────────────────────────────────────────┤
│                    业务逻辑层                              │
│   本体管理 │ 规则引擎 │ 虚拟表查询 │ 实例化向导 │ MCP服务    │
├──────────────────────────────────────────────────────────┤
│                    语义推理层                              │
│   Apache Jena 4.10 + HermiT + Openllet + OWL API 5.1      │
├──────────────────────────────────────────────────────────┤
│                    数据存储层                              │
│   PostgreSQL 16 │ Redis 7 │ Jena TDB2 │ MinIO              │
└──────────────────────────────────────────────────────────┘
```

### 3.2 技术栈明细

| 层次 | 技术 | 版本 | 说明 |
|------|------|------|------|
| **前端** | React + TypeScript + Vite | 18.x / 5.x / 5.x | 现代化响应式 SPA，本体可视化 |
| **UI 库** | Ant Design 5 + AntV G6 | 5.x / 5.x | 企业级 UI 组件 + 图可视化引擎 |
| **后端** | Java + Spring Boot | 17 / 3.2.5 | RESTful API，JWT 认证，JPA 持久化 |
| **Agent** | Python + FastAPI + LiteLLM | 3.11 / 0.x / 1.x | LLM 集成，多 Agent 编排，异步任务 |
| **语义推理** | Apache Jena + OWL API + HermiT + Openllet | 4.10 / 5.1 | OWL 2 推理，SPARQL 查询，一致性检查 |
| **存储** | PostgreSQL + Redis + Jena TDB2 | 16 / 7 / - | 业务数据 + 缓存 + 三元组存储 |
| **LLM** | DeepSeek / Qwen / GPT 等多模型 | - | 通过 LiteLLM 统一调用，支持多提供商 |

### 3.3 项目目录结构

```
onto-mind-main/
├── ontomind-web/               # React 前端 (TypeScript)
│   └── src/pages/
│       ├── Dashboard/          # 仪表盘首页
│       ├── DataSource/         # 数据源管理
│       ├── Ontology/           # 本体管理（CRUD + 可视化）
│       ├── OntologyAgent/      # 智能对话（Hermes 集成）
│       ├── OntologyApp/        # 本体应用服务
│       ├── Instantiation/      # 三步式实例化向导
│       ├── StructuredData/     # 结构化数据管理
│       ├── UnstructuredData/   # 非结构化文档管理
│       ├── NLQuery/            # 自然语言查询
│       ├── DataBrowser/        # 数据浏览
│       ├── ModelManagement/    # LLM 模型配置
│       ├── Skill/              # Agent 技能管理
│       ├── BuildCenter/        # 构建任务中心
│       └── System/             # 系统管理（用户/备份）
├── ontomind-server/            # Java 后端 (Spring Boot)
│   └── src/main/java/com/ontomind/
│       ├── ontology/           # 本体 CRUD + OWL 解析
│       ├── connector/          # 多源数据连接器
│       ├── buildtask/          # 构建任务管理
│       ├── instantiation/      # 三步实例化
│       ├── virtualtable/       # SQL→SPARQL 虚拟表引擎
│       ├── rule/               # SWRL 规则引擎
│       ├── query/              # SPARQL + NL 查询
│       ├── mcp/                # MCP 协议服务端
│       ├── document/           # 文档解析 (PDF/Word/Excel)
│       ├── modelconfig/        # LLM 模型配置
│       ├── skill/              # Agent 技能
│       ├── knowledge/          # 知识抽取
│       ├── backup/             # 备份恢复
│       └── auth/               # JWT 认证授权
├── ontomind-agent/             # Python Agent 服务 (FastAPI)
│   └── src/ontomind_agent/
│       ├── agents/             # Agent 实现
│       │   ├── init_agent.py   # 数据源发现 + 实体候选
│       │   ├── plan_agent.py   # 构建计划生成
│       │   ├── execute_agent.py # 本体构建执行
│       │   └── verify_agent.py  # 质量验证
│       ├── orchestrator/       # 编排器（四阶段流水线）
│       ├── llm/                # LLM 网关（LiteLLM 适配）
│       ├── routes/             # FastAPI 路由
│       └── services/           # 图服务、记忆服务
├── docker/                     # Docker 部署配置
│   ├── docker-compose.yml      # 生产环境
│   ├── docker-compose.dev.yml  # 开发环境
│   └── 部署指南.md             # 详细部署文档
└── docs/                       # 文档
    ├── MCP-USAGE.md            # MCP 使用指南
    └── hermes-skill/           # Hermes 技能定义
```

---

## 4. 项目启动指南

### 4.1 环境要求

| 依赖 | 最低版本 | 说明 |
|------|---------|------|
| **Docker + Docker Compose** | 24.0+ / V2 | 推荐方式，一键启动 |
| **Node.js** | ≥ 20 | 前端开发环境 |
| **Java (OpenJDK)** | ≥ 17 | 后端开发环境 |
| **Python** | ≥ 3.11 | Agent 开发环境 |
| **Maven** | ≥ 3.8 | 后端构建 |
| **内存** | ≥ 8GB | 推荐 16GB |
| **磁盘** | ≥ 20GB 可用 | - |

### 4.2 方式一：Docker Compose 生产部署（推荐）

这是最简单的方式，一个命令启动全部服务：

```bash
# 1. 进入 docker 目录
cd docker

# 2. 编辑环境变量（修改默认密码！）
vim .env

# 3. 构建并启动所有服务
docker compose -f docker-compose.yml up -d --build

# 4. 查看服务状态
docker compose -f docker-compose.yml ps
```

启动后访问：
- **前端界面**：http://localhost:17386/ontomind
- **默认账号**：admin / admin123

**启动的服务包括**：

| 服务 | 端口 | 说明 |
|------|------|------|
| Nginx（前端入口） | 17386 | 静态资源 + 反向代理 |
| Java 后端 | 8080 | REST API |
| Python Agent | 8000（内部 8001） | LLM 推理 |
| PostgreSQL 16 | 5432 | 业务数据 |
| Redis 7 | 6379 | 缓存/消息队列 |

### 4.3 方式二：使用 restart.sh 脚本

项目根目录提供了便捷管理脚本：

```bash
# 启动全部服务（生产模式）
./restart.sh all        # 或 ./restart.sh docker

# 仅启动基础设施（开发调试用）
./restart.sh infra      # PostgreSQL + Redis + Fuseki

# 启动开发环境
./restart.sh docker-dev

# 查看服务状态
./restart.sh status

# 查看日志
./restart.sh logs              # 全部日志
./restart.sh logs ontomind-server  # 指定服务

# 停止服务
./restart.sh stop

# 重新构建镜像
./restart.sh build
```

### 4.4 方式三：分步启动（本地开发）

适合需要修改源码进行二次开发的场景：

**步骤 1：启动基础设施**

```bash
cd docker
docker compose -f docker-compose.dev.yml up -d
# 启动 PostgreSQL(5432) + Redis(6379) + Fuseki(3030)
```

**步骤 2：启动 Java 后端**

```bash
cd ontomind-server
mvn clean install -DskipTests
mvn spring-boot:run
# 后端启动在 http://localhost:8080
# Swagger UI: http://localhost:8080/swagger-ui.html
```

**步骤 3：启动前端（可选，开发调试用）**

```bash
cd ontomind-web
npm install
npm run dev
# 前端启动在 http://localhost:3000
```

**步骤 4：启动 Agent 服务**

```bash
cd ontomind-agent
pip install -r requirements.txt
cp .env.example .env    # 编辑 LLM API Key 等配置
uvicorn src.ontomind_agent.main:app --reload --port 8000
# Agent 服务启动在 http://localhost:8000
# Agent API 文档: http://localhost:8000/docs
```

### 4.5 首次启动后的初始配置

1. **登录平台**：浏览器访问 http://localhost:17386/ontomind，使用 admin / admin123 登录
2. **配置 LLM 模型**：进入「模型管理」页面，添加 LLM 提供商（DeepSeek/OpenAI/Qwen 等）及 API Key
3. **创建数据源**：进入「数据源管理」，添加 JDBC 数据库连接或上传 CSV/Excel 文件
4. **开始本体构建**：进入「构建中心」，创建新的本体构建任务

---

## 5. 主要功能与演示方法

### 5.1 仪表盘（Dashboard）

**功能说明**：系统总览页面，展示本体数量、数据源数量、最近的构建任务、系统状态。

**演示步骤**：
1. 登录后默认进入仪表盘
2. 查看统计卡片（本体总数、数据源数、实例数）
3. 查看最近的构建任务列表面板
4. 通过「快速开始」引导进入功能模块

### 5.2 数据源管理

**功能说明**：管理多种类型的输入数据源，支持连接测试和资源发现。

**支持的数据源类型**：
- **JDBC 数据库**：MySQL、PostgreSQL、Oracle、SQL Server 等
- **文件上传**：CSV、Excel (.xlsx/.xls)、PDF、Word (.docx)
- **REST API**：外部 API 数据源

**演示步骤**：
1. 进入「数据源管理」页面
2. 点击「添加数据源」
3. 选择数据源类型（如 JDBC），填写连接信息（主机、端口、数据库名、用户名、密码）
4. 点击「测试连接」验证连通性
5. 保存后，系统自动发现数据库中的表结构和字段信息
6. 对于文件类型，上传文件后系统会自动解析并预览内容

**关键操作**：
- 连接测试：验证数据源是否可达
- 资源发现：自动列出所有表/Sheet
- 表预览：查看表的列信息、数据类型、示例数据

### 5.3 本体管理

**功能说明**：本体模型的全生命周期管理，是平台的核心功能模块。

**演示步骤**：

**(a) 创建本体**
1. 进入「本体管理」页面
2. 点击「新建本体」
3. 填写本体名称、命名空间（如 `http://example.org/ontology/`）、描述
4. 选择推理机类型（HermiT / Openllet / Pellet）
5. 保存创建

**(b) 手动建模**
1. 点击进入本体详情页
2. 在「类」标签页，点击「添加类」，输入类名、父类、注释
3. 在「属性」标签页，添加对象属性（Object Property）和数据属性（Data Property）
4. 设置属性的定义域（Domain）和值域（Range）
5. 使用图形化编辑器拖拽连线，可视化构建类之间的关系

**(c) 导入导出**
1. 支持导入 RDF/XML、Turtle (.ttl)、JSON-LD 格式的本体文件
2. 可将构建好的本体导出为上述格式

**(d) 语义推理**
1. 在本体详情页点击「执行推理」
2. 系统自动进行一致性检查（Consistency Check）
3. 显示推理结果：新增的推断关系、潜在的冲突、类层次验证
4. 查看推理统计报告

**关键操作**：
- 类层次可视化（AntV G6 树图）
- 一致性检查与冲突报告
- OWL 2 DL/RL 标准兼容

### 5.4 智能构建中心（核心演示流程）

**功能说明**：这是 OntoMind 最核心的功能。通过 Agent 流水线自动从数据源构建完整本体。

**演示步骤**：

**(a) 创建构建任务**
1. 进入「构建中心」页面
2. 点击「新建构建任务」
3. 填写任务名称（如"银行信贷风控本体构建"）
4. 选择目标本体（或新建）
5. 选择数据源（一个或多个）
6. 配置构建选项（行业类型、语言、抽取深度等）
7. 点击「开始构建」

**(b) 观察 Agent 流水线执行**
1. **Init 阶段**（进度 0-25%）：系统自动发现数据源、分析表结构、识别外键关联、生成实体候选
   - 在界面可实时看到：发现的数据源列表、发现的表数量、识别到的外键关系
2. **Plan 阶段**（进度 25-50%）：基于分析结果，制定本体构建计划
   - 显示：计划创建的类、属性、建议的层次结构
3. **Execute 阶段**（进度 50-75%）：执行本体构建
   - 显示：创建了哪些类、建立了哪些关系、生成的 OWL 结构
4. **Verify 阶段**（进度 75-100%）：验证本体质量
   - 显示：一致性检查结果、完整性报告、潜在问题

**(c) 查看构建报告**
1. 任务完成后，点击「查看报告」
2. 查看构建统计（新创建的类数、属性数、实例数）
3. 查看验证结果（一致性状态、警告信息）
4. 可下载构建报告

**Agent 构建过程中涉及的 LLM 智能任务**：
- 实体抽取：从表名、列名、注释推断实体类型
- 关系发现：从外键、命名模式推断实体间关系
- 规则提取：从业务描述文本中提取 SWRL 规则

### 5.5 自然语言查询（NL2SPARQL）

**功能说明**：用中文自然语言查询知识图谱，系统自动转换为 SPARQL 并返回结果。

**演示步骤**：
1. 进入「自然语言查询」页面
2. 选择一个已构建好的本体
3. 在输入框中输入中文问题，例如：
   - "列出所有的产品类别"
   - "哪些客户的风险评级为高？"
   - "查询所有贷款金额超过100万的合同"
4. 点击查询，系统将：
   - 展示生成的 SPARQL 查询语句
   - 以表格形式展示查询结果
   - 以图可视化方式展示实体关系
5. 支持对话式连续提问（基于上下文的多轮对话）

**关键操作**：
- 查询结果表格展示 + JSON 导出
- 图谱可视化（AntV G6 力导向图）
- 对话历史管理

### 5.6 实例化向导（三步式）

**功能说明**：将外部数据按照本体模型进行实例化，即将数据"灌入"知识图谱。

**演示步骤**：

**Step 1：数据源选择**
1. 进入「实例化向导」
2. 选择一个已构建的本体
3. 选择数据源（数据库表或文件）

**Step 2：映射配置**
1. 系统自动进行语义映射建议（基于 LLM 的列名语义匹配）
2. 手动调整/确认：数据库列 → 本体属性的映射关系
3. 配置实例 ID 生成规则
4. 预览映射结果

**Step 3：数据加载**
1. 点击「开始实例化」
2. 系统分批加载数据，实时显示进度
3. 加载完成后显示统计：成功实例数、跳过数、错误数
4. 可查看错误日志并导出

### 5.7 虚拟表查询

**功能说明**：通过 SQL 语法查询知识图谱，系统自动将 SQL 编译为 SPARQL。

**演示步骤**：
1. 进入「虚拟表」管理页面
2. 创建虚拟表，选择数据源并配置 SQL 查询
3. 系统将 SQL 编译为 SPARQL 查询
4. 预览查询结果
5. 支持多数据源联合查询

### 5.8 规则引擎

**功能说明**：管理和执行 SWRL 业务规则。

**演示步骤**：
1. 进入「规则管理」页面
2. 点击「新建规则」
3. 设置规则类型（SWRL 规则或条件-动作规则）
4. 编写规则体，例如：
   ```
   客户(?c) ∧ 贷款金额(?c, ?amt) ∧ swrlb:greaterThan(?amt, 1000000) 
   → 高风险客户(?c)
   ```
5. 保存并激活规则
6. 执行规则，查看推理结果

### 5.9 Agent 智能对话

**功能说明**：通过类 ChatGPT 的对话界面，与知识图谱交互。支持文件上传、多轮对话、流式输出。

**演示步骤**：
1. 进入「Agent 对话」页面
2. 在左侧选择本体作为对话上下文
3. 可上传 CSV/Excel 文件作为临时数据源
4. 在对话框中输入问题，例如：
   - "这个知识图谱有哪些类型的实体？"
   - "帮我分析一下客户和合同之间的关系"
5. 系统实时流式返回答案（SSE 流式输出）
6. 可查看思维链（Thinking Chain）和执行追踪

### 5.10 模型管理

**功能说明**：配置 LLM 提供商和模型参数，支持多模型切换。

**演示步骤**：
1. 进入「模型管理」页面
2. 点击「添加提供商」
3. 填写提供商信息（名称、API Base URL、API Key）
4. 在提供商下添加具体模型（模型名称、参数配置）
5. 支持的提供商：DeepSeek、OpenAI、Qwen（通义千问）等，通过 LiteLLM 统一适配

### 5.11 文档解析

**功能说明**：上传非结构化文档，自动解析并提取结构化信息。

**支持的格式**：
- PDF（.pdf）
- Word（.docx）
- Excel（.xlsx / .xls）
- Markdown（.md）

**演示步骤**：
1. 进入「非结构化数据」页面
2. 上传文档文件
3. 系统自动解析：段落识别、表格提取、Markdown 转换
4. 预览解析结果
5. 可将解析结果用于本体知识抽取

### 5.12 MCP 服务调用

**功能说明**：通过 MCP 协议让外部 AI Agent 访问 OntoMind 知识图谱。

**演示步骤**：

```bash
# 1. 初始化连接
curl -X POST http://localhost:8080/mcp/initialize \
  -H "Content-Type: application/json" \
  -d '{"protocolVersion": "2024-11-05", "clientInfo": {"name": "test", "version": "1.0"}}'

# 2. 列出所有本体
curl -X POST http://localhost:8080/mcp/tools/call \
  -H "Content-Type: application/json" \
  -d '{"name": "list_ontologies", "arguments": {}}'

# 3. 获取本体结构
curl -X POST http://localhost:8080/mcp/tools/call \
  -H "Content-Type: application/json" \
  -d '{"name": "get_ontology_schema", "arguments": {"ontology_id": "1"}}'

# 4. 执行 SPARQL 查询
curl -X POST http://localhost:8080/mcp/tools/call \
  -H "Content-Type: application/json" \
  -d '{
    "name": "sparql_query",
    "arguments": {
      "ontology_id": "1",
      "query": "SELECT ?s ?p ?o WHERE { ?s ?p ?o } LIMIT 10"
    }
  }'

# 5. 搜索概念
curl -X POST http://localhost:8080/mcp/tools/call \
  -H "Content-Type: application/json" \
  -d '{"name": "search_concepts", "arguments": {"ontology_id": "1", "keyword": "客户"}}'
```

### 5.13 系统备份恢复

**功能说明**：系统级数据备份与恢复，支持定时备份。

**演示步骤**：
1. 进入「系统管理 → 备份恢复」
2. 点击「创建备份」
3. 可选：配置定时备份（Cron 表达式）
4. 查看备份记录列表
5. 点击「恢复」可从历史备份中恢复数据

---

## 6. API 参考

### 6.1 后端 API 端点

启动后端后，访问 Swagger UI 获取完整 API 文档：
- **开发环境**：http://localhost:8080/swagger-ui.html
- **生产环境**：http://localhost:17386/ontomind/api/swagger-ui.html

### 6.2 主要 API 模块

| 模块 | 端点前缀 | 说明 |
|------|----------|------|
| 认证 | `/api/v1/auth/*` | 登录、注册、Token 刷新 |
| 用户管理 | `/api/v1/users/*` | 用户 CRUD |
| 数据源 | `/api/v1/datasources/*` | 数据源 CRUD、连接测试、资源发现 |
| 文件上传 | `/api/v1/file-uploads/*` | 文件上传、解析、预览 |
| 本体管理 | `/api/v1/ontologies/*` | 本体 CRUD、导入导出、推理 |
| 虚拟表 | `/api/v1/virtual-tables/*` | 虚拟表查询、字段映射 |
| 规则引擎 | `/api/v1/rules/*` | SWRL 规则 CRUD、激活、执行 |
| 技能管理 | `/api/v1/skills/*` | 技能定义与执行 |
| 查询服务 | `/api/v1/query/*` | SPARQL 查询、自然语言查询 |
| 构建任务 | `/api/v1/build-tasks/*` | 任务创建、进度查询、取消 |
| 实例化 | `/api/v1/instantiation/*` | 三步式实例化向导 |
| 模型配置 | `/api/v1/model-providers/*` `/api/v1/model-configs/*` | LLM 提供商与模型配置 |
| 文档解析 | `/api/v1/documents/*` | 文档上传、解析 |
| 备份恢复 | `/api/v1/system/backup/*` | 系统备份恢复 |
| MCP 协议 | `/mcp/*` | MCP Server 端点 |

### 6.3 Agent API 端点

启动 Agent 服务后访问：http://localhost:8000/docs

| 端点 | 说明 |
|------|------|
| `/agent/build-tasks/*` | 构建任务管理 |
| `/agent/infer-schema` | LLM Schema 推断 |
| `/agent/extract-entities` | 实体抽取 |
| `/agent/extract-relations` | 关系抽取 |
| `/agent/extract-rules` | 规则提取 |
| `/agent/query/nl` | 自然语言查询（支持流式 SSE） |
| `/agent/hermes/*` | Hermes 智能对话（可选） |

### 6.4 认证方式

所有 API 使用 JWT Bearer Token 认证：

```bash
# 获取 Token
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username": "admin", "password": "admin123"}'

# 使用 Token 调用 API
curl -H "Authorization: Bearer {jwt_token}" \
  http://localhost:8080/api/v1/ontologies
```

---

## 7. 部署运维

### 7.1 生产环境部署架构

```
                    Internet
                       │
                       ▼
              ┌─────────────────┐
              │  Nginx (:17386)  │  ← 前端 + 反向代理
              └───────┬─────────┘
                      │
          ┌───────────┼───────────┐
          ▼           ▼           ▼
    ┌──────────┐ ┌──────────┐ ┌──────────┐
    │  Server  │ │  Agent   │ │ 静态资源  │
    │  :8080   │ │  :8000   │ │          │
    └────┬─────┘ └────┬─────┘ └──────────┘
         │            │
    ┌────┴────┐  ┌────┴────┐
    │PostgreSQL│  │  Redis  │
    │  :5432  │  │  :6379  │
    └─────────┘  └─────────┘
```

### 7.2 端口说明

| 端口 | 服务 | 对外暴露 | 说明 |
|------|------|---------|------|
| 17386 | Nginx（前端入口） | ✅ 是 | 用户访问入口 |
| 443 | Nginx（HTTPS） | ✅ 是 | 需配置 SSL 证书 |
| 8080 | Java 后端 | ❌ 否 | 通过 Nginx 代理 |
| 8000 | Python Agent | ❌ 否 | 通过 Nginx 代理 |
| 5432 | PostgreSQL | ❌ 否 | 仅内网访问 |
| 6379 | Redis | ❌ 否 | 仅内网访问 |

### 7.3 环境变量

| 变量 | 说明 | 默认值 |
|------|------|--------|
| `DB_PASSWORD` | PostgreSQL 密码 | `ontomind_prod_2026` |
| `REDIS_PASSWORD` | Redis 密码 | `ontomind_redis_2026` |
| `JWT_SECRET` | JWT 签名密钥（Base64, ≥256 位） | 须修改 |
| `CORS_ALLOWED_ORIGINS` | 允许的跨域来源 | `http://localhost` |
| `HERMES_API_KEY` | Hermes LLM API Key | - |
| `HERMES_API_BASE` | Hermes LLM API Base | `https://api.openai.com/v1` |
| `HERMES_MODEL` | Hermes 使用的模型 | `gpt-4o-mini` |

### 7.4 日常运维命令

```bash
# 查看服务状态
sudo bash deploy.sh status

# 查看日志
sudo bash deploy.sh logs              # 所有服务
sudo bash deploy.sh logs ontomind-server  # 指定服务

# 重启服务
sudo bash deploy.sh restart

# 数据库备份
docker exec ontomind-postgres pg_dump -U ontomind ontomind > backup_$(date +%Y%m%d).sql

# 数据库恢复
docker exec -i ontomind-postgres psql -U ontomind ontomind < backup.sql
```

---

## 8. 常见问题

### Q1: 开发环境启动后无法访问前端？

检查基础设施是否正常运行：
```bash
docker compose -f docker/docker-compose.dev.yml ps
# 确保 postgres、redis、fuseki 都是 Up 状态
```

### Q2: Agent 构建任务一直停留在 Init 阶段？

1. 检查 Agent 服务是否能连接到后端：确认 `SERVER_API_URL` 环境变量配置正确
2. 检查数据源是否已正确配置并测试连接通过
3. 检查 LLM API Key 是否已在模型管理中配置

### Q3: LLM 调用失败？

1. 确认已在「模型管理」中配置了有效的 LLM 提供商和 API Key
2. 确认网络能访问 LLM API 端点
3. 查看 Agent 日志：
   ```bash
   docker compose -f docker/docker-compose.yml logs ontomind-agent
   ```

### Q4: 如何添加自定义 LLM 模型？

通过平台界面操作（推荐）：
1. 进入「模型管理」→「添加提供商」
2. 填写 API Base URL 和 API Key
3. 添加具体模型名称

或通过数据库直接配置：修改 `model_providers` 和 `model_configs` 表。

### Q5: 如何与外部 AI Agent 集成？

OntoMind 提供标准 MCP 协议接口：
1. 在 AI Agent 的 MCP 配置中添加 OntoMind Server 地址
2. 参考 [MCP 使用指南](docs/MCP-USAGE.md) 配置连接
3. 安装 [Hermes 技能](docs/hermes-skill/ontomind-kb/SKILL.md)

---

## 附录：演示场景速查表

| 演示场景 | 推荐流程 | 预计时间 |
|----------|---------|---------|
| **快速体验智能构建** | 创建数据源 → 新建本体 → 创建构建任务 → 观察 Agent 流水线 → 查看报告 | 5-10 分钟 |
| **自然语言查询演示** | 选择已构建本体 → 输入中文问题 → 查看 SPARQL + 结果 + 图谱 | 2-3 分钟 |
| **手动本体建模** | 创建本体 → 添加类 → 添加属性 → 图形化编辑 → 执行推理 | 5-15 分钟 |
| **文档知识抽取** | 上传 PDF/Word → 查看解析结果 → 创建构建任务抽取知识 | 5-10 分钟 |
| **MCP 集成演示** | 配置 MCP Server → curl 测试工具调用 → 展示 AI Agent 交互 | 5-10 分钟 |

---

> **OntoMind** — 让本体建模变得更智能、更简单、更高效！
>
> 版本：v1.0.0 | 许可证：MIT | 技术栈：Java + Python + React
