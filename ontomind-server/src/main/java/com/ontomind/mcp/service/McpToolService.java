package com.ontomind.mcp.service;

import com.ontomind.mcp.model.*;
import com.ontomind.ontology.service.reasoning.ReasoningService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.query.*;
import org.apache.jena.rdf.model.Model;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * MCP 工具服务 - 封装 Jena TDB2 能力
 * 为 Hermes 等智能体提供本体知识库访问能力
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class McpToolService {

    private final ReasoningService reasoningService;

    /**
     * 定义所有可用工具
     */
    private static final List<McpTool> TOOLS = List.of(
            // SPARQL 查询工具
            McpTool.builder()
                    .name("sparql_query")
                    .description("执行 SPARQL 查询，从本体知识库中检索数据。支持 SELECT、ASK、CONSTRUCT 查询。可用于回答复杂的知识查询问题。")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "ontology_id", Map.of(
                                            "type", "string",
                                            "description", "本体 ID（如 '1', 'product_ontology'）"
                                    ),
                                    "query", Map.of(
                                            "type", "string",
                                            "description", "SPARQL 查询语句。常用前缀已自动注入：owl, rdf, rdfs, xsd"
                                    ),
                                    "limit", Map.of(
                                            "type", "integer",
                                            "description", "结果数量限制（默认 100，最大 1000）",
                                            "default", 100
                                    )
                            ),
                            "required", List.of("ontology_id", "query")
                    ))
                    .build(),

            // 获取本体结构
            McpTool.builder()
                    .name("get_ontology_schema")
                    .description("获取本体的结构信息，包括所有类（对象类型）和属性（关联类型）的列表。帮助了解知识库的数据结构。")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "ontology_id", Map.of(
                                            "type", "string",
                                            "description", "本体 ID"
                                    )
                            ),
                            "required", List.of("ontology_id")
                    ))
                    .build(),

            // 搜索概念
            McpTool.builder()
                    .name("search_concepts")
                    .description("根据关键词搜索本体中的概念（类），返回匹配的类及其描述。用于快速定位相关知识概念。")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "ontology_id", Map.of(
                                            "type", "string",
                                            "description", "本体 ID"
                                    ),
                                    "keyword", Map.of(
                                            "type", "string",
                                            "description", "搜索关键词，支持中文"
                                    ),
                                    "limit", Map.of(
                                            "type", "integer",
                                            "description", "返回结果数量限制（默认 10）",
                                            "default", 10
                                    )
                            ),
                            "required", List.of("ontology_id", "keyword")
                    ))
                    .build(),

            // 获取类层次结构
            McpTool.builder()
                    .name("get_class_hierarchy")
                    .description("获取指定类的层次结构，包括父类和子类列表。帮助理解概念之间的继承关系。")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "ontology_id", Map.of(
                                            "type", "string",
                                            "description", "本体 ID"
                                    ),
                                    "class_iri", Map.of(
                                            "type", "string",
                                            "description", "类的 IRI（完整 URI 或前缀形式如 'owl:Class'）"
                                    )
                            ),
                            "required", List.of("ontology_id", "class_iri")
                    ))
                    .build(),

            // 获取属性信息
            McpTool.builder()
                    .name("get_property_info")
                    .description("获取属性的详细信息，包括定义域、值域、特征（函数性、传递性等）。帮助理解属性的含义和用法。")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "ontology_id", Map.of(
                                            "type", "string",
                                            "description", "本体 ID"
                                    ),
                                    "property_iri", Map.of(
                                            "type", "string",
                                            "description", "属性的 IRI"
                                    )
                            ),
                            "required", List.of("ontology_id", "property_iri")
                    ))
                    .build(),

            // 列出所有本体
            McpTool.builder()
                    .name("list_ontologies")
                    .description("列出知识库中所有已加载的本体及其基本信息（三元组数量）。用于了解可用的知识库资源。")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of()
                    ))
                    .build(),

            // 获取实例列表
            McpTool.builder()
                    .name("get_individuals")
                    .description("获取指定类的所有实例（个体），支持分页。用于查询某个概念下的所有具体数据。")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "ontology_id", Map.of(
                                            "type", "string",
                                            "description", "本体 ID"
                                    ),
                                    "class_iri", Map.of(
                                            "type", "string",
                                            "description", "类的 IRI"
                                    ),
                                    "offset", Map.of(
                                            "type", "integer",
                                            "description", "偏移量（默认 0）",
                                            "default", 0
                                    ),
                                    "limit", Map.of(
                                            "type", "integer",
                                            "description", "返回数量限制（默认 20，最大 100）",
                                            "default", 20
                                    )
                            ),
                            "required", List.of("ontology_id", "class_iri")
                    ))
                    .build(),

            // 获取实例详情
            McpTool.builder()
                    .name("get_individual_details")
                    .description("获取指定实例的详细属性值。用于查看某个具体数据实体的所有信息。")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "ontology_id", Map.of(
                                            "type", "string",
                                            "description", "本体 ID"
                                    ),
                                    "individual_iri", Map.of(
                                            "type", "string",
                                            "description", "实例的 IRI"
                                    )
                            ),
                            "required", List.of("ontology_id", "individual_iri")
                    ))
                    .build(),

            // 统计查询
            McpTool.builder()
                    .name("get_statistics")
                    .description("获取本体的统计信息，包括类数量、属性数量、实例数量等。用于快速了解知识库规模。")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "ontology_id", Map.of(
                                            "type", "string",
                                            "description", "本体 ID"
                                    )
                            ),
                            "required", List.of("ontology_id")
                    ))
                    .build()
    );

    /**
     * 获取所有可用工具列表
     */
    public List<McpTool> listTools() {
        return TOOLS;
    }

    /**
     * 调用工具执行
     */
    public McpToolCallResponse callTool(String name, Map<String, Object> arguments) {
        log.info("MCP 工具调用: tool={}, args={}", name, arguments);

        try {
            return switch (name) {
                case "sparql_query" -> executeSparqlQuery(arguments);
                case "get_ontology_schema" -> getOntologySchema(arguments);
                case "search_concepts" -> searchConcepts(arguments);
                case "get_class_hierarchy" -> getClassHierarchy(arguments);
                case "get_property_info" -> getPropertyInfo(arguments);
                case "list_ontologies" -> listOntologies();
                case "get_individuals" -> getIndividuals(arguments);
                case "get_individual_details" -> getIndividualDetails(arguments);
                case "get_statistics" -> getStatistics(arguments);
                default -> McpToolCallResponse.error("未知工具: " + name);
            };
        } catch (Exception e) {
            log.error("MCP 工具调用失败: tool={}, error={}", name, e.getMessage(), e);
            return McpToolCallResponse.error("工具执行失败: " + e.getMessage());
        }
    }

    /**
     * 执行 SPARQL 查询
     */
    private McpToolCallResponse executeSparqlQuery(Map<String, Object> args) {
        String ontologyId = (String) args.get("ontology_id");
        String query = (String) args.get("query");
        int limit = args.containsKey("limit") ? ((Number) args.get("limit")).intValue() : 100;
        limit = Math.min(limit, 1000); // 最大限制

        // 验证参数
        if (ontologyId == null || ontologyId.isBlank()) {
            return McpToolCallResponse.error("参数 ontology_id 不能为空");
        }
        if (query == null || query.isBlank()) {
            return McpToolCallResponse.error("参数 query 不能为空");
        }

        try {
            ReasoningService.SparqlQueryResult result =
                    reasoningService.executeSparqlQuery(ontologyId, query);

            if (!result.isSuccess()) {
                return McpToolCallResponse.error("SPARQL 查询失败: " + result.getErrorMessage());
            }

            // 格式化结果为 Markdown 表格
            StringBuilder sb = new StringBuilder();
            sb.append("## SPARQL 查询结果\n\n");
            sb.append("共 ").append(result.getResultCount()).append(" 条结果\n\n");

            if (!result.getResults().isEmpty()) {
                // 表头
                sb.append("| ").append(String.join(" | ", result.getVariables())).append(" |\n");
                sb.append("|").append(result.getVariables().stream()
                        .map(v -> "---").collect(Collectors.joining("|"))).append("|\n");

                // 数据行
                int rowCount = 0;
                for (Map<String, String> row : result.getResults()) {
                    if (rowCount >= limit) break;
                    sb.append("| ");
                    for (String var : result.getVariables()) {
                        String value = row.get(var);
                        // 截断过长的值
                        if (value != null && value.length() > 100) {
                            value = value.substring(0, 100) + "...";
                        }
                        sb.append(value != null ? escapeMarkdown(value) : "").append(" | ");
                    }
                    sb.append("\n");
                    rowCount++;
                }

                if (result.getResultCount() > limit) {
                    sb.append("\n*结果已截断，显示前 ").append(limit).append(" 条*\n");
                }
            } else {
                sb.append("*查询无结果*\n");
            }

            return McpToolCallResponse.success(sb.toString());
        } catch (Exception e) {
            log.error("SPARQL 查询执行失败", e);
            return McpToolCallResponse.error("查询执行失败: " + e.getMessage());
        }
    }

    /**
     * 获取本体 Schema
     */
    private McpToolCallResponse getOntologySchema(Map<String, Object> args) {
        String ontologyId = (String) args.get("ontology_id");

        if (ontologyId == null || ontologyId.isBlank()) {
            return McpToolCallResponse.error("参数 ontology_id 不能为空");
        }

        try {
            // 在事务中执行查询
            String result = reasoningService.executeInTransaction(ontologyId, model -> {
                if (model == null) {
                    return null;
                }

                // 获取所有类
                List<Map<String, String>> classes = new ArrayList<>();
                String classQuery = """
                    PREFIX owl: <http://www.w3.org/2002/07/owl#>
                    PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                    SELECT ?class ?label ?comment WHERE {
                      ?class a owl:Class .
                      OPTIONAL { ?class rdfs:label ?label }
                      OPTIONAL { ?class rdfs:comment ?comment }
                    }
                    ORDER BY ?label
                    """;

                QueryExecution qe = QueryExecutionFactory.create(QueryFactory.create(classQuery), model);
                ResultSet rs = qe.execSelect();
                while (rs.hasNext()) {
                    QuerySolution sol = rs.next();
                    Map<String, String> cls = new LinkedHashMap<>();
                    String iri = sol.getResource("class").getURI();
                    // 过滤掉 owl:Thing 等内置类
                    if (iri != null && !iri.startsWith("http://www.w3.org/2002/07/owl")) {
                        cls.put("iri", iri);
                        cls.put("label", sol.getLiteral("label") != null ? sol.getLiteral("label").getString() : "");
                        cls.put("comment", sol.getLiteral("comment") != null ? sol.getLiteral("comment").getString() : "");
                        classes.add(cls);
                    }
                }
                qe.close();

                // 获取所有属性
                List<Map<String, String>> properties = new ArrayList<>();
                String propQuery = """
                    PREFIX owl: <http://www.w3.org/2002/07/owl#>
                    PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                    SELECT ?prop ?label ?domain ?range ?type WHERE {
                      { ?prop a owl:ObjectProperty } UNION { ?prop a owl:DatatypeProperty }
                      OPTIONAL { ?prop rdfs:label ?label }
                      OPTIONAL { ?prop rdfs:domain ?domain }
                      OPTIONAL { ?prop rdfs:range ?range }
                      OPTIONAL { ?prop a ?type }
                    }
                    ORDER BY ?label
                    """;

                qe = QueryExecutionFactory.create(QueryFactory.create(propQuery), model);
                rs = qe.execSelect();
                Set<String> seenProps = new HashSet<>();
                while (rs.hasNext()) {
                    QuerySolution sol = rs.next();
                    String iri = sol.getResource("prop").getURI();
                    if (iri != null && !seenProps.contains(iri)) {
                        seenProps.add(iri);
                        Map<String, String> prop = new LinkedHashMap<>();
                        prop.put("iri", iri);
                        prop.put("label", sol.getLiteral("label") != null ? sol.getLiteral("label").getString() : "");
                        prop.put("domain", sol.getResource("domain") != null ? shortenIri(sol.getResource("domain").getURI()) : "");
                        prop.put("range", sol.getResource("range") != null ? shortenIri(sol.getResource("range").getURI()) : "");
                        properties.add(prop);
                    }
                }
                qe.close();

                // 格式化输出
                StringBuilder sb = new StringBuilder();
                sb.append("# 本体结构: `").append(ontologyId).append("`\n\n");

                sb.append("## 类 (").append(classes.size()).append(")\n\n");
                if (classes.isEmpty()) {
                    sb.append("*暂无类定义*\n");
                } else {
                    for (Map<String, String> cls : classes) {
                        String label = cls.get("label");
                        String iri = shortenIri(cls.get("iri"));
                        sb.append("- **").append(label.isEmpty() ? iri : label).append("**");
                        if (!label.isEmpty()) sb.append(" (`").append(iri).append("`)");
                        if (!cls.get("comment").isEmpty()) sb.append(" — ").append(truncate(cls.get("comment"), 80));
                        sb.append("\n");
                    }
                }

                sb.append("\n## 属性 (").append(properties.size()).append(")\n\n");
                if (properties.isEmpty()) {
                    sb.append("*暂无属性定义*\n");
                } else {
                    for (Map<String, String> prop : properties) {
                        String label = prop.get("label");
                        String iri = shortenIri(prop.get("iri"));
                        sb.append("- **").append(label.isEmpty() ? iri : label).append("**");
                        if (!label.isEmpty()) sb.append(" (`").append(iri).append("`)");
                        String domain = prop.get("domain");
                        String range = prop.get("range");
                        if (!domain.isEmpty() || !range.isEmpty()) {
                            sb.append(" [").append(domain.isEmpty() ? "?" : domain);
                            sb.append(" → ").append(range.isEmpty() ? "?" : range).append("]");
                        }
                        sb.append("\n");
                    }
                }

                return sb.toString();
            });

            if (result == null) {
                return McpToolCallResponse.error("本体未加载: " + ontologyId + "\n\n请先确保本体已导入到知识库。");
            }
            return McpToolCallResponse.success(result);
        } catch (Exception e) {
            log.error("获取本体 Schema 失败", e);
            return McpToolCallResponse.error("获取 Schema 失败: " + e.getMessage());
        }
    }

    /**
     * 搜索概念
     */
    private McpToolCallResponse searchConcepts(Map<String, Object> args) {
        String ontologyId = (String) args.get("ontology_id");
        String keyword = (String) args.get("keyword");
        int limit = args.containsKey("limit") ? ((Number) args.get("limit")).intValue() : 10;

        if (ontologyId == null || ontologyId.isBlank()) {
            return McpToolCallResponse.error("参数 ontology_id 不能为空");
        }
        if (keyword == null || keyword.isBlank()) {
            return McpToolCallResponse.error("参数 keyword 不能为空");
        }

        try {
            String result = reasoningService.executeInTransaction(ontologyId, model -> {
                if (model == null) {
                    return null;
                }

                String query = String.format("""
                    PREFIX owl: <http://www.w3.org/2002/07/owl#>
                    PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                    SELECT ?class ?label ?comment WHERE {
                      ?class a owl:Class .
                      OPTIONAL { ?class rdfs:label ?label }
                      OPTIONAL { ?class rdfs:comment ?comment }
                      FILTER(
                        CONTAINS(LCASE(COALESCE(?label, "")), LCASE("%s")) ||
                        CONTAINS(LCASE(COALESCE(?comment, "")), LCASE("%s")) ||
                        CONTAINS(LCASE(STR(?class)), LCASE("%s"))
                      )
                    }
                    LIMIT %d
                    """, escapeSparql(keyword), escapeSparql(keyword), escapeSparql(keyword), limit);

                QueryExecution qe = QueryExecutionFactory.create(QueryFactory.create(query), model);
                ResultSet rs = qe.execSelect();

                StringBuilder sb = new StringBuilder();
                sb.append("## 概念搜索结果: \"").append(keyword).append("\"\n\n");

                int count = 0;
                while (rs.hasNext()) {
                    QuerySolution sol = rs.next();
                    count++;
                    String label = sol.getLiteral("label") != null ?
                            sol.getLiteral("label").getString() : shortenIri(sol.getResource("class").getURI());
                    sb.append(count).append(". **").append(label).append("**\n");
                    sb.append("   - IRI: `").append(sol.getResource("class").getURI()).append("`\n");
                    if (sol.getLiteral("comment") != null) {
                        sb.append("   - 描述: ").append(truncate(sol.getLiteral("comment").getString(), 200)).append("\n");
                    }
                    sb.append("\n");
                }
                qe.close();

                if (count == 0) {
                    sb.append("未找到匹配的概念。\n\n建议：\n");
                    sb.append("- 尝试使用不同的关键词\n");
                    sb.append("- 使用 `get_ontology_schema` 查看所有可用概念\n");
                }

                return sb.toString();
            });

            if (result == null) {
                return McpToolCallResponse.error("本体未加载: " + ontologyId);
            }
            return McpToolCallResponse.success(result);
        } catch (Exception e) {
            log.error("概念搜索失败", e);
            return McpToolCallResponse.error("搜索失败: " + e.getMessage());
        }
    }

    /**
     * 获取类层次结构
     */
    private McpToolCallResponse getClassHierarchy(Map<String, Object> args) {
        String ontologyId = (String) args.get("ontology_id");
        String classIri = (String) args.get("class_iri");

        if (ontologyId == null || ontologyId.isBlank()) {
            return McpToolCallResponse.error("参数 ontology_id 不能为空");
        }
        if (classIri == null || classIri.isBlank()) {
            return McpToolCallResponse.error("参数 class_iri 不能为空");
        }

        // 确保 IRI 是完整格式
        final String finalClassIri = expandIri(classIri);

        try {
            String result = reasoningService.executeInTransaction(ontologyId, model -> {
                if (model == null) {
                    return null;
                }

                // 获取父类
                String superQuery = String.format("""
                    PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                    PREFIX owl: <http://www.w3.org/2002/07/owl#>
                    SELECT ?superClass ?label WHERE {
                      <%s> rdfs:subClassOf ?superClass .
                      OPTIONAL { ?superClass rdfs:label ?label }
                      FILTER(?superClass != owl:Thing)
                    }
                    """, finalClassIri);

                List<String> superClasses = new ArrayList<>();
                QueryExecution qe = QueryExecutionFactory.create(QueryFactory.create(superQuery), model);
                ResultSet rs = qe.execSelect();
                while (rs.hasNext()) {
                    QuerySolution sol = rs.next();
                    String label = sol.getLiteral("label") != null ? sol.getLiteral("label").getString() :
                            shortenIri(sol.getResource("superClass").getURI());
                    superClasses.add("- " + label + " (`" + sol.getResource("superClass").getURI() + "`)");
                }
                qe.close();

                // 获取子类
                String subQuery = String.format("""
                    PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                    SELECT ?subClass ?label WHERE {
                      ?subClass rdfs:subClassOf <%s> .
                      OPTIONAL { ?subClass rdfs:label ?label }
                    }
                    """, finalClassIri);

                List<String> subClasses = new ArrayList<>();
                qe = QueryExecutionFactory.create(QueryFactory.create(subQuery), model);
                rs = qe.execSelect();
                while (rs.hasNext()) {
                    QuerySolution sol = rs.next();
                    String label = sol.getLiteral("label") != null ? sol.getLiteral("label").getString() :
                            shortenIri(sol.getResource("subClass").getURI());
                    subClasses.add("- " + label + " (`" + sol.getResource("subClass").getURI() + "`)");
                }
                qe.close();

                // 获取当前类的标签
                String labelQuery = String.format("""
                    PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                    SELECT ?label WHERE {
                      <%s> rdfs:label ?label .
                    }
                    """, finalClassIri);

                String classLabel = shortenIri(finalClassIri);
                qe = QueryExecutionFactory.create(QueryFactory.create(labelQuery), model);
                rs = qe.execSelect();
                if (rs.hasNext()) {
                    classLabel = rs.next().getLiteral("label").getString();
                }
                qe.close();

                StringBuilder sb = new StringBuilder();
                sb.append("## 类层次结构: **").append(classLabel).append("**\n\n");
                sb.append("**IRI**: `").append(finalClassIri).append("`\n\n");

                sb.append("### 父类\n");
                if (superClasses.isEmpty()) {
                    sb.append("*无父类（顶层类）*\n");
                } else {
                    superClasses.forEach(sb::append);
                    sb.append("\n");
                }

                sb.append("\n### 子类\n");
                if (subClasses.isEmpty()) {
                    sb.append("*无子类（叶节点）*\n");
                } else {
                    subClasses.forEach(sb::append);
                    sb.append("\n");
                }

                return sb.toString();
            });

            if (result == null) {
                return McpToolCallResponse.error("本体未加载: " + ontologyId);
            }
            return McpToolCallResponse.success(result);
        } catch (Exception e) {
            log.error("获取类层次结构失败", e);
            return McpToolCallResponse.error("获取失败: " + e.getMessage());
        }
    }

    /**
     * 获取属性信息
     */
    private McpToolCallResponse getPropertyInfo(Map<String, Object> args) {
        String ontologyId = (String) args.get("ontology_id");
        String propertyIri = (String) args.get("property_iri");

        if (ontologyId == null || ontologyId.isBlank()) {
            return McpToolCallResponse.error("参数 ontology_id 不能为空");
        }
        if (propertyIri == null || propertyIri.isBlank()) {
            return McpToolCallResponse.error("参数 property_iri 不能为空");
        }

        final String finalPropertyIri = expandIri(propertyIri);

        try {
            String result = reasoningService.executeInTransaction(ontologyId, model -> {
                if (model == null) {
                    return null;
                }

                String query = String.format("""
                    PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                    PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
                    PREFIX owl: <http://www.w3.org/2002/07/owl#>
                    SELECT ?label ?comment ?domain ?range ?type WHERE {
                      OPTIONAL { <%s> rdfs:label ?label }
                      OPTIONAL { <%s> rdfs:comment ?comment }
                      OPTIONAL { <%s> rdfs:domain ?domain }
                      OPTIONAL { <%s> rdfs:range ?range }
                      OPTIONAL { <%s> a ?type . FILTER(?type = owl:ObjectProperty || ?type = owl:DatatypeProperty) }
                    }
                    """, finalPropertyIri, finalPropertyIri, finalPropertyIri, finalPropertyIri, finalPropertyIri);

                QueryExecution qe = QueryExecutionFactory.create(QueryFactory.create(query), model);
                ResultSet rs = qe.execSelect();

                StringBuilder sb = new StringBuilder();
                sb.append("## 属性信息\n\n");
                sb.append("**IRI**: `").append(finalPropertyIri).append("`\n\n");

                if (rs.hasNext()) {
                    QuerySolution sol = rs.next();
                    String label = sol.getLiteral("label") != null ? sol.getLiteral("label").getString() : "无";
                    String comment = sol.getLiteral("comment") != null ? sol.getLiteral("comment").getString() : "无";
                    String domain = sol.getResource("domain") != null ? shortenIri(sol.getResource("domain").getURI()) : "未指定";
                    String range = sol.getResource("range") != null ? shortenIri(sol.getResource("range").getURI()) : "未指定";
                    String type = sol.getResource("type") != null ? shortenIri(sol.getResource("type").getURI()) : "未知";

                    sb.append("| 属性 | 值 |\n");
                    sb.append("|------|----|\n");
                    sb.append("| **标签** | ").append(label).append(" |\n");
                    sb.append("| **描述** | ").append(truncate(comment, 200)).append(" |\n");
                    sb.append("| **定义域** | ").append(domain).append(" |\n");
                    sb.append("| **值域** | ").append(range).append(" |\n");
                    sb.append("| **类型** | ").append(type.equals("owl:ObjectProperty") ? "对象属性" :
                            type.equals("owl:DatatypeProperty") ? "数据属性" : type).append(" |\n");
                } else {
                    sb.append("未找到该属性的信息。\n");
                }
                qe.close();

                return sb.toString();
            });

            if (result == null) {
                return McpToolCallResponse.error("本体未加载: " + ontologyId);
            }
            return McpToolCallResponse.success(result);
        } catch (Exception e) {
            log.error("获取属性信息失败", e);
            return McpToolCallResponse.error("获取失败: " + e.getMessage());
        }
    }

    /**
     * 列出所有本体
     */
    private McpToolCallResponse listOntologies() {
        try {
            List<String> models = reasoningService.listLoadedModels();

            StringBuilder sb = new StringBuilder();
            sb.append("## 已加载的本体知识库\n\n");

            if (models.isEmpty()) {
                sb.append("暂无已加载的本体。\n\n");
                sb.append("提示：请先通过本体管理功能导入本体数据。");
            } else {
                sb.append("| 本体 ID | 三元组数量 |\n");
                sb.append("|---------|-----------|\n");
                for (String modelId : models) {
                    long tripleCount = reasoningService.getTripleCount(modelId);
                    sb.append("| ").append(modelId).append(" | ").append(String.format("%,d", tripleCount)).append(" |\n");
                }
                sb.append("\n共 ").append(models.size()).append(" 个本体。\n");
            }

            return McpToolCallResponse.success(sb.toString());
        } catch (Exception e) {
            log.error("列出本体失败", e);
            return McpToolCallResponse.error("获取失败: " + e.getMessage());
        }
    }

    /**
     * 获取实例列表
     */
    private McpToolCallResponse getIndividuals(Map<String, Object> args) {
        String ontologyId = (String) args.get("ontology_id");
        String classIri = (String) args.get("class_iri");
        int offset = args.containsKey("offset") ? ((Number) args.get("offset")).intValue() : 0;
        int limit = args.containsKey("limit") ? ((Number) args.get("limit")).intValue() : 20;
        limit = Math.min(limit, 100);

        if (ontologyId == null || ontologyId.isBlank()) {
            return McpToolCallResponse.error("参数 ontology_id 不能为空");
        }
        if (classIri == null || classIri.isBlank()) {
            return McpToolCallResponse.error("参数 class_iri 不能为空");
        }

        final String finalClassIri = expandIri(classIri);
        final int finalLimit = limit;
        final int finalOffset = offset;

        try {
            String result = reasoningService.executeInTransaction(ontologyId, model -> {
                if (model == null) {
                    return null;
                }

                // 先获取总数
                String countQuery = String.format("""
                    PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
                    SELECT (COUNT(?individual) AS ?count) WHERE {
                      ?individual rdf:type <%s> .
                    }
                    """, finalClassIri);

                int totalCount = 0;
                QueryExecution qe = QueryExecutionFactory.create(QueryFactory.create(countQuery), model);
                ResultSet rs = qe.execSelect();
                if (rs.hasNext()) {
                    totalCount = rs.next().getLiteral("count").getInt();
                }
                qe.close();

                String query = String.format("""
                    PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
                    PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                    SELECT ?individual ?label WHERE {
                      ?individual rdf:type <%s> .
                      OPTIONAL { ?individual rdfs:label ?label }
                    }
                    ORDER BY ?label
                    OFFSET %d
                    LIMIT %d
                    """, finalClassIri, finalOffset, finalLimit);

                qe = QueryExecutionFactory.create(QueryFactory.create(query), model);
                rs = qe.execSelect();

                StringBuilder sb = new StringBuilder();
                sb.append("## 类实例列表\n\n");
                sb.append("**类**: `").append(shortenIri(finalClassIri)).append("`\n\n");

                int count = 0;
                while (rs.hasNext()) {
                    QuerySolution sol = rs.next();
                    count++;
                    String label = sol.getLiteral("label") != null ?
                            sol.getLiteral("label").getString() : shortenIri(sol.getResource("individual").getURI());
                    sb.append(count + finalOffset).append(". **").append(label).append("**\n");
                    sb.append("   - IRI: `").append(sol.getResource("individual").getURI()).append("`\n");
                }
                qe.close();

                sb.append("\n---\n");
                sb.append("共 ").append(totalCount).append(" 条结果");
                if (finalOffset > 0 || count >= finalLimit) {
                    sb.append("，当前显示第 ").append(finalOffset + 1).append("-").append(finalOffset + count).append(" 条");
                }
                sb.append("\n");

                if (count == 0 && totalCount == 0) {
                    sb.append("\n该类暂无实例。\n");
                }

                return sb.toString();
            });

            if (result == null) {
                return McpToolCallResponse.error("本体未加载: " + ontologyId);
            }
            return McpToolCallResponse.success(result);
        } catch (Exception e) {
            log.error("获取实例失败", e);
            return McpToolCallResponse.error("获取失败: " + e.getMessage());
        }
    }

    /**
     * 获取实例详情
     */
    private McpToolCallResponse getIndividualDetails(Map<String, Object> args) {
        String ontologyId = (String) args.get("ontology_id");
        String individualIri = (String) args.get("individual_iri");

        if (ontologyId == null || ontologyId.isBlank()) {
            return McpToolCallResponse.error("参数 ontology_id 不能为空");
        }
        if (individualIri == null || individualIri.isBlank()) {
            return McpToolCallResponse.error("参数 individual_iri 不能为空");
        }

        final String finalIndividualIri = expandIri(individualIri);

        try {
            String result = reasoningService.executeInTransaction(ontologyId, model -> {
                if (model == null) {
                    return null;
                }

                String query = String.format("""
                    SELECT ?p ?o WHERE {
                      <%s> ?p ?o .
                    }
                    ORDER BY ?p
                    """, finalIndividualIri);

                QueryExecution qe = QueryExecutionFactory.create(QueryFactory.create(query), model);
                ResultSet rs = qe.execSelect();

                StringBuilder sb = new StringBuilder();
                sb.append("## 实例详情\n\n");
                sb.append("**IRI**: `").append(finalIndividualIri).append("`\n\n");
                sb.append("### 属性值\n\n");
                sb.append("| 属性 | 值 |\n");
                sb.append("|------|----|\n");

                boolean hasData = false;
                while (rs.hasNext()) {
                    hasData = true;
                    QuerySolution sol = rs.next();
                    String pred = shortenIri(sol.getResource("p").getURI());
                    String obj;
                    if (sol.get("o").isLiteral()) {
                        obj = sol.get("o").asLiteral().getString();
                    } else if (sol.get("o").isURIResource()) {
                        obj = "[" + shortenIri(sol.getResource("o").getURI()) + "](" + sol.getResource("o").getURI() + ")";
                    } else {
                        obj = sol.get("o").toString();
                    }
                    sb.append("| ").append(pred).append(" | ").append(escapeMarkdown(truncate(obj, 100))).append(" |\n");
                }
                qe.close();

                if (!hasData) {
                    sb.append("*该实例暂无属性数据*\n");
                }

                return sb.toString();
            });

            if (result == null) {
                return McpToolCallResponse.error("本体未加载: " + ontologyId);
            }
            return McpToolCallResponse.success(result);
        } catch (Exception e) {
            log.error("获取实例详情失败", e);
            return McpToolCallResponse.error("获取失败: " + e.getMessage());
        }
    }

    /**
     * 获取统计信息
     */
    private McpToolCallResponse getStatistics(Map<String, Object> args) {
        String ontologyId = (String) args.get("ontology_id");

        if (ontologyId == null || ontologyId.isBlank()) {
            return McpToolCallResponse.error("参数 ontology_id 不能为空");
        }

        try {
            String result = reasoningService.executeInTransaction(ontologyId, model -> {
                if (model == null) {
                    return null;
                }

                long tripleCount = model.size();

                // 统计类数量
                String classCountQuery = """
                    PREFIX owl: <http://www.w3.org/2002/07/owl#>
                    SELECT (COUNT(?class) AS ?count) WHERE {
                      ?class a owl:Class .
                    }
                    """;
                int classCount = executeCountQuery(model, classCountQuery);

                // 统计属性数量
                String propCountQuery = """
                    PREFIX owl: <http://www.w3.org/2002/07/owl#>
                    SELECT (COUNT(?prop) AS ?count) WHERE {
                      { ?prop a owl:ObjectProperty } UNION { ?prop a owl:DatatypeProperty }
                    }
                    """;
                int propCount = executeCountQuery(model, propCountQuery);

                // 统计实例数量
                String indCountQuery = """
                    PREFIX owl: <http://www.w3.org/2002/07/owl#>
                    PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
                    SELECT (COUNT(DISTINCT ?ind) AS ?count) WHERE {
                      ?ind a ?type .
                      ?type a owl:Class .
                    }
                    """;
                int indCount = executeCountQuery(model, indCountQuery);

                StringBuilder sb = new StringBuilder();
                sb.append("## 本体统计信息\n\n");
                sb.append("**本体 ID**: `").append(ontologyId).append("`\n\n");
                sb.append("| 指标 | 数量 |\n");
                sb.append("|------|------|\n");
                sb.append("| 三元组总数 | ").append(String.format("%,d", tripleCount)).append(" |\n");
                sb.append("| 类数量 | ").append(classCount).append(" |\n");
                sb.append("| 属性数量 | ").append(propCount).append(" |\n");
                sb.append("| 实例数量 | ").append(indCount).append(" |\n");

                return sb.toString();
            });

            if (result == null) {
                return McpToolCallResponse.error("本体未加载: " + ontologyId);
            }
            return McpToolCallResponse.success(result);
        } catch (Exception e) {
            log.error("获取统计信息失败", e);
            return McpToolCallResponse.error("获取失败: " + e.getMessage());
        }
    }

    // ==================== 辅助方法 ====================

    private int executeCountQuery(Model model, String query) {
        QueryExecution qe = QueryExecutionFactory.create(QueryFactory.create(query), model);
        ResultSet rs = qe.execSelect();
        int count = 0;
        if (rs.hasNext()) {
            count = rs.next().getLiteral("count").getInt();
        }
        qe.close();
        return count;
    }

    private String shortenIri(String iri) {
        if (iri == null) return "";
        return iri
                .replace("http://www.w3.org/2002/07/owl#", "owl:")
                .replace("http://www.w3.org/1999/02/22-rdf-syntax-ns#", "rdf:")
                .replace("http://www.w3.org/2000/01/rdf-schema#", "rdfs:")
                .replace("http://www.w3.org/2001/XMLSchema#", "xsd:");
    }

    private String expandIri(String iri) {
        if (iri == null) return null;
        // 如果已经是完整 URI，直接返回
        if (iri.startsWith("http://") || iri.startsWith("https://")) {
            return iri;
        }
        // 展开常见前缀
        return iri
                .replace("owl:", "http://www.w3.org/2002/07/owl#")
                .replace("rdf:", "http://www.w3.org/1999/02/22-rdf-syntax-ns#")
                .replace("rdfs:", "http://www.w3.org/2000/01/rdf-schema#")
                .replace("xsd:", "http://www.w3.org/2001/XMLSchema#");
    }

    private String truncate(String text, int maxLength) {
        if (text == null) return "";
        if (text.length() <= maxLength) return text;
        return text.substring(0, maxLength) + "...";
    }

    private String escapeMarkdown(String text) {
        if (text == null) return "";
        return text.replace("|", "\\|").replace("\n", " ");
    }

    private String escapeSparql(String text) {
        if (text == null) return "";
        return text.replace("\"", "\\\"").replace("\\", "\\\\");
    }
}
